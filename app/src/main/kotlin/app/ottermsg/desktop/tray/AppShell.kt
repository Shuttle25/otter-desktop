package app.ottermsg.desktop.tray

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicReference

/** A chat to open once the main window shows its chats (a notification was clicked; it may be behind the app lock). */
class ChatOpener {
    private val _pending = MutableStateFlow<Long?>(null)
    val pending: StateFlow<Long?> = _pending
    fun request(conversationId: Long) { _pending.value = conversationId }
    /** The window opened [conversationId]: forget it (unless another one was asked for meanwhile). */
    fun consume(conversationId: Long) { _pending.compareAndSet(conversationId, null) }
}

/**
 * D155: what lives beside the window for as long as the app runs: the notification delivery chosen at start ([target]:
 * the freedesktop service on Linux, the tray icon's balloons elsewhere, or none), the chat a click asked for, and the
 * unread count the tray icon and the window title show.
 */
class AppShell : NotificationSink {
    /** The probe thread (freedesktop) and the tray icon both install themselves: an [AtomicReference], never a plain var. */
    val target = AtomicReference(NotificationSink.NONE)
    val opener = ChatOpener()
    val unread = MutableStateFlow(0)
    /**
     * False while the window is hidden in the tray. Set by Main.kt before the window hides: a hidden window composes no
     * frames, so its effects can't notice; what must react (the open chat stops counting as read, the app becomes
     * «away» for notifications and the app lock) collects this instead.
     */
    val shown = MutableStateFlow(true)

    override fun show(key: Long, title: String, body: String) = target.get().show(key, title, body)
    override fun close(key: Long) = target.get().close(key)
    override fun closeAll() = target.get().closeAll()
}
