package app.ottermsg.desktop.di

import app.ottermsg.core.data.push.MessageAlerts

/**
 * The desktop's message alerts: forwards to [listener] (none until the notifications of Task 12 install one).
 * Called by the engine's receivers; the listener must not block.
 */
class DesktopMessageAlerts : MessageAlerts {
    interface Listener {
        suspend fun onIncoming(conversationId: Long)
        fun onRead(conversationId: Long)
    }

    @Volatile var listener: Listener? = null

    override suspend fun onIncoming(conversationId: Long) { listener?.onIncoming(conversationId) }
    override fun onRead(conversationId: Long) { listener?.onRead(conversationId) }
}
