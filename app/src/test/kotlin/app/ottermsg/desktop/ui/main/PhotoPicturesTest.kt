package app.ottermsg.desktop.ui.main

import app.ottermsg.desktop.platform.TestImages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream
import java.util.concurrent.atomic.AtomicInteger

class PhotoPicturesTest {
    @Test fun readyButUnreadablePhotosAreCorruptAndGoodOnesCached() = runBlocking {
        val jpeg = TestImages.jpeg(300, 200)
        val opens = AtomicInteger()
        val p = PhotoPictures(open = { id -> opens.incrementAndGet(); when (id) { 1L -> jpeg.inputStream(); 2L -> byteArrayOf(1, 2, 3).inputStream(); else -> null } },
            io = Dispatchers.IO)
        assertNotNull(p.photo(1, 400)); assertNotNull(p.photo(1, 400))
        assertEquals(2, opens.get()) // bounds + decode once; the second came from the cache
        assertFalse(p.corrupt(1))
        assertNull(p.photo(2, 400)); assertTrue(p.corrupt(2)) // undecodable
        assertNull(p.photo(3, 400)); assertFalse(p.corrupt(3)) // not here (yet): nothing shown, not «повреждено»
    }

    @Test fun atMostTwoDecodesAtOnce() = runBlocking {
        val jpeg = TestImages.jpeg(800, 600)
        val now = AtomicInteger(); val max = AtomicInteger()
        val p = PhotoPictures(open = { _ ->
            val n = now.incrementAndGet(); max.accumulateAndGet(n) { a, b -> maxOf(a, b) }
            object : InputStream() {
                val s = jpeg.inputStream(); var closed = false
                override fun read() = s.read()
                override fun read(b: ByteArray, off: Int, len: Int) = s.read(b, off, len).also { Thread.sleep(1) }
                override fun close() { if (!closed) { closed = true; now.decrementAndGet() } }
            }
        }, io = Dispatchers.IO)
        (1L..8L).map { id -> async(Dispatchers.Default) { p.photo(id, 400) } }.awaitAll()
        assertTrue("max ${max.get()}", max.get() <= 2)
    }

    @Test fun thumbnailsKeyedByMessage() = runBlocking {
        val p = PhotoPictures(open = { null }, io = Dispatchers.IO)
        val a = p.thumb(1, TestImages.jpeg(64, 48))!!
        assertTrue(a === p.thumb(1, TestImages.jpeg(64, 48))) // same message: cached, the bytes aren't hashed again
        assertNull(p.thumb(2, null))
    }

    /** «Без сжатия» files keep their EXIF orientation: the bubble's picture is decoded from the file and turned upright. */
    @Test fun originalsAreDecodedFromTheFileAndTurnedUpright() = runBlocking {
        val turned = TestImages.insertAfterApp0(TestImages.jpeg(300, 200), TestImages.exifApp1(listOf(TestImages.short(0x0112, 6))))
        val p = PhotoPictures(open = { null }, io = Dispatchers.IO, openFile = { id -> if (id == 1L) turned.inputStream() else null })
        val img = p.original(1, 800)!!
        assertEquals(200, img.width); assertEquals(300, img.height) // 90° clockwise
        assertTrue(img === p.original(1, 800)) // cached
        assertNull(p.original(2, 800)) // not here: the bubble keeps the thumbnail
        assertFalse(p.corrupt(1))
    }

    @Test fun readerStreamReadsTheWholePlaintext() {
        val dir = java.nio.file.Files.createTempDirectory("rs").toFile()
        try {
            val key = ByteArray(32) { it.toByte() }; val blobKey = ByteArray(16) { 3 }
            val plain = ByteArray(70_000) { (it * 7).toByte() }
            val f = java.io.File(dir, "p0")
            app.ottermsg.core.crypto.BlobCipher.encrypt(plain.inputStream(), f, key, blobKey)
            val reader = app.ottermsg.core.data.media.MultiPartReader(listOf(app.ottermsg.core.data.media.MultiPartReader.Src(f, key, blobKey)), plain.size.toLong())
            val got = app.ottermsg.desktop.files.ReaderStream(reader).use { it.readBytes() }
            assertTrue(got.contentEquals(plain))
        } finally { dir.deleteRecursively() }
    }
}
