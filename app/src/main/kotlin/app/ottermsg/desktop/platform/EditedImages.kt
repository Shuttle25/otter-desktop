package app.ottermsg.desktop.platform

import app.ottermsg.core.data.media.PhotoEdit
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * D159: lossless quarter turns and mirrors of a decoded picture, and a [PhotoEdit] applied to one — the phone's
 * EditedBitmap. [DesktopPhotoPrep] renders the full-resolution file with them; the photo sheet and the editor show the
 * edit on the oriented preview.
 */
internal object EditedImages {
    /** Clockwise rotation by 0/90/180/270 degrees; keeps transparency when [b] has it. */
    fun rotate(b: BufferedImage, degrees: Int): BufferedImage {
        if (degrees == 0) return b
        val w = b.width; val h = b.height
        val turned = degrees != 180
        val dw = if (turned) h else w; val dh = if (turned) w else h
        val out = BufferedImage(dw, dh, typeOf(b))
        val dst = out.pixels() ?: IntArray(w * h)
        val row = IntArray(w)
        for (y in 0 until h) {
            b.getRGB(0, y, w, 1, row, 0, w) // one source row at a time: no second whole-picture copy
            when (degrees) {
                90 -> { val dx = h - 1 - y; for (x in 0 until w) dst[x * dw + dx] = row[x] }
                180 -> { val base = (h - 1 - y) * dw + w - 1; for (x in 0 until w) dst[base - x] = row[x] }
                else -> { val dx = y; for (x in 0 until w) dst[(w - 1 - x) * dw + dx] = row[x] }
            }
        }
        if (out.pixels() == null) out.setRGB(0, 0, dw, dh, dst, 0, dw)
        return out
    }

    /** Left↔right mirror. */
    fun mirror(b: BufferedImage): BufferedImage {
        val w = b.width; val h = b.height
        val out = BufferedImage(w, h, typeOf(b))
        val dst = out.pixels() ?: IntArray(w * h)
        val row = IntArray(w)
        for (y in 0 until h) {
            b.getRGB(0, y, w, 1, row, 0, w)
            val base = y * w + w - 1
            for (x in 0 until w) dst[base - x] = row[x]
        }
        if (out.pixels() == null) out.setRGB(0, 0, w, h, dst, 0, w)
        return out
    }

    /** [b] turned [PhotoEdit.rotation] times counter-clockwise, then mirrored when [PhotoEdit.flipH]; the crop is left to [edited]. */
    fun turned(b: BufferedImage, edit: PhotoEdit): BufferedImage = turned(b, edit.rotation, edit.flipH)

    /** [b] turned [ccwTurns] quarter turns counter-clockwise, then mirrored when [flipH]; [b] itself is never changed. */
    fun turned(b: BufferedImage, ccwTurns: Int, flipH: Boolean): BufferedImage {
        val turns = ((ccwTurns % 4) + 4) % 4
        if (!flipH) return rotate(b, (360 - 90 * turns) % 360)
        if (turns == 0) return mirror(b)
        // the turned copy is ours: mirror it in place instead of holding a third picture
        val t = rotate(b, (360 - 90 * turns) % 360)
        val px = t.pixels() ?: return mirror(t)
        val w = t.width
        for (y in 0 until t.height) {
            var i = y * w; var j = i + w - 1
            while (i < j) { val v = px[i]; px[i] = px[j]; px[j] = v; i++; j-- }
        }
        return t
    }

    /** Long edge ≤ [maxEdge], never up, keeping transparency: bilinear halving steps then one final step. */
    fun scaleDown(b: BufferedImage, maxEdge: Int): BufferedImage {
        val long = max(b.width, b.height)
        if (long <= maxEdge) return b
        val f = maxEdge.toFloat() / long
        val tw = (b.width * f).roundToInt().coerceAtLeast(1); val th = (b.height * f).roundToInt().coerceAtLeast(1)
        val type = typeOf(b)
        var cur = b
        while (cur.width / 2 >= tw && cur.height / 2 >= th) cur = draw(cur, cur.width / 2, cur.height / 2, type)
        return if (cur.width == tw && cur.height == th) cur else draw(cur, tw, th, type)
    }

    private fun draw(src: BufferedImage, w: Int, h: Int, type: Int) = BufferedImage(w, h, type).also { dst ->
        dst.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            drawImage(src, 0, 0, w, h, null); dispose()
        }
    }

    /** The whole edit applied to the (oriented) preview [b]: what will be sent, at the preview's size. */
    fun edited(b: BufferedImage, edit: PhotoEdit): BufferedImage {
        if (edit.isIdentity) return b
        val t = turned(b, edit)
        val c = edit.crop
        val l = (c.left * t.width).roundToInt().coerceIn(0, t.width - 1); val tp = (c.top * t.height).roundToInt().coerceIn(0, t.height - 1)
        val w = (c.width * t.width).roundToInt().coerceIn(1, t.width - l); val h = (c.height * t.height).roundToInt().coerceIn(1, t.height - tp)
        return t.getSubimage(l, tp, w, h)
    }

    /** The backing int array of a fresh TYPE_INT_* image (written in place), or null when it has another layout. */
    private fun BufferedImage.pixels(): IntArray? = (raster.dataBuffer as? DataBufferInt)?.takeIf { it.numBanks == 1 }?.data

    private fun typeOf(b: BufferedImage) = if (b.colorModel.hasAlpha()) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB
}
