package app.ottermsg.desktop.tray

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import app.ottermsg.desktop.ui.main.FakeChatSource
import app.ottermsg.desktop.ui.main.FakeConversationStore
import app.ottermsg.desktop.ui.main.FakeGroupStore
import app.ottermsg.desktop.ui.main.FakePersonFinder
import app.ottermsg.desktop.ui.main.MainContent
import app.ottermsg.desktop.ui.main.MainDeps
import app.ottermsg.desktop.ui.main.summary
import app.ottermsg.desktop.ui.settings.SettingsDeps
import app.ottermsg.desktop.ui.settings.TestLock
import app.ottermsg.desktop.ui.settings.settingsDeps
import app.ottermsg.desktop.ui.theme.OtterTheme
import app.ottermsg.desktop.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.Locale

@OptIn(ExperimentalTestApi::class)
class ShellUiTest {
    private val saved = Locale.getDefault()
    @Before fun english() = Locale.setDefault(Locale.ENGLISH)
    @After fun restore() = Locale.setDefault(saved)

    private fun deps(settings: SettingsDeps? = null) = MainDeps(
        FakeChatSource(MutableStateFlow(listOf(summary(1, "Anna", System.currentTimeMillis())))), FakeConversationStore(),
        FakePersonFinder(), FakeGroupStore(), io = Dispatchers.Unconfined, settings = settings)

    @Test fun aClickedNotificationOpensItsChat() = runComposeUiTest {
        val opener = ChatOpener()
        opener.request(1)
        setContent { OtterTheme(ThemeMode.LIGHT) { MainContent(deps(), CoroutineScope(SupervisorJob()), onQuit = {}, focused = true, opener = opener) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("conversation_title")).fetchSemanticsNodes().isNotEmpty() }
        assertNull(opener.pending.value)
    }

    @Test fun hidingInTheTrayMakesTheAppAwayAndShowingItBringsItBack() = runComposeUiTest {
        val shown = MutableStateFlow(true)
        val d = deps()
        val opener = ChatOpener().apply { request(1) }
        setContent { OtterTheme(ThemeMode.LIGHT) { MainContent(d, CoroutineScope(SupervisorJob()), onQuit = {}, focused = true, opener = opener, shown = shown) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("conversation_title")).fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 5_000) { d.visibility.visible }
        shown.value = false
        waitUntil(timeoutMillis = 5_000) { !d.visibility.visible }
        shown.value = true
        waitUntil(timeoutMillis = 5_000) { d.visibility.visible }
    }

    private class FakeAutostart(override val available: Boolean) : Autostart {
        var on = false
        val writes = mutableListOf<Boolean>()
        override fun isEnabled() = on
        override fun setEnabled(on: Boolean) { writes += on; this.on = on }
    }

    private fun withAutostart(a: Autostart): SettingsDeps {
        val d = settingsDeps(TestLock())
        return SettingsDeps(d.source, d.lock, d.backups, d.seed, d.prefs, d.engineCommit, d.version, autostart = a)
    }

    @Test fun theAutostartSwitchWritesTheEntry() = runComposeUiTest {
        val a = FakeAutostart(available = true)
        setContent { OtterTheme(ThemeMode.LIGHT) { MainContent(deps(withAutostart(a)), CoroutineScope(SupervisorJob()), onQuit = {}, focused = true) } }
        onNodeWithTag("open_settings").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("settings_autostart")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("settings_autostart").performScrollTo().assertIsOff().performClick()
        waitUntil(timeoutMillis = 5_000) { a.writes.isNotEmpty() }
        onNodeWithTag("settings_autostart").assertIsOn()
        assertEquals(listOf(true), a.writes)
    }

    @Test fun fromGradleTheAutostartSwitchIsDisabledWithAHint() = runComposeUiTest {
        val a = FakeAutostart(available = false)
        setContent { OtterTheme(ThemeMode.LIGHT) { MainContent(deps(withAutostart(a)), CoroutineScope(SupervisorJob()), onQuit = {}, focused = true) } }
        onNodeWithTag("open_settings").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("settings_autostart")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("settings_autostart").performScrollTo().assertIsNotEnabled().performClick()
        onNodeWithText("Available in the installed app").performScrollTo()
        assertEquals(emptyList<Boolean>(), a.writes)
    }
}
