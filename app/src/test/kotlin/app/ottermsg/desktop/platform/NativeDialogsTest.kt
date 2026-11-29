package app.ottermsg.desktop.platform

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import app.ottermsg.desktop.ui.main.FOCUS_GAP_MS
import app.ottermsg.desktop.ui.main.pickUnlessLocked
import app.ottermsg.desktop.ui.main.rememberAppFocused
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.KeyboardFocusManager

@OptIn(ExperimentalTestApi::class)
class NativeDialogsTest {
    @Test fun openWhileAnyIsShowingEvenNestedOrFailing() {
        assertFalse(NativeDialogs.open.value)
        NativeDialogs.showing {
            assertTrue(NativeDialogs.open.value)
            NativeDialogs.showing { assertTrue(NativeDialogs.open.value) }
            assertTrue(NativeDialogs.open.value)
        }
        assertFalse(NativeDialogs.open.value)
        runCatching { NativeDialogs.showing { error("dialog failed") } }
        assertFalse(NativeDialogs.open.value)
    }

    @Test fun aFileChosenWhileTheAppLockedIsDropped() {
        assertEquals("a.jpg", pickUnlessLocked({ assertTrue(NativeDialogs.open.value); "a.jpg" }, locked = { false }))
        assertNull(pickUnlessLocked({ "a.jpg" }, locked = { true }))
        assertNull(pickUnlessLocked<String>({ null }, locked = { false }))
    }

    @Test fun theAppStaysFocusedWhileANativeDialogIsOpen() = runComposeUiTest {
        var focused = false
        setContent { focused = rememberAppFocused() }
        mainClock.advanceTimeBy(FOCUS_GAP_MS * 2); waitForIdle()
        val noWindow = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow == null
        if (noWindow) assertFalse(focused) // headless: no active window, as on GTK under a file dialog
        NativeDialogs.showing {
            mainClock.advanceTimeBy(FOCUS_GAP_MS * 2); waitForIdle()
            assertTrue(focused)
        }
        mainClock.advanceTimeBy(FOCUS_GAP_MS * 2); waitForIdle()
        if (noWindow) assertFalse(focused)
    }
}
