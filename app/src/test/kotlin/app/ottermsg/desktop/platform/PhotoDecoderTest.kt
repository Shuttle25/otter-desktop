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

    /** [head] then [tail] zero bytes, counting what was read. */
    private class Counting(head: ByteArray, tail: Long) : java.io.InputStream() {
        private val h = head.inputStream(); private var left = tail; var read = 0L
        override fun read(): Int = (h.read().takeIf { it >= 0 } ?: if (left-- > 0) 0 else -1).also { if (it >= 0) read++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = h.read(b, off, len)
            if (n > 0) { read += n; return n }
            if (left <= 0) return -1
            val m = minOf(len.toLong(), left).toInt(); java.util.Arrays.fill(b, off, off + m, 0); left -= m; read += m; return m
        }
    }

    @Test fun streamDecodeReadsTheHeaderFirstAndRefusesHugeSourcesWithoutReadingThem() {
        val streams = mutableListOf<Counting>()
        val huge = pngHeader(20_000, 20_000).copyOf(33) // signature + IHDR
        assertNull(PhotoDecoder.decode({ Counting(huge, 100L shl 20).also { streams += it } }, 400))
        assertEquals(1, streams.size) // never opened a second time to decode
        assertTrue(streams.single().read < 1L shl 20) // and the 100 MB behind the header were not read
    }

    @Test fun streamDecodeSubsamples() {
        val jpeg = TestImages.jpeg(2000, 1000)
        var opens = 0
        val img = PhotoDecoder.decode({ opens++; jpeg.inputStream() }, 400)!!
        assertEquals(500, img.width)
        assertEquals(2, opens) // bounds, then the subsampled decode
        assertNull(PhotoDecoder.decode({ null }, 400))
    }
}
