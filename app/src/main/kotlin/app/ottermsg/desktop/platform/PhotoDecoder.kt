package app.ottermsg.desktop.platform

import app.ottermsg.core.data.media.PhotoReaders
import java.awt.image.BufferedImage
import java.io.File
import java.io.InputStream
import javax.imageio.ImageIO
import javax.imageio.stream.ImageInputStream
import javax.imageio.stream.MemoryCacheImageInputStream

/**
 * DSK2 (D156): decodes photos for the screen with the phone's C21 bounds ([PhotoReaders.sampleFor]): the header is read
 * first, a source over 100 MP or without a size is refused, and the decode is subsampled by a power of two to about
 * the size shown (never above 4096 px a side). Decrypted bytes stay in memory: the stream is a memory cache, never
 * ImageIO's disk cache.
 */
object PhotoDecoder {
    /** [bytes] at about [maxPx] long edge, or null when undecodable or refused. */
    fun decode(bytes: ByteArray, maxPx: Int): BufferedImage? =
        runCatching { MemoryCacheImageInputStream(bytes.inputStream()).use { read(it, maxPx) } }.getOrNull()

    /** A local file (the send sheet's preview), same bounds. */
    fun decode(file: File, maxPx: Int): BufferedImage? =
        runCatching { ImageIO.createImageInputStream(file)?.use { read(it, maxPx) } }.getOrNull()

    /**
     * A photo that is only available as a stream (the engine decrypts on the fly): [open] is called once for the
     * header and, when the bounds allow it, once more for the subsampled decode. The whole photo is never in memory.
     */
    fun decode(open: () -> InputStream?, maxPx: Int): BufferedImage? = runCatching {
        val (w, h) = open()?.use { bounds(it) } ?: return null
        val sample = PhotoReaders.sampleFor(w, h, maxPx) ?: return null
        open()?.use { read(it, sample) }
    }.getOrNull()

    /** The size in [s]'s header, reading no further; null when no reader knows it. */
    fun bounds(s: InputStream): Pair<Int, Int>? = runCatching {
        MemoryCacheImageInputStream(s).use { iis ->
            val reader = ImageIO.getImageReaders(iis).asSequence().firstOrNull() ?: return null
            try { reader.setInput(iis, true, true); reader.getWidth(0) to reader.getHeight(0) } finally { reader.dispose() }
        }
    }.getOrNull()

    /** Decodes [s] subsampled by [sample] (forward-only: what was decoded is not kept in the stream's cache). */
    fun read(s: InputStream, sample: Int): BufferedImage? = runCatching {
        MemoryCacheImageInputStream(s).use { iis ->
            val reader = ImageIO.getImageReaders(iis).asSequence().firstOrNull() ?: return null
            try {
                reader.setInput(iis, true, true)
                reader.read(0, reader.defaultReadParam.apply { if (sample > 1) setSourceSubsampling(sample, sample, 0, 0) })
            } finally { reader.dispose() }
        }
    }.getOrNull()

    /**
     * D159: the editor's picture of a local photo — decoded with the same bounds, then scaled to ≤ [maxPx] long edge (the
     * phone's 2048), turned by its EXIF orientation as it will be sent — plus the oriented full size. Null when it can't be decoded.
     */
    fun decodeOriented(file: File, maxPx: Int = EDITOR_PX): OrientedPhoto? = runCatching {
        val (raw, size) = ImageFiles.withReader(file) { r ->
            val w = r.getWidth(0); val h = r.getHeight(0)
            val sample = PhotoReaders.sampleFor(w, h, maxPx) ?: return@withReader null
            r.read(0, r.defaultReadParam.apply { if (sample > 1) setSourceSubsampling(sample, sample, 0, 0) }) to (w to h)
        } ?: return null
        val degrees = ImageFiles.rotationDegrees(ImageFiles.orientation(file))
        val turned = degrees == 90 || degrees == 270
        // the power-of-two subsampling can leave up to ~2 × maxPx: scale down so the preview is really ≤ maxPx
        OrientedPhoto(EditedImages.rotate(EditedImages.scaleDown(raw, maxPx), degrees), if (turned) size.second else size.first, if (turned) size.first else size.second)
    }.getOrNull()

    const val EDITOR_PX = 2048

    /** The sender's thumbnail (its header can claim any size): bounded like a photo. */
    fun thumb(bytes: ByteArray?): BufferedImage? = bytes?.let { decode(it, PhotoReaders.THUMB_MAX_PX) }

    private fun read(iis: ImageInputStream, maxPx: Int): BufferedImage? {
        val reader = ImageIO.getImageReaders(iis).asSequence().firstOrNull() ?: return null
        try {
            reader.setInput(iis, true, true)
            val sample = PhotoReaders.sampleFor(reader.getWidth(0), reader.getHeight(0), maxPx) ?: return null
            val p = reader.defaultReadParam.apply { if (sample > 1) setSourceSubsampling(sample, sample, 0, 0) }
            return reader.read(0, p)
        } finally { reader.dispose() }
    }
}

/** D159: [image] = the photo as it will be sent (EXIF orientation applied), subsampled; [fullWidth]×[fullHeight] = its oriented full size. */
class OrientedPhoto(val image: BufferedImage, val fullWidth: Int, val fullHeight: Int)

/** A small memory-only LRU of decoded pictures, bounded by their pixel bytes. */
class ImageLru<K : Any, V : Any>(private val maxBytes: Long, private val sizeOf: (V) -> Long) {
    private val map = LinkedHashMap<K, V>(16, 0.75f, true)
    private var bytes = 0L

    @Synchronized operator fun get(k: K): V? = map[k]

    @Synchronized fun put(k: K, v: V) {
        map.put(k, v)?.let { bytes -= sizeOf(it) }
        bytes += sizeOf(v)
        val it = map.entries.iterator()
        while (bytes > maxBytes && it.hasNext()) {
            val e = it.next()
            if (e.key == k) continue
            bytes -= sizeOf(e.value); it.remove()
        }
    }

    @Synchronized fun clear() { map.clear(); bytes = 0 }
}
