package app.ottermsg.desktop.tray

import app.ottermsg.core.data.push.ActiveConversation
import app.ottermsg.core.data.push.AppVisibility
import app.ottermsg.core.database.entity.ConversationType
import app.ottermsg.core.database.entity.MessageEntity
import app.ottermsg.core.database.model.MessageKind
import app.ottermsg.desktop.prefs.NotificationPreview
import app.ottermsg.desktop.ui.main.ANNA
import app.ottermsg.desktop.ui.main.BORIS
import app.ottermsg.desktop.ui.main.hex
import app.ottermsg.desktop.ui.main.message
import app.ottermsg.proto.v1.FileShare
import app.ottermsg.proto.v1.Location
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingSink : NotificationSink {
    val shown = mutableListOf<Triple<Long, String, String>>()
    val closed = mutableListOf<Long>()
    var closedAll = 0
    override fun show(key: Long, title: String, body: String) { shown += Triple(key, title, body) }
    override fun close(key: Long) { closed += key }
    override fun closeAll() { closedAll++ }
}

class FakeAlertData : AlertData {
    val conversations = mutableMapOf<Long, AlertConversation>()
    val unread = mutableMapOf<Long, List<MessageEntity>>()
    val news = mutableMapOf<Long, List<MessageEntity>>()
    val names = mutableMapOf<String, String>()
    override suspend fun conversation(id: Long) = conversations[id]
    override suspend fun unread(id: Long) = unread[id].orEmpty()
    override suspend fun news(id: Long) = news[id].orEmpty()
    override suspend fun name(userId: ByteArray) = names[userId.hex()]
}

class NotifierTest {
    private val data = FakeAlertData()
    private val sink = RecordingSink()
    private var enabled = true
    private var preview = NotificationPreview.FULL
    private var lockOn = false
    private val active = ActiveConversation()
    private val visibility = AppVisibility()
    private val now = 10_000_000_000L
    private val notifier = Notifier(data, sink, enabled = { enabled }, preview = { preview }, lockOn = { lockOn }, active = active,
        visibility = visibility, labels = { AlertLabels() }, io = Dispatchers.Unconfined, now = { now })

    private fun direct(id: Long = 1, muted: Boolean = false) {
        data.conversations[id] = AlertConversation(id, "Анна", ConversationType.DIRECT, muted, 1)
        data.unread[id] = listOf(message(1, false, "Привет", 100))
    }

    private fun incoming(id: Long = 1) = runBlocking { notifier.onIncoming(id) }

    @Test fun aDirectMessageShowsTheChatAndTheText() {
        direct(); incoming()
        assertEquals(listOf(Triple(1L, "Анна", "Привет")), sink.shown)
    }

    @Test fun notificationsOffShowNothing() {
        direct(); enabled = false; incoming()
        assertTrue(sink.shown.isEmpty())
    }

    @Test fun aMutedChatShowsNothing() {
        direct(muted = true); incoming()
        assertTrue(sink.shown.isEmpty())
    }

    @Test fun theOpenChatOfTheFocusedWindowShowsNothingButAnotherChatDoes() {
        direct(1); direct(2)
        active.id = 1; visibility.visible = true
        incoming(1)
        assertTrue(sink.shown.isEmpty())
        incoming(2)
        assertEquals(2L, sink.shown.single().first)
        // the window hidden in the tray (or another app focused): the open chat notifies too
        visibility.visible = false
        incoming(1)
        assertEquals(1L, sink.shown.last().first)
    }

    @Test fun withTheAppLockOnOnlyNewMessageIsShown() {
        direct(); lockOn = true; incoming()
        assertEquals(listOf(Triple(1L, "Otter", "Новое сообщение")), sink.shown)
    }

    @Test fun thePrivacyPreviewHidesTheSenderAndTheText() {
        direct(); preview = NotificationPreview.HIDDEN; incoming()
        assertEquals(listOf(Triple(1L, "Otter", "Новое сообщение")), sink.shown)
    }

    @Test fun aGroupShowsNameColonTextPerLine() {
        data.conversations[5] = AlertConversation(5, "Семья", ConversationType.GROUP, false, 3)
        data.names[ANNA.hex()] = "Анна"
        data.unread[5] = listOf(
            message(2, false, "Ужин в 7", 200, sender = ANNA),
            message(1, false, "", 100, kind = MessageKind.PHOTO, sender = BORIS), // Boris is no contact: the chat's title
            message(3, false, "", 300, kind = MessageKind.LOCATION, sender = ANNA,
                systemData = Location.newBuilder().setLivePeriodS(900).build().toByteArray()),
        )
        incoming(5)
        assertEquals(Triple(5L, "Семья", "Семья: Фото\nАнна: Ужин в 7\nАнна: 📍 Трансляция местоположения"), sink.shown.single())
    }

    @Test fun photosFilesAndLocationsNeverShowCoordinatesOrBytes() {
        data.conversations[1] = AlertConversation(1, "Анна", ConversationType.DIRECT, false, 3)
        data.unread[1] = listOf(
            message(1, false, "на море", 100, kind = MessageKind.PHOTO),
            message(2, false, "", 200, kind = MessageKind.FILE, systemData = FileShare.newBuilder().setName("отчёт.pdf").build().toByteArray()),
            message(3, false, "", 300, kind = MessageKind.LOCATION, systemData = Location.newBuilder().setLatE7(557500000).setLonE7(376000000).build().toByteArray()),
        )
        incoming()
        assertEquals("Фото: на море\n📎 отчёт.pdf\n📍 Местоположение", sink.shown.single().third)
    }

    @Test fun onlyTheLastSixLinesAndNoCallsOrOutgoing() {
        data.conversations[1] = AlertConversation(1, "Анна", ConversationType.DIRECT, false, 9)
        data.unread[1] = (1..8).map { message(it.toLong(), false, "m$it", it * 100L) } +
            message(20, true, "mine", 5_000) + message(21, false, "", 6_000, kind = MessageKind.CALL)
        incoming()
        assertEquals("m3\nm4\nm5\nm6\nm7\nm8", sink.shown.single().third)
    }

    @Test fun aGroupUnderTheLockShowsNoNames() {
        data.conversations[5] = AlertConversation(5, "Семья", ConversationType.GROUP, false, 1)
        data.names[ANNA.hex()] = "Анна"
        data.unread[5] = listOf(message(1, false, "Ужин в 7", 100, sender = ANNA))
        lockOn = true
        incoming(5)
        assertEquals(listOf(Triple(5L, "Otter", "Новое сообщение")), sink.shown)
    }

    @Test fun aMutedNewsChatShowsNothing() {
        data.conversations[9] = AlertConversation(9, "news", ConversationType.NEWS, true, 1)
        data.news[9] = listOf(message(1, false, "Вышла версия 2", now - 1_000, kind = MessageKind.NEWS).copy(conversationId = 9))
        incoming(9)
        assertTrue(sink.shown.isEmpty())
    }

    @Test fun aLongMessageIsCut() {
        data.conversations[1] = AlertConversation(1, "Анна", ConversationType.DIRECT, false, 1)
        data.unread[1] = listOf(message(1, false, "я".repeat(5_000), 100))
        incoming()
        val body = sink.shown.single().third
        assertEquals(AlertContent.MAX_LINE, body.length)
        assertTrue(body.endsWith("…"))
    }

    @Test fun anIncomingCallAloneShowsNothing() {
        data.conversations[1] = AlertConversation(1, "Анна", ConversationType.DIRECT, false, 1)
        data.unread[1] = listOf(message(1, false, "", 100, kind = MessageKind.CALL))
        incoming()
        assertTrue(sink.shown.isEmpty())
    }

    @Test fun newsShowTheirRecentUnreadTextEvenUnderTheLock() {
        data.conversations[9] = AlertConversation(9, "news", ConversationType.NEWS, false, 2)
        data.news[9] = listOf(
            message(1, false, "старая", now - 10_000, kind = MessageKind.NEWS).copy(conversationId = 9),
            message(2, false, "давняя", now - 4 * 86_400_000L, kind = MessageKind.NEWS).copy(conversationId = 9),
            message(3, false, "Вышла версия 2", now - 1_000, kind = MessageKind.NEWS).copy(conversationId = 9),
        )
        lockOn = true
        incoming(9)
        assertEquals(Triple(9L, "Новости Выдры", "Вышла версия 2"), sink.shown.single())
    }

    @Test fun readingAChatClosesItsNotificationAndTheLockTakesThemAllBack() {
        notifier.onRead(1)
        assertEquals(listOf(1L), sink.closed)
        notifier.hideAll()
        assertEquals(1, sink.closedAll)
    }

    @Test fun aFailingReadPostsNothingAndDoesNotThrow() {
        val broken = object : AlertData by data { override suspend fun unread(id: Long): List<MessageEntity> = error("db closed") }
        direct()
        val n = Notifier(broken, sink, { true }, { preview }, { false }, active, visibility, { AlertLabels() }, Dispatchers.Unconfined)
        runBlocking { n.onIncoming(1) }
        assertTrue(sink.shown.isEmpty())
    }

    @Test fun theLabelsLoadFromTheResourcesInTheAppLanguage() = runBlocking {
        val saved = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.ENGLISH)
            val l = AlertLabels.load()
            assertEquals("New message", l.publicText)
            assertEquals("Otter News", l.newsTitle)
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("ru"))
            assertEquals("Новое сообщение", AlertLabels.load().publicText)
        } finally { java.util.Locale.setDefault(saved) }
    }
}
