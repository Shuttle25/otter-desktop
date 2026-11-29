package app.ottermsg.desktop.ui.lock

import app.ottermsg.core.data.security.AppLock
import app.ottermsg.desktop.platform.NativeDialogs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.logging.Logger

/**
 * DSK2 Task 11: the window's app lock over the engine's [AppLock] (D121, used as is). The window is «away» while none of
 * the app's windows is focused ([visible] false): AppLock counts its timeout from then («Сразу» locks at once). When it
 * locks, [onLocked] runs: the window then drops the open chat, the decoded pictures and the decrypted open-file copies.
 * [lockAfterMs] (`-Dotter.lockTimeoutMs`, testing only) also locks after that long away, whatever the chosen timeout.
 * A native dialog keeps the app «here» ([NativeDialogs]); one left open at least the timeout (a minute at least: with
 * «Сразу» the dialog is the app in use) locks the app when it closes.
 */
class LockModel(
    private val lock: AppLock,
    parent: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val onLocked: () -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
    private val lockAfterMs: Long? = null,
) {
    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]))
    val initialized: StateFlow<Boolean> = lock.initialized
    val enabled: StateFlow<Boolean> = lock.enabled
    val locked: StateFlow<Boolean> = lock.locked
    /** The lock screen's PIN check: AppLock.tryPin, which unlocks on a right PIN. */
    val checker = PinChecker({ lock.tryPin(it) }, scope, io, now)
    private var awayJob: Job? = null
    private var visible = true
    @Volatile private var dialogSince = 0L
    @Volatile private var dialogTimeout: Long? = null
    private val unlisten = NativeDialogs.listen { open -> if (open) dialogOpened() else dialogClosed() }

    init {
        // EngineHost.start() runs init() too; it is idempotent, and this one makes sure the window never waits forever
        scope.launch { runCatching { withContext(io) { lock.init() } }.onFailure { log.warning("app lock init failed: ${it.javaClass.simpleName}") } }
        scope.launch {
            locked.collect { l ->
                if (!l) return@collect
                runCatching(onLocked).onFailure { log.warning("lock hook failed: ${it.javaClass.simpleName}") }
                checker.reset()
                // a wait from an earlier run (the app was quit during it) shows its countdown at once
                checker.showWait(runCatching { withContext(io) { lock.currentWait() } }.getOrNull())
            }
        }
    }

    /** The app's windows gained ([v] true) or lost focus. */
    fun setVisible(v: Boolean) {
        if (v == visible) return
        visible = v
        awayJob?.cancel()
        if (v) lock.onForeground() else {
            lock.onBackground()
            lockAfterMs?.let { ms -> awayJob = scope.launch { delay(ms); lock.lockNow() } }
        }
    }

    private fun dialogOpened() {
        dialogSince = now()
        scope.launch { dialogTimeout = runCatching { withContext(io) { lock.timeoutMs() } }.getOrNull() }
    }

    private fun dialogClosed() {
        val since = dialogSince
        dialogSince = 0L
        if (since == 0L) return
        val t = lockAfterMs ?: (dialogTimeout ?: return).coerceAtLeast(MIN_DIALOG_LOCK_MS)
        val open = now() - since
        if (open >= t || open < 0) lock.lockNow() // a clock set back: lock rather than guess
    }

    /** «Заблокировать» / Ctrl+L (only while the lock is on). */
    fun lockNow() = lock.lockNow()

    fun submit() = checker.submit()

    fun close() { unlisten(); scope.cancel() }

    companion object {
        private val log = Logger.getLogger("LockModel")
        /** The shortest native-dialog time that locks («Сразу» counts as a minute there). */
        const val MIN_DIALOG_LOCK_MS = 60_000L

        /** `-Dotter.lockTimeoutMs=5000`: lock after 5 s away (smoke tests only). */
        fun testTimeout(props: (String) -> String? = System::getProperty): Long? =
            props("otter.lockTimeoutMs")?.toLongOrNull()?.takeIf { it > 0 }
    }
}
