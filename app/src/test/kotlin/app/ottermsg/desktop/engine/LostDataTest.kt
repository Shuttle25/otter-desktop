package app.ottermsg.desktop.engine

import app.ottermsg.desktop.platform.DesktopDirs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.time.Instant

class LostDataTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = Instant.parse("2026-11-29T10:11:12Z")

    private fun setUp(): Pair<DesktopDirs, File> {
        val dirs = DesktopDirs(File(tmp.root, "data"), File(tmp.root, "cache"))
        val db = File(dirs.dataRoot, "otter.db").apply { writeText("db") }
        File(dirs.dataRoot, "otter.db-wal").writeText("wal")
        File(dirs.noBackup, "db.key").writeText("k")
        File(dirs.keysDir, "mode").writeText("os")
        File(dirs.files, "media/x").apply { parentFile.mkdirs(); writeText("m") }
        File(dirs.cache, "thumbs/t").apply { parentFile.mkdirs(); writeText("t") }
        return dirs to db
    }

    @Test fun movesEverythingIntoOneFolderAndEmptiesTheCache() {
        val (dirs, db) = setUp()
        val lost = LostData.moveAside(dirs, db, now)
        assertEquals(File(dirs.dataRoot, "lost-20261129-101112"), lost)
        assertEquals(setOf("otter.db", "otter.db-wal", "db.key", "mode", "files"), lost.list()!!.toSet())
        assertEquals("db", File(lost, "otter.db").readText())
        assertEquals("m", File(lost, "files/media/x").readText())
        assertFalse(db.exists()); assertFalse(File(dirs.keysDir, "mode").exists()); assertFalse(File(dirs.noBackup, "db.key").exists())
        assertTrue(dirs.cache.isDirectory); assertEquals(0, dirs.cache.list()!!.size)
        // a fresh DesktopDirs recreates the media folder
        assertTrue(DesktopDirs(dirs.dataRoot, dirs.cache).files.isDirectory)
    }

    @Test fun aSecondMoveInTheSameSecondGetsItsOwnFolder() {
        val (dirs, db) = setUp()
        LostData.moveAside(dirs, db, now)
        db.writeText("db2")
        val second = LostData.moveAside(dirs, db, now)
        assertEquals("lost-20261129-101112-2", second.name)
        assertEquals("db2", File(second, "otter.db").readText())
    }

    @Test fun aFailedMovePutsEverythingBack() {
        for (failAt in 1..5) {
            tmp.root.listFiles()!!.forEach { it.deleteRecursively() }
            val (dirs, db) = setUp()
            var n = 0
            val order = mutableListOf<String>()
            try {
                LostData.moveAside(dirs, db, now) { from, to ->
                    if (++n == failAt) throw IOException("disk says no")
                    order += from.fileName.toString()
                    Files.move(from, to)
                }
                fail("no error at move $failAt")
            } catch (_: IOException) { }
            if (failAt == 5) assertEquals(listOf("mode", "db.key", "otter.db", "otter.db-wal"), order) // keys first
            assertEquals("os", File(dirs.keysDir, "mode").readText())
            assertEquals("k", File(dirs.noBackup, "db.key").readText())
            assertEquals("db", db.readText()); assertEquals("wal", File(dirs.dataRoot, "otter.db-wal").readText())
            assertEquals("m", File(dirs.files, "media/x").readText())
            assertEquals("the cache is left alone", "t", File(dirs.cache, "thumbs/t").readText())
            assertFalse(File(dirs.dataRoot, "lost-20261129-101112").exists())
        }
    }

    @Test fun aRollbackThatFailsSaysSoAndKeepsTheFolder() {
        val (dirs, db) = setUp()
        var n = 0
        val e = runCatching {
            LostData.moveAside(dirs, db, now, move = { from, to -> if (++n == 3) throw IOException("disk says no"); Files.move(from, to) },
                undo = { _, _ -> throw IOException("still no") })
        }.exceptionOrNull()
        assertTrue(e is LostData.PartlyMovedException)
        val folder = (e as LostData.PartlyMovedException).folder
        assertEquals("lost-20261129-101112", folder.name)
        assertTrue(folder.list()!!.isNotEmpty())
    }
}
