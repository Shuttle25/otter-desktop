package app.ottermsg.desktop.engine

import app.ottermsg.desktop.platform.DesktopDirs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant

class LostDataTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun movesEverythingAsideAndDeletesNothing() {
        val dirs = DesktopDirs(File(tmp.root, "data"), File(tmp.root, "cache"))
        val db = File(dirs.dataRoot, "otter.db").apply { writeText("db") }
        File(dirs.dataRoot, "otter.db-wal").writeText("wal")
        File(dirs.noBackup, "db.key").writeText("k")
        File(dirs.keysDir, "mode").writeText("os")
        File(dirs.files, "media/x").apply { parentFile.mkdirs(); writeText("m") }
        val moved = LostData.moveAside(dirs, db, Instant.parse("2026-11-29T10:11:12Z"))
        val s = ".lost-20261129-101112"
        assertEquals(setOf("otter.db$s", "otter.db-wal$s", "db.key$s", "mode$s", "files$s"), moved.map { it.name }.toSet())
        assertEquals("db", File(dirs.dataRoot, "otter.db$s").readText())
        assertEquals("m", File(dirs.dataRoot, "files$s/media/x").readText())
        assertFalse(db.exists()); assertFalse(File(dirs.keysDir, "mode").exists())
        // a fresh DesktopDirs recreates the media folder
        assertTrue(DesktopDirs(dirs.dataRoot, dirs.cache).files.isDirectory)
    }
}
