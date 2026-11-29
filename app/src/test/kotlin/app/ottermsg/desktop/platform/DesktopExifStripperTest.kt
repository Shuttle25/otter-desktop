package app.ottermsg.desktop.platform

import app.ottermsg.core.data.media.ExifStripper.Result
import com.drew.imaging.ImageMetadataReader
import com.drew.metadata.exif.ExifIFD0Directory
import com.drew.metadata.exif.GpsDirectory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import javax.imageio.ImageIO

class DesktopExifStripperTest {
    @get:Rule val tmp = TemporaryFolder()
    private val s = DesktopExifStripper

    private fun file(bytes: ByteArray, name: String) = File(tmp.root, name).apply { writeBytes(bytes) }
    private fun pixels(f: File) = ImageIO.read(f).let { it.getRGB(0, 0, it.width, it.height, null, 0, it.width) }

    private fun cameraJpeg(orientation: Int?) = TestImages.insertAfterApp0(TestImages.jpeg(120, 80), TestImages.exifApp1(
        listOfNotNull(TestImages.ascii(0x010F, "SecretMake"), TestImages.ascii(0x0110, "SecretModel"),
            orientation?.let { TestImages.short(0x0112, it) }),
        listOf(TestImages.ascii(0x0001, "N"), TestImages.rationals(0x0002, 55, 45, 1))))

    @Test fun jpegLosesGpsAndCameraKeepsOrientationAndPixels() {
        val f = file(cameraJpeg(6), "c.jpg")
        assertTrue(ImageMetadataReader.readMetadata(f).getFirstDirectoryOfType(GpsDirectory::class.java) != null) // the fixture works
        val before = pixels(f)
        assertEquals("image/jpeg", s.mimeOf(f))
        assertEquals(Result.Stripped, s.strip(f, "image/jpeg"))
        val bytes = f.readBytes()
        assertFalse(TestImages.contains(bytes, "SecretMake")); assertFalse(TestImages.contains(bytes, "SecretModel"))
        val meta = ImageMetadataReader.readMetadata(f)
        assertNull(meta.getFirstDirectoryOfType(GpsDirectory::class.java))
        val ifd0 = meta.getFirstDirectoryOfType(ExifIFD0Directory::class.java)
        assertEquals(6, ifd0.getInt(ExifIFD0Directory.TAG_ORIENTATION))
        assertEquals(1, ifd0.tagCount)
        assertArrayEquals(before, pixels(f))
        assertEquals(listOf("c.jpg"), tmp.root.list()!!.toList())
        val m = TestImages.markers(bytes)
        assertEquals(0xE1, m[m.indexOf(0xE0).let { if (it < 0) 0 else it + 1 }]) // APP1 right after SOI / APP0
    }

    @Test fun jpegWithoutOrientationGetsNoExif() {
        val f = file(cameraJpeg(null), "c.jpg")
        assertEquals(Result.Stripped, s.strip(f, "image/jpeg"))
        assertFalse(0xE1 in TestImages.markers(f.readBytes()))
        assertFalse(TestImages.contains(f.readBytes(), "Exif"))
    }

    @Test fun jpegWithOrientationOneGetsNoExif() {
        val f = file(cameraJpeg(1), "c.jpg")
        assertEquals(Result.Stripped, s.strip(f, "image/jpeg"))
        assertFalse(0xE1 in TestImages.markers(f.readBytes()))
    }

    @Test fun pngLosesText() {
        val png = TestImages.pngWithChunk(TestImages.encode(TestImages.image(40, 30), "png"), "tEXt",
            "Comment\u0000SecretWhere".toByteArray(Charsets.ISO_8859_1))
        val f = file(png, "p.png")
        val before = pixels(f)
        assertEquals("image/png", s.mimeOf(f))
        assertEquals(Result.Stripped, s.strip(f, "image/png"))
        assertFalse(TestImages.contains(f.readBytes(), "SecretWhere"))
        assertFalse(TestImages.contains(f.readBytes(), "tEXt"))
        assertArrayEquals(before, pixels(f))
    }

    @Test fun bmpIsUnsupported() {
        val bmp = TestImages.encode(TestImages.image(20, 20), "bmp")
        val f = file(bmp, "b.bmp")
        assertEquals("image/bmp", s.mimeOf(f))
        assertEquals(Result.Unsupported, s.strip(f, "image/bmp"))
        assertArrayEquals(bmp, f.readBytes())
    }

    @Test fun malformedJpegIsUnsupportedAndUntouched() {
        val bad = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte(), 0x00, 0x40, 1, 2, 3, 4, 5)
        val f = file(bad, "bad.jpg")
        assertEquals(Result.Unsupported, s.strip(f, "image/jpeg"))
        assertArrayEquals(bad, f.readBytes())
        assertEquals(listOf("bad.jpg"), tmp.root.list()!!.toList())
    }

    @Test fun mimeOfNonImageIsNull() {
        assertNull(s.mimeOf(file("hello world".toByteArray(), "a.jpg")))
        assertNull(s.mimeOf(file(ByteArray(0), "e.png")))
    }
}
