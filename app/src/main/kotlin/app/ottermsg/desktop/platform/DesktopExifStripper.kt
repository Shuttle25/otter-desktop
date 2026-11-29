package app.ottermsg.desktop.platform

import app.ottermsg.core.data.media.ExifContainers
import app.ottermsg.core.data.media.ExifStripper
import app.ottermsg.core.data.media.ExifStripper.Companion.cleanable
import app.ottermsg.core.data.media.ExifStripper.Result
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * D147/D156: the desktop's [ExifStripper]. The container allow-list is the phone's ([ExifContainers]); unlike the phone,
 * which writes back dates and exposure settings, the desktop keeps **only the Orientation** of a JPEG (a minimal APP1
 * with one IFD0 entry), so the photo still shows upright. PNG and WebP keep no EXIF at all.
 */
object DesktopExifStripper : ExifStripper {
    private val FORMATS = mapOf("jpeg" to "image/jpeg", "jpg" to "image/jpeg", "png" to "image/png", "webp" to "image/webp",
        "gif" to "image/gif", "bmp" to "image/bmp")

    /** The real type from the file header via the ImageIO reader that recognises it, or null (HEIC: no reader). */
    override fun mimeOf(file: File): String? = runCatching {
        ImageFiles.withReader(file) { r ->
            FORMATS[r.formatName.lowercase()]?.takeIf { r.getWidth(0) > 0 && r.getHeight(0) > 0 }
        }
    }.getOrNull()

    /**
     * Cleans [file] (of header type [mime]) in place, streaming through a temp file next to it. A type it can't clean or
     * a file it can't parse gives [Result.Unsupported] with [file] untouched; I/O errors (a full disk) are thrown.
     */
    override fun strip(file: File, mime: String): Result {
        if (!cleanable(mime)) return Result.Unsupported
        val orientation = if (mime == "image/jpeg") ImageFiles.orientation(file)?.takeIf { it != 1 } else null
        val tmp = File.createTempFile(file.name.padEnd(3, '_'), ".strip", file.parentFile)
        val tmp2 = if (orientation != null) File.createTempFile(file.name.padEnd(3, '_'), ".strip", file.parentFile) else null
        try {
            if (!ExifContainers.bare(file, tmp, mime)) return Result.Unsupported
            val out = if (tmp2 != null) tmp2.also { withOrientation(tmp, it, orientation!!) } else tmp
            replace(out, file)
        } finally { tmp.delete(); tmp2?.delete() }
        return Result.Stripped
    }

    /** Moves [src] over [dst] (atomically where the file system can); File.renameTo can't replace a file on Windows. */
    private fun replace(src: File, dst: File) {
        try {
            try { Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
            catch (e: AtomicMoveNotSupportedException) { Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING) }
        } catch (e: IOException) { throw IOException("can't replace ${dst.name}", e) }
    }

    /** Copies the bare JPEG [src] to [dst] with an orientation-only APP1 right after SOI (and the JFIF APP0, if any). */
    private fun withOrientation(src: File, dst: File, orientation: Int) {
        src.inputStream().buffered().use { i ->
            dst.outputStream().buffered().use { o ->
                val head = ByteArray(6)
                val n = i.readNBytes(head, 0, 6)
                var at = 2
                if (n == 6 && head[2] == 0xFF.toByte() && head[3] == 0xE0.toByte()) {
                    val len = ((head[4].toInt() and 0xFF) shl 8) or (head[5].toInt() and 0xFF)
                    o.write(head); o.write(i.readNBytes(len - 2)); at = -1
                }
                if (at == 2) o.write(head, 0, 2)
                o.write(app1(orientation))
                if (at == 2) o.write(head, 2, n - 2)
                i.copyTo(o)
            }
        }
    }

    /** `FFE1` + length + `Exif\0\0` + a big-endian TIFF with IFD0 = { 0x0112 SHORT 1 = [orientation] }, no next IFD. */
    internal fun app1(orientation: Int): ByteArray {
        val body = byteArrayOf(
            'E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0, 0,
            'M'.code.toByte(), 'M'.code.toByte(), 0, 0x2A, 0, 0, 0, 8, // TIFF header, IFD0 at 8
            0, 1, // one entry
            0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, orientation.toByte(), 0, 0,
            0, 0, 0, 0, // no next IFD
        )
        val len = body.size + 2
        return byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (len shr 8).toByte(), len.toByte()) + body
    }
}
