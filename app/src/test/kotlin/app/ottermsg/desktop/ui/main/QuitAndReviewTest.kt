package app.ottermsg.desktop.ui.main

import app.ottermsg.core.data.calls.CallOutcome
import app.ottermsg.core.data.messaging.GroupView
import app.ottermsg.core.data.push.ActiveConversation
import app.ottermsg.core.database.entity.ConversationEntity
import app.ottermsg.core.database.entity.ConversationType
import app.ottermsg.core.database.entity.GroupEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class QuitTest {
    @Test fun quitWritesTheOpenChatsUnsavedDraft() = runTest {
        val store = FakeConversationStore()
        val work = AppWork(CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)))
        // the window's own scope: cancelled when the window goes, as exitApplication does
        val window = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val m = ConversationModel(1, store, window, io = StandardTestDispatcher(testScheduler), work = work)
        runCurrent()
        m.onText("typed just before Ctrl+Q"); runCurrent() // inside the debounce: not saved yet
        assertTrue(store.drafts.isEmpty())
        window.cancel()
        assertTrue(work.finish(1_000))
        assertEquals(listOf("typed just before Ctrl+Q"), store.drafts)
        work.close()
    }

    @Test fun closingTheChatOrTheWindowDoesNotCutASend() = runTest {
        val store = FakeConversationStore().apply { sendDelayMs = 500 }
        val work = AppWork(CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)))
        val window = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val m = ConversationModel(1, store, window, io = StandardTestDispatcher(testScheduler), work = work)
        runCurrent()
        m.onText("on its way"); m.send(); runCurrent()
        m.close(); window.cancel()
        assertTrue(work.finish(5_000))
        assertEquals(listOf("on its way"), store.sent)
        work.close()
    }

    @Test fun finishIsBounded() = runTest {
        val work = AppWork(CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)))
        work.launch { kotlinx.coroutines.awaitCancellation() }
        assertFalse(work.finish(100))
        work.close()
    }

    @Test fun closedChatsAreNotFlushedAgain() = runTest {
        val store = FakeConversationStore()
        val work = AppWork(CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)))
        val m = ConversationModel(1, store, backgroundScope, io = StandardTestDispatcher(testScheduler), work = work)
        runCurrent()
        m.onText("x"); m.close()
        work.finish(1_000)
        assertEquals(listOf("x"), store.drafts) // once, by close
        work.close()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ReadOnlyAndTimeTest {
    @Test fun notMemberGroupAndNewsAreReadOnly() {
        val gid = ByteArray(16) { 5 }
        val conv = ConversationEntity(id = 2, title = "Family", lastActivityMs = 0, groupId = gid, type = ConversationType.GROUP)
        val left = GroupView(GroupEntity(gid, "Family", false, 1, ByteArray(0), null, iAmMember = false, createdBy = ME), emptyList())
        val g = conversationUi(conv, emptyList(), left, emptyList(), ME, ZoneOffset.UTC, "en")
        assertFalse(g.canWrite); assertTrue(g.isGroup); assertFalse(g.peerRemoved)
        val member = conversationUi(conv, emptyList(), GroupView(left.group.copy(iAmMember = true), emptyList()), emptyList(), ME, ZoneOffset.UTC, "en")
        assertTrue(member.canWrite)
        val news = conversationUi(ConversationEntity(id = 3, title = "", lastActivityMs = 0, type = ConversationType.NEWS),
            emptyList(), null, emptyList(), ME, ZoneOffset.UTC, "en")
        assertFalse(news.canWrite); assertTrue(news.isNews)
    }

    @Test fun callsRingOnThePhone() {
        assertTrue(answersOnPhone(CallOutcome.INCOMING.code))
        assertTrue(answersOnPhone(CallOutcome.MISSED.code))
        listOf(CallOutcome.OUTGOING, CallOutcome.DECLINED, CallOutcome.NO_ANSWER, CallOutcome.BUSY, CallOutcome.FAILED)
            .forEach { assertFalse(it.name, answersOnPhone(it.code)) }
    }

    @Test fun nextMidnight() {
        val zone = ZoneId.of("Asia/Tokyo")
        val t = LocalDate.of(2026, 11, 29).atTime(23, 59, 30).atZone(zone).toInstant().toEpochMilli()
        assertEquals(30_000L, msToNextMidnight(t, zone))
    }

    @Test fun listTimesTurnIntoDatesAtMidnight() = runTest {
        val zone = ZoneOffset.UTC
        val start = LocalDate.of(2026, 11, 29).atTime(23, 0).atZone(zone).toInstant().toEpochMilli()
        val src = FakeChatSource(MutableStateFlowOf(listOf(summary(1, "Anna", start - 60_000))))
        val m = ChatListModel(src, backgroundScope, StandardTestDispatcher(testScheduler), now = { start + testScheduler.currentTime },
            zone = zone, locale = { Locale.ENGLISH })
        runCurrent()
        assertEquals("22:59", (m.state.value as ChatListState.Content).rows.single().time)
        advanceTimeBy(60 * 60_000L + 1); runCurrent()
        assertEquals("29 Nov", (m.state.value as ChatListState.Content).rows.single().time)
    }

    @Test fun awayCounter() {
        assertEquals(1, awayCountAfterIncoming(0, atBottom = false))
        assertEquals(3, awayCountAfterIncoming(2, atBottom = false))
        assertEquals(0, awayCountAfterIncoming(2, atBottom = true))
    }
}
