package app.ottermsg.desktop.keys

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DpapiStoreTest {
    private val dir = Files.createTempDirectory("dpapi").toFile()
    // fake "protection": xor with 0x5a, enough to see that what lands on disk went through protect()
    private val store = DpapiStore(dir, protect = { b -> ByteArray(b.size) { (b[it].toInt() xor 0x5a).toByte() } },
        unprotect = { b -> ByteArray(b.size) { (b[it].toInt() xor 0x5a).toByte() } })

    @Test fun saveLoadDelete() {
        val v = byteArrayOf(1, 2, 3)
        assertNull(store.load("kek"))
        store.save("kek", v)
        val f = File(dir, "kek.dpapi")
        assertTrue(f.exists())
        assertArrayEquals(byteArrayOf(0x5b, 0x58, 0x59), f.readBytes())
        assertArrayEquals(v, store.load("kek"))
        store.save("kek", byteArrayOf(9))
        assertArrayEquals(byteArrayOf(9), store.load("kek"))
        store.delete("kek")
        assertFalse(f.exists())
        assertNull(store.load("kek"))
        assertTrue(dir.listFiles()!!.isEmpty())
    }

    @Test(expected = IllegalArgumentException::class) fun rejectsPathNames() { store.save("../x", byteArrayOf(1)) }
}
