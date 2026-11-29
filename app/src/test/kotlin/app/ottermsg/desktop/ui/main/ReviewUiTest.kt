package app.ottermsg.desktop.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import app.ottermsg.core.data.calls.CallOutcome
import app.ottermsg.core.data.messaging.GroupView
import app.ottermsg.core.data.push.ActiveConversation
import app.ottermsg.core.database.entity.ConversationEntity
import app.ottermsg.core.database.entity.ConversationType
import app.ottermsg.core.database.entity.GroupEntity
import app.ottermsg.desktop.ui.theme.OtterTheme
import app.ottermsg.desktop.ui.theme.ThemeMode
import app.ottermsg.proto.v1.GroupEvent
import com.google.protobuf.ByteString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.Locale

@OptIn(ExperimentalTestApi::class)
class ReviewUiTest {
    private val saved = Locale.getDefault()
    @Before fun english() = Locale.setDefault(Locale.ENGLISH)
    @After fun restore() = Locale.setDefault(saved)

    private fun twoChats() = FakeChatSource(MutableStateFlowOf(listOf(
        summary(1, "Anna", System.currentTimeMillis()), summary(2, "Boris", System.currentTimeMillis() - 1000))))

    private fun ev(type: GroupEvent.Type, actor: ByteArray, vararg targets: ByteArray, name: String = "") = GroupEvent.newBuilder()
        .setType(type).setActor(ByteString.copyFrom(actor)).addAllTargets(targets.map { ByteString.copyFrom(it) }).setName(name).build()

    @Test fun groupEventAndCallTexts() = runComposeUiTest {
        val names = mapOf(ANNA.hex() to "Anna", BORIS.hex() to "Boris")
        val nameOf = { id: ByteArray -> names[id.hex()] ?: "?" }
        setContent {
            OtterTheme(ThemeMode.LIGHT) {
                Column {
                    Text(groupEventText(ev(GroupEvent.Type.CREATED, ME, name = "Family"), ME, nameOf))
                    Text(groupEventText(ev(GroupEvent.Type.CREATED, ANNA, name = "Family"), ME, nameOf))
                    Text(groupEventText(ev(GroupEvent.Type.ADDED, ANNA, ME), ME, nameOf))
                    Text(groupEventText(ev(GroupEvent.Type.ADDED, ME, ANNA, BORIS), ME, nameOf))
                    Text(groupEventText(ev(GroupEvent.Type.REMOVED, ANNA, BORIS), ME, nameOf))
                    Text(groupEventText(ev(GroupEvent.Type.LEFT, BORIS), ME, nameOf))
                    Text(groupEventText(ev(GroupEvent.Type.RENAMED, ANNA, name = "Otters"), ME, nameOf))
                    Text(groupEventText(ev(GroupEvent.Type.ADMIN_GRANTED, ANNA, ME), ME, nameOf))
                    Text(callLineText(CallOutcome.INCOMING.code, 30))
                    Text(callLineText(CallOutcome.OUTGOING.code, 75))
                    Text(callLineText(CallOutcome.BUSY.code, 0))
                }
            }
        }
        listOf("You created the group “Family”", "Anna created the group “Family”", "Anna added you to the group", "You added Anna, Boris",
            "Anna removed Boris", "Boris left the group", "Anna renamed the group to “Otters”", "Anna made you an admin",
            "Call — answer on your phone", "Outgoing call · 1:15", "Busy").forEach { onNodeWithText(it).assertIsDisplayed() }
    }

    @Test fun notMemberGroupShowsTheNoticeInsteadOfTheComposer() = runComposeUiTest {
        val gid = ByteArray(16) { 5 }
        val store = FakeConversationStore(
            conv = MutableStateFlowOf<ConversationEntity?>(ConversationEntity(id = 1, title = "Family", lastActivityMs = 0, groupId = gid,
                type = ConversationType.GROUP)),
            group = MutableStateFlowOf<GroupView?>(GroupView(GroupEntity(gid, "Family", false, 1, ByteArray(0), null, false, ME), emptyList())))
        val model = ConversationModel(1, store, CoroutineScope(SupervisorJob()), io = Dispatchers.Unconfined)
        setContent { OtterTheme(ThemeMode.LIGHT) { Conversation(model, onBack = null, panelOpen = false, onTogglePanel = {}) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("conversation_title")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("You are no longer a member of this group").assertIsDisplayed()
        assertEquals(0, onAllNodes(hasTestTag("composer")).fetchSemanticsNodes().size)
        model.close()
    }

    @Test fun narrowWindowShowsOnePaneWithBack() = runComposeUiTest {
        val deps = MainDeps(twoChats(), FakeConversationStore(), FakePersonFinder(), FakeGroupStore(), io = Dispatchers.Unconfined)
        setContent {
            OtterTheme(ThemeMode.LIGHT) {
                Box(Modifier.requiredSize(520.dp, 700.dp)) { MainContent(deps, CoroutineScope(SupervisorJob()), onQuit = {}, focused = true) }
            }
        }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("chat_row_1")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(0, onAllNodes(hasTestTag("left_pane")).fetchSemanticsNodes().size)
        onNodeWithTag("chat_row_1").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("conversation_title")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(0, onAllNodes(hasTestTag("chat_row_1")).fetchSemanticsNodes().size)
        onNodeWithContentDescription("Back").performClick() // the conversation's back arrow
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("chat_row_1")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun mediumWindowOverlaysThePanel() = runComposeUiTest {
        val deps = MainDeps(twoChats(), FakeConversationStore(), FakePersonFinder(), FakeGroupStore(), io = Dispatchers.Unconfined)
        setContent {
            OtterTheme(ThemeMode.LIGHT) {
                Box(Modifier.requiredSize(800.dp, 700.dp)) { MainContent(deps, CoroutineScope(SupervisorJob()), onQuit = {}, focused = true) }
            }
        }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("chat_row_1")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("chat_row_1").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("panel_toggle")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("panel_toggle").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("right_panel")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("left_pane").assertIsDisplayed()
        // overlaid: the panel sits on top of the conversation, which keeps its full width
        val panel = onNodeWithTag("right_panel").fetchSemanticsNode().boundsInRoot
        val messages = onNodeWithTag("messages").fetchSemanticsNode().boundsInRoot
        assert(panel.left < messages.right) { "panel $panel should overlap messages $messages" }
    }

    @Test fun activeConversationFollowsTheOpenChat() = runComposeUiTest {
        val active = ActiveConversation()
        val deps = MainDeps(twoChats(), FakeConversationStore(), FakePersonFinder(), FakeGroupStore(), active = active, io = Dispatchers.Unconfined)
        setContent { OtterTheme(ThemeMode.LIGHT) { MainContent(deps, CoroutineScope(SupervisorJob()), onQuit = {}, focused = true) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("chat_row_1")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("chat_row_1").performClick()
        waitUntil(timeoutMillis = 5_000) { active.id == 1L }
        onNodeWithTag("chat_row_2").performClick()
        waitUntil(timeoutMillis = 5_000) { active.id == 2L }
        onNodeWithTag("composer").performClick()
        onNodeWithTag("composer").performKeyInput { pressKey(Key.Escape) }
        waitUntil(timeoutMillis = 5_000) { active.id == null }
        assertNull(active.id)
    }

    @Test fun unfocusedWindowLeavesNoActiveChat() = runComposeUiTest {
        val active = ActiveConversation()
        val deps = MainDeps(twoChats(), FakeConversationStore(), FakePersonFinder(), FakeGroupStore(), active = active, io = Dispatchers.Unconfined)
        var focused by androidx.compose.runtime.mutableStateOf(true)
        setContent { OtterTheme(ThemeMode.LIGHT) { MainContent(deps, CoroutineScope(SupervisorJob()), onQuit = {}, focused = focused) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("chat_row_1")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("chat_row_1").performClick()
        waitUntil(timeoutMillis = 5_000) { active.id == 1L }
        assertEquals(true, deps.visibility.visible)
        focused = false
        waitUntil(timeoutMillis = 5_000) { active.id == null && !deps.visibility.visible }
    }
}
