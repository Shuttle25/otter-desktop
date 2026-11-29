package app.ottermsg.desktop.ui.main

import app.ottermsg.core.data.media.FileReaders
import app.ottermsg.core.data.messaging.ConversationStore
import app.ottermsg.core.data.messaging.GroupView
import app.ottermsg.core.data.news.NewsText
import app.ottermsg.core.data.push.ActiveConversation
import app.ottermsg.core.database.entity.ContactEntity
import app.ottermsg.core.database.entity.ConversationEntity
import app.ottermsg.core.database.entity.ConversationType
import app.ottermsg.core.database.entity.MessageEntity
import app.ottermsg.core.database.model.MessageKind
import app.ottermsg.proto.v1.GroupEvent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.logging.Level
import java.util.logging.Logger

/** Ready-to-render message (the phone's MessageUi, media reduced to placeholders until Task 9). */
data class MessageUi(
    val localId: Long, val outgoing: Boolean, val text: String, val sentMs: Long,
    val status: Int, val system: Boolean, val authorName: String,
    /** Stable author key (user id hex); a change starts a new series. */
    val authorKey: String = if (outgoing) "me" else authorName,
    val event: GroupEvent? = null,
    /** Incoming group message: the author's name at the start of a series. */
    val inGroup: Boolean = false,
    /** kind = PHOTO: «📷 Фото» above the caption ([text]). */
    val photo: Boolean = false,
    val resetName: String? = null,
    /** kind = NEWS: [text] is the announcement in the app's language; read-only. */
    val news: Boolean = false,
    val call: CallLineUi? = null,
    /** kind = SYSTEM_MEMBER (D104): "revoked" | "duplicate_invite". */
    val memberNote: String? = null,
    val keyChangedName: String? = null,
    /** kind = LOCATION: «📍 Место» (Task 9 draws the card); the coordinate fallback body is never shown. */
    val location: Boolean = false,
    /** kind = FILE: the shared file's name («📎 name»; "" when unreadable); [text] is the caption. */
    val fileName: String? = null,
) {
    val isEvent: Boolean get() = event != null || resetName != null || call != null || memberNote != null || keyChangedName != null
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
) {
    fun nameOf(id: ByteArray): String = names[id.hex()] ?: "?"
}

/** The phone's conversationUi (feature/conversation), without photo/location/file state (Task 9). */
fun conversationUi(
    conv: ConversationEntity?, msgs: List<MessageEntity>, group: GroupView?, contacts: List<ContactEntity>, me: ByteArray,
    zone: ZoneId, language: String, revoked: Set<String> = emptySet(), rekeying: Set<String> = emptySet(),
): ConversationUi {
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
            resetName = if (it.kind == MessageKind.SYSTEM_RESET) (names[it.senderId.hex()] ?: title) else null,
            news = it.kind == MessageKind.NEWS,
            call = if (it.kind == MessageKind.CALL) CallLineUi(it.callOutcome, it.callDurationS) else null,
            memberNote = if (it.kind == MessageKind.SYSTEM_MEMBER) it.systemData?.decodeToString() ?: "" else null,
            keyChangedName = if (it.kind == MessageKind.SYSTEM_KEY_CHANGED) (names[it.senderId.hex()] ?: title) else null,
            location = it.kind == MessageKind.LOCATION,
            fileName = if (it.kind == MessageKind.FILE) FileReaders.share(it)?.name.orEmpty() else null)
    }
    return ConversationUi(true, title, conv?.peerUserId ?: conv?.groupId ?: ByteArray(0), groupMessages(list, zone),
        msgs.lastOrNull { !it.outgoing && it.kind != MessageKind.SYSTEM_GROUP && it.kind != MessageKind.SYSTEM_RESET &&
            it.kind != MessageKind.SYSTEM_MEMBER && it.kind != MessageKind.SYSTEM_KEY_CHANGED }?.localId,
        isGroup = isGroup, family = group?.group?.family == true, memberCount = group?.members?.size ?: 0,
        canWrite = conv != null && !isNews && !peerRevoked && (!isGroup || group?.group?.iAmMember == true),
        me = me, names = names, isNews = isNews,
        peerRemoved = peerRevoked && !peerRekeying, peerRekeying = peerRekeying,
        muted = conv?.muted == true, unread = conv?.unread ?: 0)
}

/**
 * One open conversation (the middle pane): messages, the composer's text with its debounced draft, sending, retry and
 * delete, the mute bell, and reading: while [setVisible] is true the chat is the [ActiveConversation] (no alert for
 * it) and is marked read whenever something new arrives. Runs in a child of [parent]; [close] when the pane goes.
 */
@OptIn(FlowPreview::class)
class ConversationModel(
    val conversationId: Long,
    private val store: ConversationStore,
    private val parent: CoroutineScope,
    private val active: ActiveConversation = ActiveConversation(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
    zone: ZoneId = ZoneId.systemDefault(),
    language: () -> String = { Locale.getDefault().language },
    private val draftDebounceMs: Long = DRAFT_DEBOUNCE_MS,
) {
    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]))

    private class Parts(val conv: ConversationEntity?, val msgs: List<MessageEntity>, val group: GroupView?,
                        val contacts: List<ContactEntity>, val me: ByteArray)

    val ui: StateFlow<ConversationUi> = combine(
        combine(store.observeConversation(conversationId), store.observeMessages(conversationId), store.observeGroup(conversationId),
            store.observeContacts(), flow { emit(runCatching { withContext(io) { store.myId() } }.getOrDefault(ByteArray(0))) },
        ) { conv, msgs, group, contacts, me -> Parts(conv, msgs, group, contacts, me) },
        store.observeRevokedIds(), store.observeRekeyingIds(),
    ) { p, rev, rekeying -> conversationUi(p.conv, p.msgs, p.group, p.contacts, p.me, zone, language(), rev, rekeying) }
        .stateIn(scope, SharingStarted.Eagerly, ConversationUi())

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

    init {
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
        scope.launch {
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

    /** The pane is gone: no longer active, the unsaved draft written in [parent], reads stopped. */
    fun close() {
        setVisible(false)
        val t = _text.value
        if (t != savedDraft && savedDraft != null) parent.launch { saveDraft(t) }
        scope.cancel()
    }

    companion object {
        const val DRAFT_DEBOUNCE_MS = 500L
        private val log = Logger.getLogger("ConversationModel")
    }
}
