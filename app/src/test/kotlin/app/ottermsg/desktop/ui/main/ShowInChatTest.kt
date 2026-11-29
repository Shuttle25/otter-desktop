package app.ottermsg.desktop.ui.main

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ShowInChatTest {
    private fun kotlinx.coroutines.test.TestScope.model() =
        ConversationModel(1, FakeConversationStore(), backgroundScope, io = StandardTestDispatcher(testScheduler))

    @Test fun highlightStartsWhenTheListGetThereAndFades() = runTest {
        val m = model()
        m.showInChat(5)
        assertEquals(5L, m.jumpTo.value)
        assertNull(m.highlight.value) // not before the list scrolled there
        m.jumpDone(5)
        assertNull(m.jumpTo.value)
        assertEquals(5L, m.highlight.value)
        advanceTimeBy(ConversationModel.HIGHLIGHT_MS + 1); runCurrent()
        assertNull(m.highlight.value)
        m.close()
    }

    @Test fun aMessageThatNeverShowsUpDropsTheRequest() = runTest {
        val m = model()
        m.showInChat(9)
        advanceTimeBy(ConversationModel.HIGHLIGHT_MS + 1); runCurrent()
        assertNull(m.jumpTo.value)
        m.jumpDone(9) // the message appears later: no jump, no highlight
        assertNull(m.highlight.value)
        m.close()
    }
}
