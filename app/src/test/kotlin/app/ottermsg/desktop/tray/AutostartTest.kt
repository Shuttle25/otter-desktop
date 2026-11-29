package app.ottermsg.desktop.tray

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AutostartTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun aPlainPathIsWrittenAsIs() {
        assertEquals("/opt/otter-desktop/bin/otter-desktop", LinuxAutostart.execValue("/opt/otter-desktop/bin/otter-desktop"))
    }

    @Test fun reservedCharactersAreQuotedAndEscapedTwice() {
        // spaces → quoted; " ` $ \ backslash-escaped inside the quotes; then the string's own escaping doubles each \
        assertEquals("\"/home/a b/Otter\"", LinuxAutostart.execValue("/home/a b/Otter"))
        assertEquals("\"/x/\\\\\$HOME/\\\\\"q\\\\\"\"", LinuxAutostart.execValue("/x/\$HOME/\"q\""))
        assertEquals("\"/x/a\\\\\\\\b\"", LinuxAutostart.execValue("/x/a\\b"))
        assertEquals("/x/100%%", LinuxAutostart.execValue("/x/100%"))
        assertEquals("\"/x/it's\"", LinuxAutostart.execValue("/x/it's"))
    }

    @Test fun theDesktopEntry() {
        assertEquals("""
            [Desktop Entry]
            Type=Application
            Name=Otter
            Exec="/opt/My Apps/otter-desktop/bin/otter-desktop"
            Terminal=false
            X-GNOME-Autostart-enabled=true

        """.trimIndent(), LinuxAutostart.desktopEntry("/opt/My Apps/otter-desktop/bin/otter-desktop"))
    }

    @Test fun xdgConfigHomeWhenAbsoluteElseDotConfig() {
        val home = File("/users/u")
        assertEquals(File("/cfg"), LinuxAutostart.configHome("/cfg", home))
        assertEquals(File("/users/u/.config"), LinuxAutostart.configHome(null, home))
        assertEquals(File("/users/u/.config"), LinuxAutostart.configHome("", home))
        assertEquals(File("/users/u/.config"), LinuxAutostart.configHome("relative/cfg", home))
    }

    @Test fun onWritesTheFileAndOffRemovesIt() {
        val cfg = tmp.newFolder("cfg")
        val a = LinuxAutostart(cfg, "/opt/otter/bin/otter-desktop")
        assertTrue(a.available)
        assertFalse(a.isEnabled())
        a.setEnabled(true)
        val f = File(cfg, "autostart/otter-desktop.desktop")
        assertTrue(a.isEnabled())
        assertEquals(LinuxAutostart.desktopEntry("/opt/otter/bin/otter-desktop"), f.readText())
        assertFalse(File(cfg, "autostart/otter-desktop.desktop.tmp").exists())
        a.setEnabled(false)
        assertFalse(f.exists())
        assertFalse(a.isEnabled())
        a.setEnabled(false) // already off: no error
    }

    @Test fun fromGradleOrAnIdeThereIsNoLauncher() {
        val linux = Autostart.forThisSystem(props = { mapOf("os.name" to "Linux", "user.home" to "/users/u")[it] }, env = { null })
        assertFalse(linux.available)
        val windows = Autostart.forThisSystem(props = { mapOf("os.name" to "Windows 11")[it] }, env = { null })
        assertFalse(windows.available)
        assertFalse(Autostart.forThisSystem(props = { mapOf("os.name" to "Mac OS X", "jpackage.app-path" to "/A")[it] }, env = { null }).available)
    }

    @Test fun anInstalledLinuxLauncherUsesXdgConfigHome() {
        val a = Autostart.forThisSystem(props = { mapOf("os.name" to "Linux", "user.home" to "/users/u", "jpackage.app-path" to "/opt/o/bin/otter-desktop")[it] },
            env = { if (it == "XDG_CONFIG_HOME") "/xdg" else null }) as LinuxAutostart
        assertTrue(a.available)
        assertEquals(File("/xdg/autostart/otter-desktop.desktop"), a.file)
    }

    @Test fun anEntryFollowsTheLauncherWhenTheAppMoved() {
        val cfg = tmp.newFolder("cfg2")
        LinuxAutostart(cfg, "/old/bin/otter-desktop").setEnabled(true)
        val moved = LinuxAutostart(cfg, "/new/bin/otter-desktop")
        moved.refresh()
        assertEquals(LinuxAutostart.desktopEntry("/new/bin/otter-desktop"), moved.file.readText())
        moved.setEnabled(false)
        moved.refresh() // off stays off
        assertFalse(moved.file.exists())
        LinuxAutostart(cfg, null).refresh() // from Gradle: nothing written
        assertFalse(moved.file.exists())
    }

    @Test fun theRunValueFollowsTheLauncherWhenTheAppMoved() {
        val key = FakeRunKey()
        WindowsAutostart("C:\\Old\\Otter.exe", key).refresh()
        assertTrue(key.values.isEmpty()) // off stays off
        WindowsAutostart("C:\\Old\\Otter.exe", key).setEnabled(true)
        WindowsAutostart("C:\\New\\Otter.exe", key).refresh()
        assertEquals("\"C:\\New\\Otter.exe\"", key.values["Otter"])
    }

    private class FakeRunKey : RunKey {
        val values = mutableMapOf<String, String>()
        override fun get(name: String) = values[name]
        override fun set(name: String, value: String) { values[name] = value }
        override fun delete(name: String) { values.remove(name) }
    }

    @Test fun windowsWritesTheQuotedLauncherToTheRunKey() {
        val key = FakeRunKey()
        val a = WindowsAutostart("C:\\Program Files\\Otter\\Otter.exe", key)
        assertFalse(a.isEnabled())
        a.setEnabled(true)
        assertEquals(mapOf("Otter" to "\"C:\\Program Files\\Otter\\Otter.exe\""), key.values)
        assertTrue(a.isEnabled())
        a.setEnabled(false)
        assertNull(key.values["Otter"])
        assertEquals("Software\\Microsoft\\Windows\\CurrentVersion\\Run", WindowsAutostart.RUN)
    }
}
