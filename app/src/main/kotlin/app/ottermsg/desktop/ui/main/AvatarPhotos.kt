package app.ottermsg.desktop.ui.main

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import app.ottermsg.core.database.entity.AvatarEntity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MipmapMode
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * D162: decoded profile photos (≤ 256 px) by user id; provided at the signed-in root, read by [Avatar]. An
 * implementation backed by snapshot state makes the avatars recompose when a photo arrives, changes or goes.
 */
interface AvatarPhotos {
    fun small(userId: ByteArray): ImageBitmap?
    /** The stored full JPEG (≤ 640 px) for the [AvatarViewer], or null; may read the database. */
    suspend fun full(userId: ByteArray): ByteArray? = null
}

object NoAvatarPhotos : AvatarPhotos { override fun small(userId: ByteArray): ImageBitmap? = null }

val LocalAvatarPhotos = staticCompositionLocalOf<AvatarPhotos> { NoAvatarPhotos }

/**
 * D162: the phone's AvatarPhotoCache. Every stored photo of [source] is decoded once per version on [decodeOn]; the
 * map is snapshot state written on [applyOn] (the UI thread). A removed photo drops its entry; one that fails to decode
 * gets none (initials). [close] stops following [source]. [full] loads a stored JPEG (the engine's `jpeg(userId)`).
 */
class DesktopAvatarPhotos(
    source: Flow<List<AvatarEntity>>, scope: CoroutineScope, private val decodeOn: CoroutineDispatcher,
    private val applyOn: CoroutineDispatcher, private val load: suspend (ByteArray) -> ByteArray? = { null },
) : AvatarPhotos {
    private val photos = mutableStateMapOf<String, ImageBitmap>()
    /** Version decoded per user (touched only by the collector). */
    private val versions = HashMap<String, Long>()
    private val job: Job = scope.launch { source.collect { update(it) } }

    override fun small(userId: ByteArray): ImageBitmap? = photos[userId.hex()]
    override suspend fun full(userId: ByteArray): ByteArray? = load(userId)

    fun close() = job.cancel()

    private suspend fun update(rows: List<AvatarEntity>) {
        val live = rows.filter { it.jpeg != null }.associateBy { it.userId.hex() }
        val changed = live.filter { (k, r) -> versions[k] != r.version }
        val decoded = if (changed.isEmpty()) emptyMap()
            else withContext(decodeOn) { changed.mapValues { (_, r) -> decode(r.jpeg!!) } }
        withContext(applyOn) {
            (versions.keys - live.keys).forEach { versions.remove(it); photos.remove(it) }
            decoded.forEach { (k, b) ->
                versions[k] = changed.getValue(k).version
                if (b != null) photos[k] = b else photos.remove(k)
            }
        }
    }

    companion object {
        const val EDGE = 256

        /** Skia decode, scaled so the long edge is ≤ [EDGE] (never up); null if not a picture. */
        fun decode(jpeg: ByteArray): ImageBitmap? = runCatching {
            Image.makeFromEncoded(jpeg).use { img ->
                val long = max(img.width, img.height)
                if (long <= 0) return@runCatching null
                val k = if (long <= EDGE) 1f else EDGE.toFloat() / long
                val w = (img.width * k).roundToInt().coerceAtLeast(1)
                val h = (img.height * k).roundToInt().coerceAtLeast(1)
                val bmp = Bitmap()
                try {
                    val ok = bmp.allocPixels(ImageInfo.makeN32Premul(w, h)) && (bmp.peekPixels()?.use { pixels ->
                        img.scalePixels(pixels, FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), false)
                    } ?: false)
                    if (!ok) { bmp.close(); return@runCatching null }
                } catch (e: Throwable) { bmp.close(); throw e }
                bmp.setImmutable()
                bmp.asComposeImageBitmap()
            }
        }.getOrNull()
    }
}
