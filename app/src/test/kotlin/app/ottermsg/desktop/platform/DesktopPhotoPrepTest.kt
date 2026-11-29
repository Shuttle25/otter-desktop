package app.ottermsg.desktop.platform

import app.ottermsg.core.data.media.PhotoPrep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

class DesktopPhotoPrepTest {
    @get:Rule val tmp = TemporaryFolder()
    private val prep = DesktopPhotoPrep()

    private fun file(bytes: ByteArray, name: String = "p.jpg") = File(tmp.root, name).apply { writeBytes(bytes) }
    private fun rotated6(w: Int, h: Int) =
        TestImages.insertAfterApp0(TestImages.jpeg(w, h), TestImages.exifApp1(listOf(TestImages.short(0x0112, 6))))

    @Test fun bigPhotoIsScaledToMaxEdge() {
        val p = prep.prepare(file(TestImages.jpeg(4000, 3000)))
        assertEquals(2560, p.width); assertEquals(1920, p.height)
        val img = ImageIO.read(p.jpeg.inputStream())
        assertEquals(2560, img.width); assertEquals(1920, img.height)
        assertTrue(p.thumb.size <= PhotoPrep.THUMB_MAX)
    }

    @Test fun smallPhotoIsNeverUpscaled() {
        val p = prep.prepare(file(TestImages.jpeg(300, 200)))
        assertEquals(300, p.width); assertEquals(200, p.height)
    }

    @Test fun orientationIsApplied() {
        val p = prep.prepare(file(rotated6(400, 200)))
        assertEquals(200, p.width); assertEquals(400, p.height)
        val img = ImageIO.read(p.jpeg.inputStream())
        assertEquals(200, img.width); assertEquals(400, img.height)
        val t = ImageIO.read(p.thumb.inputStream())
        assertEquals(32, t.width); assertEquals(64, t.height)
    }

    @Test fun outputHasNoMetadataSegments() {
        val src = TestImages.insertAfterApp0(TestImages.jpeg(400, 200), TestImages.exifApp1(
            listOf(TestImages.short(0x0112, 6), TestImages.ascii(0x010F, "SecretMake")),
            listOf(TestImages.ascii(0x0001, "N"), TestImages.rationals(0x0002, 55, 45, 1))))
        val p = prep.prepare(file(src))
        val m = TestImages.markers(p.jpeg)
        assertFalse("APP1 in $m", 0xE1 in m)
        assertTrue(m.none { it in 0xE2..0xEF || it == 0xFE })
        assertFalse(TestImages.contains(p.jpeg, "SecretMake"))
        assertFalse(0xE1 in TestImages.markers(p.thumb))
    }

    @Test fun thumbStaysUnderLimitForNoisyPhoto() {
        val r = java.util.Random(1)
        val img = BufferedImage(1000, 800, BufferedImage.TYPE_INT_RGB).apply {
            for (y in 0 until height) for (x in 0 until width) setRGB(x, y, r.nextInt())
        }
        val p = prep.prepare(file(TestImages.encode(img, "jpeg")))
        assertTrue(p.thumb.size <= PhotoPrep.THUMB_MAX)
        assertTrue(ImageIO.read(p.thumb.inputStream()).width in setOf(64, 32))
    }

    @Test fun pngWithAlphaIsFlattenedOnWhite() {
        val img = BufferedImage(300, 200, BufferedImage.TYPE_INT_ARGB) // fully transparent
        for (x in 0 until 150) for (y in 0 until 200) img.setRGB(x, y, 0xFF0000FF.toInt())
        val p = prep.prepare(file(TestImages.encode(img, "png"), "a.png"))
        assertEquals(300, p.width); assertEquals(200, p.height)
        val out = ImageIO.read(p.jpeg.inputStream())
        val right = out.getRGB(250, 100)
        assertTrue(Integer.toHexString(right), (right shr 16 and 0xFF) > 240 && (right shr 8 and 0xFF) > 240 && (right and 0xFF) > 240)
        val left = out.getRGB(50, 100)
        assertTrue(Integer.toHexString(left), (left and 0xFF) > 200 && (left shr 16 and 0xFF) < 40)
    }

    @Test fun webpIsReadable() {
        // TwelveMonkeys reads WebP (no writer): a lossless 1×1 WebP made by hand
        val webp = java.util.Base64.getDecoder().decode("UklGRhoAAABXRUJQVlA4TA0AAAAvAAAAEAcQERGIiP4HAA==")
        val p = prep.prepare(file(webp, "w.webp"))
        assertEquals(1, p.width); assertEquals(1, p.height)
    }

    @Test(expected = PhotoPrep.Unreadable::class) fun garbageIsUnreadable() { prep.prepare(file(ByteArray(500) { it.toByte() }, "g.jpg")) }

    @Test(expected = PhotoPrep.Unreadable::class) fun garbageThumbIsUnreadable() { prep.thumb(file(ByteArray(10), "g.jpg")) }

    @Test fun thumbGivesOrientedSize() {
        val t = prep.thumb(file(rotated6(4000, 3000)))
        assertEquals(3000, t.width); assertEquals(4000, t.height)
        assertTrue(t.thumb.size <= PhotoPrep.THUMB_MAX)
        val img = ImageIO.read(t.thumb.inputStream())
        assertEquals(48, img.width); assertEquals(64, img.height)
    }
}
