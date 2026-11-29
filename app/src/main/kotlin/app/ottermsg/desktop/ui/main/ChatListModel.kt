package app.ottermsg.desktop.ui.main

import app.ottermsg.core.data.news.NewsText
import app.ottermsg.core.database.entity.ConversationType
import app.ottermsg.core.database.model.ConversationSummary
import app.ottermsg.core.database.model.MessageKind
import app.ottermsg.core.network.ConnectionState
import app.ottermsg.proto.v1.GroupEvent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the chat list reads from the engine ([EngineChatSource] is the real one; a fake in tests). */
interface ChatSource {
    /** Newest activity first (ConversationDao.observeSummaries). */
    fun summaries(): Flow<List<ConversationSummary>>
    /** Display names by user id hex of every account ever accepted (group previews and events). */
    fun names(): Flow<Map<String, String>>
    /** True after this session's first directory sync (the no-chats state must not flash while loading). */
    val directorySynced: Flow<Boolean>
    val connection: StateFlow<ConnectionState>
    suspend fun myId(): ByteArray
    suspend fun setMuted(conversationId: Long, muted: Boolean)
}

/** One row of the chat list: the phone's ChatRow (feature/chats), texts left to the UI. */
data class ChatRow(
    val id: Long, val title: String,
    /** Stable avatar colour seed (peer user id / group id). */
    val seed: ByteArray,
    /** Preview text, or null for an empty conversation (or a location). */
    val preview: String?,
    val previewIsSystem: Boolean, val outgoing: Boolean, val status: Int?,
    val time: String, val unread: Int,
    val isGroup: Boolean = false, val family: Boolean = false,
    /** Incoming group message: the author's name («Имя: текст»). */
    val authorName: String? = null,
    val event: GroupEvent? = null,
    val photo: Boolean = false,
    val resetBy: String? = null,
    val keyChangedBy: String? = null,
    /** The «Новости Выдры» chat (D64): localized title and the otter avatar in the UI. */
    val news: Boolean = false,
    /** Last item is a call line (D80): CallOutcome.code and duration. */
    val callOutcome: Int? = null, val callDurationS: Long = 0,
    val location: LocationPreview? = null,
    /** D146: 🔕 after the title, grey unread badge. */
    val muted: Boolean = false,
    val file: Boolean = false,
)

enum class LocationPreview { PIN, LIVE }

internal fun locationPreview(systemData: ByteArray?): LocationPreview {
    val live = systemData?.let { runCatching { app.ottermsg.proto.v1.Location.parseFrom(it).livePeriodS != 0 }.getOrNull() } == true
    return if (live) LocationPreview.LIVE else LocationPreview.PIN
}

fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }

/** Display names by user id hex. */
class Names(private val byId: Map<String, String>) {
    fun of(id: ByteArray): String = byId[id.hex()] ?: "?"
    companion object { val Empty = Names(emptyMap()) }
}

/** The phone's chatRows (feature/chats): time "HH:mm" today, "d MMM" otherwise. */
fun chatRows(list: List<ConversationSummary>, nowMs: Long, zone: ZoneId, locale: Locale, names: Names = Names.Empty): List<ChatRow> {
    val today: LocalDate = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val hm = DateTimeFormatter.ofPattern("HH:mm", locale)
    val dm = DateTimeFormatter.ofPattern("d MMM", locale)
    return list.sortedByDescending { it.lastActivityMs }.map { s ->
        val t = Instant.ofEpochMilli(s.lastActivityMs).atZone(zone)
        val call = s.lastKind == MessageKind.CALL
        val location = s.lastKind == MessageKind.LOCATION
        ChatRow(
            id = s.id, title = s.title, seed = s.seed,
            preview = when {
                s.lastKind == MessageKind.SYSTEM_UNDECRYPTABLE || s.lastKind == MessageKind.SYSTEM_GROUP ||
                    s.lastKind == MessageKind.SYSTEM_RESET || s.lastKind == MessageKind.SYSTEM_KEY_CHANGED -> ""
                location -> null
                s.lastKind == MessageKind.NEWS -> NewsText.of(s.lastSystemData, locale.language) ?: s.lastBody
                else -> s.lastBody
            },
            previewIsSystem = s.lastKind == MessageKind.SYSTEM_UNDECRYPTABLE,
            outgoing = s.lastOutgoing == true,
            status = if (s.lastOutgoing == true && !call) s.lastStatus else null,
            time = if (t.toLocalDate() == today) hm.format(t) else dm.format(t),
            unread = s.unread,
            isGroup = s.groupId != null, family = s.family,
            authorName = if (s.groupId != null && s.lastOutgoing == false && (s.lastKind == MessageKind.TEXT ||
                    s.lastKind == MessageKind.PHOTO || s.lastKind == MessageKind.FILE || location))
                s.lastSenderId?.let(names::of) else null,
            event = if (s.lastKind == MessageKind.SYSTEM_GROUP) parseGroupEvent(s.lastSystemData) else null,
            photo = s.lastKind == MessageKind.PHOTO,
            resetBy = if (s.lastKind == MessageKind.SYSTEM_RESET) s.title else null,
            keyChangedBy = if (s.lastKind != MessageKind.SYSTEM_KEY_CHANGED) null
                else if (s.groupId != null) s.lastSenderId?.let(names::of) ?: s.title else s.title,
            news = s.type == ConversationType.NEWS,
            callOutcome = if (call) s.lastCallOutcome ?: 0 else null, callDurationS = if (call) s.lastCallDurationS ?: 0 else 0,
            location = if (location) locationPreview(s.lastSystemData) else null,
            muted = s.muted,
            file = s.lastKind == MessageKind.FILE,
        )
    }
}

/** Milliseconds from [nowMs] to the next local midnight in [zone] (at least 1). */
fun msToNextMidnight(nowMs: Long, zone: ZoneId): Long {
    val next = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    return (next - nowMs).coerceAtLeast(1)
}

sealed interface ChatListState {
    data object Loading : ChatListState
    data object Empty : ChatListState
    data class Content(val rows: List<ChatRow>) : ChatListState
}

/** The phone's rule: an empty list is truly empty only after the first directory sync, or when we can't sync now. */
fun chatListState(rows: List<ChatRow>?, directorySynced: Boolean, connection: ConnectionState): ChatListState = when {
    rows == null -> ChatListState.Loading
    rows.isNotEmpty() -> ChatListState.Content(rows)
    directorySynced || connection is ConnectionState.Waiting || connection is ConnectionState.Offline -> ChatListState.Empty
    else -> ChatListState.Loading
}

/** The search over the list: the title (or the news chat's names) contains the query, case-insensitive. */
fun filterRows(rows: List<ChatRow>, query: String, newsTitles: List<String> = NEWS_TITLES): List<ChatRow> {
    val q = query.trim().removePrefix("@").lowercase()
    if (q.isEmpty()) return rows
    return rows.filter { r -> (if (r.news) newsTitles else listOf(r.title)).any { it.lowercase().contains(q) } }
}

/** Search keys of the news chat, whose stored title is empty (the UI localizes it). */
val NEWS_TITLES = listOf("Новости Выдры", "Otter News")

/**
 * The chat list (left pane): the engine's conversation summaries as rows, the search filter and the mute menu.
 * [scope] outlives the composition (the main window's); reads start eagerly.
 */
class ChatListModel(
    private val source: ChatSource,
    scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    now: () -> Long = System::currentTimeMillis,
    zone: ZoneId = ZoneId.systemDefault(),
    locale: () -> Locale = Locale::getDefault,
) {
    val connection: StateFlow<ConnectionState> = source.connection
    val names: StateFlow<Names> = source.names().map(::Names).stateIn(scope, SharingStarted.Eagerly, Names.Empty)
    private val _me = MutableStateFlow(ByteArray(0))
    /** The own user id (group events say «Вы»). */
    val me: StateFlow<ByteArray> = _me

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query

    /** Ticks at every local midnight, so «HH:mm» of yesterday's chats turns into «d MMM». */
    private val midnights: Flow<Unit> = flow {
        while (true) { emit(Unit); delay(msToNextMidnight(now(), zone)) }
    }

    private val rows: Flow<List<ChatRow>?> = combine(source.summaries(), names, midnights) { list, n, _ ->
        chatRows(list, now(), zone, locale(), n) as List<ChatRow>?
    }.onStart { emit(null) }

    /** Every row (the quick switcher filters these itself). */
    val state: StateFlow<ChatListState> = combine(rows, source.directorySynced, connection, ::chatListState)
        .stateIn(scope, SharingStarted.Eagerly, ChatListState.Loading)

    /** The rows matching [query]; an empty Content when nothing matches. */
    val shown: StateFlow<ChatListState> = combine(state, _query) { s, q ->
        if (s is ChatListState.Content) ChatListState.Content(filterRows(s.rows, q)) else s
    }.stateIn(scope, SharingStarted.Eagerly, ChatListState.Loading)

    init {
        scope.launch { _me.value = runCatching { withContext(io) { source.myId() } }.getOrDefault(ByteArray(0)) }
    }

    fun onQuery(q: String) { _query.value = q }

    /** The right-click menu: «Без звука» / «Включить уведомления». */
    suspend fun setMuted(id: Long, muted: Boolean) = withContext(io) { source.setMuted(id, muted) }
}
