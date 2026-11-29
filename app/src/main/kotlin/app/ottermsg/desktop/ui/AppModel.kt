package app.ottermsg.desktop.ui

import app.ottermsg.desktop.di.DesktopComponent
import app.ottermsg.desktop.engine.EngineHost
import app.ottermsg.desktop.engine.LostData
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.onboarding.OnboardingModel
import app.ottermsg.desktop.ui.onboarding.OnboardingStep
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import java.util.logging.Level
import java.util.logging.Logger

/** What the app shell needs from the engine; [HostEngine] is the real one. Every call may block: the model calls them on IO. */
interface Engine {
    fun boot(): EngineHost.Boot
    fun start()
    fun setStartPassword(pw: CharArray)
    /** False when the password is wrong. */
    fun unlockWithStartPassword(pw: CharArray): Boolean
    /** Moves the unopenable data aside ([LostData]) and starts over with fresh keys. */
    fun moveDataAside()
    fun stop()
}

/** [Engine] over [EngineHost]; [makeHost] builds a fresh host (after [moveDataAside] the key store is chosen anew). */
class HostEngine(private val makeHost: () -> EngineHost) : Engine {
    @Volatile var host: EngineHost = makeHost(); private set
    override fun boot() = host.boot()
    override fun start() = host.start()
    override fun setStartPassword(pw: CharArray) = host.keys.setStartPassword(pw)
    override fun unlockWithStartPassword(pw: CharArray) = host.keys.unlockWithStartPassword(pw)
    override fun moveDataAside() {
        val h = host
        check(h.component == null) { "the engine is running" }
        LostData.moveAside(h.dirs, h.databaseFile)
        host = makeHost()
    }
    override fun stop() = host.stop()
}

sealed interface AppState {
    data object Booting : AppState
    /** [firstTime]: set a password (twice); else unlock. [busy] while the KEK is derived (Argon2, ~1 s). */
    data class StartPassword(val firstTime: Boolean, val busy: Boolean = false, val error: StringResource? = null) : AppState
    data class KeyStoreLost(val busy: Boolean = false) : AppState
    data class KeyStoreUnavailable(val busy: Boolean = false) : AppState
    data class WrongKey(val busy: Boolean = false) : AppState
    data class Onboarding(val component: DesktopComponent, val model: OnboardingModel) : AppState
    data class Main(val component: DesktopComponent, val username: String) : AppState
}

/**
 * The app shell's state machine (DSK2 Task 7): [AppState.Booting] → boot the engine on IO → a key state screen, the
 * onboarding (no account) or [AppState.Main]. The engine is started once it is ready; a finished onboarding leads to Main.
 */
class AppModel(
    private val engine: Engine,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** The account's username, or null when there is none yet (engine: `accounts().load()`). */
    private val usernameOf: suspend (DesktopComponent) -> String? = { it.accounts().load()?.username },
    private val onboarding: (DesktopComponent, restore: Boolean) -> OnboardingModel =
        { c, restore -> OnboardingModel(c.registrar(), c.restorer(), restore) },
) {
    private val _state = MutableStateFlow<AppState>(AppState.Booting)
    val state: StateFlow<AppState> = _state
    /** Set after old data was moved aside: the onboarding then opens on the restore flow. */
    private var restoreNext = false

    fun boot() {
        _state.value = AppState.Booting
        scope.launch { bootNow() }
    }

    private suspend fun bootNow() {
        val b = try { withContext(io) { engine.boot() } } catch (e: Exception) {
            log.log(Level.WARNING, "boot failed", e); EngineHost.Boot.KeyStoreUnavailable
        }
        _state.value = when (b) {
            is EngineHost.Boot.NeedsStartPassword -> AppState.StartPassword(b.firstTime)
            EngineHost.Boot.KeyStoreLost -> AppState.KeyStoreLost()
            EngineHost.Boot.KeyStoreUnavailable -> AppState.KeyStoreUnavailable()
            EngineHost.Boot.WrongDatabaseKey -> AppState.WrongKey()
            is EngineHost.Boot.Ready -> ready(b.component)
        }
    }

    private suspend fun ready(c: DesktopComponent): AppState {
        withContext(io) { engine.start() }
        val user = withContext(io) { usernameOf(c) }
        if (user != null) return AppState.Main(c, user)
        val m = onboarding(c, restoreNext)
        restoreNext = false
        scope.launch {
            m.state.first { it.step == OnboardingStep.DONE }
            val u = withContext(io) { usernameOf(c) }
            if (u != null) _state.value = AppState.Main(c, u) else log.warning("onboarding done, but no account")
        }
        return AppState.Onboarding(c, m)
    }

    /** First run: [pw] and [repeat] must match and be at least [MIN_START_PASSWORD] long. Unlock: [repeat] is ignored. */
    fun submitStartPassword(pw: CharArray, repeat: CharArray? = null) {
        val s = _state.value as? AppState.StartPassword ?: return
        if (s.busy) return
        if (s.firstTime) {
            val error = when {
                pw.size < MIN_START_PASSWORD -> Res.string.key_password_short
                repeat == null || !pw.contentEquals(repeat) -> Res.string.key_password_mismatch
                else -> null
            }
            repeat?.fill('\u0000')
            if (error != null) { pw.fill('\u0000'); _state.value = s.copy(error = error); return }
        }
        _state.value = s.copy(busy = true, error = null)
        scope.launch {
            val ok = try {
                withContext(io) { if (s.firstTime) { engine.setStartPassword(pw); true } else engine.unlockWithStartPassword(pw) }
            } catch (e: Exception) {
                log.log(Level.WARNING, "start password", e); false
            } finally { pw.fill('\u0000') }
            if (ok) bootNow() else _state.value = s.copy(busy = false, error = Res.string.key_password_wrong)
        }
    }

    fun clearStartPasswordError() {
        (_state.value as? AppState.StartPassword)?.takeIf { it.error != null }?.let { _state.value = it.copy(error = null) }
    }

    /** KeyStoreUnavailable → try again. */
    fun retry() {
        if (_state.value !is AppState.KeyStoreUnavailable) return
        _state.value = AppState.KeyStoreUnavailable(busy = true)
        scope.launch { bootNow() }
    }

    /** KeyStoreLost / WrongKey → move the old data aside (never deleted) and go to the restore flow. */
    fun restoreFromBackup() {
        val s = _state.value
        val busy = when (s) {
            is AppState.KeyStoreLost -> if (s.busy) return else s.copy(busy = true)
            is AppState.WrongKey -> if (s.busy) return else s.copy(busy = true)
            else -> return
        }
        _state.value = busy
        scope.launch {
            try {
                withContext(io) { engine.moveDataAside() }
            } catch (e: Exception) {
                log.log(Level.WARNING, "moving the old data aside failed", e); _state.value = s; return@launch
            }
            restoreNext = true
            bootNow()
        }
    }

    companion object {
        const val MIN_START_PASSWORD = 10
        private val log: Logger = Logger.getLogger("AppModel")
    }
}
