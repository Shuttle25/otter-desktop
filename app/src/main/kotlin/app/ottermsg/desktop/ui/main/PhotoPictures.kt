package app.ottermsg.desktop.ui.main

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import app.ottermsg.desktop.platform.EditedImages
import app.ottermsg.desktop.platform.ImageFiles
import app.ottermsg.desktop.platform.ImageLru
import app.ottermsg.desktop.platform.PhotoDecoder
import app.ottermsg.core.data.media.PhotoReaders
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * D156: the decoded pictures of photo bubbles and the viewer, the desktop's PhotoLoader. The photo is decoded from the
 * engine's decrypting stream ([open]): bounds first, a source over 100 MP refused, then a subsampled decode, so a
 * hostile sender's photo is never in memory whole. At most two decrypt+decode run at once; results are cached in a
 * small LRU. A photo whose stream opens but yields nothing is [corrupt] («Фото повреждено»), as on the phone.
 */
class PhotoPictures(
    private val open: suspend (Long) -> InputStream?,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** A FILE message's plaintext (an original photo sent «Без сжатия»), or null while it isn't here. */
    private val openFile: suspend (Long) -> InputStream? = { null },
) {
    private val cache = ImageLru<String, ImageBitmap>(CACHE_BYTES) { it.width.toLong() * it.height * 4 }
    private val thumbs = ImageLru<Long, ImageBitmap>(THUMB_CACHE_BYTES) { it.width.toLong() * it.height * 4 }
    private val corrupt: MutableSet<Long> = ConcurrentHashMap.newKeySet()
    private val decoding = Semaphore(PARALLEL)

    /** Message [localId]'s photo at about [maxPx] long edge; called only while the photo should be here. */
    suspend fun photo(localId: Long, maxPx: Int): ImageBitmap? {
        val k = "$localId:$maxPx"
        cache[k]?.let { return it }
        return decoding.withPermit {
            cache[k] ?: withContext(io) {
                // not here (yet): nothing shown; only a stream that opened but decodes to nothing is «повреждено»
                val size = (open(localId) ?: return@withContext null).use { PhotoDecoder.bounds(it) }
                val sample = size?.let { (w, h) -> PhotoReaders.sampleFor(w, h, maxPx) }
                val img = if (sample == null) null
                    else (open(localId) ?: return@withContext null).use { PhotoDecoder.read(it, sample) }?.toComposeImageBitmap()
                if (img == null) corrupt += localId else { corrupt -= localId; cache.put(k, img) }
                img
            }
        }
    }

    fun corrupt(localId: Long): Boolean = localId in corrupt

    /**
     * An original photo (a FILE, «Без сжатия») that is here, at about [maxPx] long edge and turned by its EXIF
     * orientation (originals keep it); same bounds as [photo]. Null when it isn't here or isn't a picture we can decode.
     */
    suspend fun original(localId: Long, maxPx: Int): ImageBitmap? {
        val k = "f$localId:$maxPx"
        cache[k]?.let { return it }
        return decoding.withPermit {
            cache[k] ?: withContext(io) {
                val size = (openFile(localId) ?: return@withContext null).use { PhotoDecoder.bounds(it) } ?: return@withContext null
                val sample = PhotoReaders.sampleFor(size.first, size.second, maxPx) ?: return@withContext null
                val raw = (openFile(localId) ?: return@withContext null).use { PhotoDecoder.read(it, sample) } ?: return@withContext null
                val degrees = ImageFiles.rotationDegrees(openFile(localId)?.use { ImageFiles.orientation(it) })
                EditedImages.rotate(EditedImages.scaleDown(raw, maxPx), degrees).toComposeImageBitmap().also { cache.put(k, it) }
            }
        }
    }

    /** The sender's thumbnail of message [localId], cached per message (bounded like a photo). */
    suspend fun thumb(localId: Long, bytes: ByteArray?): ImageBitmap? {
        val b = bytes ?: return null
        thumbs[localId]?.let { return it }
        return withContext(io) { PhotoDecoder.thumb(b)?.toComposeImageBitmap()?.also { thumbs.put(localId, it) } }
    }

    fun clear() { cache.clear(); thumbs.clear() }

    companion object {
        const val PARALLEL = 2
        private const val CACHE_BYTES = 96L shl 20
        private const val THUMB_CACHE_BYTES = 8L shl 20
    }
}
