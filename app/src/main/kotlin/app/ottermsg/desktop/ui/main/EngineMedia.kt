package app.ottermsg.desktop.ui.main

import androidx.compose.ui.graphics.ImageBitmap
import app.ottermsg.core.data.media.DownloadResult
import app.ottermsg.core.data.media.FileTransfers
import app.ottermsg.core.data.media.FileUi
import app.ottermsg.core.data.media.MediaFiles
import app.ottermsg.core.data.media.PhotoTransfers
import app.ottermsg.core.data.media.PhotoEdit
import app.ottermsg.core.data.media.PickedFile
import app.ottermsg.core.data.media.PickedFileSender
import app.ottermsg.core.data.media.SendFileResult
import app.ottermsg.core.database.entity.AttachmentEntity
import app.ottermsg.desktop.di.DesktopComponent
import app.ottermsg.desktop.files.Downloads
import app.ottermsg.desktop.files.OpenFiles
import app.ottermsg.desktop.files.OpenFolder
import app.ottermsg.desktop.files.PlainFile
import app.ottermsg.desktop.files.ReaderStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** [ConversationMedia] over the engine graph: shared transfers, ImageIO decoding, the open folder and Downloads. */
class EngineMedia(
    private val photosEngine: PhotoTransfers, private val transfers: FileTransfers, private val sender: PickedFileSender,
    private val mediaFiles: MediaFiles, val openFolder: OpenFolder, private val downloads: Downloads,
) : ConversationMedia {
    /** Decoded pictures (memory only; Task 11 may clear them on lock). */
    val pictures = PhotoPictures(photosEngine::openPhoto, openFile = { id -> transfers.openForSave(id)?.second?.let(::ReaderStream) })

    override fun clearDecoded() = pictures.clear()
    override fun photos(conversationId: Long): Flow<Map<Long, AttachmentEntity>> = photosEngine.observe(conversationId)
    override fun files(conversationId: Long): Flow<Map<Long, FileUi>> = transfers.observeFiles(conversationId)
    override suspend fun downloadPhoto(localId: Long) = withContext(Dispatchers.IO) { photosEngine.download(localId) }
    override suspend fun downloadFile(localId: Long): DownloadResult = withContext(Dispatchers.IO) { transfers.downloadFile(localId) }
    override suspend fun cancelFile(localId: Long) = withContext(Dispatchers.IO) { transfers.cancel(localId) }

    override suspend fun photo(localId: Long, maxPx: Int): ImageBitmap? = pictures.photo(localId, maxPx)
    override fun corrupt(localId: Long): Boolean = pictures.corrupt(localId)
    override suspend fun thumb(localId: Long, bytes: ByteArray?): ImageBitmap? = pictures.thumb(localId, bytes)
    override suspend fun original(localId: Long, maxPx: Int): ImageBitmap? = pictures.original(localId, maxPx)

    override suspend fun openFile(localId: Long): Boolean = openFolder.open(localId)
    override suspend fun saveFile(localId: Long): File? = downloads.saveToDownloads(localId)
    override suspend fun savePhoto(localId: Long): File? {
        val input = photosEngine.openPhoto(localId) ?: return null
        return input.use { downloads.saveStream("Otter_${System.currentTimeMillis()}.jpg", it) }
    }

    override suspend fun sendFile(conversationId: Long, file: PickedFile, caption: String): Pair<SendFileResult, Long?> =
        sender.sendFile(conversationId, file, caption)
    override suspend fun sendOriginalPhoto(conversationId: Long, file: File, caption: String, asIs: Boolean, edit: PhotoEdit?): Pair<SendFileResult, Long?> =
        sender.sendOriginalPhoto(conversationId, file, caption, asIs, edit)

    override fun newTempFile(suffix: String): File = File(mediaFiles.tempDir("pick"), UUID.randomUUID().toString() + suffix)

    companion object {

        /** Built once per signed-in engine; also becomes [OpenFiles.folder] (cleared on lock and quit). */
        fun of(c: DesktopComponent): EngineMedia {
            val source: suspend (Long) -> PlainFile? = { PlainFile.from(c.fileTransfers(), it) }
            val open = OpenFolder(OpenFolder.dirFor(c.desktopDirs()), source)
            OpenFiles.folder = open
            return EngineMedia(c.photoTransfers(), c.fileTransfers(), c.fileSender(), c.mediaFiles(), open, Downloads(source = source))
        }
    }
}
