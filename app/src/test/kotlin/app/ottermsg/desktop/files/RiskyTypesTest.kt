package app.ottermsg.desktop.files

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RiskyTypesTest {
    @Test fun desktopListCaseInsensitive() {
        listOf("setup.exe", "a.MSI", "run.bat", "x.cmd", "s.ps1", "v.vbs", "app.js", "tool.jar", "link.lnk", "saver.scr", "install.sh",
            "pkg.deb", "Otter.AppImage", "installer.run", "otter.desktop",
            "a.hta", "b.cpl", "c.msc", "d.msp", "e.pif", "f.wsf", "g.wsh", "h.scf", "link.URL", "setup.inf", "app.appref-ms",
            "tool.py", "gui.pyw", "Otter.dmg", "Otter.pkg", "run.command", "otter.rpm").forEach { assertTrue(it, RiskyTypes.risky(it)) }
    }

    @Test fun engineListIncluded() {
        listOf("app.apk", "a.xapk", "c.com", "tweak.reg").forEach { assertTrue(it, RiskyTypes.risky(it)) }
    }

    @Test fun ordinaryFilesAreNot() {
        listOf("report.pdf", "photo.jpg", "notes.txt", "archive.zip", "noext", "sh", ".bashrc").forEach { assertFalse(it, RiskyTypes.risky(it)) }
    }
}
