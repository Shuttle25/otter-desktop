package app.ottermsg.desktop.ui.main

import app.ottermsg.core.data.directory.FoundPerson
import app.ottermsg.core.data.directory.UsernameLookup
import app.ottermsg.core.data.push.ActiveConversation
import app.ottermsg.core.database.entity.ConversationType
import app.ottermsg.core.database.model.MessageStatus
import app.ottermsg.core.network.ConnectionState
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.lookup_not_found
import app.ottermsg.desktop.res.lookup_offline
import app.ottermsg.desktop.res.newgroup_failed
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class ChatListModelTest {
    private fun TestScope.model(src: FakeChatSource) =
        ChatListModel(src, backgroundScope, StandardTestDispatcher(testScheduler), now = { 1_000_000 }, zone = ZoneOffset.UTC, locale = { Locale.ENGLISH })

    @Test fun newestFirstWithUnreadAndMuted() = runTest {
        val src = FakeChatSource(MutableStateFlowOf(listOf(
            summary(1, "Anna", 100, unread = 2), summary(2, "Boris", 300, muted = true, unread = 5), summary(3, "Vera", 200))))
        val m = model(src); runCurrent()
        val rows = (m.state.value as ChatListState.Content).rows
        assertEquals(listOf("Boris", "Vera", "Anna"), rows.map { it.title })
        assertEquals(5, rows[0].unread); assertTrue(rows[0].muted)
        assertEquals(2, rows[2].unread); assertFalse(rows[2].muted)
    }

    @Test fun newsRowAndOwnLastMessage() = runTest {
        val src = FakeChatSource(MutableStateFlowOf(listOf(
            summary(9, "", 500, type = ConversationType.NEWS, peer = null, body = "hello"),
            summary(1, "Anna", 100, outgoing = true, status = MessageStatus.READ))))
        val m = model(src); runCurrent()
        val rows = (m.state.value as ChatListState.Content).rows
        assertTrue(rows[0].news)
        assertTrue(rows[1].outgoing); assertEquals(MessageStatus.READ, rows[1].status)
    }

    @Test fun searchFiltersByTitleAndNewsNames() = runTest {
        val src = FakeChatSource(MutableStateFlowOf(listOf(
            summary(9, "", 500, type = ConversationType.NEWS, peer = null), summary(1, "Anna", 100), summary(2, "Борис", 50))))
        val m = model(src); runCurrent()
        m.onQuery("бор"); runCurrent()
        assertEquals(listOf(2L), (m.shown.value as ChatListState.Content).rows.map { it.id })
        m.onQuery("otter"); runCurrent()
        assertEquals(listOf(9L), (m.shown.value as ChatListState.Content).rows.map { it.id })
        m.onQuery("выдр"); runCurrent()
        assertEquals(listOf(9L), (m.shown.value as ChatListState.Content).rows.map { it.id })
        m.onQuery("zzz"); runCurrent()
        assertTrue((m.shown.value as ChatListState.Content).rows.isEmpty())
        m.onQuery(""); runCurrent()
        assertEquals(3, (m.shown.value as ChatListState.Content).rows.size)
    }

    @Test fun emptyOnlyAfterSyncOrOffline() = runTest {
        val src = FakeChatSource(synced = MutableStateFlowOf(false), connection = MutableStateFlowOf<ConnectionState>(ConnectionState.Connecting))
        val m = model(src); runCurrent()
        assertEquals(ChatListState.Loading, m.state.value)
        src.synced.value = true; runCurrent()
        assertEquals(ChatListState.Empty, m.state.value)
    }

    @Test fun muteGoesToTheEngine() = runTest {
        val src = FakeChatSource()
        val m = model(src)
        m.setMuted(3, true)
        assertEquals(listOf(3L to true), src.muted)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ConversationModelTest {
    private fun TestScope.model(store: FakeConversationStore, active: ActiveConversation = ActiveConversation()) =
        ConversationModel(1, store, backgroundScope, active, StandardTestDispatcher(testScheduler), ZoneOffset.UTC, { "en" })

    @Test fun sendTrimsAndIgnoresBlank() = runTest {
        val store = FakeConversationStore()
        val m = model(store); runCurrent()
        m.onText("   \n "); m.send(); runCurrent()
        assertTrue(store.sent.isEmpty())
        m.onText("  hello\nthere \n"); m.send(); runCurrent()
        assertEquals(listOf("hello\nthere"), store.sent)
        assertEquals("", m.text.value)
    }

    @Test fun textEditedWhileSendingStays() = runTest {
        val store = FakeConversationStore()
        val m = model(store); runCurrent()
        m.onText("one"); m.send(); m.onText("one two"); runCurrent()
        assertEquals(listOf("one"), store.sent)
        assertEquals("one two", m.text.value)
    }

    @Test fun draftLoadedAndSavedDebounced() = runTest {
        val store = FakeConversationStore()
        store.conv.value = store.conv.value!!.copy(draft = "saved")
        val m = model(store); runCurrent()
        assertEquals("saved", m.text.value)
        m.onText("a"); advanceTimeBy(100); m.onText("ab"); advanceTimeBy(100); m.onText("abc")
        advanceTimeBy(ConversationModel.DRAFT_DEBOUNCE_MS - 50); runCurrent()
        assertTrue(store.drafts.isEmpty())
        advanceTimeBy(100); runCurrent()
        assertEquals(listOf("abc"), store.drafts)
    }

    @Test fun closeFlushesTheUnsavedDraft() = runTest {
        val store = FakeConversationStore()
        val m = model(store); runCurrent()
        m.onText("unsent"); runCurrent()
        m.close(); runCurrent()
        assertEquals(listOf("unsent"), store.drafts)
    }

    @Test fun markReadOnlyWhileVisible() = runTest {
        val store = FakeConversationStore()
        store.conv.value = store.conv.value!!.copy(unread = 1)
        store.messages.value = listOf(message(1, false, "hi", 1000))
        val active = ActiveConversation()
        val m = model(store, active); runCurrent()
        assertEquals(0, store.reads)
        m.setVisible(true); runCurrent()
        assertEquals(1, store.reads)
        assertEquals(1L, active.id)
        store.messages.value = store.messages.value + message(2, false, "again", 2000); runCurrent()
        assertEquals(2, store.reads)
        m.setVisible(false); runCurrent()
        assertNull(active.id)
        store.messages.value = store.messages.value + message(3, false, "third", 3000); runCurrent()
        assertEquals(2, store.reads)
    }

    @Test fun retryAndDelete() = runTest {
        val store = FakeConversationStore()
        val m = model(store); runCurrent()
        m.retry(5); m.delete(6); runCurrent()
        assertEquals(listOf(5L), store.retried); assertEquals(listOf(6L), store.deleted)
    }

    @Test fun dayChipsAndRevokedPeer() = runTest {
        val store = FakeConversationStore()
        store.messages.value = listOf(message(1, false, "a", 1000), message(2, true, "b", 2000, MessageStatus.FAILED),
            message(3, false, "c", 90_000_000))
        store.revoked.value = setOf(ANNA.hex())
        val m = model(store); runCurrent()
        val ui = m.ui.value
        assertEquals(2, ui.items.count { it is ConversationItem.DateChip })
        assertFalse(ui.canWrite); assertTrue(ui.peerRemoved)
        assertEquals(3L, ui.lastIncomingId)
    }

    @Test fun muteToggles() = runTest {
        val store = FakeConversationStore()
        val m = model(store); runCurrent()
        m.toggleMute(); runCurrent()
        assertTrue(store.conv.value!!.muted)
        m.toggleMute(); runCurrent()
        assertFalse(store.conv.value!!.muted)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class NewChatModelTest {
    private val contacts = MutableStateFlowOf(listOf(contact(ANNA, "anna", "Anna"), contact(BORIS, "boris", "Борис")))

    @Test fun searchAndOffer() = runTest {
        val m = NewChatModel(contacts, FakePersonFinder(), StandardTestDispatcher(testScheduler))
        backgroundScope.launch { m.run() }; runCurrent()
        assertEquals(2, m.state.value.shown!!.size)
        m.onQuery("@бор")
        assertEquals(listOf("boris"), m.state.value.shown!!.map { it.username }); assertNull(m.state.value.offer)
        m.onQuery("@boris")
        assertNull(m.state.value.offer) // listed exactly
        m.onQuery("@vera_k")
        assertEquals("vera_k", m.state.value.offer)
    }

    @Test fun findFound() = runTest {
        val vera = contact(ByteArray(16) { 9 }, "vera", "Vera")
        val finder = FakePersonFinder(FoundPerson(vera, hasChat = false) to UsernameLookup.Result.Found(vera))
        val m = NewChatModel(contacts, finder, StandardTestDispatcher(testScheduler))
        backgroundScope.launch { m.run() }; runCurrent()
        m.onQuery("@vera"); m.find()
        assertEquals("vera", m.state.value.person!!.contact.username)
        assertEquals(listOf("@vera"), finder.finds)
        assertEquals(7L, m.open(vera.userId))
        assertNull(m.state.value.person)
    }

    @Test fun findNotFoundAndOffline() = runTest {
        val finder = FakePersonFinder()
        val m = NewChatModel(contacts, finder, StandardTestDispatcher(testScheduler))
        backgroundScope.launch { m.run() }; runCurrent()
        m.onQuery("nobody"); m.find()
        assertEquals(Res.string.lookup_not_found, m.state.value.failed)
        finder.result = null to UsernameLookup.Result.Offline
        m.find()
        assertEquals(Res.string.lookup_offline, m.state.value.failed)
        m.onQuery("nobody2")
        assertNull(m.state.value.failed)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class NewGroupModelTest {
    @Test fun validationAndCreate() = runTest {
        val groups = FakeGroupStore()
        val m = NewGroupModel(groups, StandardTestDispatcher(testScheduler))
        backgroundScope.launch { m.run() }; runCurrent()
        assertFalse(m.state.value.canCreate)
        m.onName("   "); m.toggle(ANNA)
        assertFalse(m.state.value.canCreate)
        assertNull(m.create())
        m.onName("  Семья  "); m.onFamily(true)
        assertTrue(m.state.value.canCreate)
        m.toggle(ANNA); assertFalse(m.state.value.canCreate) // no members
        m.toggle(BORIS)
        m.onQuery("бор"); assertEquals(listOf("boris"), m.state.value.contacts.map { it.username })
        assertTrue(m.state.value.contacts.single().selected)
        assertEquals(42L, m.create())
        val (name, family, members) = groups.created.single()
        assertEquals("Семья", name); assertTrue(family); assertTrue(members.single().contentEquals(BORIS))
        assertFalse(m.state.value.creating)
    }

    @Test fun nameCappedAndFailureShown() = runTest {
        val groups = FakeGroupStore().apply { fail = IllegalStateException("x") }
        val m = NewGroupModel(groups, StandardTestDispatcher(testScheduler))
        backgroundScope.launch { m.run() }; runCurrent()
        m.onName("x".repeat(100)); assertEquals(NewGroupUi.MAX_NAME, m.state.value.name.length)
        m.toggle(ANNA)
        assertNull(m.create())
        assertEquals(Res.string.newgroup_failed, m.state.value.error)
    }
}

@Suppress("FunctionName")
fun <T> MutableStateFlowOf(v: T) = kotlinx.coroutines.flow.MutableStateFlow(v)
