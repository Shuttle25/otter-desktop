package app.ottermsg.desktop.ui.main

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.runComposeUiTest
import app.ottermsg.core.database.entity.ConversationEntity
import app.ottermsg.core.database.entity.ConversationType
import app.ottermsg.core.database.model.MessageKind
import app.ottermsg.desktop.ui.panel.PinnedList
import app.ottermsg.desktop.ui.theme.OtterTheme
import app.ottermsg.desktop.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneOffset
import java.util.Locale

/** D161: the pin menu, the dialogs, the strip, the lines and «Закреплённые сообщения». */
@OptIn(ExperimentalTestApi::class)
class PinUiTest {
    private val saved = Locale.getDefault()
    @Before fun english() = Locale.setDefault(Locale.ENGLISH)
    @After fun restore() = Locale.setDefault(saved)

    private fun ComposeUiTest.waitFor(tag: String) =
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }
    private fun ComposeUiTest.waitText(text: String) =
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    private fun ComposeUiTest.count(tag: String) = onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size

    private fun ComposeUiTest.menuOf(localId: Long) {
        waitFor("bubble_$localId")
        onNodeWithTag("bubble_$localId").performMouseInput { rightClick(Offset(20f, 10f)) }
        waitUntil(timeoutMillis = 5_000) { count("menu_pin") + count("menu_unpin") > 0 }
    }

    private fun ComposeUiTest.chat(store: FakeConversationStore, pins: FakePins, onOpenPins: () -> Unit = {}): ConversationModel {
        val model = ConversationModel(1, store, CoroutineScope(SupervisorJob()), io = Dispatchers.Unconfined, pins = pins)
        setContent { OtterTheme(ThemeMode.LIGHT) { Conversation(model, onBack = null, panelOpen = false, onTogglePanel = {}, onOpenPins = onOpenPins) } }
        return model
    }

    private fun texts(vararg bodies: String) = MutableStateFlow(bodies.mapIndexed { i, b -> message(i + 1L, false, b, (i + 1) * 60_000L) })

    @Test fun menuPinsAndUnpinsThroughTheDialogsInADirectChat() = runComposeUiTest {
        val pins = FakePins(listOf(pinRow(2, shared = true)))
        val model = chat(FakeConversationStore(messages = texts("one", "two")), pins)
        menuOf(1)
        assertEquals(0, count("menu_unpin"))
        onNodeWithTag("menu_pin").performClick()
        onNodeWithText("Pin message?").assertIsDisplayed()
        onNodeWithText("For both of us").assertIsDisplayed()
        onNodeWithText("Only for me").assertIsDisplayed()
        onNodeWithText("For both of us").performClick()
        waitUntil(timeoutMillis = 5_000) { pins.calls.size == 1 }

        menuOf(2)
        assertEquals(0, count("menu_pin"))
        onNodeWithTag("menu_unpin").performClick()
        onNodeWithText("Unpin message?").assertIsDisplayed()
        onNodeWithText("Unpin for everyone").performClick()
        waitUntil(timeoutMillis = 5_000) { pins.calls.size == 2 }
        assertEquals(listOf("pin 1 true", "unpin 2 true"), pins.calls)
        model.close()
    }

    @Test fun aLocalPinUnpinsWithoutAsking() = runComposeUiTest {
        val pins = FakePins(listOf(pinRow(1, shared = false)))
        val model = chat(FakeConversationStore(messages = texts("one")), pins)
        menuOf(1)
        onNodeWithTag("menu_unpin").performClick()
        waitUntil(timeoutMillis = 5_000) { pins.calls.isNotEmpty() }
        assertEquals(listOf("unpin 1 false"), pins.calls)
        assertEquals(0, onAllNodes(hasText("Unpin message?")).fetchSemanticsNodes().size)
        model.close()
    }

    @Test fun theNewsChatPinsLocallyWithNoDialog() = runComposeUiTest {
        val store = FakeConversationStore(conv = MutableStateFlow(ConversationEntity(1, null, "", 0, type = ConversationType.NEWS)),
            messages = MutableStateFlow(listOf(message(1, false, "Otter 0.19", 60_000, kind = MessageKind.NEWS))))
        val pins = FakePins(emptyList())
        val model = chat(store, pins)
        menuOf(1)
        onNodeWithTag("menu_pin").performClick()
        waitUntil(timeoutMillis = 5_000) { pins.calls.isNotEmpty() }
        assertEquals(listOf("pin 1 false"), pins.calls)
        assertEquals(0, onAllNodes(hasText("Pin message?")).fetchSemanticsNodes().size)
        model.close()
    }

    @Test fun aGroupILeftPinsLocallyWithNoDialog() = runComposeUiTest {
        val store = FakeConversationStore(conv = MutableStateFlow(ConversationEntity(1, null, "Family", 0, groupId = ByteArray(16) { 9 },
            type = ConversationType.GROUP)), messages = texts("hi"))
        val pins = FakePins(emptyList())
        val model = chat(store, pins)
        menuOf(1)
        onNodeWithTag("menu_pin").performClick()
        waitUntil(timeoutMillis = 5_000) { pins.calls.isNotEmpty() }
        assertEquals(listOf("pin 1 false"), pins.calls)
        model.close()
    }

    @Test fun theGroupDialogSaysForEveryone() = runComposeUiTest {
        var choice: Boolean? = null
        setContent { OtterTheme(ThemeMode.LIGHT) { PinChoiceDialog("Family", isGroup = true, onChoice = { choice = it }, onDismiss = {}) } }
        onNodeWithText("For everyone").assertIsDisplayed()
        assertEquals(0, onAllNodes(hasText("For both of us")).fetchSemanticsNodes().size)
        onNodeWithText("Only for me").performClick()
        assertEquals(false, choice)
    }

    @Test fun theStripShowsNewestFirstAndEachClickJumpsToTheNextOlder() = runComposeUiTest {
        val pins = FakePins(listOf(pinRow(3, true), pinRow(2, false), pinRow(1, true)))
        var opened = 0
        val model = chat(FakeConversationStore(messages = texts("first", "second", "third")), pins, onOpenPins = { opened++ })
        waitFor("pin_strip")
        onNodeWithText("Pinned · 1 of 3").assertIsDisplayed()
        onNodeWithTag("pin_strip").assertTextContains("third")
        onNodeWithTag("pin_strip").performClick()
        waitText("Pinned · 2 of 3")
        waitFor("highlight_3")
        onNodeWithTag("pin_strip").performClick()
        waitText("Pinned · 3 of 3")
        onNodeWithTag("pin_strip").performClick()
        waitText("Pinned · 1 of 3")
        onNodeWithTag("pin_strip_list").performClick()
        assertEquals(1, opened)
        model.close()
    }

    @Test fun oneOnlyPinSaysPinnedMessageAndNoPinsNoStrip() = runComposeUiTest {
        val pins = FakePins(listOf(pinRow(1, true)))
        val model = chat(FakeConversationStore(messages = texts("only")), pins)
        waitFor("pin_strip")
        onNodeWithText("Pinned message").assertIsDisplayed()
        pins.rows.value = emptyList()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("pin_strip")).fetchSemanticsNodes().isEmpty() }
        model.close()
    }

    @Test fun pinLinesAreSilentLinesWithoutAMenu() = runComposeUiTest {
        val long = "This message is much longer than forty characters, so it is clipped"
        val store = FakeConversationStore(messages = MutableStateFlow(listOf(
            message(1, false, "Buy bread", 60_000), message(2, false, long, 120_000),
            pinLineMsg(3, target = 1, pinned = true, outgoing = false),
            pinLineMsg(4, target = 2, pinned = false, outgoing = true),
            pinLineMsg(5, target = 99, pinned = true, outgoing = false))))
        val model = chat(store, FakePins(emptyList()))
        waitText("Anna pinned “Buy bread”")
        onNodeWithText("You unpinned “${clipSnippet(long, PIN_LINE_SNIPPET)}”").assertIsDisplayed()
        onNodeWithText("Anna pinned “a message”").assertIsDisplayed()
        assertTrue(clipSnippet(long, PIN_LINE_SNIPPET).length == PIN_LINE_SNIPPET + 1)
        // no bubble, so no right-click menu
        assertEquals(0, count("bubble_3") + count("bubble_4") + count("bubble_5"))
        model.close()
    }

    @Test fun russianStrings() = runComposeUiTest {
        Locale.setDefault(Locale.forLanguageTag("ru"))
        val store = FakeConversationStore(messages = MutableStateFlow(listOf(message(1, false, "Купить хлеб", 60_000),
            message(2, true, "Ок", 61_000), pinLineMsg(3, target = 1, pinned = true, outgoing = true))))
        val model = chat(store, FakePins(listOf(pinRow(2, true), pinRow(1, true))))
        waitFor("pin_strip")
        onNodeWithText("Закреплено · 1 из 2").assertIsDisplayed()
        onNodeWithText("Вы закрепили «Купить хлеб»").assertIsDisplayed()
        model.close()
    }

    @Test fun theListShowsSenderSnippetAndTimeAndAClickShowsInChat() = runComposeUiTest {
        val list = listOf(PinUi(5, PinSnippet.Text("Mine"), "", true, 90 * 60_000L, true),
            PinUi(3, PinSnippet.Photo(""), "Anna", false, 60 * 60_000L, false))
        val opened = mutableListOf<Long>()
        setContent { OtterTheme(ThemeMode.LIGHT) { PinnedList(list, canShare = true, onOpen = { opened += it }, onUnpin = { _, _ -> }, zone = ZoneOffset.UTC) } }
        onNodeWithText("You").assertIsDisplayed()
        onNodeWithText("📷 Photo").assertIsDisplayed()
        onNodeWithText("1 Jan, 01:30").assertIsDisplayed()
        onNodeWithTag("pin_row_3").performClick()
        assertEquals(listOf(3L), opened)
    }

    @Test fun theListUnpinsLikeTheMenu() = runComposeUiTest {
        // a shared pin asks «Открепить у всех» / «Только у меня»; a local one, or any where pins can't be shared, goes at once
        val list = listOf(PinUi(5, PinSnippet.Text("Shared"), "", true, 0, shared = true),
            PinUi(3, PinSnippet.Text("Local"), "Anna", false, 0, shared = false))
        var canShare by mutableStateOf(true)
        val calls = mutableListOf<String>()
        setContent {
            OtterTheme(ThemeMode.LIGHT) { PinnedList(list, canShare, onOpen = {}, onUnpin = { id, all -> calls += "unpin $id $all" }) }
        }
        onNodeWithTag("pin_unpin_3").performClick()
        assertEquals(listOf("unpin 3 false"), calls)
        onNodeWithTag("pin_unpin_5").performClick()
        onNodeWithText("Unpin for everyone").assertIsDisplayed()
        onNodeWithTag("pin_choice_all").performClick()
        assertEquals(listOf("unpin 3 false", "unpin 5 true"), calls)
        assertEquals(0, count("pin_choice_all"))
        onNodeWithTag("pin_unpin_5").performClick()
        onNodeWithTag("pin_choice_me").performClick()
        assertEquals("unpin 5 false", calls.last())
        canShare = false
        waitForIdle()
        onNodeWithTag("pin_unpin_5").performClick()
        assertEquals(0, count("pin_choice_all"))
        assertEquals(listOf("unpin 3 false", "unpin 5 true", "unpin 5 false", "unpin 5 false"), calls)
    }

    @Test fun anEmptyListSaysSo() = runComposeUiTest {
        setContent { OtterTheme(ThemeMode.LIGHT) { PinnedList(emptyList(), canShare = true, onOpen = {}, onUnpin = { _, _ -> }) } }
        onNodeWithText("No pinned messages").assertIsDisplayed()
    }

    @Test fun theStripListOpensThePanelOnThePinnedView() = runComposeUiTest {
        val store = FakeConversationStore(messages = texts("first", "second"))
        val deps = MainDeps(FakeChatSource(MutableStateFlow(listOf(summary(1, "Anna", System.currentTimeMillis())))), store,
            FakePersonFinder(), FakeGroupStore(), io = Dispatchers.Unconfined, pins = FakePins(listOf(pinRow(2, true), pinRow(1, false))))
        setContent { OtterTheme(ThemeMode.LIGHT) { MainContent(deps, CoroutineScope(SupervisorJob()), onQuit = {}, focused = true) } }
        waitFor("chat_row_1")
        onNodeWithTag("chat_row_1").performClick()
        waitFor("pin_strip_list")
        onNodeWithTag("pin_strip_list").performClick()
        waitFor("pins_list")
        onNodeWithTag("panel_title").assertIsDisplayed()
        onNodeWithText("Pinned messages").assertIsDisplayed()
        onNodeWithTag("pin_row_1").performClick()
        waitFor("highlight_1")
        // back goes to the profile
        onNodeWithTag("panel_back").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("pins_list")).fetchSemanticsNodes().isEmpty() }
    }
}
