package app.ottermsg.desktop.platform

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import javax.imageio.ImageIO

/** Test images made in code, and hand-made EXIF (a tiny big-endian TIFF writer). */
object TestImages {
    fun image(w: Int, h: Int, type: Int = BufferedImage.TYPE_INT_RGB): BufferedImage = BufferedImage(w, h, type).apply {
        for (y in 0 until h) for (x in 0 until w) setRGB(x, y, (0xFF shl 24) or ((x * 255 / w) shl 16) or ((y * 255 / h) shl 8) or 0x40)
    }

    fun encode(img: BufferedImage, format: String): ByteArray =
        ByteArrayOutputStream().also { check(ImageIO.write(img, format, it)) }.toByteArray()

    fun jpeg(w: Int, h: Int) = encode(image(w, h), "jpeg")

    /** One IFD entry: a tag, a TIFF type (2 ASCII, 3 SHORT, 4 LONG, 5 RATIONAL) and its raw big-endian value bytes. */
    class Entry(val tag: Int, val type: Int, val count: Int, val value: ByteArray)

    fun ascii(tag: Int, s: String) = (s + "\u0000").toByteArray(Charsets.US_ASCII).let { Entry(tag, 2, it.size, it) }
    fun short(tag: Int, v: Int) = Entry(tag, 3, 1, byteArrayOf((v shr 8).toByte(), v.toByte()))
    fun rationals(tag: Int, vararg v: Int) =
        Entry(tag, 5, v.size, ByteBuffer.allocate(8 * v.size).apply { v.forEach { putInt(it); putInt(1) } }.array())

    /** An APP1 Exif segment: IFD0 [ifd0] plus, when [gps] isn't empty, a GPS IFD pointed to from IFD0. */
    fun exifApp1(ifd0: List<Entry>, gps: List<Entry> = emptyList()): ByteArray {
        val t = ByteBuffer.allocate(4096)
        t.put("MM".toByteArray()).putShort(42).putInt(8)
        val first = (if (gps.isEmpty()) ifd0 else ifd0 + Entry(0x8825, 4, 1, ByteArray(4))).sortedBy { it.tag }
        val slots = writeIfd(t, 8, first)
        if (gps.isNotEmpty()) {
            val gpsAt = t.position()
            writeIfd(t, gpsAt, gps.sortedBy { it.tag })
            t.putInt(slots.getValue(0x8825), gpsAt)
        }
        val seg = "Exif\u0000\u0000".toByteArray(Charsets.US_ASCII) + t.array().copyOf(t.position())
        return byteArrayOf(0xFF.toByte(), 0xE1.toByte(), ((seg.size + 2) shr 8).toByte(), (seg.size + 2).toByte()) + seg
    }

    private fun pad(b: ByteArray) = if (b.size % 2 == 1) b + 0 else b

    /** Writes an IFD at [at] with its out-of-line values after it; leaves the position at the end. Returns tag → value-field offset. */
    private fun writeIfd(t: ByteBuffer, at: Int, entries: List<Entry>): Map<Int, Int> {
        var data = at + 2 + 12 * entries.size + 4
        val slots = mutableMapOf<Int, Int>()
        t.position(at); t.putShort(entries.size.toShort())
        val blobs = mutableListOf<Pair<Int, ByteArray>>()
        for (e in entries) {
            t.putShort(e.tag.toShort()).putShort(e.type.toShort()).putInt(e.count)
            slots[e.tag] = t.position()
            if (e.value.size <= 4) t.put(e.value.copyOf(4)) else { t.putInt(data); blobs += data to pad(e.value); data += pad(e.value).size }
        }
        t.putInt(0)
        blobs.forEach { (o, b) -> t.position(o); t.put(b) }
        t.position(data)
        return slots
    }

    /** Inserts [segment] right after SOI and a leading APP0 (as a camera writes EXIF). */
    fun insertAfterApp0(jpeg: ByteArray, segment: ByteArray): ByteArray {
        var at = 2
        if ((jpeg[2].toInt() and 0xFF) == 0xFF && (jpeg[3].toInt() and 0xFF) == 0xE0)
            at = 4 + (((jpeg[4].toInt() and 0xFF) shl 8) or (jpeg[5].toInt() and 0xFF))
        return jpeg.copyOfRange(0, at) + segment + jpeg.copyOfRange(at, jpeg.size)
    }

    /** The marker bytes of the segments before SOS. */
    fun markers(jpeg: ByteArray): List<Int> {
        val out = mutableListOf<Int>(); var i = 2
        while (i + 4 <= jpeg.size) {
            val m = jpeg[i + 1].toInt() and 0xFF; out += m
            if (m == 0xDA) break
            i += 2 + (((jpeg[i + 2].toInt() and 0xFF) shl 8) or (jpeg[i + 3].toInt() and 0xFF))
        }
        return out
    }

    /** Adds a PNG chunk right after IHDR. */
    fun pngWithChunk(png: ByteArray, type: String, data: ByteArray): ByteArray {
        val at = 8 + 4 + 4 + 13 + 4
        val td = type.toByteArray(Charsets.US_ASCII) + data
        val crc = CRC32().apply { update(td) }.value.toInt()
        val chunk = ByteBuffer.allocate(12 + data.size).putInt(data.size).put(td).putInt(crc).array()
        return png.copyOfRange(0, at) + chunk + png.copyOfRange(at, png.size)
    }

    fun contains(hay: ByteArray, needle: String): Boolean {
        val n = needle.toByteArray(Charsets.US_ASCII)
        return (0..hay.size - n.size).any { i -> n.indices.all { hay[i + it] == n[it] } }
    }

    /** A 1×1 lossless WebP (VP8X + VP8L) with `EXIF` and `XMP ` chunks holding [exif] and [xmp]. */
    fun webpWithMetadata(exif: String, xmp: String): ByteArray {
        val simple = java.util.Base64.getDecoder().decode("UklGRhoAAABXRUJQVlA4TA0AAAAvAAAAEAcQERGIiP4HAA==")
        val vp8l = simple.copyOfRange(12, simple.size)
        fun chunk(type: String, data: ByteArray): ByteArray {
            val b = ByteBuffer.allocate(8 + data.size + data.size % 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            b.put(type.toByteArray(Charsets.US_ASCII)).putInt(data.size).put(data)
            return b.array()
        }
        val vp8x = chunk("VP8X", byteArrayOf(0x0C, 0, 0, 0, 0, 0, 0, 0, 0, 0)) // EXIF + XMP flags, canvas 1×1
        val body = "WEBP".toByteArray(Charsets.US_ASCII) + vp8x + vp8l +
            chunk("EXIF", ("MM\u0000*" + exif).toByteArray(Charsets.US_ASCII)) + chunk("XMP ", xmp.toByteArray(Charsets.US_ASCII))
        return "RIFF".toByteArray(Charsets.US_ASCII) +
            ByteBuffer.allocate(4).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(body.size).array() + body
    }

    /** [jpeg] with its SOF0 height set to [h] (0: a zero-sided frame). */
    fun withSofHeight(jpeg: ByteArray, h: Int): ByteArray {
        val c = jpeg.copyOf()
        val i = (2 until c.size - 1).first { c[it] == 0xFF.toByte() && c[it + 1] == 0xC0.toByte() }
        c[i + 5] = (h shr 8).toByte(); c[i + 6] = h.toByte()
        return c
    }
}
