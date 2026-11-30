package app.ottermsg.desktop.ui.main

import app.ottermsg.core.data.media.DownloadResult
import app.ottermsg.core.data.media.FileReaders
import app.ottermsg.core.data.media.FileUi
import app.ottermsg.core.data.media.PhotoEdit
import app.ottermsg.core.data.media.SendFileResult
import app.ottermsg.desktop.files.PathPickedFile
import app.ottermsg.core.data.messaging.ConversationStore
import app.ottermsg.core.data.messaging.GroupView
import app.ottermsg.core.data.news.NewsText
import app.ottermsg.core.data.pins.PinRepository
import app.ottermsg.core.data.pins.PinStore
import app.ottermsg.core.data.push.ActiveConversation
import androidx.compose.ui.graphics.ImageBitmap
import app.ottermsg.core.database.entity.AttachmentEntity
import app.ottermsg.core.database.entity.ContactEntity
import app.ottermsg.core.database.entity.LiveLocationEntity
import app.ottermsg.core.database.entity.ConversationEntity
import app.ottermsg.core.database.entity.ConversationType
import app.ottermsg.core.database.entity.MessageEntity
import app.ottermsg.core.database.entity.PinEntity
import app.ottermsg.core.database.model.MessageKind
import app.ottermsg.proto.v1.GroupEvent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Path
import java.time.Instant
import javax.imageio.ImageIO
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.logging.Level
import java.util.logging.Logger

/** Ready-to-render message (the phone's MessageUi). */
data class MessageUi(
    val localId: Long, val outgoing: Boolean, val text: String, val sentMs: Long,
    val status: Int, val system: Boolean, val authorName: String,
    /** Stable author key (user id hex); a change starts a new series. */
    val authorKey: String = if (outgoing) "me" else authorName,
    val event: GroupEvent? = null,
    /** Incoming group message: the author's name at the start of a series. */
    val inGroup: Boolean = false,
    /** kind = PHOTO: the photo above the caption ([text]); [photoUi] null until its row is read. */
    val photo: Boolean = false,
    val photoUi: PhotoUi? = null,
    val resetName: String? = null,
    /** kind = NEWS: [text] is the announcement in the app's language; read-only. */
    val news: Boolean = false,
    val call: CallLineUi? = null,
    /** kind = SYSTEM_MEMBER (D104): "revoked" | "duplicate_invite". */
    val memberNote: String? = null,
    val keyChangedName: String? = null,
    /** kind = LOCATION: the card ([loc]); the coordinate fallback body is never shown. */
    val location: Boolean = false,
    val loc: LocationUi? = null,
    /** kind = FILE: the shared file's name ("" when unreadable); [text] is the caption; [file] null until its parts are read. */
    val fileName: String? = null,
    val file: FileUi? = null,
    /** kind = SYSTEM_PIN (D161): «… закрепил(а) «…»»; a silent event line. */
    val pinLine: PinLineUi? = null,
    /** D161: the menu offers «Закрепить» / «Открепить» (text, photo, file, location; news only in the news chat). */
    val pinnable: Boolean = false,
) {
    val isEvent: Boolean get() = event != null || resetName != null || call != null || memberNote != null || keyChangedName != null ||
        pinLine != null
}

data class CallLineUi(val outcome: Int, val durationS: Long)

sealed interface ConversationItem {
    val key: String
    data class DateChip(val date: LocalDate) : ConversationItem { override val key = "d$date" }
    data class Bubble(val message: MessageUi, val firstInGroup: Boolean, val lastInGroup: Boolean) : ConversationItem {
        override val key = "m${message.localId}"
    }
}

const val GROUP_GAP_MS = 5 * 60 * 1000L

/** The phone's groupMessages: oldest first with date chips; a series breaks on author, system line, date or a 5 min pause. */
fun groupMessages(list: List<MessageUi>, zone: ZoneId): List<ConversationItem> {
    fun date(m: MessageUi): LocalDate = Instant.ofEpochMilli(m.sentMs).atZone(zone).toLocalDate()
    fun breaks(a: MessageUi, b: MessageUi) =
        a.outgoing != b.outgoing || a.authorKey != b.authorKey || a.system || b.system || a.isEvent || b.isEvent ||
            date(a) != date(b) || b.sentMs - a.sentMs > GROUP_GAP_MS
    val out = ArrayList<ConversationItem>(list.size + 4)
    list.forEachIndexed { i, m ->
        val prev = list.getOrNull(i - 1)
        val next = list.getOrNull(i + 1)
        if (prev == null || date(prev) != date(m)) out += ConversationItem.DateChip(date(m))
        out += ConversationItem.Bubble(m, firstInGroup = prev == null || breaks(prev, m), lastInGroup = next == null || breaks(m, next))
    }
    return out
}

data class ConversationUi(
    /** False until the first database emission (the empty state must not flash while loading). */
    val loaded: Boolean = false,
    val title: String = "", val seed: ByteArray = ByteArray(0), val items: List<ConversationItem> = emptyList(),
    val lastIncomingId: Long? = null,
    val isGroup: Boolean = false, val family: Boolean = false, val memberCount: Int = 0,
    /** False for a group we left, the news chat, a removed or re-keying peer: the composer is replaced by a notice. */
    val canWrite: Boolean = true,
    val me: ByteArray = ByteArray(0),
    val names: Map<String, String> = emptyMap(),
    val isNews: Boolean = false,
    val peerRemoved: Boolean = false,
    val peerRekeying: Boolean = false,
    val muted: Boolean = false,
    val unread: Int = 0,
    /** D161: visible pins, newest first (the strip, the menu's «Открепить»). */
    val pins: List<PinUi> = emptyList(),
) {
    /** D161: pins can be shared here («У всех» / «У обоих»); else every pin is only on this device. */
    val canSharePins: Boolean get() = !isNews && canWrite

    fun nameOf(id: ByteArray): String = names[id.hex()] ?: "?"
}

/** The phone's conversationUi (feature/conversation); [live] = live location rows by message id (hex) at [now]. */
fun conversationUi(
    conv: ConversationEntity?, msgs: List<MessageEntity>, group: GroupView?, contacts: List<ContactEntity>, me: ByteArray,
    zone: ZoneId, language: String, revoked: Set<String> = emptySet(), rekeying: Set<String> = emptySet(),
    photos: Map<Long, AttachmentEntity> = emptyMap(), files: Map<Long, FileUi> = emptyMap(),
    live: Map<String, LiveLocationEntity> = emptyMap(), now: Long = 0,
    pins: List<PinEntity> = emptyList(),
): ConversationUi {
    val byMessageId = msgs.associateBy { it.messageId.hex() }
    val title = conv?.title.orEmpty()
    val names = contacts.associate { it.userId.hex() to it.displayName }
    val isGroup = conv?.groupId != null
    val isNews = conv?.type == ConversationType.NEWS
    val peerRevoked = !isGroup && !isNews && conv?.peerUserId?.hex() in revoked
    val peerRekeying = peerRevoked && conv?.peerUserId?.hex() in rekeying
    val list = msgs.map {
        val author = when {
            it.outgoing -> ""
            isGroup -> names[it.senderId.hex()] ?: "?"
            else -> title
        }
        val text = when (it.kind) {
            MessageKind.LOCATION -> ""
            MessageKind.FILE -> FileReaders.caption(it)
            MessageKind.NEWS -> NewsText.of(it.systemData, language) ?: it.body
            else -> it.body
        }
        MessageUi(it.localId, it.outgoing, text, it.sentMs, it.status, it.kind == MessageKind.SYSTEM_UNDECRYPTABLE, author,
            authorKey = if (it.outgoing) "me" else it.senderId.hex(),
            event = if (it.kind == MessageKind.SYSTEM_GROUP) parseGroupEvent(it.systemData) else null,
            inGroup = isGroup && !it.outgoing,
            photo = it.kind == MessageKind.PHOTO,
            photoUi = if (it.kind == MessageKind.PHOTO) photos[it.localId]?.let(::photoUi) else null,
            resetName = if (it.kind == MessageKind.SYSTEM_RESET) (names[it.senderId.hex()] ?: title) else null,
            news = it.kind == MessageKind.NEWS,
            call = if (it.kind == MessageKind.CALL) CallLineUi(it.callOutcome, it.callDurationS) else null,
            memberNote = if (it.kind == MessageKind.SYSTEM_MEMBER) it.systemData?.decodeToString() ?: "" else null,
            keyChangedName = if (it.kind == MessageKind.SYSTEM_KEY_CHANGED) (names[it.senderId.hex()] ?: title) else null,
            location = it.kind == MessageKind.LOCATION,
            loc = if (it.kind == MessageKind.LOCATION) LocationMapping.ui(it.systemData, live[it.messageId.hex()], now, zone) else null,
            fileName = if (it.kind == MessageKind.FILE) FileReaders.share(it)?.name.orEmpty() else null,
            file = if (it.kind == MessageKind.FILE) files[it.localId] else null,
            pinLine = if (it.kind == MessageKind.SYSTEM_PIN) pinLine(it, byMessageId, names[it.senderId.hex()] ?: title) else null,
            pinnable = it.kind in PinRepository.PINNABLE && (it.kind != MessageKind.NEWS || isNews))
    }
    return ConversationUi(true, title, conv?.peerUserId ?: conv?.groupId ?: ByteArray(0), groupMessages(list, zone),
        msgs.lastOrNull { !it.outgoing && it.kind != MessageKind.SYSTEM_GROUP && it.kind != MessageKind.SYSTEM_RESET &&
            it.kind != MessageKind.SYSTEM_MEMBER && it.kind != MessageKind.SYSTEM_KEY_CHANGED &&
            it.kind != MessageKind.SYSTEM_PIN }?.localId,
        isGroup = isGroup, family = group?.group?.family == true, memberCount = group?.members?.size ?: 0,
        canWrite = conv != null && !isNews && !peerRevoked && (!isGroup || group?.group?.iAmMember == true),
        me = me, names = names, isNews = isNews,
        peerRemoved = peerRevoked && !peerRekeying, peerRekeying = peerRekeying,
        muted = conv?.muted == true, unread = conv?.unread ?: 0,
        pins = pinUis(pins, msgs, names, isGroup, title))
}

/** A photo waiting in the send sheet; [temp] = Otter's own copy (a pasted image), deleted once sent or dropped. */
data class PendingPhoto(val file: File, val temp: Boolean = false)

/**
 * One open conversation (the middle pane): messages, the composer's text with its debounced draft, sending, retry and
 * delete, the mute bell, and reading: while [setVisible] is true the chat is the [ActiveConversation] (no alert for
 * it) and is marked read whenever something new arrives. Photos and files (D156): the send sheets ([pendingPhoto],
 * [pendingFile]), downloads, opening and saving through [media]. Reads run in a child of [parent]; sends and draft
 * saves run in [work] (app lifetime), so neither closing the chat nor quitting cuts them. [close] when the pane goes.
 * With [autoStart] false nothing runs until [start] (the window creates it during composition, starts it in an effect).
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class ConversationModel(
    val conversationId: Long,
    private val store: ConversationStore,
    private val parent: CoroutineScope,
    private val active: ActiveConversation = ActiveConversation(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
    zone: ZoneId = ZoneId.systemDefault(),
    language: () -> String = { Locale.getDefault().language },
    private val draftDebounceMs: Long = DRAFT_DEBOUNCE_MS,
    private val media: ConversationMedia = NoMedia,
    private val clock: () -> Long = System::currentTimeMillis,
    private val work: AppWork = AppWork(parent),
    autoStart: Boolean = true,
    /** D161: pinned messages. */
    private val pins: PinStore = PinStore.NONE,
) {
    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]))
    /** Quit writes the unsaved draft before the engine stops (registered by [start]). */
    private var unregisterQuit: (() -> Unit)? = null
    private var started = false

    private class Parts(val conv: ConversationEntity?, val msgs: List<MessageEntity>, val group: GroupView?,
                        val contacts: List<ContactEntity>, val me: ByteArray, val pins: List<PinEntity>)

    private class MediaParts(val photos: Map<Long, AttachmentEntity>, val files: Map<Long, FileUi>,
                             val live: Map<String, LiveLocationEntity>, val now: Long)

    /** Live rows by message id with the time to show them at: re-read every 30 s while a share can still change. */
    private val liveNow: Flow<Pair<Map<String, LiveLocationEntity>, Long>> =
        store.observeLiveLocations(conversationId).flatMapLatest { rows ->
            val byId = rows.associateBy { it.messageId.hex() }
            if (rows.none { LocationMapping.ticking(it, clock()) }) flowOf(byId to clock())
            else flow { while (true) { emit(byId to clock()); delay(LIVE_TICK_MS) } }
        }

    private val uiFlow: Flow<ConversationUi> = combine(
        combine(store.observeConversation(conversationId), store.observeMessages(conversationId), store.observeGroup(conversationId),
            store.observeContacts(),
            combine(flow { emit(runCatching { withContext(io) { store.myId() } }.getOrDefault(ByteArray(0))) },
                pins.observe(conversationId)) { me, rows -> me to rows },
        ) { conv, msgs, group, contacts, (me, pins) -> Parts(conv, msgs, group, contacts, me, pins) },
        store.observeRevokedIds(), store.observeRekeyingIds(),
        combine(media.photos(conversationId), media.files(conversationId), liveNow) { ph, f, (live, now) -> MediaParts(ph, f, live, now) },
    ) { p, rev, rekeying, mp ->
        conversationUi(p.conv, p.msgs, p.group, p.contacts, p.me, zone, language(), rev, rekeying, mp.photos, mp.files, mp.live, mp.now,
            p.pins)
    }
    private val _ui = MutableStateFlow(ConversationUi())
    val ui: StateFlow<ConversationUi> = _ui

    private val _text = MutableStateFlow("")
    val text: StateFlow<String> = _text
    private val _sending = MutableStateFlow(false)
    val sending: StateFlow<Boolean> = _sending
    private val _sent = MutableSharedFlow<Long>(extraBufferCapacity = 1)
    /** Emits after an own message was stored (the list scrolls to the bottom). */
    val sent: SharedFlow<Long> = _sent
    private val _muteEvents = MutableSharedFlow<Boolean>(extraBufferCapacity = 4)
    val muteEvents: SharedFlow<Boolean> = _muteEvents

    private val visible = MutableStateFlow(false)
    @Volatile private var savedDraft: String? = null
    private val muteLock = Mutex()

    init { if (autoStart) start() }

    /** Starts the reads, the draft and the quit hook (once; never after [close]). */
    fun start() {
        if (started || closed) return
        started = true
        unregisterQuit = work.onQuit { flushDraft() }
        scope.launch { uiFlow.collect { _ui.value = it } }
        scope.launch {
            val draft = store.observeConversation(conversationId).filterNotNull().first().draft
            savedDraft = draft
            if (_text.value.isEmpty()) _text.value = draft
            _text.drop(1).debounce(draftDebounceMs).collect { saveDraft(it) }
        }
        // visible = read: on showing and whenever a new incoming message arrives while shown
        scope.launch {
            combine(visible, ui.map { it.loaded to it.lastIncomingId }.distinctUntilChanged()) { v, (loaded, _) -> v && loaded }
                .collect { if (it) markRead() }
        }
    }

    private suspend fun saveDraft(t: String) {
        if (t == savedDraft) return
        try { withContext(io) { store.setDraft(conversationId, t) }; savedDraft = t } catch (e: Exception) {
            log.log(Level.WARNING, "draft not saved: ${e.javaClass.simpleName}")
        }
    }

    private suspend fun markRead() {
        try { withContext(io) { store.markConversationRead(conversationId) } } catch (e: Exception) {
            log.log(Level.WARNING, "mark read failed: ${e.javaClass.simpleName}")
        }
    }

    fun onText(v: String) { _text.value = v }

    /**
     * Sends the trimmed text; blank text and a send already in flight are ignored. The field is cleared only once the
     * message is safely in the local queue (and only if it was not edited meanwhile).
     */
    fun send() {
        val t = _text.value
        if (t.isBlank() || _sending.value) return
        _sending.value = true
        work.launch { // app lifetime: closing the chat or quitting doesn't cut the send
            try {
                val id = withContext(io) { store.sendText(conversationId, t.trim()) }
                if (id != null) {
                    if (_text.value == t) { _text.value = ""; savedDraft = "" } // sendText clears the stored draft
                    _sent.tryEmit(id)
                }
            } catch (e: Exception) {
                log.log(Level.WARNING, "send failed: ${e.javaClass.simpleName}")
            } finally {
                _sending.value = false
            }
        }
    }

    fun retry(localId: Long) { scope.launch { runCatching { withContext(io) { store.retry(localId) } } } }
    fun delete(localId: Long) { scope.launch { runCatching { withContext(io) { store.deleteLocal(localId) } } } }

    /** The bell: one tap at a time, each from the stored flag after the previous write. */
    fun toggleMute() {
        scope.launch {
            muteLock.withLock {
                val muted = store.observeConversation(conversationId).first()?.muted != true
                withContext(io) { store.setMuted(conversationId, muted) }
                _muteEvents.tryEmit(muted)
            }
        }
    }

    /** True while the chat is on screen in a focused window. */
    fun setVisible(v: Boolean) {
        if (v) active.id = conversationId else if (active.id == conversationId) active.id = null
        visible.value = v
    }

    /** Writes the composer's text as the draft now, unless it is already stored (or the stored one isn't read yet). */
    suspend fun flushDraft() {
        if (savedDraft == null) return
        saveDraft(_text.value)
    }

    /** The pane is gone: no longer active, the unsaved draft written in [work], reads stopped. */
    fun close() {
        setVisible(false)
        unregisterQuit?.invoke()
        val t = _text.value
        if (t != savedDraft && savedDraft != null) work.launch { saveDraft(t) }
        // a pasted image never outlives its chat, but one being sent is the send's to drop (it still reads the file)
        closed = true
        if (!photoInFlight) dropTemp(_pendingPhoto.value)
        scope.cancel()
    }

    // ---- photos and files (D156) ----
    private val _pendingPhoto = MutableStateFlow<PendingPhoto?>(null)
    val pendingPhoto: StateFlow<PendingPhoto?> = _pendingPhoto
    private val _photoOriginal = MutableStateFlow(false)
    /** «Без сжатия» in the photo sheet: off for every new photo. */
    val photoOriginal: StateFlow<Boolean> = _photoOriginal
    private val _photoEdit = MutableStateFlow<PhotoEdit?>(null)
    /** D159: the editor's crop/turn/mirror for the photo in the sheet; null = unedited (every new photo starts so). */
    val photoEdit: StateFlow<PhotoEdit?> = _photoEdit
    private val _stripChoice = MutableStateFlow<String?>(null)
    /** The caption of an original photo whose format can't be cleaned: «Сжать» / «Отправить как есть» / «Отмена». */
    val stripChoice: StateFlow<String?> = _stripChoice
    private val _pendingFile = MutableStateFlow<Path?>(null)
    val pendingFile: StateFlow<Path?> = _pendingFile
    /** close() ran / a photo send is running in [work]: whichever ends last drops a pasted image (both may; delete is idempotent). */
    @Volatile private var closed = false
    @Volatile private var photoInFlight = false
    private val _attachSending = MutableStateFlow(false)
    val attachSending: StateFlow<Boolean> = _attachSending
    private val _fileEvents = MutableSharedFlow<FileEvent>(extraBufferCapacity = 4)
    /** One-off photo/file results for the snackbar. */
    val fileEvents: SharedFlow<FileEvent> = _fileEvents

    /** Shows the photo sheet for [file] (compressed unless «Без сжатия» is switched on). */
    fun pickPhoto(file: File, temp: Boolean = false) {
        dropTemp(_pendingPhoto.value?.takeIf { it.file != file })
        _photoOriginal.value = false
        _photoEdit.value = null
        _pendingPhoto.value = PendingPhoto(file, temp)
    }

    fun pickFile(path: Path) { _pendingFile.value = path }

    /** Files dropped on the conversation: the first regular one; images go to the photo sheet, others to the file sheet. */
    fun onDropped(files: List<File>) {
        val f = files.firstOrNull { it.isFile } ?: return
        if (isImageName(f.name)) pickPhoto(f) else pickFile(f.toPath())
    }

    /** Ctrl+V with an image: written as a PNG into the app's cache, then the photo sheet. */
    fun pasteImage(image: BufferedImage) {
        scope.launch {
            val f = runCatching { withContext(io) { media.newTempFile(".png").also { ImageIO.write(image, "png", it) } } }.getOrNull()
            if (f != null && f.length() > 0) pickPhoto(f, temp = true) else _fileEvents.tryEmit(FileEvent.PhotoUnreadable)
        }
    }

    fun setPhotoOriginal(on: Boolean) { _photoOriginal.value = on }

    /** D159: the editor's «Готово»; an identity edit means none. */
    fun setPhotoEdit(e: PhotoEdit?) { _photoEdit.value = e?.takeUnless { it.isIdentity } }

    /**
     * «Отправить» in the photo sheet: one send at a time, sealed in [parent] so closing the chat doesn't lose it. The
     * edit (D159) goes with either path; an edited photo that can't be rendered says «Не удалось изменить фото».
     */
    fun sendPhoto(caption: String) = sendPhoto(caption, _photoOriginal.value)

    private fun sendPhoto(caption: String, original: Boolean, asIs: Boolean = false) {
        val p = _pendingPhoto.value ?: return
        if (_attachSending.value) return
        _attachSending.value = true
        photoInFlight = true
        val edit = _photoEdit.value
        val sealing = work.async {
            try { runCatching {
                withContext(io) {
                    if (original) media.sendOriginalPhoto(conversationId, p.file, caption, asIs, edit)
                    else {
                        // the engine deletes the source it compressed: hand it Otter's own copy, never the user's file
                        val src = if (p.temp) p.file else media.newTempFile(".img").also { copy ->
                            try { p.file.copyTo(copy, overwrite = true) } catch (e: Exception) { copy.delete(); throw e }
                        }
                        val id = try { store.sendPhoto(conversationId, src, caption, edit) } catch (e: Exception) { null.also { log.log(Level.WARNING, "photo not sent: ${e.javaClass.simpleName}") } }
                        if (id == null && src != p.file) src.delete()
                        (if (id != null) SendFileResult.Ok else SendFileResult.Unreadable) to id
                    }
                }
            }.getOrElse { log.log(Level.WARNING, "photo not sent: ${it.javaClass.simpleName}"); SendFileResult.Unreadable to null }
            } finally {
                photoInFlight = false
                if (closed) dropTemp(p) // the chat closed mid-send: nobody else will
            }
        }
        scope.launch {
            try {
                val (r, id) = sealing.await()
                when {
                    r == SendFileResult.NeedsChoice -> _stripChoice.value = caption
                    id != null -> { _photoOriginal.value = false; _photoEdit.value = null; _pendingPhoto.value = null; dropTemp(p); attachSent(id) }
                    edit != null && r == SendFileResult.Unreadable -> _fileEvents.tryEmit(FileEvent.EditFailed)
                    !original -> _fileEvents.tryEmit(FileEvent.PhotoUnreadable)
                    else -> _fileEvents.tryEmit(fileEvent(r))
                }
            } finally { _attachSending.value = false }
        }
    }

    /** «Сжать»: the usual compressed photo. */
    fun compressInstead() { val c = _stripChoice.value ?: return; _stripChoice.value = null; sendPhoto(c, original = false) }
    /** «Отправить как есть»: the original unchanged, location included. */
    fun sendAsIs() { val c = _stripChoice.value ?: return; _stripChoice.value = null; sendPhoto(c, original = true, asIs = true) }
    fun dismissStripChoice() { _stripChoice.value = null }

    /** Closes the photo sheet; the composer text stays. */
    fun cancelPhoto() {
        dropTemp(_pendingPhoto.value)
        _pendingPhoto.value = null
        _photoOriginal.value = false
        _photoEdit.value = null
        _stripChoice.value = null
    }

    /** «Отправить» in the file sheet: any result closes it (a refusal won't change on a second try); Ok clears the composer. */
    fun sendFile(caption: String) {
        val path = _pendingFile.value ?: return
        if (_attachSending.value) return
        _attachSending.value = true
        val sealing = work.async {
            runCatching { withContext(io) { media.sendFile(conversationId, PathPickedFile(path), caption) } }
                .getOrElse { log.log(Level.WARNING, "file not sent: ${it.javaClass.simpleName}"); SendFileResult.Unreadable to null }
        }
        scope.launch {
            try {
                val (r, id) = sealing.await()
                _pendingFile.value = null
                if (id != null) attachSent(id) else _fileEvents.tryEmit(fileEvent(r))
            } finally { _attachSending.value = false }
        }
    }

    fun closeFileSheet() { _pendingFile.value = null }

    private fun attachSent(id: Long) {
        _text.value = ""
        _sent.tryEmit(id)
    }

    private fun dropTemp(p: PendingPhoto?) {
        if (p?.temp == true) work.launch { runCatching { withContext(io) { p.file.delete() } } }
    }

    fun downloadPhoto(localId: Long) { scope.launch { runCatching { media.downloadPhoto(localId) } } }
    fun downloadFile(localId: Long) {
        scope.launch { if (runCatching { media.downloadFile(localId) }.getOrNull() == DownloadResult.NoSpace) _fileEvents.tryEmit(FileEvent.NoSpace) }
    }
    fun cancelFile(localId: Long) { scope.launch { runCatching { media.cancelFile(localId) } } }
    /** «Открыть»: decrypted into the private open folder and handed to the system; «Нет приложения…» when that fails. */
    fun openFile(localId: Long) { scope.launch { if (runCatching { media.openFile(localId) }.getOrDefault(false) != true) _fileEvents.tryEmit(FileEvent.NoApp) } }
    fun saveFile(localId: Long) { scope.launch { saved(runCatching { media.saveFile(localId) }.getOrNull()) } }
    fun savePhoto(localId: Long) { scope.launch { saved(runCatching { media.savePhoto(localId) }.getOrNull()) } }
    private fun saved(f: File?) { _fileEvents.tryEmit(if (f != null) FileEvent.Saved(f.name) else FileEvent.SaveFailed) }

    // ---- «Показать в чате» (D149) ----
    private val _jumpTo = MutableStateFlow<Long?>(null)
    /** A message the list should scroll to (consumed with [jumpDone] once it is on screen). */
    val jumpTo: StateFlow<Long?> = _jumpTo
    private val _highlight = MutableStateFlow<Long?>(null)
    /** The message briefly highlighted after «Показать в чате». */
    val highlight: StateFlow<Long?> = _highlight
    private var highlightJob: Job? = null

    /**
     * Scrolls the conversation to message [localId]; the list highlights it for [HIGHLIGHT_MS] once there ([jumpDone]).
     * A message that never shows up (deleted, not loaded) drops the request after [HIGHLIGHT_MS], so it can't fire later.
     */
    fun showInChat(localId: Long) {
        highlightJob?.cancel()
        _highlight.value = null
        _jumpTo.value = localId
        highlightJob = scope.launch { delay(HIGHLIGHT_MS); if (_jumpTo.value == localId) _jumpTo.value = null }
    }

    /** The list scrolled to [localId]: highlighted now, the highlight fades after [HIGHLIGHT_MS]. */
    fun jumpDone(localId: Long) {
        if (_jumpTo.value != localId) return
        _jumpTo.value = null
        _highlight.value = localId
        highlightJob?.cancel()
        highlightJob = scope.launch { delay(HIGHLIGHT_MS); if (_highlight.value == localId) _highlight.value = null }
    }

    // ---- pinned messages (D161) ----
    private val _pinIndex = MutableStateFlow(0)
    /** The strip's pin (index into [ConversationUi.pins], newest = 0). */
    val pinIndex: StateFlow<Int> = _pinIndex

    /** Pins message [localId] here, or for everyone when [shared]; in [work], like sends. */
    fun pin(localId: Long, shared: Boolean) = pinChange("pin") { pins.pin(localId, shared) }

    /** Unpins message [localId]; a shared pin with [everyone] = false is only hidden here. */
    fun unpin(localId: Long, everyone: Boolean) = pinChange("unpin") { pins.unpin(localId, everyone) }

    private fun pinChange(what: String, change: suspend () -> Boolean) {
        work.launch {
            try { withContext(io) { change() } } catch (e: Exception) { log.log(Level.WARNING, "$what failed: ${e.javaClass.simpleName}") }
        }
    }

    /** The local id the strip shows now, advancing the strip to the next older pin (cycles); null: no pins. */
    private fun nextPin(): Long? {
        val list = _ui.value.pins
        if (list.isEmpty()) return null
        val i = _pinIndex.value.mod(list.size)
        _pinIndex.value = (i + 1) % list.size
        return list[i].localId
    }

    /** A click on the strip: the chat jumps to that pin's message ([showInChat]) and the strip shows the next older one. */
    fun onPinStripTap() { nextPin()?.let { showInChat(it) } }

    suspend fun photo(localId: Long, maxPx: Int): ImageBitmap? = media.photo(localId, maxPx)
    fun photoCorrupt(localId: Long): Boolean = media.corrupt(localId)
    suspend fun thumb(localId: Long, bytes: ByteArray?): ImageBitmap? = media.thumb(localId, bytes)
    suspend fun original(localId: Long, maxPx: Int): ImageBitmap? = media.original(localId, maxPx)

    companion object {
        const val DRAFT_DEBOUNCE_MS = 500L
        const val LIVE_TICK_MS = 30_000L
        const val HIGHLIGHT_MS = 2_000L
        val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")
        fun isImageName(name: String) = name.substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS
        private val log = Logger.getLogger("ConversationModel")
    }
}
