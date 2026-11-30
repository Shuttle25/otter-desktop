package app.ottermsg.desktop.platform

import app.ottermsg.core.data.media.NRect
import app.ottermsg.core.data.media.PhotoEdit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.File
import kotlin.math.abs

/** D159: the editor's picture — the oriented preview decode and the edit applied to it on screen. */
class EditedImagesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val RED = 0xE02020; private val GREEN = 0x20C020; private val BLUE = 0x2020E0; private val YELLOW = 0xE0E020

    private fun quadrants(w: Int = 400, h: Int = 200) = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).apply {
        for (y in 0 until h) for (x in 0 until w)
            setRGB(x, y, if (y < h / 2) (if (x < w / 2) RED else GREEN) else (if (x < w / 2) BLUE else YELLOW))
    }

    private fun near(a: Int, b: Int) = (0..2).all { abs((a shr (it * 8) and 0xFF) - (b shr (it * 8) and 0xFF)) < 48 }

    private fun assertQuadrants(img: BufferedImage, tl: Int, tr: Int, bl: Int, br: Int) {
        val pts = listOf(img.width / 4 to img.height / 4, img.width * 3 / 4 to img.height / 4,
            img.width / 4 to img.height * 3 / 4, img.width * 3 / 4 to img.height * 3 / 4)
        listOf(tl, tr, bl, br).zip(pts).forEachIndexed { i, (want, p) ->
            val got = img.getRGB(p.first, p.second) and 0xFFFFFF
            assertTrue("quadrant $i: want ${Integer.toHexString(want)} got ${Integer.toHexString(got)}", near(got, want))
        }
    }

    @Test fun identityIsTheSameImage() {
        val q = quadrants()
        assertSame(q, EditedImages.turned(q, PhotoEdit()))
        assertSame(q, EditedImages.edited(q, PhotoEdit()))
    }

    @Test fun oneCcwTurn() {
        val t = EditedImages.turned(quadrants(), PhotoEdit(rotation = 1))
        assertEquals(200, t.width); assertEquals(400, t.height)
        assertQuadrants(t, GREEN, YELLOW, RED, BLUE)
    }

    @Test fun mirror() {
        assertQuadrants(EditedImages.turned(quadrants(), PhotoEdit(flipH = true)), GREEN, RED, YELLOW, BLUE)
    }

    @Test fun turnThenMirrorAsAndroid() {
        // postRotate(-90) then postScale(-1, 1): the turned picture mirrored
        assertQuadrants(EditedImages.turned(quadrants(), PhotoEdit(rotation = 1, flipH = true)), YELLOW, GREEN, BLUE, RED)
    }

    @Test fun cropIsInTheTurnedPicture() {
        val left = EditedImages.edited(quadrants(), PhotoEdit(crop = NRect(0f, 0f, 0.5f, 1f)))
        assertEquals(200, left.width); assertEquals(200, left.height)
        assertQuadrants(left, RED, RED, BLUE, BLUE)
        val top = EditedImages.edited(quadrants(), PhotoEdit(rotation = 1, crop = NRect(0f, 0f, 1f, 0.5f)))
        assertEquals(200, top.width); assertEquals(200, top.height)
        assertQuadrants(top, GREEN, YELLOW, GREEN, YELLOW)
    }

    @Test fun transparencyIsKeptWhenTurning() {
        val a = BufferedImage(4, 2, BufferedImage.TYPE_INT_ARGB)
        assertEquals(0, EditedImages.turned(a, PhotoEdit(rotation = 1)).getRGB(0, 0) ushr 24)
    }

    private fun file(img: BufferedImage, orientation: Int? = null): File {
        var bytes = TestImages.encode(img, "jpeg")
        if (orientation != null) bytes = TestImages.insertAfterApp0(bytes, TestImages.exifApp1(listOf(TestImages.short(0x0112, orientation))))
        return tmp.newFile().apply { writeBytes(bytes) }
    }

    @Test fun orientedPreviewAppliesExif() {
        val o = PhotoDecoder.decodeOriented(file(quadrants(), orientation = 6))!!
        assertEquals(200, o.fullWidth); assertEquals(400, o.fullHeight)
        assertEquals(200, o.image.width); assertEquals(400, o.image.height)
        assertQuadrants(o.image, BLUE, RED, YELLOW, GREEN) // 90° clockwise
    }

    @Test fun orientedPreviewIsSubsampledButKnowsTheFullSize() {
        val o = PhotoDecoder.decodeOriented(file(quadrants(5000, 100)))!!
        assertEquals(5000, o.fullWidth); assertEquals(100, o.fullHeight)
        assertEquals(2048, o.image.width) // sample 2 gives 2500, then scaled to the 2048 long edge
        assertEquals(41, o.image.height)
    }

    @Test fun orientedPreviewIsScaledAfterTheTurn() {
        val o = PhotoDecoder.decodeOriented(file(quadrants(3000, 1000), orientation = 6))!!
        assertEquals(1000, o.fullWidth); assertEquals(3000, o.fullHeight)
        assertEquals(2048, o.image.height); assertEquals(683, o.image.width)
        assertQuadrants(o.image, BLUE, RED, YELLOW, GREEN)
    }

    @Test fun everyTurnAndMirrorMatchesThePixelMaths() {
        val w = 5; val h = 3
        val src = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).apply { for (y in 0 until h) for (x in 0 until w) setRGB(x, y, y * w + x) }
        for (turns in 0..3) for (flip in listOf(false, true)) {
            val t = EditedImages.turned(src, PhotoEdit(rotation = turns, flipH = flip))
            val odd = turns % 2 == 1
            assertEquals(if (odd) h else w, t.width); assertEquals(if (odd) w else h, t.height)
            for (y in 0 until h) for (x in 0 until w) {
                // counter-clockwise quarter turns, then a left-right mirror
                var px = x; var py = y; var cw = w; var ch = h
                repeat(turns) { val nx = py; val ny = cw - 1 - px; px = nx; py = ny; val tmp = cw; cw = ch; ch = tmp }
                if (flip) px = cw - 1 - px
                assertEquals("turns=$turns flip=$flip ($x,$y)", y * w + x, t.getRGB(px, py) and 0xFFFFFF)
            }
        }
        assertEquals(0, src.getRGB(0, 0) and 0xFFFFFF) // the source is never changed
    }

    @Test fun unreadableFileHasNoPreview() {
        assertNull(PhotoDecoder.decodeOriented(tmp.newFile().apply { writeText("not a photo") }))
    }
}
