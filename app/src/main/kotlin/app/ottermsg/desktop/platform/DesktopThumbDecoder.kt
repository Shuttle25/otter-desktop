package app.ottermsg.desktop.platform

import app.ottermsg.core.data.media.IncomingAttachments.MAX_THUMB_SIDE
import app.ottermsg.core.data.media.ThumbDecoder
import javax.imageio.ImageIO
import javax.imageio.stream.MemoryCacheImageInputStream

/** Spec rule 5 on the desktop: a JPEG of at most [MAX_THUMB_SIDE] px a side (read from its header first) that decodes. */
object DesktopThumbDecoder : ThumbDecoder {
    override fun decodes(jpeg: ByteArray): Boolean = runCatching {
        MemoryCacheImageInputStream(jpeg.inputStream()).use { iis ->
            val reader = ImageIO.getImageReaders(iis).asSequence().firstOrNull() ?: return false
            try {
                reader.setInput(iis, true, true)
                if (!reader.formatName.equals("jpeg", ignoreCase = true)) return false
                if (reader.getWidth(0) !in 1..MAX_THUMB_SIDE || reader.getHeight(0) !in 1..MAX_THUMB_SIDE) return false
                reader.read(0) != null
            } finally { reader.dispose() }
        }
    }.getOrDefault(false)
}
