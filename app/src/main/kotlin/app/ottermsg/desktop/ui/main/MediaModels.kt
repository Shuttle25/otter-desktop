package app.ottermsg.desktop.ui.main

import androidx.compose.ui.graphics.ImageBitmap
import app.ottermsg.core.crypto.BlobCipher
import app.ottermsg.core.data.location.UpdatePolicy
import app.ottermsg.core.data.media.DownloadResult
import app.ottermsg.core.data.media.FileUi
import app.ottermsg.core.data.media.PhotoEdit
import app.ottermsg.core.data.media.PickedFile
import app.ottermsg.core.data.media.SendFileResult
import app.ottermsg.core.database.entity.AttachmentEntity
import app.ottermsg.core.database.entity.LiveLocationEntity
import app.ottermsg.core.database.model.AttachmentState
import app.ottermsg.proto.v1.Location
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The phone's PhotoState (feature/conversation). */
enum class PhotoState { Uploading, Ready, Remote, Downloading, Failed, Gone, NotInBackup }

/** What a photo bubble shows; [thumb] is the sender's small JPEG (≤ 4 KB) shown until the photo is decoded. */
data class PhotoUi(val width: Int, val height: Int, val state: PhotoState, val progress: Float? = null, val thumb: ByteArray? = null) {
    override fun equals(other: Any?) = other is PhotoUi && width == other.width && height == other.height && state == other.state &&
        progress == other.progress && thumb.contentEquals(other.thumb)
    override fun hashCode() = ((width * 31 + height) * 31 + state.hashCode()) * 31 + (progress?.hashCode() ?: 0)
}


/** The phone's photoUi: attachment row → bubble state. */
fun photoUi(a: AttachmentEntity): PhotoUi {
    val chunks = ((a.size + BlobCipher.CHUNK - 1) / BlobCipher.CHUNK).toInt().coerceAtLeast(1)
    val progress = (a.doneChunks.toFloat() / chunks).coerceIn(0f, 1f)
    val state = when (a.state) {
        AttachmentState.UPLOADING -> PhotoState.Uploading
        AttachmentState.REMOTE -> PhotoState.Remote
        AttachmentState.QUEUED -> PhotoState.Downloading
        AttachmentState.FAILED -> PhotoState.Failed
        AttachmentState.GONE -> PhotoState.Gone
        AttachmentState.NOT_IN_BACKUP -> PhotoState.NotInBackup
        else -> PhotoState.Ready // UPLOADED, UPLOAD_FAILED/UPLOAD_QUOTA (the original is here), DOWNLOADED
    }
    return PhotoUi(a.width, a.height, state, progress.takeIf { state == PhotoState.Uploading || state == PhotoState.Downloading }, a.thumb)
}

/** The live line of a live share (the phone's LiveUi, D140). */
data class LiveUi(val updatedAgoMin: Int = 0, val leftMin: Int? = null, val ended: Boolean = false, val staleSince: String? = null)

/** A location card: the point (a live share's latest), accuracy, the live line; [known] false = unreadable Location. */
data class LocationUi(val latE7: Int, val lonE7: Int, val accuracyM: Int = 0, val live: LiveUi? = null, val known: Boolean = true) {
    val lat: Double get() = latE7 / 1e7
    val lon: Double get() = lonE7 / 1e7
}

/** The phone's LocationMapping (feature/location), without the map. */
/** True when [systemData] is a readable live-location start (a non-zero live period). */
internal fun isLiveLocation(systemData: ByteArray?): Boolean =
    systemData?.let { runCatching { Location.parseFrom(it).livePeriodS != 0 }.getOrNull() } == true

object LocationMapping {
    private val hhmm = DateTimeFormatter.ofPattern("HH:mm")

    /** Unreadable bytes → an unknown card. A live start without a row (restored from a backup) is a plain pin. */
    fun ui(systemData: ByteArray?, row: LiveLocationEntity?, now: Long, zone: ZoneId): LocationUi {
        val loc = systemData?.let { runCatching { Location.parseFrom(it) }.getOrNull() } ?: return LocationUi(0, 0, known = false)
        if (loc.livePeriodS == 0 || row == null) return LocationUi(loc.latE7, loc.lonE7, loc.accuracyM)
        val ended = row.stopped || now >= row.liveUntilMs
        val openEnded = row.liveUntilMs == Long.MAX_VALUE
        val stale = !ended && openEnded && now - row.updatedMs > UpdatePolicy.STALE_MS
        val live = LiveUi(
            updatedAgoMin = ((now - row.updatedMs).coerceAtLeast(0) / 60_000).toInt(),
            leftMin = if (openEnded || ended) null else ((row.liveUntilMs - now + 59_999) / 60_000).toInt(),
            ended = ended,
            staleSince = if (stale) hhmm.format(Instant.ofEpochMilli(row.updatedMs).atZone(zone)) else null)
        return LocationUi(row.latE7, row.lonE7, row.accuracyM, live)
    }

    /** A share whose line can still change: the conversation re-reads it every 30 s. */
    fun ticking(row: LiveLocationEntity, now: Long) = !row.stopped && row.liveUntilMs > now
}

/** One-off results for the conversation's snackbar. */
sealed interface FileEvent {
    data object TooLarge : FileEvent
    data object NoSpace : FileEvent
    data object Unreadable : FileEvent
    data object NotMember : FileEvent
    data object PhotoUnreadable : FileEvent
    /** D159: an edited photo couldn't be rendered; the sheet stays open. */
    data object EditFailed : FileEvent
    data object NoApp : FileEvent
    data class Saved(val name: String) : FileEvent
    data object SaveFailed : FileEvent
}

/** The phone's fileEvent: Empty and anything else unexpected read as «Не удалось прочитать файл». */
fun fileEvent(r: SendFileResult): FileEvent = when (r) {
    SendFileResult.TooLarge -> FileEvent.TooLarge
    SendFileResult.NoSpace -> FileEvent.NoSpace
    SendFileResult.NotAllowed -> FileEvent.NotMember
    else -> FileEvent.Unreadable
}

/** Photos, files and their transfers as the conversation needs them (a fake in tests; [EngineMedia] in the app). */
interface ConversationMedia {
    /** Drops the decoded pictures (memory only): on lock and when the window is rebuilt. */
    fun clearDecoded() {}
    fun photos(conversationId: Long): Flow<Map<Long, AttachmentEntity>> = flowOf(emptyMap())
    fun files(conversationId: Long): Flow<Map<Long, FileUi>> = flowOf(emptyMap())
    suspend fun downloadPhoto(localId: Long) {}
    suspend fun downloadFile(localId: Long): DownloadResult = DownloadResult.NotAvailable
    suspend fun cancelFile(localId: Long) {}
    /** The photo decoded at about [maxPx] long edge (cached), or null while it isn't here or can't be decoded. */
    suspend fun photo(localId: Long, maxPx: Int): ImageBitmap? = null
    /** The photo is here but can't be decoded safely (C21): «Фото повреждено». */
    fun corrupt(localId: Long): Boolean = false
    /** Message [localId]'s sender thumbnail [bytes], decoded (cached per message). */
    suspend fun thumb(localId: Long, bytes: ByteArray?): ImageBitmap? = null
    /** An original photo (FILE «Без сжатия») that is here, decoded at about [maxPx] and upright; null otherwise. */
    suspend fun original(localId: Long, maxPx: Int): ImageBitmap? = null
    /** Decrypts file [localId] into the private open folder and opens it with the system's app. */
    suspend fun openFile(localId: Long): Boolean = false
    suspend fun saveFile(localId: Long): File? = null
    suspend fun savePhoto(localId: Long): File? = null
    suspend fun sendFile(conversationId: Long, file: PickedFile, caption: String): Pair<SendFileResult, Long?> = SendFileResult.NotAllowed to null
    /** «Без сжатия» (D147); a non-null [edit] (D159) is rendered by the engine and never asks NeedsChoice. */
    suspend fun sendOriginalPhoto(conversationId: Long, file: File, caption: String, asIs: Boolean, edit: PhotoEdit? = null): Pair<SendFileResult, Long?> =
        SendFileResult.NotAllowed to null
    /**
     * A fresh file in the app's cache (Otter-owned): a pasted image, or the copy of a picked photo that the engine's
     * compressed send consumes (ConversationStore.sendPhoto deletes its source, which must never be the user's file).
     */
    fun newTempFile(suffix: String): File = File.createTempFile("otter", suffix)
}

object NoMedia : ConversationMedia
