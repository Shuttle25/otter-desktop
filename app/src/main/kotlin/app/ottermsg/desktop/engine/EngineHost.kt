package app.ottermsg.desktop.engine

import app.ottermsg.core.data.sync.SyncEngine
import app.ottermsg.core.database.OtterDatabase
import app.ottermsg.desktop.db.DesktopDatabase
import app.ottermsg.desktop.db.WrongDatabaseKey
import app.ottermsg.desktop.di.DaggerDesktopComponent
import app.ottermsg.desktop.di.DesktopComponent
import app.ottermsg.desktop.di.DesktopModule
import app.ottermsg.desktop.keys.DesktopKeys
import app.ottermsg.desktop.keys.KeyState
import app.ottermsg.desktop.keys.KeyStoreUnavailableException
import app.ottermsg.desktop.keys.SecretStore
import app.ottermsg.desktop.platform.DesktopDirs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.logging.Level
import java.util.logging.Logger

/**
 * D151/D152: boots the engine on the desktop. [boot] opens the keys (D153) and the encrypted database (D154) and builds
 * the Dagger graph; [start] runs what the phone's OtterApp.onCreate runs that is not Android-specific; [stop] shuts it
 * all down. [boot] and [stop] block (key store prompts, database I/O): call them off the UI thread.
 */
class EngineHost(
    val dirs: DesktopDirs,
    store: SecretStore?,
    private val allowPlaintext: Boolean,
    private val versionCode: Int,
    /** How long [stop] waits for the engine's coroutines (a test seam). */
    private val stopTimeoutMs: Long = STOP_TIMEOUT_MS,
) {
    /** The keys at rest: the UI sets or enters the start password here, then calls [boot] again. */
    val keys = DesktopKeys(dirs.keysDir, dirs.noBackup, store)

    sealed interface Boot {
        data class Ready(val component: DesktopComponent) : Boot
        /** Set ([firstTime]) or enter the start password via [keys], then [boot] again. */
        data class NeedsStartPassword(val firstTime: Boolean) : Boot
        /** The OS key store's item is gone: the database can't be opened. */
        data object KeyStoreLost : Boot
        /** The OS key store did not answer: offer a retry. */
        data object KeyStoreUnavailable : Boot
        /** The database file does not open with the key (nothing was modified). */
        data object WrongDatabaseKey : Boot
    }

    private var db: OtterDatabase? = null
    @Volatile var component: DesktopComponent? = null; private set
    private var started = false
    /**
     * ForegroundSync's foreground()/background() share one thread: its pending-stop job is not synchronized. Also used
     * by [stop] so the release never races a foreground() still in flight.
     */
    private val lifecycle = Dispatchers.Default.limitedParallelism(1)

    /** False after a [stop] whose engine coroutines outlived the timeout: the database was left open (exit cleans up). */
    @Volatile internal var lastStopClosedDatabase = true; private set

    /** The engine's database file: under the private data folder, never the cache. */
    val databaseFile: File get() = File(dirs.dataRoot, "otter.db")

    @Synchronized
    fun boot(): Boot {
        component?.let { return Boot.Ready(it) }
        when (val s = keys.state()) {
            KeyState.Ready -> Unit
            is KeyState.NeedsStartPassword -> return Boot.NeedsStartPassword(s.firstTime)
            KeyState.KeyStoreLost -> return Boot.KeyStoreLost
            KeyState.KeyStoreUnavailable -> return Boot.KeyStoreUnavailable
        }
        val opened = try {
            val key = keys.dbKey()
            try { DesktopDatabase.open(databaseFile, key) } finally { key.fill(0) }
        } catch (_: KeyStoreUnavailableException) {
            return Boot.KeyStoreUnavailable
        } catch (_: WrongDatabaseKey) {
            return Boot.WrongDatabaseKey
        }
        val c = try {
            val seed = try { keys.seedWrapper() } catch (_: KeyStoreUnavailableException) { opened.close(); return Boot.KeyStoreUnavailable }
            DaggerDesktopComponent.factory().create(DesktopModule(dirs, opened, seed, allowPlaintext, versionCode))
        } catch (e: Throwable) {
            runCatching { opened.close() }
            throw e
        }
        db = opened
        component = c
        return Boot.Ready(c)
    }

    /**
     * OtterApp.onCreate's platform-independent start-up: app lock state, the account, then (once an account exists, at
     * start or right after registration) the foreground lease for as long as the app runs, orphaned live shares stopped,
     * and a media sweep. No transfer runner is needed: the foreground lease keeps the session (and its file transfers)
     * up while the app runs, which is what the phone's transfer service lease is for.
     */
    @Synchronized
    fun start() {
        val c = checkNotNull(component) { "boot() first" }
        if (started) return
        started = true
        val scope = c.appScope()
        scope.launch { guarded("app lock") { c.appLock().init() } }
        scope.launch {
            guarded("push") { c.settings().setPushAvailable(false) } // no push provider on the desktop
            guarded("account") { c.accounts().load() }
            c.accounts().account.filterNotNull().first()
            withContext(lifecycle) { c.foregroundSync().foreground() }
            launch { guarded("live shares") { c.liveShares().stopOrphans() } }
            launch { guarded("media sweep") { c.mediaSweeper().sweep() } }
        }
    }

    /** Releases the connection, cancels the engine's scope (bounded wait) and closes the database. */
    @Synchronized
    fun stop() {
        val c = component ?: return
        if (started) { // never builds the engine just to stop it
            runBlocking(lifecycle) {
                c.foregroundSync().background()
                c.syncEngine().release(SyncEngine.FOREGROUND) // at once, not after ForegroundSync's 10 s grace
                c.syncEngine().stop()
            }
        }
        val job = c.appScope().coroutineContext[Job]
        val joined = runBlocking { withTimeoutOrNull(stopTimeoutMs) { job?.cancelAndJoin(); true } } == true
        if (joined) {
            db?.close()
        } else {
            // blocking DAO calls (libsignal stores) can't be cancelled: closing now would fail them mid-write
            log.warning("engine scope did not stop in ${stopTimeoutMs} ms: the database is left open")
        }
        lastStopClosedDatabase = joined
        db = null
        component = null
        started = false
    }

    private suspend inline fun guarded(what: String, block: () -> Unit) {
        try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            log.warning("start-up step failed: $what (${e.javaClass.simpleName})")
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        val log: Logger = Logger.getLogger("EngineHost")
    }
}
