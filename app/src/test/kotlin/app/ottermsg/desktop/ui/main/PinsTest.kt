package app.ottermsg.desktop.ui.main

import app.ottermsg.core.data.pins.PinStore
import app.ottermsg.core.database.entity.ConversationEntity
import app.ottermsg.core.database.entity.ConversationType
import app.ottermsg.core.database.entity.MessageEntity
import app.ottermsg.core.database.entity.PinEntity
import app.ottermsg.core.database.model.MessageKind
import app.ottermsg.proto.v1.Announcement
import app.ottermsg.proto.v1.FileShare
import app.ottermsg.proto.v1.PinMessage
import com.google.protobuf.ByteString
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

internal fun mid(n: Int) = ByteArray(16) { n.toByte() }

internal fun pinRow(target: Int, shared: Boolean, at: Long = target * 1000L) =
    PinEntity(1, mid(target), ANNA, shared = shared, pinnedBy = ANNA, pinnedMs = at, updatedMs = at)

internal fun pinLineMsg(localId: Long, target: Int, pinned: Boolean, outgoing: Boolean, sender: ByteArray = if (outgoing) ME else ANNA) =
    message(localId, outgoing, "", localId * 60_000, kind = MessageKind.SYSTEM_PIN, sender = sender,
        systemData = PinMessage.newBuilder().setMessageId(ByteString.copyFrom(mid(target))).setAuthor(ByteString.copyFrom(ANNA))
            .setPinned(pinned).build().toByteArray())

private fun msg(localId: Long, body: String, outgoing: Boolean = false, kind: Int = MessageKind.TEXT, sender: ByteArray = if (outgoing) ME else ANNA,
                data: ByteArray? = null) = message(localId, outgoing, body, localId * 60_000, kind = kind, sender = sender, systemData = data)

/** D161: the pin mapping (pure) and the conversation model's pins. */
class PinsTest {
    private val direct = ConversationEntity(id = 1, peerUserId = ANNA, title = "Anna", lastActivityMs = 0)
    private val group = ConversationEntity(1, null, "Family", 0, groupId = ByteArray(16) { 9 }, type = ConversationType.GROUP)
    private val news = ConversationEntity(1, null, "", 0, type = ConversationType.NEWS)
    private val contacts = listOf(contact(ANNA, "anna", "Anna"), contact(BORIS, "boris", "Борис"))

    private fun ui(conv: ConversationEntity, msgs: List<MessageEntity>, pins: List<PinEntity> = emptyList()) =
        conversationUi(conv, msgs, null, contacts, ME, ZoneOffset.UTC, "en", pins = pins)

    private fun bubbles(u: ConversationUi) = u.items.filterIsInstance<ConversationItem.Bubble>().map { it.message }

    @Test fun snippets() {
        assertEquals(PinSnippet.Text("hi"), pinSnippet(msg(1, "hi")))
        assertEquals(PinSnippet.Photo("Dacha"), pinSnippet(msg(1, "Dacha", kind = MessageKind.PHOTO)))
        val share = FileShare.newBuilder().setName("a.pdf").setSize(3).build().toByteArray()
        assertEquals(PinSnippet.File("a.pdf"), pinSnippet(msg(1, "", kind = MessageKind.FILE, data = share)))
        assertEquals(PinSnippet.Location, pinSnippet(msg(1, "", kind = MessageKind.LOCATION)))
        val a = Announcement.newBuilder().setTextRu("Новая версия").setTextEn("New version").build().toByteArray()
        assertEquals(PinSnippet.News("Новая версия", "New version"), pinSnippet(msg(1, "", kind = MessageKind.NEWS, data = a)))
        assertEquals(PinSnippet.Gone, pinSnippet(null))
    }

    @Test fun pinsKeepOrderDropGoneTargetsAndNameSenders() {
        val u = ui(direct, listOf(msg(1, "old"), msg(2, "mine", outgoing = true), msg(3, "", kind = MessageKind.PHOTO)),
            pins = listOf(pinRow(3, shared = true), pinRow(9, shared = true), pinRow(2, shared = false)))
        assertEquals(listOf(3L, 2L), u.pins.map { it.localId })
        assertEquals(PinSnippet.Photo(""), u.pins[0].snippet)
        assertEquals("Anna", u.pins[0].senderName)
        assertTrue(u.pins[0].shared)
        assertEquals("", u.pins[1].senderName)
        assertTrue(u.pins[1].outgoing)
        assertFalse(u.pins[1].shared)

        val g = ui(group, listOf(msg(1, "hi", sender = BORIS)), pins = listOf(pinRow(1, shared = true)))
        assertEquals("Борис", g.pins.single().senderName)
    }

    @Test fun pinLinesAreEventsWithTheTargetSnippet() {
        val u = ui(direct, listOf(msg(1, "Buy bread"), pinLineMsg(2, target = 1, pinned = true, outgoing = false),
            pinLineMsg(3, target = 1, pinned = false, outgoing = true), pinLineMsg(4, target = 99, pinned = true, outgoing = false)))
        val lines = bubbles(u).mapNotNull { it.pinLine }
        assertEquals(listOf(PinLineUi("Anna", true, PinSnippet.Text("Buy bread")), PinLineUi(null, false, PinSnippet.Text("Buy bread")),
            PinLineUi("Anna", true, PinSnippet.Gone)), lines)
        assertTrue(bubbles(u).filter { it.pinLine != null }.all { it.isEvent && !it.pinnable })
        assertEquals("an incoming pin line is not a new message", 1L, u.lastIncomingId)
        // a pin line breaks the series
        val items = u.items.filterIsInstance<ConversationItem.Bubble>()
        assertTrue(items.first { it.message.localId == 1L }.lastInGroup)
        assertNull(pinLine(msg(5, "", kind = MessageKind.SYSTEM_PIN, data = byteArrayOf(-1, -1)), emptyMap(), "x"))
    }

    @Test fun pinnableKinds() {
        val u = ui(direct, listOf(msg(1, "text"), msg(2, "", kind = MessageKind.PHOTO), msg(3, "", kind = MessageKind.FILE),
            msg(4, "", kind = MessageKind.LOCATION), msg(5, "", kind = MessageKind.SYSTEM_UNDECRYPTABLE), msg(6, "", kind = MessageKind.CALL),
            msg(7, "", kind = MessageKind.SYSTEM_GROUP), msg(8, "news", kind = MessageKind.NEWS)))
        assertEquals(listOf(true, true, true, true, false, false, false, false), bubbles(u).map { it.pinnable })
        assertTrue(bubbles(ui(news, listOf(msg(8, "news", kind = MessageKind.NEWS)))).single().pinnable)
    }

    @Test fun canSharePins() {
        assertTrue(ui(direct, emptyList()).canSharePins)
        assertFalse(ui(news, emptyList()).canSharePins)
    }

    @Test fun clipNeverSplitsASurrogatePair() {
        assertEquals("a".repeat(40) + "…", clipSnippet("a".repeat(41), PIN_LINE_SNIPPET))
        assertEquals("a".repeat(40), clipSnippet("a".repeat(40), PIN_LINE_SNIPPET))
        assertEquals("a".repeat(39) + "…", clipSnippet("a".repeat(39) + "😀", PIN_LINE_SNIPPET))
    }
}

/** A [PinStore] over a flow of rows that records the calls. */
internal class FakePins(rows: List<PinEntity>) : PinStore {
    val rows = MutableStateFlow(rows)
    val calls = mutableListOf<String>()
    override fun observe(cid: Long): Flow<List<PinEntity>> = rows
    override suspend fun pin(localId: Long, shared: Boolean): Boolean { calls += "pin $localId $shared"; return true }
    override suspend fun unpin(localId: Long, everyone: Boolean): Boolean { calls += "unpin $localId $everyone"; return true }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ConversationModelPinsTest {
    private fun TestScope.model(pins: FakePins) =
        ConversationModel(1, FakeConversationStore(messages = MutableStateFlow((1..3L).map { msg(it, "m$it") })), backgroundScope,
            io = StandardTestDispatcher(testScheduler), zone = ZoneOffset.UTC, language = { "en" }, pins = pins)

    @Test fun uiFollowsTheStore() = runTest {
        val pins = FakePins(listOf(pinRow(3, true), pinRow(1, false)))
        val m = model(pins); runCurrent()
        assertEquals(listOf(3L, 1L), m.ui.value.pins.map { it.localId })
        pins.rows.value = listOf(pinRow(2, true)); runCurrent()
        assertEquals(listOf(2L), m.ui.value.pins.map { it.localId })
        m.close()
    }

    @Test fun pinAndUnpinCallThrough() = runTest {
        val pins = FakePins(emptyList())
        val m = model(pins); runCurrent()
        m.pin(2, shared = true); m.unpin(3, everyone = false); runCurrent()
        assertEquals(listOf("pin 2 true", "unpin 3 false"), pins.calls)
        m.close()
    }

    @Test fun stripTapJumpsAndCyclesToOlderPins() = runTest {
        val m = model(FakePins(listOf(pinRow(3, true), pinRow(2, false), pinRow(1, true)))); runCurrent()
        val seen = (1..4).map {
            m.onPinStripTap()
            val id = m.jumpTo.value
            assertNotNull(id)
            m.jumpDone(id!!)
            assertEquals(id, m.highlight.value)
            id
        }
        assertEquals(listOf(3L, 2L, 1L, 3L), seen)
        assertEquals(1, m.pinIndex.value)
        m.close()
    }

    @Test fun indexSurvivesFewerPinsAndNoPinsDoNothing() = runTest {
        val pins = FakePins(listOf(pinRow(3, true), pinRow(2, false), pinRow(1, true)))
        val m = model(pins); runCurrent()
        m.onPinStripTap(); m.onPinStripTap() // index 2
        pins.rows.value = listOf(pinRow(3, true)); runCurrent()
        m.onPinStripTap()
        assertEquals(3L, m.jumpTo.value)
        pins.rows.value = emptyList(); runCurrent()
        m.jumpDone(3)
        m.onPinStripTap()
        assertNull(m.jumpTo.value)
        m.close()
    }
}
