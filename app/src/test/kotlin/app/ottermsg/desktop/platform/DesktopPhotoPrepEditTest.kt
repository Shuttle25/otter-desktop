package app.ottermsg.desktop.platform

import app.ottermsg.core.data.media.NRect
import app.ottermsg.core.data.media.PhotoEdit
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
import kotlin.math.abs

/** D159: the editor's crop, quarter turns and mirror rendered at full resolution by [DesktopPhotoPrep]. */
class DesktopPhotoPrepEditTest {
    @get:Rule val tmp = TemporaryFolder()
    private val prep = DesktopPhotoPrep()

    private val RED = 0xE02020; private val GREEN = 0x20C020; private val BLUE = 0x2020E0; private val YELLOW = 0xE0E020

    /** w×h with quadrants: top-left red, top-right green, bottom-left blue, bottom-right yellow. */
    private fun quadrants(w: Int = 400, h: Int = 200) = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).apply {
        for (y in 0 until h) for (x in 0 until w)
            setRGB(x, y, if (y < h / 2) (if (x < w / 2) RED else GREEN) else (if (x < w / 2) BLUE else YELLOW))
    }

    private fun file(img: BufferedImage, orientation: Int? = null, name: String = "q.jpg"): File {
        var bytes = TestImages.encode(img, "jpeg")
        if (orientation != null) bytes = TestImages.insertAfterApp0(bytes, TestImages.exifApp1(listOf(TestImages.short(0x0112, orientation))))
        return File(tmp.root, name).apply { writeBytes(bytes) }
    }

    private fun decode(p: PhotoPrep.Prepared) = ImageIO.read(p.jpeg.inputStream())

    private fun near(a: Int, b: Int) = (0..2).all { abs((a shr (it * 8) and 0xFF) - (b shr (it * 8) and 0xFF)) < 48 }

    /** Colours at the quadrant centres: top-left, top-right, bottom-left, bottom-right. */
    private fun assertQuadrants(img: BufferedImage, tl: Int, tr: Int, bl: Int, br: Int) {
        val pts = listOf(img.width / 4 to img.height / 4, img.width * 3 / 4 to img.height / 4,
            img.width / 4 to img.height * 3 / 4, img.width * 3 / 4 to img.height * 3 / 4)
        listOf(tl, tr, bl, br).zip(pts).forEachIndexed { i, (want, p) ->
            val got = img.getRGB(p.first, p.second) and 0xFFFFFF
            assertTrue("quadrant $i: want ${Integer.toHexString(want)} got ${Integer.toHexString(got)}", near(got, want))
        }
    }

    private fun edit(rotation: Int = 0, flipH: Boolean = false, crop: NRect = NRect.FULL) = PhotoEdit(rotation, flipH, crop)

    @Test fun identityEditMatchesPlainPrepare() {
        val f = file(TestImages.image(4000, 3000))
        val plain = prep.prepare(f, PhotoPrep.MAX_EDGE)
        val edited = prep.prepare(f, PhotoPrep.MAX_EDGE, edit(), PhotoPrep.QUALITY)
        assertEquals(plain.width, edited.width); assertEquals(plain.height, edited.height)
        val nul = prep.prepare(f, PhotoPrep.MAX_EDGE, null, PhotoPrep.QUALITY)
        assertEquals(plain.width, nul.width); assertEquals(plain.height, nul.height)
    }

    @Test fun cropKeepsTheLeftHalf() {
        val p = prep.prepare(file(quadrants()), 4096, edit(crop = NRect(0f, 0f, .5f, 1f)), 95)
        assertEquals(200, p.width); assertEquals(200, p.height)
        val img = decode(p)
        assertEquals(200, img.width); assertEquals(200, img.height)
        assertQuadrants(img, RED, RED, BLUE, BLUE)
    }

    @Test fun oneCcwTurn() {
        val p = prep.prepare(file(quadrants()), 4096, edit(rotation = 1), 95)
        assertEquals(200, p.width); assertEquals(400, p.height)
        assertQuadrants(decode(p), GREEN, YELLOW, RED, BLUE)
    }

    @Test fun mirrorSwapsLeftAndRight() {
        val p = prep.prepare(file(quadrants()), 4096, edit(flipH = true), 95)
        assertEquals(400, p.width); assertEquals(200, p.height)
        assertQuadrants(decode(p), GREEN, RED, YELLOW, BLUE)
    }

    @Test fun exif6EditsApplyToTheOrientedPicture() {
        // orientation 6 = 90° clockwise: shown as TL blue, TR red, BL yellow, BR green (200×400)
        val f = file(quadrants(), orientation = 6)
        val plain = decode(prep.prepare(f, 4096))
        assertQuadrants(plain, BLUE, RED, YELLOW, GREEN)
        val top = prep.prepare(f, 4096, edit(crop = NRect(0f, 0f, 1f, .5f)), 95)
        assertEquals(200, top.width); assertEquals(200, top.height)
        assertQuadrants(decode(top), BLUE, RED, BLUE, RED)
        val turned = prep.prepare(f, 4096, edit(rotation = 1), 95) // one CCW turn undoes the EXIF turn
        assertEquals(400, turned.width); assertEquals(200, turned.height)
        assertQuadrants(decode(turned), RED, GREEN, BLUE, YELLOW)
        val mirrored = prep.prepare(f, 4096, edit(flipH = true), 95)
        assertEquals(200, mirrored.width); assertEquals(400, mirrored.height)
        assertQuadrants(decode(mirrored), RED, BLUE, GREEN, YELLOW)
    }

    // --- an independent reference: orient, turn, mirror and crop the in-memory picture pixel by pixel ---

    private fun cw(b: BufferedImage) = BufferedImage(b.height, b.width, BufferedImage.TYPE_INT_RGB).also { d ->
        for (y in 0 until b.height) for (x in 0 until b.width) d.setRGB(b.height - 1 - y, x, b.getRGB(x, y))
    }
    private fun ccw(b: BufferedImage) = cw(cw(cw(b)))
    private fun mirror(b: BufferedImage) = BufferedImage(b.width, b.height, BufferedImage.TYPE_INT_RGB).also { d ->
        for (y in 0 until b.height) for (x in 0 until b.width) d.setRGB(b.width - 1 - x, y, b.getRGB(x, y))
    }

    private fun reference(src: BufferedImage, orientation: Int?, e: PhotoEdit): BufferedImage {
        var b = src
        repeat(ImageFiles.rotationDegrees(orientation) / 90) { b = cw(b) }
        repeat(e.rotation) { b = ccw(b) }
        if (e.flipH) b = mirror(b)
        val l = (e.crop.left * b.width).toInt(); val t = (e.crop.top * b.height).toInt()
        val r = (e.crop.right * b.width).toInt(); val bt = (e.crop.bottom * b.height).toInt()
        return b.getSubimage(l, t, r - l, bt - t)
    }

    @Test fun everyTurnMirrorAndOrientationMatchesTheReference() {
        val src = quadrants()
        val crop = NRect(.1f, .2f, .7f, .9f)
        for (o in listOf(1, 6, 3, 8)) {
            val f = file(src, o, "o$o.jpg")
            for (rot in 0..3) for (flip in listOf(false, true)) {
                val e = edit(rot, flip, crop)
                val want = reference(src, o, e)
                val got = decode(prep.prepare(f, 4096, e, 95))
                val what = "o=$o rot=$rot flip=$flip"
                assertTrue("$what size ${got.width}×${got.height} vs ${want.width}×${want.height}",
                    abs(got.width - want.width) <= 1 && abs(got.height - want.height) <= 1)
                for (fy in 1..9) for (fx in 1..9) {
                    val wx = want.width * fx / 10; val wy = want.height * fy / 10
                    val c = want.getRGB(wx, wy)
                    val uniform = (-8..8).all { dy -> (-8..8).all { dx ->
                        val x = wx + dx; val y = wy + dy
                        x !in 0 until want.width || y !in 0 until want.height || want.getRGB(x, y) == c } }
                    if (!uniform) continue
                    val g = got.getRGB(got.width * fx / 10, got.height * fy / 10)
                    assertTrue("$what at $fx,$fy: want ${Integer.toHexString(c)} got ${Integer.toHexString(g)}", near(g, c))
                }
            }
        }
    }

    @Test fun originalEditEdgeAndQualityAreHonoured() {
        val f = file(TestImages.image(5000, 3000))
        val e = edit(rotation = 1)
        val hi = prep.prepare(f, PhotoPrep.ORIGINAL_EDIT_EDGE, e, PhotoPrep.ORIGINAL_EDIT_QUALITY)
        assertEquals(2458, hi.width); assertEquals(4096, hi.height)
        val img = decode(hi)
        assertEquals(2458, img.width); assertEquals(4096, img.height)
        val lo = prep.prepare(f, PhotoPrep.ORIGINAL_EDIT_EDGE, e, 50)
        assertTrue("q95 ${hi.jpeg.size} vs q50 ${lo.jpeg.size}", hi.jpeg.size > lo.jpeg.size)
        val small = prep.prepare(f, PhotoPrep.MAX_EDGE, e, PhotoPrep.QUALITY)
        assertEquals(1536, small.width); assertEquals(2560, small.height)
        assertTrue(small.thumb.size <= PhotoPrep.THUMB_MAX)
    }

    @Test fun editedOutputHasNoMetadata() {
        val src = TestImages.insertAfterApp0(TestImages.jpeg(400, 200), TestImages.exifApp1(
            listOf(TestImages.short(0x0112, 6), TestImages.ascii(0x010F, "SecretMake")),
            listOf(TestImages.ascii(0x0001, "N"), TestImages.rationals(0x0002, 55, 45, 1))))
        val p = prep.prepare(File(tmp.root, "m.jpg").apply { writeBytes(src) }, 4096, edit(1, true, NRect(.1f, .1f, .9f, .8f)), 95)
        val m = TestImages.markers(p.jpeg)
        assertFalse("APP1 in $m", 0xE1 in m)
        assertTrue(m.none { it in 0xE2..0xEF || it == 0xFE })
        assertFalse(TestImages.contains(p.jpeg, "SecretMake"))
        assertFalse(0xE1 in TestImages.markers(p.thumb))
    }

    @Test fun pngWithAlphaIsFlattenedWhenEdited() {
        val img = BufferedImage(300, 200, BufferedImage.TYPE_INT_ARGB)
        for (x in 0 until 150) for (y in 0 until 200) img.setRGB(x, y, 0xFF0000FF.toInt())
        val f = File(tmp.root, "a.png").apply { writeBytes(TestImages.encode(img, "png")) }
        val out = decode(prep.prepare(f, 4096, edit(flipH = true), 95))
        assertTrue(near(out.getRGB(50, 100) and 0xFFFFFF, 0xFFFFFF)) // transparent right half, now on the left, white
        assertTrue(near(out.getRGB(250, 100) and 0xFFFFFF, 0x0000FF))
    }

    @Test(expected = PhotoPrep.Unreadable::class) fun garbageWithEditIsUnreadable() {
        prep.prepare(File(tmp.root, "g.jpg").apply { writeBytes(ByteArray(500) { it.toByte() }) }, 4096, edit(rotation = 1), 95)
    }
}
