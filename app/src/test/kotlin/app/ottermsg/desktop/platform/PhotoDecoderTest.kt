package app.ottermsg.desktop.platform

import app.ottermsg.core.data.media.PhotoReaders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.util.zip.CRC32

class PhotoDecoderTest {
    /** A PNG whose header claims [w]×[h] with no real pixel data. */
    private fun pngHeader(w: Int, h: Int): ByteArray {
        fun chunk(type: String, data: ByteArray): ByteArray {
            val td = type.toByteArray() + data
            val crc = CRC32().apply { update(td) }.value.toInt()
            return ByteBuffer.allocate(4).putInt(data.size).array() + td + ByteBuffer.allocate(4).putInt(crc).array()
        }
        val ihdr = ByteBuffer.allocate(13).putInt(w).putInt(h).put(8).put(2).put(0).put(0).put(0).array()
        return byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10) +
            chunk("IHDR", ihdr) + chunk("IDAT", ByteArray(16)) + chunk("IEND", ByteArray(0))
    }

    @Test fun subsampledToAboutTheShownSize() {
        val img = PhotoDecoder.decode(TestImages.jpeg(2000, 1000), 400)!!
        assertEquals(500, img.width) // sample 4, as the phone's sampleFor
        assertEquals(250, img.height)
        val small = PhotoDecoder.decode(TestImages.jpeg(300, 200), 400)!!
        assertEquals(300, small.width)
    }

    @Test fun hugeOrSizelessHeadersAreRefused() {
        assertNull(PhotoDecoder.decode(pngHeader(20_000, 20_000), 400)) // 400 MP: never decoded (C21)
        assertNull(PhotoDecoder.decode(pngHeader(0, 100), 400))
        assertNull(PhotoDecoder.decode(byteArrayOf(1, 2, 3, 4), 400))
        assertNull(PhotoDecoder.decode(TestImages.jpeg(64, 64).copyOf(40), 400)) // truncated
    }

    @Test fun neverAbove4096() {
        val img = PhotoDecoder.decode(TestImages.jpeg(9000, 100), 10_000)!!
        assertTrue(img.width <= PhotoReaders.MAX_DECODED_EDGE)
    }

    @Test fun thumbBoundedLikeAPhoto() {
        assertNotNull(PhotoDecoder.thumb(TestImages.jpeg(64, 48)))
        assertNull(PhotoDecoder.thumb(null))
        assertTrue(PhotoDecoder.thumb(TestImages.jpeg(1024, 1024))!!.width <= 2 * PhotoReaders.THUMB_MAX_PX)
    }

    @Test fun lruDropsTheOldestOverItsBudget() {
        val lru = ImageLru<String, ByteArray>(10) { it.size.toLong() }
        lru.put("a", ByteArray(4)); lru.put("b", ByteArray(4))
        lru["a"] // a is now the newest
        lru.put("c", ByteArray(4))
        assertNull(lru["b"]); assertNotNull(lru["a"]); assertNotNull(lru["c"])
    }
}
