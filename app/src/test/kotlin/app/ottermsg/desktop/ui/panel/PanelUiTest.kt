package app.ottermsg.desktop.ui.panel

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.unit.dp
import app.ottermsg.core.database.model.MessageKind
import app.ottermsg.desktop.ui.main.ANNA
import app.ottermsg.desktop.ui.main.BORIS
import app.ottermsg.desktop.ui.main.FakeChatSource
import app.ottermsg.desktop.ui.main.FakeConversationStore
import app.ottermsg.desktop.ui.main.FakePersonFinder
import app.ottermsg.desktop.ui.main.MainContent
import app.ottermsg.desktop.ui.main.MainDeps
import app.ottermsg.desktop.ui.main.ME
import app.ottermsg.desktop.ui.main.MutableStateFlowOf
import app.ottermsg.desktop.ui.main.hex
import app.ottermsg.desktop.ui.main.message
import app.ottermsg.desktop.ui.main.summary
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
class PanelUiTest {
    private val saved = Locale.getDefault()
    @Before fun english() = Locale.setDefault(Locale.ENGLISH)
    @After fun restore() = Locale.setDefault(saved)

    private fun ComposeUiTest.waitFor(tag: String) =
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }
    private fun ComposeUiTest.waitGone(tag: String) =
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty() }
    private fun ComposeUiTest.count(tag: String) = onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size

    private fun ComposeUiTest.openPanel(store: FakeConversationStore, shared: FakeShared = FakeShared(), media: PanelMedia = PanelMedia(),
                                        groups: RecordingGroups = RecordingGroups(), title: String = "Anna") {
        val deps = MainDeps(FakeChatSource(MutableStateFlowOf(listOf(summary(1, title, System.currentTimeMillis())))), store,
            FakePersonFinder(), groups, io = Dispatchers.Unconfined, media = media, shared = shared)
        setContent {
            OtterTheme(ThemeMode.LIGHT) {
                MainContent(deps, CoroutineScope(SupervisorJob()), onQuit = {}, focused = true) // 1024 dp: three panes
            }
        }
        waitFor("chat_row_1")
        onNodeWithTag("chat_row_1").performClick()
        waitFor("panel_toggle")
        onNodeWithTag("panel_toggle").performClick()
        waitFor("panel")
    }

    @Test fun profileTabsSwitchFileSearchFiltersAndEscStepsBack() = runComposeUiTest {
        val shared = FakeShared()
        shared.photos.value = listOf(photoItem(5, 5_000))
        shared.files.value = listOf(fileItem(1, 1_000), fileItem(2, 2_000))
        shared.links.value = listOf(linkItem(3, 3_000, "https://example.org/x", "look https://example.org/x"))
        val media = PanelMedia()
        media.fileRows.value = mapOf(1L to fileUi("Report.pdf"), 2L to fileUi("holiday.zip"))
        media.photoRows.value = mapOf(5L to attachment(5))
        openPanel(FakeConversationStore(), shared, media)
        onNodeWithText("Profile").assertIsDisplayed()
        onNodeWithTag("profile_name").assertIsDisplayed()
        onNodeWithText("@anna").assertIsDisplayed()
        waitFor("media_card")
        onNodeWithText("Media, files and links · 4").assertIsDisplayed()
        onNodeWithTag("count_files").performClick()
        waitFor("tab_files")
        onNodeWithText("Attachments").assertIsDisplayed()
        waitFor("media_file_1")
        waitFor("media_file_2")
        onNodeWithTag("media_search").performTextInput("report")
        waitGone("media_file_2")
        onNodeWithTag("media_file_1").assertIsDisplayed()
        onNodeWithTag("media_search").performTextInput("zzz")
        waitFor("media_search_none")
        onNodeWithTag("tab_photos").performClick()
        waitFor("media_photo_5")
        onNodeWithTag("tab_places").performClick()
        onNodeWithText("No places yet").assertIsDisplayed()
        onNodeWithTag("tab_links").performClick()
        waitFor("media_link_3")
        onNodeWithText("example.org").assertIsDisplayed()
        // Esc: back to the profile, then the panel closes
        onNodeWithTag("composer").performClick()
        onNodeWithTag("composer").performKeyInput { pressKey(Key.Escape) }
        waitFor("profile_name")
        assertEquals(0, count("tab_links"))
        onNodeWithTag("composer").performKeyInput { pressKey(Key.Escape) }
        waitGone("right_panel")
    }

    @Test fun profileWithoutAttachmentsSaysSoAndMuteToggles() = runComposeUiTest {
        val store = FakeConversationStore()
        openPanel(store)
        waitFor("profile_no_media")
        onNodeWithText("No attachments yet").assertIsDisplayed()
        onNodeWithText("Mute").performClick()
        waitUntil(timeoutMillis = 5_000) { store.conv.value!!.muted }
        waitFor("panel_mute")
        onNodeWithText("Turn on notifications", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test fun groupListsMeAsYouWithTheAdminBadgeAndAdminActions() = runComposeUiTest {
        val groups = RecordingGroups()
        openPanel(groupStore(admins = setOf(ME)), groups = groups, title = "Family")
        waitFor("group_panel")
        onNodeWithText("Group").assertIsDisplayed()
        waitFor("member_${ME.hex()}")
        onNodeWithText("You").assertIsDisplayed()
        onNodeWithTag("admin_badge_${ME.hex()}").assertIsDisplayed()
        assertEquals(0, count("admin_badge_${ANNA.hex()}"))
        onNodeWithTag("group_count").assertTextEquals("3 members")
        onNodeWithTag("group_add").assertIsDisplayed()
        onNodeWithTag("group_rename").assertIsDisplayed()
        // an admin's menu on another member; none on oneself
        onNodeWithTag("member_${ME.hex()}").performClick()
        assertEquals(0, count("member_action_remove"))
        onNodeWithTag("member_${BORIS.hex()}").performClick()
        waitFor("member_action_make_admin")
        onNodeWithTag("member_action_make_admin").performClick()
        waitUntil(timeoutMillis = 5_000) { groups.calls == listOf("admin boris true") }
        // leaving as the last admin asks for a successor
        onNodeWithTag("group_leave").performClick()
        onNodeWithText("Choose a new admin").assertIsDisplayed()
    }

    @Test fun nonAdminSeesNoAdminActionsAndLeaveAsksFirst() = runComposeUiTest {
        val groups = RecordingGroups()
        openPanel(groupStore(admins = setOf(ANNA)), groups = groups, title = "Family")
        waitFor("member_${ANNA.hex()}")
        onNodeWithTag("admin_badge_${ANNA.hex()}").assertIsDisplayed()
        assertEquals(0, count("group_add"))
        assertEquals(0, count("group_rename"))
        onNodeWithTag("member_${BORIS.hex()}").performClick()
        assertEquals(0, count("member_action_remove"))
        onNodeWithTag("group_leave").performClick()
        waitFor("leave_cancel")
        onNodeWithText("Leave the group? You will stop getting its messages.").assertIsDisplayed()
        onNodeWithTag("leave_cancel").performClick()
        waitGone("leave_cancel")
        assertEquals(emptyList<String>(), groups.calls)
        onNodeWithTag("group_leave").performClick()
        waitFor("leave_ok")
        onNodeWithTag("leave_ok").performClick()
        waitUntil(timeoutMillis = 5_000) { groups.calls == listOf("leave") }
    }

    @Test fun showInChatHighlightsTheMessage() = runComposeUiTest {
        val store = FakeConversationStore()
        store.messages.value = (1L..40L).map { message(it, false, "text $it", it * 60_000) } +
            message(41, false, "", 41 * 60_000, kind = MessageKind.FILE) +
            (42L..60L).map { message(it, false, "later $it", it * 60_000) }
        val shared = FakeShared()
        shared.files.value = listOf(fileItem(41, 41 * 60_000))
        val media = PanelMedia()
        media.fileRows.value = mapOf(41L to fileUi("plan.txt"))
        shared.links.value = listOf(linkItem(3, 3 * 60_000, "https://example.org", "https://example.org"))
        openPanel(store, shared, media)
        waitFor("count_links")
        onNodeWithTag("count_links").performClick()
        waitFor("show_in_chat_3")
        onNodeWithTag("show_in_chat_3").performClick()
        waitFor("highlight_3")
        onNodeWithText("text 3").assertIsDisplayed()
        onNodeWithTag("panel").assertIsDisplayed() // a wide window keeps the panel open
        onNodeWithTag("tab_files").performClick()
        waitFor("show_in_chat_41")
        onNodeWithTag("show_in_chat_41").performClick()
        waitFor("highlight_41")
    }

    @Test fun narrowWindowShowsThePanelInPlaceOfTheChatWithABackArrow() = runComposeUiTest {
        val deps = MainDeps(FakeChatSource(MutableStateFlowOf(listOf(summary(1, "Anna", System.currentTimeMillis())))), FakeConversationStore(),
            FakePersonFinder(), RecordingGroups(), io = Dispatchers.Unconfined, media = PanelMedia(), shared = FakeShared())
        setContent {
            OtterTheme(ThemeMode.LIGHT) {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.requiredSize(520.dp, 700.dp)) {
                    MainContent(deps, CoroutineScope(SupervisorJob()), onQuit = {}, focused = true)
                }
            }
        }
        waitFor("chat_row_1")
        onNodeWithTag("chat_row_1").performClick()
        waitFor("panel_toggle")
        onNodeWithTag("panel_toggle").performClick()
        waitFor("panel")
        assertEquals(0, count("messages"))
        assertEquals(0, count("panel_close"))
        onNodeWithTag("panel_back").performClick()
        waitFor("messages")
        assertEquals(0, count("panel"))
    }
}
