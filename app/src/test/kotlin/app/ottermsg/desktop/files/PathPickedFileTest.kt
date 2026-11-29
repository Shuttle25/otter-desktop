package app.ottermsg.desktop.files

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PathPickedFileTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun nameSizeAndContent() {
        val f = tmp.newFile("отчёт 2026.pdf").apply { writeBytes(ByteArray(1234) { it.toByte() }) }
        val p = PathPickedFile(f.toPath())
        assertEquals("отчёт 2026.pdf" to 1234L, p.nameAndSize())
        assertArrayEquals(f.readBytes(), p.open()!!.use { it.readBytes() })
    }

    @Test fun missingFileAndFolderCantBeOpened() {
        val gone = PathPickedFile(tmp.root.toPath().resolve("gone.txt"))
        assertEquals("gone.txt" to -1L, gone.nameAndSize())
        assertNull(gone.open())
        assertNull(PathPickedFile(tmp.newFolder("dir").toPath()).open())
    }
}
