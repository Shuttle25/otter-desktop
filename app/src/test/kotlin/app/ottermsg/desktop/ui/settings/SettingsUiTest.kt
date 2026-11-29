package app.ottermsg.desktop.ui.settings

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import app.ottermsg.desktop.prefs.Language
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.settings_title
import app.ottermsg.desktop.ui.ProvideLanguage
import app.ottermsg.desktop.ui.lock.LockGate
import app.ottermsg.desktop.ui.lock.LockModel
import app.ottermsg.desktop.ui.main.FakeChatSource
import app.ottermsg.desktop.ui.main.FakeConversationStore
import app.ottermsg.desktop.ui.main.FakeGroupStore
import app.ottermsg.desktop.ui.main.FakePersonFinder
import app.ottermsg.desktop.ui.main.MainContent
import app.ottermsg.desktop.ui.main.MainDeps
import app.ottermsg.desktop.ui.theme.OtterTheme
import app.ottermsg.desktop.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.stringResource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

@OptIn(ExperimentalTestApi::class)
class SettingsUiTest {
    private val saved = Locale.getDefault()
    @Before fun english() = Locale.setDefault(Locale.ENGLISH)
    @After fun restore() = Locale.setDefault(saved)

    private fun deps(settings: SettingsDeps?) =
        MainDeps(FakeChatSource(), FakeConversationStore(), FakePersonFinder(), FakeGroupStore(), io = Dispatchers.Unconfined, settings = settings)


    @Test fun settingsOpenFromTheListAndEscStepsBack() = runComposeUiTest {
        val scope = CoroutineScope(SupervisorJob())
        setContent { OtterTheme(ThemeMode.LIGHT) { MainContent(deps(settingsDeps(TestLock())), scope, onQuit = {}, focused = true) } }
        onNodeWithTag("open_settings").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("settings_root")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Anna").assertIsDisplayed()
        onNodeWithTag("settings_appearance").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("settings_appearance_page")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("chat_search").performClick()
        onNodeWithTag("chat_search").performKeyInput { pressKey(Key.Escape) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("settings_root")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("chat_search").performKeyInput { pressKey(Key.Escape) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("settings_root")).fetchSemanticsNodes().isEmpty() }
        onNodeWithText("Select a chat").assertIsDisplayed()
        onNodeWithTag("chat_search").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Comma) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("settings_root")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun turningTheLockOnWithThePadThenCtrlLLocksAndTheKeyboardUnlocks() = runComposeUiTest {
        val t = TestLock(now = System.currentTimeMillis())
        val scope = CoroutineScope(SupervisorJob())
        val lock = LockModel(t.lock, scope, io = Dispatchers.Unconfined)
        val d = deps(settingsDeps(t))
        setContent {
            OtterTheme(ThemeMode.LIGHT) {
                LockGate(lock, focused = true, onQuit = {}) { onLock -> MainContent(d, scope, onQuit = {}, focused = true, onLock = onLock) }
            }
        }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("open_settings")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasTestTag("lock_now")).fetchSemanticsNodes().isEmpty()) // off: no «Заблокировать»
        onNodeWithTag("open_settings").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("settings_app_lock")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("settings_app_lock").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("lock_enable")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("lock_enable").performClick()
        repeat(2) {
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("pin_ok")).fetchSemanticsNodes().isNotEmpty() }
            "2580".forEach { onNodeWithTag("pin_$it").performClick() }
            onNodeWithTag("pin_ok").performClick()
        }
        waitUntil(timeoutMillis = 5_000) { t.lock.enabled.value }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("lock_timeout_60000")).fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("lock_now")).fetchSemanticsNodes().isNotEmpty() }

        onNodeWithTag("chat_search").performClick()
        onNodeWithTag("chat_search").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.L) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("lock_screen")).fetchSemanticsNodes().isNotEmpty() }
        // nothing of the window is composed behind the lock
        assertTrue(onAllNodes(hasTestTag("main_window")).fetchSemanticsNodes().isEmpty())
        assertTrue(onAllNodes(hasTestTag("settings_app_lock_page")).fetchSemanticsNodes().isEmpty())

        onNodeWithTag("pin_entry").requestFocus()
        onNodeWithTag("pin_entry").performKeyInput { "1111".forEach { pressKey(digitKey(it)) }; pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("pin_message")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Wrong PIN. Tries left: 4").assertIsDisplayed()
        onNodeWithTag("pin_entry").performKeyInput {
            "25801".forEach { pressKey(digitKey(it)) }; pressKey(Key.Backspace); pressKey(Key.Enter)
        }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("main_window")).fetchSemanticsNodes().isNotEmpty() }
        assertFalse(t.lock.locked.value)
        // Settings do not come back by themselves after the lock
        assertTrue(onAllNodes(hasTestTag("settings_app_lock_page")).fetchSemanticsNodes().isEmpty())
        lock.close()
    }

    @Test fun theLockScreenShowsBeforeTheChatsWhenLockedAtStart() = runComposeUiTest {
        val t = TestLock(now = System.currentTimeMillis())
        runBlocking { t.lock.enable("2468".toCharArray(), biometric = false) }
        val fresh = TestLock(now = t.now).also { it.store.hash = t.store.hash }
        val scope = CoroutineScope(SupervisorJob())
        val lock = LockModel(fresh.lock, scope, io = Dispatchers.Unconfined)
        setContent { OtterTheme(ThemeMode.LIGHT) { LockGate(lock, focused = true, onQuit = {}) { Text("secret", modifier = androidx.compose.ui.Modifier) } } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("lock_screen")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(androidx.compose.ui.test.hasText("secret")).fetchSemanticsNodes().isEmpty())
        "2468".forEach { onNodeWithTag("pin_$it").performClick() }
        onNodeWithTag("pin_ok").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(androidx.compose.ui.test.hasText("secret")).fetchSemanticsNodes().isNotEmpty() }
        lock.close()
    }

    @Test fun switchingTheLanguageRedrawsTheTexts() = runComposeUiTest {
        var lang by mutableStateOf(Language.EN)
        setContent { ProvideLanguage(lang) { Text(stringResource(Res.string.settings_title)) } }
        onNodeWithText("Settings").assertIsDisplayed()
        lang = Language.RU
        waitUntil(timeoutMillis = 5_000) { onAllNodes(androidx.compose.ui.test.hasText("Настройки")).fetchSemanticsNodes().isNotEmpty() }
        lang = Language.EN
        waitUntil(timeoutMillis = 5_000) { onAllNodes(androidx.compose.ui.test.hasText("Settings")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun settingsOverAnOpenChatMakeItUnseenAndTheLockClosesIt() = runComposeUiTest {
        val t = TestLock(now = System.currentTimeMillis())
        runBlocking { t.lock.init(); t.lock.enable("2468".toCharArray(), biometric = false) }
        val scope = CoroutineScope(SupervisorJob())
        val lock = LockModel(t.lock, scope, io = Dispatchers.Unconfined)
        val active = app.ottermsg.core.data.push.ActiveConversation()
        val src = FakeChatSource(kotlinx.coroutines.flow.MutableStateFlow(listOf(app.ottermsg.desktop.ui.main.summary(1, "Anna", System.currentTimeMillis()))))
        val d = MainDeps(src, FakeConversationStore(), FakePersonFinder(), FakeGroupStore(), active = active, io = Dispatchers.Unconfined,
            settings = settingsDeps(t))
        setContent {
            OtterTheme(ThemeMode.LIGHT) {
                LockGate(lock, focused = true, onQuit = {}) { onLock -> MainContent(d, scope, onQuit = {}, focused = true, onLock = onLock) }
            }
        }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("chat_row_1")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("chat_row_1").performClick()
        waitUntil(timeoutMillis = 5_000) { active.id == 1L }
        onNodeWithTag("open_settings").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("settings_root")).fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 5_000) { active.id == null } // covered by Settings: not read, notified
        onNodeWithTag("chat_search").performClick()
        onNodeWithTag("chat_search").performKeyInput { pressKey(Key.Escape) }
        waitUntil(timeoutMillis = 5_000) { active.id == 1L } // back on screen

        onNodeWithTag("chat_search").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.L) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("lock_screen")).fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 5_000) { active.id == null }
        "2468".forEach { onNodeWithTag("pin_$it").performClick() }
        onNodeWithTag("pin_ok").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("main_window")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasTestTag("conversation_title")).fetchSemanticsNodes().isEmpty()) // the chat was closed
        assertEquals(null, active.id)
        lock.close()
    }

    private fun digitKey(c: Char): Key = when (c) {
        '0' -> Key.Zero; '1' -> Key.One; '2' -> Key.Two; '3' -> Key.Three; '4' -> Key.Four
        '5' -> Key.Five; '6' -> Key.Six; '7' -> Key.Seven; '8' -> Key.Eight; else -> Key.Nine
    }
}
