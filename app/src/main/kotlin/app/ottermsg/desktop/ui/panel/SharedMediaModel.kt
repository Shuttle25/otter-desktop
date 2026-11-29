package app.ottermsg.desktop.ui.panel

import app.ottermsg.core.data.media.FileItem
import app.ottermsg.core.data.media.FileState
import app.ottermsg.core.data.media.FileUi
import app.ottermsg.core.data.media.LinkItem
import app.ottermsg.core.data.media.MediaItem
import app.ottermsg.core.data.media.PlaceItem
import app.ottermsg.core.data.media.SharedItem
import app.ottermsg.core.data.media.SharedMediaSource
import app.ottermsg.core.data.media.byMonth
import app.ottermsg.core.data.messaging.ConversationStore
import app.ottermsg.core.database.entity.AttachmentEntity
import app.ottermsg.core.database.entity.ContactEntity
import app.ottermsg.core.database.entity.ConversationEntity
import app.ottermsg.core.database.entity.LiveLocationEntity
import app.ottermsg.core.database.model.AttachmentState
import app.ottermsg.desktop.files.RiskyTypes
import app.ottermsg.desktop.ui.main.ConversationMedia
import app.ottermsg.desktop.ui.main.hex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One month of a tab, newest first. */
data class Section<T>(val title: String, val items: List<T>)

/** [sender] null = «Вы»; [name] is an original photo's file name; [thumb] the sender's small JPEG. */
data class PhotoCell(val item: MediaItem, val state: FileState, val sender: String?, val date: String, val name: String? = null,
                     val thumb: ByteArray? = null, val file: FileUi? = null)

/** [risky]: the desktop's list ([RiskyTypes]) by the sanitized name. */
data class FileRow(val item: FileItem, val file: FileUi?, val sender: String?, val date: String) {
    val risky: Boolean get() = file != null && RiskyTypes.risky(file.name)
}

/** [domain]: the host of a URL (no `www.`), or the `@username` itself. */
data class LinkRow(val item: LinkItem, val domain: String, val sender: String?, val date: String)

enum class PlaceStatus { PIN, LIVE, ENDED }

data class PlaceRow(val item: PlaceItem, val coords: String, val sender: String?, val date: String, val status: PlaceStatus)

/**
 * D149: «Вложения» of one chat (the phone's SharedMediaViewModel): Фото · Файлы · Ссылки · Места by month, newest first,
 * the files' «Поиск по названию». Reads only this computer's own data; the lists are null until first read.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SharedMediaModel(
    private val cid: Long, store: ConversationStore, source: SharedMediaSource, media: ConversationMedia,
    scope: CoroutineScope, private val zone: ZoneId, private val locale: Locale, private val now: () -> Long,
) {
    /** Sender names: null for own items, the contact's name, else the 1:1 chat's title. */
    private class Names(conv: ConversationEntity?, contacts: List<ContactEntity>) {
        private val byId = contacts.associate { it.userId.hex() to it.displayName }
        private val fallback = if (conv?.groupId == null) conv?.title else null
        fun of(item: SharedItem): String? = if (item.outgoing) null else byId[item.senderId.hex()] ?: fallback ?: "?"
    }

    private val names: Flow<Names> = combine(store.observeConversation(cid), store.observeContacts()) { c, cs -> Names(c, cs) }
    private val dateFormat = DateTimeFormatter.ofPattern("d MMM", locale)
    private fun date(ms: Long): String = dateFormat.format(Instant.ofEpochMilli(ms).atZone(zone))
    private fun <T : SharedItem, R> sections(items: List<T>, row: (T) -> R): List<Section<R>> =
        byMonth(items, zone, locale).map { s -> Section(s.title, s.items.map(row)) }

    private val details: Flow<Map<Long, FileUi>> = media.files(cid).shareIn(scope, SharingStarted.Eagerly, replay = 1)

    val photos: StateFlow<List<Section<PhotoCell>>?> = combine(source.observePhotos(cid), media.photos(cid), details, names) { items, atts, files, n ->
        sections(items) { item ->
            if (item.kind == MediaItem.Kind.PHOTO) {
                val a = atts[item.localId]
                PhotoCell(item, photoState(a), n.of(item), date(item.sentMs), thumb = a?.thumb)
            } else files[item.localId].let { f -> PhotoCell(item, f?.state ?: FileState.INVALID, n.of(item), date(item.sentMs), f?.name, f?.thumb, f) }
        }
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, null)

    private val _query = MutableStateFlow("")
    /** «Поиск по названию» on the Files tab (local only). */
    val query: StateFlow<String> = _query
    fun onQuery(q: String) { _query.value = q }

    val files: StateFlow<List<Section<FileRow>>?> = combine(source.observeFiles(cid), details, names, _query) { items, files, n, q ->
        sections(filterFiles(items, files, q)) { FileRow(it, files[it.localId], n.of(it), date(it.sentMs)) }
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, null)

    val links: StateFlow<List<Section<LinkRow>>?> = combine(source.observeLinks(cid), names) { items, n ->
        sections(items) { LinkRow(it, it.url?.let(::domainOf) ?: it.text, n.of(it), date(it.sentMs)) }
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, null)

    /** Live share rows with the time they were read at; re-read every [LIVE_TICK_MS] while any is still live. */
    private val live: Flow<Pair<Map<String, LiveLocationEntity>, Long>> = store.observeLiveLocations(cid).flatMapLatest { rows ->
        val byId = rows.associateBy { it.messageId.hex() }
        flow {
            while (true) {
                val t = now()
                emit(byId to t)
                if (rows.none { ticking(it, t) }) break
                delay(LIVE_TICK_MS)
            }
        }
    }

    val places: StateFlow<List<Section<PlaceRow>>?> = combine(source.observePlaces(cid), names, live) { items, n, (rows, t) ->
        sections(items) { p ->
            val status = when {
                !p.live -> PlaceStatus.PIN
                rows[p.messageId.hex()]?.let { ticking(it, t) } == true -> PlaceStatus.LIVE
                else -> PlaceStatus.ENDED
            }
            PlaceRow(p, coords(p.latE7, p.lonE7), n.of(p), date(p.sentMs), status)
        }
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, null)

    companion object {
        const val LIVE_TICK_MS = 30_000L
    }
}

/** The files whose name contains [query] (trimmed, case-insensitive); all of them for a blank query. */
fun filterFiles(items: List<FileItem>, files: Map<Long, FileUi>, query: String): List<FileItem> {
    val needle = query.trim()
    return if (needle.isEmpty()) items else items.filter { files[it.localId]?.name?.contains(needle, ignoreCase = true) == true }
}

private fun ticking(row: LiveLocationEntity, now: Long) = !row.stopped && row.liveUntilMs > now

/** A compressed photo's tile state from its attachment row (an own photo is here while it uploads). */
fun photoState(a: AttachmentEntity?): FileState = when (a?.state) {
    null -> FileState.GONE
    AttachmentState.REMOTE -> FileState.REMOTE
    AttachmentState.QUEUED -> FileState.MOVING
    AttachmentState.FAILED, AttachmentState.UPLOAD_FAILED, AttachmentState.UPLOAD_QUOTA -> FileState.FAILED
    AttachmentState.GONE -> FileState.GONE
    AttachmentState.NOT_IN_BACKUP -> FileState.NOT_IN_BACKUP
    else -> FileState.READY
}

/** «55.75580, 37.61730». */
fun coords(latE7: Int, lonE7: Int): String = String.format(Locale.US, "%.5f, %.5f", latE7 / 1e7, lonE7 / 1e7)

/** `https://www.Example.org:8080/a` → `example.org`. */
fun domainOf(url: String): String =
    url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@')
        .substringBefore(':').lowercase(Locale.ROOT).removePrefix("www.")
