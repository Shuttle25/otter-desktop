package app.ottermsg.desktop.platform

import app.ottermsg.core.data.media.CropGeometry
import app.ottermsg.core.data.media.PhotoEdit
import app.ottermsg.core.data.media.PhotoPrep
import app.ottermsg.core.data.media.PhotoPrep.Companion.MAX_EDGE
import app.ottermsg.core.data.media.PhotoPrep.Companion.QUALITY
import app.ottermsg.core.data.media.PhotoPrep.Companion.THUMB_EDGE
import app.ottermsg.core.data.media.PhotoPrep.Companion.THUMB_MAX
import app.ottermsg.core.data.media.PhotoPrep.Prepared
import app.ottermsg.core.data.media.PhotoPrep.Thumb
import app.ottermsg.core.data.media.PhotoPrep.Unreadable
import java.awt.Color
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageReader
import javax.imageio.ImageWriteParam
import javax.imageio.plugins.jpeg.JPEGImageWriteParam
import javax.imageio.stream.MemoryCacheImageOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The desktop's [PhotoPrep] (D47), the phone's algorithm on ImageIO: decode subsampled to about 2× the target, apply
 * flatten onto white, scale the long edge down to ≤ maxEdge, apply the EXIF rotation (metadata-extractor; after scaling,
 * which keeps the long edge and needs less memory), and write JPEG
 * with an explicit quality and **no metadata** (only JFIF), so EXIF/GPS never leave the computer.
 * D159: photo edits (crop, quarter turns, mirror) are rendered from the full-resolution file, like AndroidPhotoPrep.
 */
class DesktopPhotoPrep : PhotoPrep {
    override fun prepare(source: File, maxEdge: Int): Prepared = prepareQuality(source, maxEdge, QUALITY)

    /**
     * D159: reads only the cropped region of the file (subsampled), then turns it [PhotoEdit.rotation] plus the EXIF
     * turns counter-clockwise and mirrors it, so the result is what the editor showed; long edge ≤ [maxEdge], JPEG [quality].
     */
    override fun prepare(source: File, maxEdge: Int, edit: PhotoEdit?, quality: Int): Prepared {
        if (edit == null || edit.isIdentity) return prepareQuality(source, maxEdge, quality)
        val degrees = ImageFiles.rotationDegrees(ImageFiles.orientation(source))
        val turns = (CropGeometry.exifTurns(degrees) + edit.rotation) % 4
        val s = CropGeometry.toSource(edit.crop, turns, edit.flipH)
        val region = try {
            ImageFiles.withReader(source) { r ->
                val w = r.getWidth(0); val h = r.getHeight(0)
                if (w <= 0 || h <= 0) throw Unreadable()
                val left = (s.left * w).roundToInt().coerceIn(0, w - 1); val top = (s.top * h).roundToInt().coerceIn(0, h - 1)
                val right = (s.right * w).roundToInt().coerceIn(1, w); val bottom = (s.bottom * h).roundToInt().coerceIn(1, h)
                val rect = Rectangle(left, top, right - left, bottom - top)
                if (rect.width <= 0 || rect.height <= 0) throw Unreadable()
                var sample = 1
                while (max(rect.width, rect.height) / (sample * 2) >= maxEdge) sample *= 2
                readRegion(r, rect, sample) ?: readByCut(r, rect, sample) ?: throw Unreadable()
            } ?: throw Unreadable()
        } catch (e: Unreadable) { throw e } catch (e: Exception) { throw Unreadable().apply { initCause(e) } }
        var out = rotate(region, (360 - 90 * turns) % 360) // [rotate] is clockwise
        if (edit.flipH) out = mirror(out)
        val scaled = scaleDown(out, maxEdge)
        return Prepared(compress(scaled, quality), scaled.width, scaled.height, thumbnail(scaled))
    }

    private fun readRegion(r: ImageReader, rect: Rectangle, sample: Int): BufferedImage? = runCatching {
        val p = r.defaultReadParam.apply { sourceRegion = rect; if (sample > 1) setSourceSubsampling(sample, sample, 0, 0) }
        r.read(0, p)?.let(::opaque)
    }.getOrNull()

    /** Readers that can't read a region: decode the whole file subsampled, then cut. */
    private fun readByCut(r: ImageReader, rect: Rectangle, sample: Int): BufferedImage? = runCatching {
        val p = r.defaultReadParam.apply { if (sample > 1) setSourceSubsampling(sample, sample, 0, 0) }
        val full = opaque(r.read(0, p) ?: return null)
        val l = (rect.x / sample).coerceIn(0, full.width - 1); val t = (rect.y / sample).coerceIn(0, full.height - 1)
        val cw = (rect.width / sample).coerceIn(1, full.width - l); val ch = (rect.height / sample).coerceIn(1, full.height - t)
        full.getSubimage(l, t, cw, ch)
    }.getOrNull()

    private fun prepareQuality(source: File, maxEdge: Int, quality: Int): Prepared {
        val (raw, _) = decode(source, maxEdge)
        val scaled = rotate(scaleDown(raw, maxEdge), ImageFiles.rotationDegrees(ImageFiles.orientation(source))) // same long edge
        return Prepared(compress(scaled, quality), scaled.width, scaled.height, thumbnail(scaled))
    }

    override fun thumb(source: File): Thumb {
        val (raw, size) = decode(source, THUMB_EDGE * 4)
        val degrees = ImageFiles.rotationDegrees(ImageFiles.orientation(source))
        val turned = degrees == 90 || degrees == 270
        return Thumb(if (turned) size.second else size.first, if (turned) size.first else size.second, thumbnail(rotate(scaleDown(raw, THUMB_EDGE), degrees)))
    }

    /** Decodes [source] as opaque RGB, subsampled by powers of two while the long edge stays ≥ 2 × [target]; also the full size. */
    private fun decode(source: File, target: Int): Pair<BufferedImage, Pair<Int, Int>> = try {
        ImageFiles.withReader(source) { r ->
            val w = r.getWidth(0); val h = r.getHeight(0)
            if (w <= 0 || h <= 0) throw Unreadable()
            var sample = 1
            while (max(w, h) / (sample * 2) >= target) sample *= 2
            val p = r.defaultReadParam.apply { if (sample > 1) setSourceSubsampling(sample, sample, 0, 0) }
            opaque(r.read(0, p) ?: throw Unreadable()) to (w to h)
        } ?: throw Unreadable()
    } catch (e: Unreadable) { throw e } catch (e: Exception) { throw Unreadable().apply { initCause(e) } }

    /** Any image as TYPE_INT_RGB, transparent parts drawn on white. */
    private fun opaque(src: BufferedImage): BufferedImage {
        if (src.type == BufferedImage.TYPE_INT_RGB) return src
        return BufferedImage(src.width, src.height, BufferedImage.TYPE_INT_RGB).also { dst ->
            dst.createGraphics().apply { color = Color.WHITE; fillRect(0, 0, src.width, src.height); drawImage(src, 0, 0, null); dispose() }
        }
    }

    /** Lossless clockwise rotation by 0/90/180/270 degrees. */
    private fun rotate(b: BufferedImage, degrees: Int): BufferedImage {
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
        return BufferedImage(dw, dh, BufferedImage.TYPE_INT_RGB).apply { setRGB(0, 0, dw, dh, dst, 0, dw) }
    }

    /** Left↔right mirror. */
    private fun mirror(b: BufferedImage): BufferedImage {
        val w = b.width; val h = b.height
        val src = b.getRGB(0, 0, w, h, null, 0, w)
        val dst = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) dst[y * w + (w - 1 - x)] = src[y * w + x]
        return BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).apply { setRGB(0, 0, w, h, dst, 0, w) }
    }

    /** Long edge ≤ [maxEdge], never up; bilinear halving steps then one final step keep the quality of a box filter. */
    private fun scaleDown(b: BufferedImage, maxEdge: Int): BufferedImage {
        val long = max(b.width, b.height)
        if (long <= maxEdge) return b
        val f = maxEdge.toFloat() / long
        val tw = (b.width * f).roundToInt().coerceAtLeast(1); val th = (b.height * f).roundToInt().coerceAtLeast(1)
        var cur = b
        while (cur.width / 2 >= tw && cur.height / 2 >= th) cur = draw(cur, cur.width / 2, cur.height / 2)
        return if (cur.width == tw && cur.height == th) cur else draw(cur, tw, th)
    }

    private fun draw(src: BufferedImage, w: Int, h: Int) = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).also { dst ->
        dst.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            drawImage(src, 0, 0, w, h, null); dispose()
        }
    }

    /** JPEG at quality [q] with null metadata: the writer emits only its default JFIF header, never EXIF. */
    private fun compress(b: BufferedImage, q: Int): ByteArray {
        val writers = ImageIO.getImageWritersByFormatName("jpeg").asSequence().toList()
        val writer = writers.firstOrNull { it.javaClass.name == "com.sun.imageio.plugins.jpeg.JPEGImageWriter" } ?: writers.first()
        val out = ByteArrayOutputStream()
        try {
            MemoryCacheImageOutputStream(out).use { ios ->
                writer.output = ios
                val p = JPEGImageWriteParam(null).apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = q / 100f }
                writer.write(null, IIOImage(b, null, null), p)
            }
        } finally { writer.dispose() }
        return out.toByteArray()
    }

    private fun thumbnail(b: BufferedImage): ByteArray {
        val small = scaleDown(b, THUMB_EDGE)
        for (q in intArrayOf(60, 45, 30, 15)) {
            val out = compress(small, q)
            if (out.size <= THUMB_MAX) return out
        }
        return compress(scaleDown(small, THUMB_EDGE / 2), 15)
    }
}
