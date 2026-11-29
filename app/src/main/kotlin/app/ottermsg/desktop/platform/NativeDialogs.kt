package app.ottermsg.desktop.platform

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * Native (modal, OS-drawn) dialogs of the app, e.g. AWT's FileDialog. On GTK the app has no active window while one is
 * open, so without this the app would count as away: the open chat unseen and «Сразу» locking mid-attach. [open] is
 * true while any is showing; rememberAppFocused counts it as focus. [listen] hears the first one opening (true) and the
 * last one closing (false) synchronously, on the thread showing it (LockModel locks on close after a long one).
 */
object NativeDialogs {
    private val count = AtomicInteger()
    private val _open = MutableStateFlow(false)
    val open: StateFlow<Boolean> = _open

    private val listeners = CopyOnWriteArrayList<(Boolean) -> Unit>()

    /** Runs [block] (which shows a native dialog and returns once it is closed) with [open] set. */
    fun <T> showing(block: () -> T): T {
        val n = count.incrementAndGet()
        _open.value = n > 0
        if (n == 1) tell(true)
        try { return block() } finally {
            val left = count.decrementAndGet()
            _open.value = left > 0
            if (left == 0) tell(false)
        }
    }

    /** Adds [l] (see the class doc); returns its removal. */
    fun listen(l: (Boolean) -> Unit): () -> Unit { listeners += l; return { listeners -= l } }

    private fun tell(open: Boolean) = listeners.forEach { runCatching { it(open) } }
}
