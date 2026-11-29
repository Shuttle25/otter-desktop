package app.ottermsg.desktop.files

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class DownloadsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun uniqueNames() = runBlocking {
        val dir = tmp.newFolder("Downloads")
        val d = Downloads({ dir }, { id -> if (id == 1L) PlainFile("file.pdf", { it.write(byteArrayOf(id.toByte())) }) else PlainFile("noext", { it.write(1) }) },
            Dispatchers.Unconfined)
        assertEquals("file.pdf", d.saveToDownloads(1)!!.name)
        assertEquals("file (1).pdf", d.saveToDownloads(1)!!.name)
        assertEquals("file (2).pdf", d.saveToDownloads(1)!!.name)
        assertEquals("noext", d.saveToDownloads(2)!!.name)
        assertEquals("noext (1)", d.saveToDownloads(2)!!.name)
        assertArrayEquals(byteArrayOf(1), File(dir, "file (1).pdf").readBytes())
    }

    @Test fun hostileAndReservedNamesStayInTheFolder() = runBlocking {
        val dir = tmp.newFolder("Downloads")
        val names = listOf("../../evil.sh", "..\\up.txt", "CON", "nul.txt", "com1.log", "a:b*c?.txt", "...")
        val d = Downloads({ dir }, { id -> PlainFile(names[id.toInt()], { it.write(1) }) }, Dispatchers.Unconfined)
        val saved = names.indices.map { d.saveToDownloads(it.toLong())!! }
        saved.forEach { assertEquals(dir.canonicalFile, it.canonicalFile.parentFile) }
        assertEquals(listOf(".._.._evil.sh", ".._up.txt", "_CON", "_nul.txt", "_com1.log", "a_b_c_.txt", "file"), saved.map { it.name })
    }

    @Test fun failedSaveLeavesNothingAndMissingFileIsNull() = runBlocking {
        val dir = tmp.newFolder("Downloads")
        val d = Downloads({ dir }, { id -> if (id == 1L) PlainFile("a.bin", { throw IOException("boom") }) else null }, Dispatchers.Unconfined)
        assertNull(d.saveToDownloads(1))
        assertNull(d.saveToDownloads(2))
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test fun photoBytesAndMissingFolderCreated() = runBlocking {
        val dir = File(tmp.root, "new/Downloads")
        val d = Downloads({ dir }, { null }, Dispatchers.Unconfined)
        assertArrayEquals(byteArrayOf(9, 8), d.saveBytes("Otter_1.jpg", byteArrayOf(9, 8))!!.readBytes())
    }

    private val home = File("/users/u")
    private fun linux(props: Map<String, String> = emptyMap(), env: Map<String, String> = emptyMap(), xdg: String? = null) =
        Downloads.folder(props::get, env::get, home, windows = false, xdgUserDir = { xdg }, knownFolder = { error("not on Linux") })

    @Test fun linuxFolder() {
        assertEquals(File("/x/dl"), linux(props = mapOf("otter.downloadsDir" to "/x/dl"), xdg = "/users/u/Загрузки"))
        assertEquals(File("/env/dl"), linux(env = mapOf("XDG_DOWNLOAD_DIR" to "/env/dl"), xdg = "/users/u/Загрузки"))
        assertEquals(File("/users/u/Загрузки"), linux(xdg = "/users/u/Загрузки\n"))
        assertEquals(File("/users/u/Downloads"), linux(xdg = null))       // no xdg-user-dir
        assertEquals(File("/users/u/Downloads"), linux(xdg = "/users/u"))  // xdg-user-dir falls back to the home folder
        assertEquals(File("/users/u/Downloads"), linux(xdg = "  "))
    }

    @Test fun windowsFolder() {
        fun win(known: String?, env: Map<String, String> = emptyMap()) =
            Downloads.folder({ null }, env::get, File("C:/Users/u"), windows = true, xdgUserDir = { error("not on Windows") }, knownFolder = { known })
        assertEquals(File("D:/Загрузки"), win("D:/Загрузки"))
        assertEquals(File("C:/Profile/Downloads"), win(null, mapOf("USERPROFILE" to "C:/Profile")))
        assertEquals(File("C:/Users/u/Downloads"), win(null))
    }
}
