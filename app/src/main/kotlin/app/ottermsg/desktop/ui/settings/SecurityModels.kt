package app.ottermsg.desktop.ui.settings

import app.ottermsg.core.crypto.Bip39
import app.ottermsg.core.data.backup.BackupManager
import app.ottermsg.core.data.backup.BackupState
import app.ottermsg.core.data.backup.PasswordPolicy
import app.ottermsg.core.data.security.AppLock
import app.ottermsg.core.data.security.PinResult
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.lock.PinChecker
import app.ottermsg.desktop.ui.lock.PinInput
import app.ottermsg.desktop.ui.main.AppWork
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import java.util.logging.Logger

/**
 * Settings → «Блокировка приложения» (the phone's AppLockSetupContent, D121). Off: explanation + «Включить» → PIN twice.
 * On: «Блокировать» (timeout), «Сменить PIN» (current PIN, then the new one twice), «Выключить» (asks the PIN). The
 * current PIN goes through AppLock.checkPin, with its backoff. Writes run in [work] (they outlive the window).
 */
class AppLockSettingsModel(
    private val lock: AppLock, private val scope: CoroutineScope, private val io: CoroutineDispatcher, private val work: AppWork,
    now: () -> Long = System::currentTimeMillis,
) {
    enum class Step { MAIN, NEW_PIN, REPEAT_PIN, CHECK_FOR_DISABLE, CHECK_FOR_CHANGE, CHANGE_NEW, CHANGE_REPEAT }

    data class Ui(
        val enabled: Boolean = false, val timeoutMs: Long = AppLock.DEFAULT_TIMEOUT_MS, val step: Step = Step.MAIN,
        val mismatch: Boolean = false, val message: StringResource? = null,
    )

    private val _ui = MutableStateFlow(Ui(enabled = lock.enabled.value))
    val ui: StateFlow<Ui> = _ui
    /** The new PIN being typed (twice). */
    val entry = PinInput()
    /** The current PIN (to change or turn off). */
    val checker = PinChecker({ lock.checkPin(it) }, scope, io, now)
    private var first: CharArray? = null
    private var old: CharArray? = null

    init {
        scope.launch { lock.enabled.collect { on -> refresh(on) } }
    }

    private suspend fun refresh(on: Boolean) {
        val t = runCatching { withContext(io) { lock.timeoutMs() } }.getOrDefault(AppLock.DEFAULT_TIMEOUT_MS)
        _ui.update { it.copy(enabled = on, timeoutMs = t) }
    }

    fun turnOn() = go(Step.NEW_PIN)
    fun startChange() = go(Step.CHECK_FOR_CHANGE)
    fun startDisable() = go(Step.CHECK_FOR_DISABLE)

    fun setTimeout(ms: Long) {
        if (ms !in AppLock.TIMEOUTS_MS) return
        _ui.update { it.copy(timeoutMs = ms) }
        work.launch { runCatching { withContext(io) { lock.setTimeoutMs(ms) } } }
    }

    /** OK on the new-PIN pad: first entry, then the repeat; a mismatch starts over with «PIN-коды не совпадают». */
    fun submitNew() {
        val step = _ui.value.step
        if (!entry.ready || step !in setOf(Step.NEW_PIN, Step.REPEAT_PIN, Step.CHANGE_NEW, Step.CHANGE_REPEAT)) return
        val p = entry.take()
        when (step) {
            Step.NEW_PIN, Step.CHANGE_NEW -> {
                wipeFirst(); first = p
                _ui.update { it.copy(step = if (step == Step.NEW_PIN) Step.REPEAT_PIN else Step.CHANGE_REPEAT, mismatch = false) }
            }
            else -> {
                val f = first
                first = null
                if (f == null || !f.contentEquals(p)) {
                    f?.fill('\u0000'); p.fill('\u0000')
                    _ui.update { it.copy(step = if (step == Step.REPEAT_PIN) Step.NEW_PIN else Step.CHANGE_NEW, mismatch = true) }
                    return
                }
                f.fill('\u0000')
                if (step == Step.REPEAT_PIN) {
                    _ui.update { it.copy(step = Step.MAIN, mismatch = false, message = null) }
                    work.launch {
                        val ok = try { runCatching { withContext(io) { lock.enable(p, biometric = false) } }.isSuccess } finally { p.fill('\u0000') }
                        if (!ok) { log.warning("app lock not turned on"); _ui.update { it.copy(message = Res.string.lock_save_failed) } }
                    }
                } else {
                    val o = old
                    old = null
                    _ui.update { it.copy(step = Step.MAIN, mismatch = false) }
                    if (o == null) { p.fill('\u0000'); return }
                    work.launch {
                        val r = try { runCatching { withContext(io) { lock.changePin(o, p) } }.getOrNull() } finally { o.fill('\u0000'); p.fill('\u0000') }
                        _ui.update { it.copy(message = changeMessage(r)) }
                    }
                }
            }
        }
    }

    /** OK on the current-PIN pad. */
    fun submitCheck() {
        val step = _ui.value.step
        if (step != Step.CHECK_FOR_DISABLE && step != Step.CHECK_FOR_CHANGE) return
        checker.submit { pin ->
            if (_ui.value.step != step) return@submit
            if (step == Step.CHECK_FOR_DISABLE) {
                _ui.update { it.copy(step = Step.MAIN, message = null) }
                work.launch {
                    runCatching { withContext(io) { lock.disable() } }.onFailure {
                        log.warning("app lock not turned off"); _ui.update { s -> s.copy(message = Res.string.lock_save_failed) }
                    }
                }
            } else {
                old?.fill('\u0000'); old = pin.copyOf()
                _ui.update { it.copy(step = Step.CHANGE_NEW, mismatch = false) }
            }
        }
    }

    fun dismissMessage() = _ui.update { it.copy(message = null) }

    /** Esc / the back arrow: a PIN step goes back to the page; false on the page itself. */
    fun back(): Boolean {
        if (_ui.value.step == Step.MAIN) return false
        go(Step.MAIN)
        return true
    }

    fun close() { wipeFirst(); old?.fill('\u0000'); old = null; entry.clear(); checker.reset() }

    private fun go(step: Step) {
        wipeFirst()
        if (step == Step.MAIN) { old?.fill('\u0000'); old = null }
        entry.clear(); checker.reset()
        _ui.update { it.copy(step = step, mismatch = false, message = null) }
    }

    private fun wipeFirst() { first?.fill('\u0000'); first = null }

    companion object {
        private val log = Logger.getLogger("AppLockSettings")

        /** «PIN изменён», or why not: the current PIN was refused meanwhile (another try, a wait) or the write failed. */
        fun changeMessage(r: PinResult?): StringResource = when (r) {
            PinResult.Ok -> Res.string.lock_changed
            is PinResult.Wrong, is PinResult.Wait -> Res.string.lock_change_refused
            null -> Res.string.lock_save_failed
        }
    }
}

/**
 * Settings → «Резервная копия» (the phone's BackupViewModel, D55): turn on with a password (≥ 10 characters and zxcvbn
 * ≥ 3, typed twice), «Создать сейчас», the last backup time, «Сменить пароль». Results show as a one-off [message].
 */
class BackupModel(
    private val control: BackupControl, private val scope: CoroutineScope, private val io: CoroutineDispatcher, private val work: AppWork,
) {
    data class Form(val open: Boolean = false, val pw: String = "", val repeat: String = "", val busy: Boolean = false)

    val state: StateFlow<BackupState?> = control.state.stateIn(scope, SharingStarted.Eagerly, null)
    val online: StateFlow<Boolean> = control.online.stateIn(scope, SharingStarted.Eagerly, false)
    private val _form = MutableStateFlow(Form())
    val form: StateFlow<Form> = _form
    private val _message = MutableStateFlow<StringResource?>(null)
    val message: StateFlow<StringResource?> = _message

    fun openForm() = _form.update { Form(open = true) }
    fun closeForm() = _form.update { if (it.busy) it else Form() }
    fun onPw(v: String) = _form.update { if (it.busy) it else it.copy(pw = v) }
    fun onRepeat(v: String) = _form.update { if (it.busy) it else it.copy(repeat = v) }
    fun dismissMessage() { _message.value = null }

    fun submit() {
        val f = _form.value
        if (!canSubmit(f)) return
        _form.value = f.copy(busy = true)
        _message.value = null
        work.launch {
            val r = try { withContext(io) { control.setPassword(f.pw) } } catch (e: Exception) {
                log.warning("backup password failed: ${e.javaClass.simpleName}"); BackupManager.ERR_NETWORK
            }
            _form.value = if (r == BackupManager.ERR_WEAK) f.copy(busy = false) else Form()
            _message.value = messageFor(r)
        }
    }

    fun runNow() {
        _message.value = null
        work.launch {
            val r = try { withContext(io) { control.runNow() } } catch (e: Exception) {
                log.warning("backup failed: ${e.javaClass.simpleName}"); BackupManager.ERR_NETWORK
            }
            _message.value = messageFor(r)
        }
    }

    /** Esc / back: closes the password form (not while it works). */
    fun back(): Boolean {
        val f = _form.value
        if (!f.open || f.busy) return f.busy
        _form.value = Form()
        return true
    }

    companion object {
        private val log = Logger.getLogger("BackupModel")

        fun canSubmit(f: Form) = !f.busy && f.pw == f.repeat && PasswordPolicy.check(f.pw) == PasswordPolicy.Result.OK

        fun messageFor(code: Int): StringResource = when (code) {
            BackupManager.OK -> Res.string.backup_done
            BackupManager.ERR_OFFLINE -> Res.string.backup_offline
            BackupManager.ERR_QUOTA -> Res.string.backup_quota
            BackupManager.ERR_WEAK -> Res.string.backup_weak
            else -> Res.string.backup_failed
        }

        /** The last attempt's error under «Последняя копия», as the phone. */
        fun errorText(code: Int): StringResource? = if (code == BackupManager.OK || code == BackupManager.ERR_WEAK) null else messageFor(code)

        /** zxcvbn 0–4 → label: 0–2 weak (refused), 3 fair, 4 strong. */
        fun strengthLabel(score: Int): StringResource = when {
            score >= 4 -> Res.string.backup_strength_strong
            score == 3 -> Res.string.backup_strength_ok
            else -> Res.string.backup_strength_weak
        }
    }
}

/**
 * Settings → «Фраза восстановления» (the phone's D124 screen). With the app lock on the words need the PIN
 * (AppLock.checkPin, with its backoff); without it a confirmation («Показать слова»). The 24 words exist only in [ui]
 * while shown: [hide] (leaving the page, the window losing focus, the lock) drops them. Never stored or logged.
 */
class RecoveryPhraseModel(
    private val seed: suspend () -> ByteArray, private val lock: AppLock,
    private val scope: CoroutineScope, private val io: CoroutineDispatcher, now: () -> Long = System::currentTimeMillis,
) {
    sealed interface Ui {
        data object Confirm : Ui
        data object Pin : Ui
        class Shown(val words: List<String>) : Ui
    }

    private val _ui = MutableStateFlow(initial())
    val ui: StateFlow<Ui> = _ui
    val checker = PinChecker({ lock.checkPin(it) }, scope, io, now)
    /** Bumped by [hide]: a reveal still loading the seed from before it never shows. */
    @Volatile private var generation = 0
    private var revealJob: Job? = null

    private fun initial(): Ui = if (lock.enabled.value) Ui.Pin else Ui.Confirm

    /** «Показать слова» (lock off only). */
    fun show() { if (_ui.value == Ui.Confirm && !lock.enabled.value) reveal() }

    fun submitPin() {
        if (_ui.value != Ui.Pin) return
        val g = generation // a [hide] during the (slow, Argon2) check: the words never show
        checker.submit { if (g == generation) reveal() }
    }

    fun hide() { generation++; revealJob?.cancel(); revealJob = null; checker.reset(); _ui.value = initial() }

    private fun reveal() {
        val g = generation
        revealJob = scope.launch {
            val words = try {
                val s = withContext(io) { seed() }
                try { Bip39.toMnemonic(s) } finally { s.fill(0) }
            } catch (e: Exception) {
                log.warning("recovery phrase: ${e.javaClass.simpleName}"); return@launch
            }
            if (g == generation) _ui.value = Ui.Shown(words)
        }
    }

    private companion object { val log: Logger = Logger.getLogger("RecoveryPhrase") }
}
