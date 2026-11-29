package app.ottermsg.desktop.platform

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HostsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun freeSpaceIsTheSmallerOfFilesAndCache() {
        val d = DesktopDirs.forThisUser(emptyMap(), tmp.root, false)
        assertEquals(minOf(d.files.usableSpace, d.cache.usableSpace), DesktopFreeSpace(d).bytes())
    }
}
