package app.ottermsg.desktop.files

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RiskyTypesTest {
    @Test fun desktopListCaseInsensitive() {
        listOf("setup.exe", "a.MSI", "run.bat", "x.cmd", "s.ps1", "v.vbs", "app.js", "tool.jar", "link.lnk", "saver.scr", "install.sh",
            "pkg.deb", "Otter.AppImage", "installer.run", "otter.desktop").forEach { assertTrue(it, RiskyTypes.risky(it)) }
    }

    @Test fun engineListIncluded() {
        listOf("app.apk", "a.xapk", "c.com", "tweak.reg").forEach { assertTrue(it, RiskyTypes.risky(it)) }
    }

    @Test fun ordinaryFilesAreNot() {
        listOf("report.pdf", "photo.jpg", "notes.txt", "archive.zip", "noext", "sh", ".bashrc").forEach { assertFalse(it, RiskyTypes.risky(it)) }
    }
}
