package app.ottermsg.desktop.ui.main

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.input.key.Key
import app.ottermsg.core.database.model.MessageStatus
import app.ottermsg.desktop.ui.theme.OtterTheme
import app.ottermsg.desktop.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.Locale

@OptIn(ExperimentalTestApi::class)
class MainUiTest {
    private val saved = Locale.getDefault()
    @Before fun english() = Locale.setDefault(Locale.ENGLISH)
    @After fun restore() = Locale.setDefault(saved)

    private fun deps(src: FakeChatSource = FakeChatSource(), store: FakeConversationStore = FakeConversationStore()) =
        MainDeps(src, store, FakePersonFinder(), FakeGroupStore(), io = Dispatchers.Unconfined)

    @Test fun listShowsRowsWithUnreadAndMuted() = runComposeUiTest {
        val src = FakeChatSource(MutableStateFlowOf(listOf(
            summary(1, "Anna", System.currentTimeMillis(), body = "hello", unread = 3),
            summary(2, "Boris", System.currentTimeMillis() - 1000, body = "bye", outgoing = true, status = MessageStatus.READ, muted = true, unread = 1))))
        val scope = CoroutineScope(SupervisorJob())
        setContent { OtterTheme(ThemeMode.LIGHT) { MainContent(deps(src), scope, onQuit = {}, focused = true) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("chat_row_1")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Anna").assertIsDisplayed()
        onNodeWithTag("unread_1", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText("3", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText("You: bye", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithTag("muted_2", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText("Select a chat").assertIsDisplayed()
        onNodeWithText("No connection. Messages will be sent automatically.").assertIsDisplayed()
    }

    @Test fun enterSendsAndShiftEnterAddsALine() = runComposeUiTest {
        val store = FakeConversationStore()
        val scope = CoroutineScope(SupervisorJob())
        val model = ConversationModel(1, store, scope, io = Dispatchers.Unconfined)
        setContent { OtterTheme(ThemeMode.LIGHT) { Conversation(model, onBack = null, panelOpen = false, onTogglePanel = {}) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("composer")).fetchSemanticsNodes().isNotEmpty() }
        val field = onNodeWithTag("composer")
        field.performTextInput("first")
        field.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Enter) } }
        field.performTextInput("second")
        waitForIdle()
        assertEquals("first\nsecond", model.text.value)
        assertEquals(emptyList<String>(), store.sent)
        field.performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 5_000) { store.sent.isNotEmpty() }
        assertEquals(listOf("first\nsecond"), store.sent)
        waitUntil(timeoutMillis = 5_000) { model.text.value.isEmpty() }
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        model.close()
    }

    @Test fun ctrlKOpensTheQuickSwitcherAndEscClosesIt() = runComposeUiTest {
        val src = FakeChatSource(MutableStateFlowOf(listOf(summary(1, "Anna", System.currentTimeMillis()), summary(2, "Boris", 0))))
        val scope = CoroutineScope(SupervisorJob())
        setContent { OtterTheme(ThemeMode.LIGHT) { MainContent(deps(src), scope, onQuit = {}, focused = true) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("chat_row_1")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("chat_search").performClick()
        onNodeWithTag("chat_search").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.K) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("quick_switcher")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("quick_query").performTextInput("bor")
        onNodeWithTag("quick_2").assertIsDisplayed()
        onNodeWithTag("quick_query").performKeyInput { pressKey(Key.Escape) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("quick_switcher")).fetchSemanticsNodes().isEmpty() }
    }

    @Test fun quickSwitcherEnterOpensTheChatAndEscClosesThePanel() = runComposeUiTest {
        val src = FakeChatSource(MutableStateFlowOf(listOf(summary(1, "Anna", System.currentTimeMillis()))))
        val scope = CoroutineScope(SupervisorJob())
        var quit = 0
        setContent { OtterTheme(ThemeMode.LIGHT) { MainContent(deps(src), scope, onQuit = { quit++ }, focused = true) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("chat_row_1")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("chat_search").performClick()
        onNodeWithTag("chat_search").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.K) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("quick_query")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("quick_query").performTextInput("ann")
        onNodeWithTag("quick_query").performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("conversation_title")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("panel_toggle").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("right_panel")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("composer").performClick()
        onNodeWithTag("composer").performKeyInput { pressKey(Key.Escape) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("right_panel")).fetchSemanticsNodes().isEmpty() }
        onNodeWithTag("composer").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Q) } }
        assertEquals(1, quit)
    }
}
