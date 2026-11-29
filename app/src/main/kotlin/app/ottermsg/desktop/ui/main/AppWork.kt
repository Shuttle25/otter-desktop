package app.ottermsg.desktop.ui.main

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Work that must not die with a window: sends and draft saves. [scope] lives as long as the app (Main.kt owns it and
 * cancels it after the engine stopped), so closing the window or Ctrl+Q never cuts a send in half. On quit, [finish]
 * runs the open conversations' flushers (their unsaved drafts) and waits, bounded, for the tracked work before the
 * engine stops.
 */
class AppWork(val scope: CoroutineScope) {
    private val jobs = ConcurrentHashMap.newKeySet<Job>()
    private val flushers = CopyOnWriteArrayList<suspend () -> Unit>()

    /** Launches tracked work in [scope]: [finish] waits for it. */
    fun launch(block: suspend CoroutineScope.() -> Unit): Job {
        val j = scope.launch(block = block)
        jobs += j
        j.invokeOnCompletion { jobs -= j }
        return j
    }

    /** Like [launch], with a result. */
    fun <T> async(block: suspend CoroutineScope.() -> T): Deferred<T> {
        val d = scope.async(block = block)
        jobs += d
        d.invokeOnCompletion { jobs -= d }
        return d
    }

    /** [flush] runs on quit (before the engine stops) until the returned function unregisters it. */
    fun onQuit(flush: suspend () -> Unit): () -> Unit {
        flushers += flush
        return { flushers.remove(flush) }
    }

    /** Quit: every flusher, then the tracked work, all within [timeoutMs]. False when time ran out. */
    suspend fun finish(timeoutMs: Long = QUIT_WAIT_MS): Boolean = withTimeoutOrNull(timeoutMs) {
        for (f in flushers.toList()) {
            try { f() } catch (e: Exception) { log.log(Level.WARNING, "quit flush failed: ${e.javaClass.simpleName}") }
        }
        jobs.toList().joinAll()
        true
    } ?: false

    /** After the engine stopped. */
    fun close() = scope.cancel()

    companion object {
        const val QUIT_WAIT_MS = 3_000L
        private val log = Logger.getLogger("AppWork")
    }
}
