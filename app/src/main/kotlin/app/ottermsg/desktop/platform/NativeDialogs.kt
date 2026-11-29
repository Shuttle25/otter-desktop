package app.ottermsg.desktop.platform

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicInteger

/**
 * Native (modal, OS-drawn) dialogs of the app, e.g. AWT's FileDialog. On GTK the app has no active window while one is
 * open, so without this the app would count as away: the open chat unseen and «Сразу» locking mid-attach. [open] is
 * true while any is showing; rememberAppFocused counts it as focus.
 */
object NativeDialogs {
    private val count = AtomicInteger()
    private val _open = MutableStateFlow(false)
    val open: StateFlow<Boolean> = _open

    /** Runs [block] (which shows a native dialog and returns once it is closed) with [open] set. */
    fun <T> showing(block: () -> T): T {
        _open.value = count.incrementAndGet() > 0
        try { return block() } finally { _open.value = count.decrementAndGet() > 0 }
    }
}
