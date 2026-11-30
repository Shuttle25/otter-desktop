package app.ottermsg.desktop.platform

import app.ottermsg.core.data.media.PhotoEdit
import java.awt.image.BufferedImage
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
        val src = b.getRGB(0, 0, w, h, null, 0, w)
        val turned = degrees != 180
        val dw = if (turned) h else w; val dh = if (turned) w else h
        val dst = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val (dx, dy) = when (degrees) { 90 -> (h - 1 - y) to x; 180 -> (w - 1 - x) to (h - 1 - y); else -> y to (w - 1 - x) }
            dst[dy * dw + dx] = src[y * w + x]
        }
        return BufferedImage(dw, dh, typeOf(b)).apply { setRGB(0, 0, dw, dh, dst, 0, dw) }
    }

    /** Left↔right mirror. */
    fun mirror(b: BufferedImage): BufferedImage {
        val w = b.width; val h = b.height
        val src = b.getRGB(0, 0, w, h, null, 0, w)
        val dst = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) dst[y * w + (w - 1 - x)] = src[y * w + x]
        return BufferedImage(w, h, typeOf(b)).apply { setRGB(0, 0, w, h, dst, 0, w) }
    }

    /** [b] turned [PhotoEdit.rotation] times counter-clockwise, then mirrored when [PhotoEdit.flipH]; the crop is left to [edited]. */
    fun turned(b: BufferedImage, edit: PhotoEdit): BufferedImage {
        val turns = ((edit.rotation % 4) + 4) % 4
        val t = rotate(b, (360 - 90 * turns) % 360)
        return if (edit.flipH) mirror(t) else t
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

    private fun typeOf(b: BufferedImage) = if (b.colorModel.hasAlpha()) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB
}
