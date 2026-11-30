package app.ottermsg.desktop.ui.panel

import app.ottermsg.core.data.group.GroupStore
import app.ottermsg.core.data.media.MediaItem
import app.ottermsg.core.data.media.SharedCounts
import app.ottermsg.core.data.media.SharedItem
import app.ottermsg.core.data.media.SharedMediaSource
import app.ottermsg.core.data.messaging.ConversationStore
import app.ottermsg.core.data.messaging.GroupView
import app.ottermsg.core.database.entity.ContactEntity
import app.ottermsg.core.database.entity.ConversationEntity
import app.ottermsg.core.database.entity.ConversationType
import app.ottermsg.desktop.ui.main.AppWork
import app.ottermsg.desktop.ui.main.ConversationMedia
import app.ottermsg.desktop.ui.main.NoMedia
import app.ottermsg.desktop.ui.main.PickContact
import app.ottermsg.desktop.ui.main.hex
import app.ottermsg.desktop.ui.main.pickList
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.util.Locale
import java.util.logging.Logger
import kotlin.coroutines.cancellation.CancellationException

/** D149: the tabs of «Вложения». */
enum class MediaTab { PHOTOS, FILES, LINKS, PLACES }

/** What the right panel shows: the profile / group info, or one chat's attachments. */
sealed interface PanelPage {
    data object Info : PanelPage
    data class Media(val tab: MediaTab) : PanelPage
    /** D161 «Закреплённые сообщения»: the chat's visible pins. */
    data object Pins : PanelPage
}

/** «Профиль» of a 1:1 chat (the phone's ContactProfileUi without the call button: no calls on the desktop). */
data class ProfileUi(
    val loaded: Boolean = false, val name: String = "", val username: String = "", val seed: ByteArray = ByteArray(0),
    val muted: Boolean = false, val isGroup: Boolean = false, val isNews: Boolean = false,
)

fun profileUi(conv: ConversationEntity?, contacts: List<ContactEntity>): ProfileUi {
    val peer = conv?.peerUserId
    val contact = peer?.let { p -> contacts.firstOrNull { it.userId.contentEquals(p) } }
    return ProfileUi(conv != null, contact?.displayName ?: conv?.title.orEmpty(), contact?.username.orEmpty(),
        peer ?: conv?.groupId ?: ByteArray(0), conv?.muted == true, conv?.groupId != null, conv?.type == ConversationType.NEWS)
}

/** A member row; [name] is the real name («Вы» is the UI's label for [isMe]). */
data class MemberUi(val id: ByteArray, val name: String, val admin: Boolean, val isMe: Boolean)

data class GroupInfoUi(
    val loaded: Boolean = false, val groupId: ByteArray = ByteArray(0), val name: String = "", val family: Boolean = false,
    val members: List<MemberUi> = emptyList(), val iAmAdmin: Boolean = false, val iAmMember: Boolean = true,
) {
    val memberCount: Int get() = members.size
    /** D33: the last admin must hand over before leaving while others remain. */
    val mustPickAdminBeforeLeaving: Boolean get() = iAmAdmin && members.count { it.admin } == 1 && members.size > 1
    /** Only admins rename and add members (D33). */
    val canManage: Boolean get() = iAmAdmin
}

/** The phone's groupInfoUi: me first, then admins, then by name; a group we left lists the others only. */
fun groupInfoUi(view: GroupView?, contacts: List<ContactEntity>, me: ByteArray, myName: String): GroupInfoUi {
    val g = view?.group ?: return GroupInfoUi(loaded = true, iAmMember = false)
    val names = contacts.associate { it.userId.hex() to it.displayName }
    val list = view.members.map { m ->
        val isMe = m.userId.contentEquals(me)
        MemberUi(m.userId, if (isMe) myName else names[m.userId.hex()] ?: "?", m.admin, isMe)
    }.sortedWith(compareBy<MemberUi>({ !it.isMe }, { !it.admin }, { it.name.lowercase() }))
    val mine = list.firstOrNull { it.isMe }
    return GroupInfoUi(true, g.groupId, g.name, g.family, if (g.iAmMember) list else list.filterNot { it.isMe },
        iAmAdmin = g.iAmMember && mine?.admin == true, iAmMember = g.iAmMember && mine != null)
}

/** What an admin may do to [m] (the phone's rules): nothing to oneself, nothing for non-admins. */
enum class MemberAction { MAKE_ADMIN, REMOVE_ADMIN, REMOVE }

fun memberActions(ui: GroupInfoUi, m: MemberUi): List<MemberAction> =
    if (!ui.iAmAdmin || m.isMe) emptyList()
    else listOf(if (m.admin) MemberAction.REMOVE_ADMIN else MemberAction.MAKE_ADMIN, MemberAction.REMOVE)

/** «Покинуть группу»: a plain confirmation, or the last admin's «Выберите нового админа». */
enum class LeaveStep { CONFIRM, PICK_ADMIN }

/** «Добавить участников»: contacts not in the group yet, multi-select. */
data class AddMembersUi(val query: String = "", val contacts: List<PickContact> = emptyList(), val selectedCount: Int = 0,
                        val busy: Boolean = false) {
    val canAdd: Boolean get() = selectedCount > 0 && !busy
}

/** One of the 4 newest previews; [thumb] = the sender's small JPEG; [ready] = a photo that is here; [original] = sent «Без сжатия». */
data class PreviewUi(val localId: Long, val file: Boolean, val thumb: ByteArray?, val ready: Boolean, val original: Boolean = false)

/**
 * D149: the right panel of one conversation — the contact's profile or the group's info (members and the admin
 * actions), the mute toggle, the attachments card and «Вложения» ([shared]). Group changes and the mute flag are
 * written in [work] (app lifetime), so closing the panel never cuts one. [close] when the panel goes.
 */
class PanelModel(
    val conversationId: Long,
    private val store: ConversationStore,
    private val groups: GroupStore,
    sharedSource: SharedMediaSource,
    media: ConversationMedia = NoMedia,
    parent: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val work: AppWork = AppWork(parent),
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
    clock: () -> Long = System::currentTimeMillis,
    /** The page the panel opens on (the pin strip's list button opens it on [PanelPage.Pins]). */
    start: PanelPage = PanelPage.Info,
) {
    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]))

    private val _page = MutableStateFlow(start)
    val page: StateFlow<PanelPage> = _page
    fun openMedia(tab: MediaTab = MediaTab.PHOTOS) { _page.value = PanelPage.Media(tab) }
    fun selectTab(tab: MediaTab) { _page.value = PanelPage.Media(tab) }
    /** D161: «Закреплённые сообщения». */
    fun openPins() { _page.value = PanelPage.Pins }
    /** One step back inside the panel (Esc, the back arrow); false when already on the first page. */
    fun back(): Boolean {
        if (_page.value is PanelPage.Info) return false
        _page.value = PanelPage.Info
        return true
    }

    val profile: StateFlow<ProfileUi> = combine(store.observeConversation(conversationId), store.observeContacts(), ::profileUi)
        .stateIn(scope, SharingStarted.Eagerly, ProfileUi())

    val counts: StateFlow<SharedCounts> = sharedSource.observeCounts(conversationId)
        .stateIn(scope, SharingStarted.Eagerly, SharedCounts(0, 0, 0, 0))

    val previews: StateFlow<List<PreviewUi>> = combine(
        sharedSource.observeRecent(conversationId, PREVIEWS), media.photos(conversationId), media.files(conversationId),
    ) { items, atts, files -> items.map { preview(it, atts[it.localId]?.thumb, files[it.localId]?.thumb, atts[it.localId]?.let { a -> photoState(a) } ?: files[it.localId]?.state) } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private fun preview(item: SharedItem, photoThumb: ByteArray?, fileThumb: ByteArray?, state: app.ottermsg.core.data.media.FileState?) =
        if (item is MediaItem && item.kind == MediaItem.Kind.PHOTO)
            PreviewUi(item.localId, file = false, thumb = photoThumb, ready = state == app.ottermsg.core.data.media.FileState.READY)
        else if (item is MediaItem) PreviewUi(item.localId, file = false, thumb = fileThumb,
            ready = state == app.ottermsg.core.data.media.FileState.READY, original = true)
        else PreviewUi(item.localId, file = true, thumb = fileThumb, ready = false)

    /** The attachments tabs. */
    val shared = SharedMediaModel(conversationId, store, sharedSource, media, scope, zone, locale, clock)

    // ---- mute (the chat's bell, D146) ----
    private val muteLock = Mutex()
    private val _muteEvents = MutableSharedFlow<Boolean>(extraBufferCapacity = 4)
    val muteEvents: SharedFlow<Boolean> = _muteEvents

    /** One tap at a time, each from the stored flag after the previous write. */
    fun toggleMute() {
        work.launch {
            muteLock.withLock {
                val muted = store.observeConversation(conversationId).first()?.muted != true
                try {
                    withContext(io) { store.setMuted(conversationId, muted) }
                    _muteEvents.tryEmit(muted)
                } catch (e: Exception) { if (e is CancellationException) throw e; log.warning("mute failed: ${e.javaClass.simpleName}") }
            }
        }
    }

    // ---- group ----
    private val me: Flow<Pair<ByteArray, String>> = flow {
        emit(runCatching { withContext(io) { groups.myId() to groups.myName() } }.getOrDefault(ByteArray(0) to ""))
    }

    /** Null until read; for a 1:1 chat it stays an empty «not a member» value nobody shows. */
    val group: StateFlow<GroupInfoUi> = combine(store.observeGroup(conversationId), store.observeContacts(), me) { g, cs, (id, name) ->
        groupInfoUi(g, cs, id, name)
    }.stateIn(scope, SharingStarted.Eagerly, GroupInfoUi())

    private val _error = MutableStateFlow(false)
    /**
     * The last group change was refused (e.g. rights changed meanwhile): «Не получилось…». It lives in this model, so a
     * refusal that arrives after the panel closed is not shown when the panel is opened again.
     */
    val error: StateFlow<Boolean> = _error

    private val _leave = MutableStateFlow<LeaveStep?>(null)
    val leave: StateFlow<LeaveStep?> = _leave

    /** «Покинуть группу»: the confirmation, or the pick of a new admin when we are the last one. */
    fun askLeave() {
        val g = group.value
        if (!g.iAmMember) return
        _leave.value = if (g.mustPickAdminBeforeLeaving) LeaveStep.PICK_ADMIN else LeaveStep.CONFIRM
    }
    fun dismissLeave() { _leave.value = null }
    fun confirmLeave() {
        if (_leave.value != LeaveStep.CONFIRM) return
        _leave.value = null
        act { groups.leave(it) }
    }
    /** Last admin leaving: promote [newAdmin] first, then leave (two signed updates). */
    fun leaveAfterPromoting(newAdmin: ByteArray) {
        if (_leave.value != LeaveStep.PICK_ADMIN) return
        _leave.value = null
        act { groups.setAdmin(it, newAdmin, true); groups.leave(it) }
    }

    fun rename(name: String) {
        val n = name.trim()
        if (!group.value.canManage || n.isEmpty() || n == group.value.name) return
        act { groups.rename(it, n) }
    }
    fun perform(action: MemberAction, member: MemberUi) {
        if (action !in memberActions(group.value, member)) return
        act {
            when (action) {
                MemberAction.MAKE_ADMIN -> groups.setAdmin(it, member.id, true)
                MemberAction.REMOVE_ADMIN -> groups.setAdmin(it, member.id, false)
                MemberAction.REMOVE -> groups.removeMember(it, member.id)
            }
        }
    }
    fun dismissError() { _error.value = false }

    private var lastWrite: Job? = null

    /** Group changes run one after another in the order they were made (each signs the next version). */
    @Synchronized private fun serial(block: suspend () -> Unit) {
        val prev = lastWrite
        lastWrite = work.launch { prev?.join(); block() }
    }

    private fun act(block: suspend (ByteArray) -> Unit) {
        val gid = group.value.groupId.takeIf { it.isNotEmpty() } ?: return
        serial {
            try { withContext(io) { block(gid) }; _error.value = false } catch (e: CancellationException) { throw e } catch (e: Exception) {
                log.warning("group change refused: ${e.javaClass.simpleName}")
                _error.value = true
            }
        }
    }

    // ---- «Добавить участников» ----
    private val _adding = MutableStateFlow<AddMembersUi?>(null)
    val adding: StateFlow<AddMembersUi?> = _adding
    private var catalog: List<ContactEntity> = emptyList()
    private var picked: Set<List<Byte>> = emptySet()
    private var catalogJob: Job? = null

    /** Bumped by every [startAdding]: a finished add closes only the dialog it was started from. */
    private var addGen = 0

    fun startAdding() {
        if (!group.value.canManage) return
        addGen++
        picked = emptySet()
        _adding.value = AddMembersUi()
        catalogJob?.cancel()
        catalogJob = scope.launch {
            combine(groups.observeContacts(), group) { cs, g ->
                val inGroup = g.members.map { it.id.toList() }.toSet()
                cs.filter { it.userId.toList() !in inGroup }
            }.collect { catalog = it; recomputeAdding() }
        }
    }
    private fun recomputeAdding() {
        val a = _adding.value ?: return
        picked = picked.filter { k -> catalog.any { it.userId.toList() == k } }.toSet()
        _adding.value = a.copy(contacts = pickList(catalog, picked, a.query), selectedCount = picked.size)
    }
    fun onAddQuery(q: String) { _adding.value = _adding.value?.copy(query = q); recomputeAdding() }
    fun toggleAdd(id: ByteArray) {
        val k = id.toList()
        picked = if (k in picked) picked - listOf(k) else picked + listOf(k)
        recomputeAdding()
    }
    fun closeAdding() { catalogJob?.cancel(); _adding.value = null }
    /** One signed update adds them all; the dialog closes when it is written (or the error note shows). */
    fun confirmAdd() {
        val a = _adding.value ?: return
        if (!a.canAdd) return
        val gid = group.value.groupId.takeIf { it.isNotEmpty() } ?: return
        val users = picked.map { it.toByteArray() }
        _adding.value = a.copy(busy = true)
        val gen = addGen
        serial {
            try {
                withContext(io) { groups.addMembers(gid, users) }
                _error.value = false
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                log.warning("members not added: ${e.javaClass.simpleName}"); _error.value = true
            } finally { if (addGen == gen && _adding.value?.busy == true) closeAdding() }
        }
    }

    fun close() { scope.cancel() }

    companion object {
        const val PREVIEWS = 4
        private val log = Logger.getLogger("PanelModel")
    }
}
