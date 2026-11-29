package app.ottermsg.desktop.prefs

import app.ottermsg.desktop.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Locale

class DesktopPrefsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun survivesARestart() {
        val dir = tmp.newFolder()
        val p = DesktopPrefs.at(dir)
        assertEquals(Language.SYSTEM, p.language.value)
        assertEquals(ThemeMode.SYSTEM, p.theme.value)
        assertEquals(NotificationPreview.FULL, p.preview.value)
        p.setLanguage(Language.RU); p.setTheme(ThemeMode.DARK); p.setPreview(NotificationPreview.HIDDEN)
        val again = DesktopPrefs.at(dir)
        assertEquals(Language.RU, again.language.value)
        assertEquals(ThemeMode.DARK, again.theme.value)
        assertEquals(NotificationPreview.HIDDEN, again.preview.value)
        assertFalse(File(dir, "ui.properties.tmp").exists())
    }

    @Test fun unknownValuesReadAsTheDefaults() {
        val dir = tmp.newFolder()
        File(dir, "ui.properties").writeText("language=XX\ntheme=PURPLE\n\u0000garbage")
        val p = DesktopPrefs.at(dir)
        assertEquals(Language.SYSTEM, p.language.value)
        assertEquals(ThemeMode.SYSTEM, p.theme.value)
    }

    @Test fun languagesMapToLocales() {
        assertEquals("ru", Languages.localeOf(Language.RU).language)
        assertEquals("en", Languages.localeOf(Language.EN).language)
        val saved = Locale.getDefault()
        try {
            Languages.apply(Language.EN)
            assertEquals("en", Locale.getDefault().language)
        } finally { Locale.setDefault(saved) }
    }

    @Test fun notificationPolicyCombinesTheEngineSwitchAndThePreview() = runBlocking {
        val on = MutableStateFlow(true)
        val prefs = DesktopPrefs.inMemory()
        val n = NotificationPrefs(on, prefs)
        assertEquals(NotificationPolicy(true, NotificationPreview.FULL), n.policy.first())
        on.value = false; prefs.setPreview(NotificationPreview.HIDDEN)
        assertEquals(NotificationPolicy(false, NotificationPreview.HIDDEN), n.policy.first())
    }
}
