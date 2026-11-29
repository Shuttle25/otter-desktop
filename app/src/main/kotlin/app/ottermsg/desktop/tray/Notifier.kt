package app.ottermsg.desktop.tray

import app.ottermsg.core.data.news.NewsRepository
import app.ottermsg.core.data.news.NewsText
import app.ottermsg.core.data.push.ActiveConversation
import app.ottermsg.core.data.push.AppVisibility
import app.ottermsg.core.database.OtterDatabase
import app.ottermsg.core.database.entity.ConversationType
import app.ottermsg.core.database.entity.MessageEntity
import app.ottermsg.core.database.model.MessageKind
import app.ottermsg.desktop.di.DesktopMessageAlerts
import app.ottermsg.desktop.prefs.NotificationPreview
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.main.hex
import app.ottermsg.proto.v1.FileShare
import app.ottermsg.proto.v1.Location
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import java.util.Locale
import java.util.logging.Logger

/** One notification per conversation ([key] = the conversation id): shown or replaced, and closed when read. */
interface NotificationSink {
    fun show(key: Long, title: String, body: String)
    fun close(key: Long)
    fun closeAll()

    companion object {
        val NONE = object : NotificationSink {
            override fun show(key: Long, title: String, body: String) {}
            override fun close(key: Long) {}
            override fun closeAll() {}
        }
    }
}

/** The texts a notification is made of, in the app's language. */
data class AlertLabels(
    val publicTitle: String = "Otter", val publicText: String = "Новое сообщение",
    val photo: String = "Фото", val location: String = "📍 Местоположение", val live: String = "📍 Трансляция местоположения",
    val file: String = "Файл", val newsTitle: String = "Новости Выдры", val newsSender: String = "Выдра", val language: String = "ru",
) {
    companion object {
        suspend fun load() = AlertLabels(
            getString(Res.string.app_name), getString(Res.string.notif_public_text), getString(Res.string.notif_photo),
            getString(Res.string.notif_location), getString(Res.string.notif_live_location), getString(Res.string.notif_file),
            getString(Res.string.news_title), getString(Res.string.news_sender), Locale.getDefault().language,
        )
    }
}

/** The conversation as the notifier reads it. */
data class AlertConversation(val id: Long, val title: String, val type: Int, val muted: Boolean, val unread: Int)

/** What the notifier reads from the database (a fake in tests). */
interface AlertData {
    suspend fun conversation(id: Long): AlertConversation?
    /** The incoming texts, photos, locations and files not yet read (the phone's `unreadReceiptsPending`). */
    suspend fun unread(id: Long): List<MessageEntity>
    /** All news messages of [id], oldest first. */
    suspend fun news(id: Long): List<MessageEntity>
    /** A contact's display name by user id. */
    suspend fun name(userId: ByteArray): String?
}

/** [AlertData] over the engine's database. */
class DatabaseAlertData(private val db: OtterDatabase) : AlertData {
    override suspend fun conversation(id: Long) = db.conversationDao().get(id)?.let { AlertConversation(it.id, it.title, it.type, it.muted, it.unread) }
    override suspend fun unread(id: Long) = db.messageDao().unreadReceiptsPending(id)
    override suspend fun news(id: Long) = db.messageDao().allNews().filter { it.conversationId == id }
    override suspend fun name(userId: ByteArray) = db.contactDao().get(userId)?.displayName
}

/** What one conversation's notification shows (the phone's NotificationContent, as one title and a body of lines). */
data class AlertContent(val title: String, val lines: List<String>) {
    val body: String get() = lines.joinToString("\n")

    companion object {
        const val MAX_LINES = 6
        /** A line longer than this ends in «…»: a long message would not fit a notification (nor a command line). */
        const val MAX_LINE = 300
        private val SHOWN = setOf(MessageKind.TEXT, MessageKind.PHOTO, MessageKind.NEWS, MessageKind.LOCATION, MessageKind.FILE)

        /**
         * The last [MAX_LINES] incoming messages: a photo is «Фото» (+ «: caption»), a location its label (never the
         * coordinates), a file «📎 name» (+ «: caption»), news their text in the app's language. In a group each line
         * is «Имя: текст» ([names] by sender id hex, the chat's title when unknown).
         */
        fun build(title: String, group: Boolean, messages: List<MessageEntity>, names: Map<String, String>, labels: AlertLabels) =
            AlertContent(cap(title), messages.filter { !it.outgoing && it.kind in SHOWN }.sortedBy { it.sentMs }.takeLast(MAX_LINES).map { m ->
                val text = when (m.kind) {
                    MessageKind.PHOTO -> if (m.body.isBlank()) labels.photo else "${labels.photo}: ${m.body}"
                    MessageKind.LOCATION -> if (isLive(m.systemData)) labels.live else labels.location
                    MessageKind.FILE -> fileLine(m, labels.file)
                    MessageKind.NEWS -> NewsText.of(m.systemData, labels.language) ?: m.body
                    else -> m.body
                }
                cap(if (group) "${names[m.senderId.hex()] ?: title}: $text" else text)
            })

        fun cap(line: String): String = if (line.length <= MAX_LINE) line else line.take(MAX_LINE - 1).trimEnd() + "…"

        private fun fileLine(m: MessageEntity, fileLabel: String): String {
            val name = m.systemData?.let { runCatching { FileShare.parseFrom(it).name }.getOrNull() }?.takeIf { it.isNotBlank() } ?: fileLabel
            return "📎 $name" + if (m.body.isBlank()) "" else ": ${m.body}"
        }

        private fun isLive(systemData: ByteArray?): Boolean =
            systemData?.let { runCatching { Location.parseFrom(it).livePeriodS != 0 }.getOrNull() } == true
    }
}

/**
 * D155: the desktop's message notifications (the phone's MessageNotifier, D62/D121/D146), installed as the
 * [DesktopMessageAlerts] listener. Nothing when notifications are off, the chat is muted or it is the open chat of the
 * focused window. With the app lock on, or «Только «Новое сообщение»» chosen, only «Otter / Новое сообщение»: no name,
 * no text (news are public within the network and keep their text under the lock, as on the phone). One notification per
 * chat, replaced by the next message and closed when the chat is read. Calls post nothing (the desktop can't answer).
 */
class Notifier(
    private val data: AlertData,
    private val sink: NotificationSink,
    private val enabled: suspend () -> Boolean,
    private val preview: () -> NotificationPreview,
    private val lockOn: () -> Boolean,
    private val active: ActiveConversation,
    private val visibility: AppVisibility,
    private val labels: suspend () -> AlertLabels = { AlertLabels.load() },
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) : DesktopMessageAlerts.Listener {

    override suspend fun onIncoming(conversationId: Long) {
        try { incoming(conversationId) } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            log.warning("notification failed: ${e.javaClass.simpleName}")
        }
    }

    private suspend fun incoming(cid: Long) = withContext(io) {
        if (!enabled()) return@withContext
        if (visibility.visible && active.id == cid) return@withContext
        val conv = data.conversation(cid) ?: return@withContext
        if (conv.muted) return@withContext // D146
        val l = labels()
        val news = conv.type == ConversationType.NEWS
        val content = if (news) {
            if (conv.unread <= 0) return@withContext
            val since = now() - NewsRepository.NOTIFY_WINDOW_MS
            AlertContent.build(l.newsTitle, false, data.news(cid).takeLast(conv.unread).filter { it.sentMs > since }, emptyMap(), l)
        } else {
            val unread = data.unread(cid)
            if (unread.isEmpty()) return@withContext
            val group = conv.type == ConversationType.GROUP
            val names = if (!group) emptyMap() else unread.map { it.senderId }.distinctBy { it.hex() }
                .associate { id -> id.hex() to (data.name(id) ?: conv.title) }
            AlertContent.build(conv.title, group, unread, names, l)
        }
        if (content.lines.isEmpty()) return@withContext
        if (data.conversation(cid)?.muted == true) return@withContext // muted while the content was being built
        // with [hideAll]: a lock turned on now either is seen here or takes back what this posts (the sinks keep call order)
        synchronized(gate) {
            val hidden = preview() == NotificationPreview.HIDDEN || (lockOn() && !news)
            if (hidden) sink.show(cid, l.publicTitle, l.publicText) else sink.show(cid, content.title, content.body)
        }
    }

    private val gate = Any()

    override fun onRead(conversationId: Long) = sink.close(conversationId)

    /** The app lock was just turned on: notifications already shown may carry names and text. */
    fun hideAll() = synchronized(gate) { sink.closeAll() }

    companion object { private val log = Logger.getLogger("Notifier") }
}
