package app.ottermsg.desktop.ui.main

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import app.ottermsg.core.data.media.DownloadResult
import app.ottermsg.core.data.media.FileTransfers
import app.ottermsg.core.data.media.FileUi
import app.ottermsg.core.data.media.MediaFiles
import app.ottermsg.core.data.media.PhotoTransfers
import app.ottermsg.core.data.media.PickedFile
import app.ottermsg.core.data.media.PickedFileSender
import app.ottermsg.core.data.media.SendFileResult
import app.ottermsg.core.database.entity.AttachmentEntity
import app.ottermsg.desktop.di.DesktopComponent
import app.ottermsg.desktop.files.Downloads
import app.ottermsg.desktop.files.OpenFiles
import app.ottermsg.desktop.files.OpenFolder
import app.ottermsg.desktop.files.PlainFile
import app.ottermsg.desktop.platform.ImageLru
import app.ottermsg.desktop.platform.PhotoDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** [ConversationMedia] over the engine graph: shared transfers, ImageIO decoding, the open folder and Downloads. */
class EngineMedia(
    private val photosEngine: PhotoTransfers, private val transfers: FileTransfers, private val sender: PickedFileSender,
    private val mediaFiles: MediaFiles, val openFolder: OpenFolder, private val downloads: Downloads,
) : ConversationMedia {
    private val cache = ImageLru<String, ImageBitmap>(CACHE_BYTES) { it.width.toLong() * it.height * 4 }
    private val thumbs = ImageLru<Int, ImageBitmap>(THUMB_CACHE_BYTES) { it.width.toLong() * it.height * 4 }
    private val corrupt: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    override fun photos(conversationId: Long): Flow<Map<Long, AttachmentEntity>> = photosEngine.observe(conversationId)
    override fun files(conversationId: Long): Flow<Map<Long, FileUi>> = transfers.observeFiles(conversationId)
    override suspend fun downloadPhoto(localId: Long) = withContext(Dispatchers.IO) { photosEngine.download(localId) }
    override suspend fun downloadFile(localId: Long): DownloadResult = withContext(Dispatchers.IO) { transfers.downloadFile(localId) }
    override suspend fun cancelFile(localId: Long) = withContext(Dispatchers.IO) { transfers.cancel(localId) }

    override suspend fun photo(localId: Long, maxPx: Int): ImageBitmap? {
        val k = "$localId:$maxPx"
        cache[k]?.let { return it }
        return withContext(Dispatchers.IO) {
            val bytes = photosEngine.photoBytes(localId) ?: return@withContext null
            val img = PhotoDecoder.decode(bytes, maxPx)?.toComposeImageBitmap()
            if (img == null) corrupt += localId else { corrupt -= localId; cache.put(k, img) }
            img
        }
    }

    override fun corrupt(localId: Long): Boolean = localId in corrupt

    override suspend fun thumb(bytes: ByteArray?): ImageBitmap? {
        val b = bytes ?: return null
        val k = b.contentHashCode()
        thumbs[k]?.let { return it }
        return withContext(Dispatchers.IO) { PhotoDecoder.thumb(b)?.toComposeImageBitmap()?.also { thumbs.put(k, it) } }
    }

    override suspend fun openFile(localId: Long): Boolean = openFolder.open(localId)
    override suspend fun saveFile(localId: Long): File? = downloads.saveToDownloads(localId)
    override suspend fun savePhoto(localId: Long): File? {
        val bytes = photosEngine.photoBytes(localId) ?: return null
        return downloads.saveBytes("Otter_${System.currentTimeMillis()}.jpg", bytes)
    }

    override suspend fun sendFile(conversationId: Long, file: PickedFile, caption: String): Pair<SendFileResult, Long?> =
        sender.sendFile(conversationId, file, caption)
    override suspend fun sendOriginalPhoto(conversationId: Long, file: File, caption: String, asIs: Boolean): Pair<SendFileResult, Long?> =
        sender.sendOriginalPhoto(conversationId, file, caption, asIs)

    override fun newTempFile(suffix: String): File = File(mediaFiles.tempDir("pick"), UUID.randomUUID().toString() + suffix)

    companion object {
        private const val CACHE_BYTES = 96L shl 20
        private const val THUMB_CACHE_BYTES = 8L shl 20

        /** Built once per signed-in engine; also becomes [OpenFiles.folder] (cleared on lock and quit). */
        fun of(c: DesktopComponent): EngineMedia {
            val source: suspend (Long) -> PlainFile? = { PlainFile.from(c.fileTransfers(), it) }
            val open = OpenFolder(OpenFolder.dirFor(c.desktopDirs()), source)
            OpenFiles.folder = open
            return EngineMedia(c.photoTransfers(), c.fileTransfers(), c.fileSender(), c.mediaFiles(), open, Downloads(source = source))
        }
    }
}
