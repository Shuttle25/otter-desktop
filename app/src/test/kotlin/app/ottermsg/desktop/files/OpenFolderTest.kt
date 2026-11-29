package app.ottermsg.desktop.files

import app.ottermsg.desktop.platform.DesktopDirs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

class OpenFolderTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun perms(f: File) = PosixFilePermissions.toString(Files.getPosixFilePermissions(f.toPath()))
    private fun plain(name: String, bytes: ByteArray) = PlainFile(name, { it.write(bytes) })

    private val launched = mutableListOf<File>()
    private var clock = 10_000_000L
    private fun folder(dir: File, files: Map<Long, () -> PlainFile?>, launch: Boolean = true) =
        OpenFolder(dir, { id -> files[id]?.invoke() }, { launched += it; launch }, now = { clock }, io = Dispatchers.Unconfined)

    @Test fun decryptsIntoPrivateFolderWithTheSharesName() = runBlocking {
        val dir = File(tmp.root, "open")
        val f = folder(dir, mapOf(1L to { plain("отчёт.pdf", byteArrayOf(1, 2, 3)) }))
        assertTrue(f.open(1))
        val out = launched.single()
        assertEquals("отчёт.pdf", out.name)
        assertEquals(listOf<Byte>(1, 2, 3), out.readBytes().toList())
        assertEquals("rwx------", perms(dir))
        assertEquals("rwx------", perms(out.parentFile))
        assertEquals("rw-------", perms(out))
        assertEquals(dir, out.parentFile.parentFile)
    }

    @Test fun sameNameTwiceGetsTwoFiles() = runBlocking {
        val f = folder(File(tmp.root, "open"), mapOf(1L to { plain("a.txt", byteArrayOf(1)) }))
        val a = f.decrypt(1)!!; val b = f.decrypt(1)!!
        assertTrue(a != b && a.name == "a.txt" && b.name == "a.txt")
    }

    @Test fun windowsUnsafeNamesAreMadeSafe() = runBlocking {
        val f = folder(File(tmp.root, "open"), mapOf(1L to { plain("a<b>?.txt", byteArrayOf(1)) }, 2L to { plain("CON.txt", byteArrayOf(1)) }))
        assertEquals("a_b__.txt", f.decrypt(1)!!.name)
        assertEquals("_CON.txt", f.decrypt(2)!!.name)
    }

    @Test fun unreadableFileOrFailedLaunch() = runBlocking {
        val dir = File(tmp.root, "open")
        val f = folder(dir, mapOf(2L to { PlainFile("x.bin", { throw IOException("boom") }) }), launch = false)
        assertFalse(f.open(1)) // not a readable file
        assertFalse(f.open(2)) // decrypt failed: nothing left behind
        assertTrue(dir.listFiles().orEmpty().isEmpty())
        assertTrue(launched.isEmpty())
        assertNull(f.decrypt(1))
    }

    @Test fun failedLaunchDeletesTheCopy() = runBlocking {
        val dir = File(tmp.root, "open")
        val f = folder(dir, mapOf(1L to { plain("a.pdf", byteArrayOf(1)) }), launch = false)
        assertFalse(f.open(1))
        assertEquals(1, launched.size)
        assertFalse(launched.single().exists())
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test fun sweepDeletesOnlyOldCopiesAndClearDeletesAll() = runBlocking {
        val dir = File(tmp.root, "open")
        val f = folder(dir, mapOf(1L to { plain("old.txt", byteArrayOf(1)) }, 2L to { plain("new.txt", byteArrayOf(2)) }))
        val old = f.decrypt(1)!!
        val young = f.decrypt(2)!!
        val hourAgo = clock - OpenFolder.SWEEP_AGE_MS - 1_000
        old.setLastModified(hourAgo); old.parentFile.setLastModified(hourAgo)
        young.setLastModified(clock - 60_000); young.parentFile.setLastModified(clock - 60_000)
        f.sweep()
        assertFalse(old.exists()); assertFalse(old.parentFile.exists())
        assertTrue(young.exists())
        f.clear()
        assertTrue(dir.exists() && dir.listFiles().orEmpty().isEmpty())
    }

    @Test fun folderNextToTheCache() {
        val dirs = DesktopDirs(File(tmp.root, "data"), File(tmp.root, "data/cache"))
        assertEquals(File(tmp.root, "data/open"), OpenFolder.dirFor(dirs))
        val linux = DesktopDirs.forThisUser(mapOf("XDG_DATA_HOME" to "${tmp.root}/share", "XDG_CACHE_HOME" to "${tmp.root}/cache"), tmp.root, windows = false)
        assertEquals(File(tmp.root, "cache/otter-desktop/open"), OpenFolder.dirFor(linux))
        val win = DesktopDirs.forThisUser(mapOf("LOCALAPPDATA" to "${tmp.root}/local"), tmp.root, windows = true)
        assertEquals(File(tmp.root, "local/Otter/open"), OpenFolder.dirFor(win))
    }

    @Test fun holderClears() = runBlocking {
        val dir = File(tmp.root, "open")
        val f = folder(dir, mapOf(1L to { plain("a.txt", byteArrayOf(1)) }))
        f.decrypt(1)
        OpenFiles.folder = f
        try { OpenFiles.clear() } finally { OpenFiles.folder = null }
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }
}
