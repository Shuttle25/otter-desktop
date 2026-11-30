package app.ottermsg.desktop.platform

import com.drew.imaging.ImageMetadataReader
import com.drew.metadata.exif.ExifIFD0Directory
import java.io.File
import javax.imageio.ImageIO
import javax.imageio.ImageReader

/** DSK2: ImageIO (with the TwelveMonkeys plugins) and metadata-extractor helpers shared by the photo seams. */
internal object ImageFiles {
    /** Runs [block] with a reader positioned on the first image of [file], or returns null when no reader knows it. */
    fun <T> withReader(file: File, block: (ImageReader) -> T): T? {
        val iis = ImageIO.createImageInputStream(file) ?: return null
        return iis.use {
            val reader = ImageIO.getImageReaders(iis).asSequence().firstOrNull() ?: return null
            try { reader.setInput(iis, true, true); block(reader) } finally { reader.dispose() }
        }
    }

    /** The EXIF Orientation tag (1..8), or null when there is none or the file can't be parsed. */
    fun orientation(file: File): Int? = runCatching {
        ImageMetadataReader.readMetadata(file).getDirectoriesOfType(ExifIFD0Directory::class.java)
            .firstNotNullOfOrNull { d -> d.getInteger(ExifIFD0Directory.TAG_ORIENTATION) }
    }.getOrNull()?.takeIf { it in 1..8 }

    /** The EXIF orientation in a stream's header (a decrypted original), or null. */
    fun orientation(s: java.io.InputStream): Int? = runCatching {
        ImageMetadataReader.readMetadata(s).getDirectoriesOfType(ExifIFD0Directory::class.java)
            .firstNotNullOfOrNull { d -> d.getInteger(ExifIFD0Directory.TAG_ORIENTATION) }
    }.getOrNull()?.takeIf { it in 1..8 }

    /** Clockwise rotation for an EXIF orientation, as androidx ExifInterface.rotationDegrees (flips are ignored). */
    fun rotationDegrees(orientation: Int?): Int = when (orientation) {
        6, 7 -> 90
        3, 4 -> 180
        8, 5 -> 270
        else -> 0
    }
}
