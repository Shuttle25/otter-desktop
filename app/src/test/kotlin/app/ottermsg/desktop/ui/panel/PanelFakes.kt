package app.ottermsg.desktop.ui.panel

import app.ottermsg.core.data.group.GroupStore
import app.ottermsg.core.data.media.FileItem
import app.ottermsg.core.data.media.FileKind
import app.ottermsg.core.data.media.FileState
import app.ottermsg.core.data.media.FileUi
import app.ottermsg.core.data.media.LinkItem
import app.ottermsg.core.data.media.MediaItem
import app.ottermsg.core.data.media.PlaceItem
import app.ottermsg.core.data.media.SharedCounts
import app.ottermsg.core.data.media.SharedItem
import app.ottermsg.core.data.media.SharedMediaSource
import app.ottermsg.core.data.messaging.GroupView
import app.ottermsg.core.database.entity.AttachmentEntity
import app.ottermsg.core.database.entity.ContactEntity
import app.ottermsg.core.database.entity.ConversationEntity
import app.ottermsg.core.database.entity.GroupEntity
import app.ottermsg.core.database.entity.GroupMemberEntity
import app.ottermsg.core.database.model.AttachmentState
import app.ottermsg.desktop.ui.main.ANNA
import app.ottermsg.desktop.ui.main.BORIS
import app.ottermsg.desktop.ui.main.ConversationMedia
import app.ottermsg.desktop.ui.main.FakeConversationStore
import app.ottermsg.desktop.ui.main.ME
import app.ottermsg.desktop.ui.main.contact
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

val GID = ByteArray(16) { 9 }
val VERA = ByteArray(16) { 4 }

class FakeShared(
    val photos: MutableStateFlow<List<MediaItem>> = MutableStateFlow(emptyList()),
    val files: MutableStateFlow<List<FileItem>> = MutableStateFlow(emptyList()),
    val links: MutableStateFlow<List<LinkItem>> = MutableStateFlow(emptyList()),
    val places: MutableStateFlow<List<PlaceItem>> = MutableStateFlow(emptyList()),
) : SharedMediaSource {
    override fun observePhotos(cid: Long) = photos
    override fun observeFiles(cid: Long) = files
    override fun observeLinks(cid: Long) = links
    override fun observePlaces(cid: Long) = places
    override fun observeCounts(cid: Long): Flow<SharedCounts> = combine(photos, files, links, places) { p, f, l, pl ->
        SharedCounts(p.size, f.size, l.size, pl.size)
    }
    override fun observeRecent(cid: Long, n: Int): Flow<List<SharedItem>> = combine(photos, files) { p, f -> (p + f).take(n) }
}

class PanelMedia(
    val photoRows: MutableStateFlow<Map<Long, AttachmentEntity>> = MutableStateFlow(emptyMap()),
    val fileRows: MutableStateFlow<Map<Long, FileUi>> = MutableStateFlow(emptyMap()),
) : ConversationMedia {
    val calls = mutableListOf<String>()
    override fun photos(conversationId: Long) = photoRows
    override fun files(conversationId: Long) = fileRows
    override suspend fun openFile(localId: Long): Boolean { calls += "open $localId"; return true }
    override suspend fun downloadFile(localId: Long) = app.ottermsg.core.data.media.DownloadResult.Ok.also { calls += "download $localId" }
}

fun fileUi(name: String, state: FileState = FileState.READY, size: Long = 2048) =
    FileUi(name, size, FileKind.OTHER, false, state, 0f, false, false, null)

fun attachment(localId: Long, state: Int = AttachmentState.DOWNLOADED) = AttachmentEntity(messageLocalId = localId, blobKey = ByteArray(16),
    key = ByteArray(32), digest = ByteArray(32), size = 1000, mime = "image/jpeg", width = 400, height = 300, thumb = null, file = null, state = state)

fun photoItem(id: Long, ms: Long, from: ByteArray = ANNA) = MediaItem(id, ms, from, from.contentEquals(ME), MediaItem.Kind.PHOTO)
fun fileItem(id: Long, ms: Long, from: ByteArray = ANNA) = FileItem(id, ms, from, from.contentEquals(ME))
fun linkItem(id: Long, ms: Long, url: String, body: String, from: ByteArray = ANNA) =
    LinkItem(id, ms, from, from.contentEquals(ME), url, url, null, body)
fun placeItem(id: Long, ms: Long, from: ByteArray = ANNA) = PlaceItem(id, ms, from, from.contentEquals(ME), 557558000, 376173000, false, ByteArray(16) { id.toByte() })

/** A group chat (id 1) with me, Anna and Boris; [admins] are admins. */
fun groupStore(admins: Set<ByteArray> = setOf(ME), members: List<ByteArray> = listOf(ME, ANNA, BORIS), iAmMember: Boolean = true) =
    FakeConversationStore(
        conv = MutableStateFlow(ConversationEntity(id = 1, title = "Family", lastActivityMs = 0, groupId = GID, type = 1)),
        group = MutableStateFlow(groupView(admins, members, iAmMember)),
        contacts = MutableStateFlow(listOf(contact(ANNA, "anna", "Anna"), contact(BORIS, "boris", "Boris"), contact(VERA, "vera", "Vera"))),
    )

fun groupView(admins: Set<ByteArray>, members: List<ByteArray>, iAmMember: Boolean = true) =
    GroupView(GroupEntity(GID, "Family", false, 1, ByteArray(0), null, iAmMember, ME),
        members.map { m -> GroupMemberEntity(GID, m, admins.any { it.contentEquals(m) }) })

/** Records every group change; [fail] makes the next one throw. */
class RecordingGroups(private val contacts: List<ContactEntity> = listOf(contact(ANNA, "anna", "Anna"), contact(BORIS, "boris", "Boris"),
    contact(VERA, "vera", "Vera"))) : GroupStore {
    val calls = mutableListOf<String>()
    var fail: Exception? = null
    private fun name(id: ByteArray) = when { id.contentEquals(ANNA) -> "anna"; id.contentEquals(BORIS) -> "boris"; id.contentEquals(VERA) -> "vera"; else -> "?" }
    private fun rec(s: String) { fail?.let { fail = null; throw it }; calls += s }
    override fun observeGroup(groupId: ByteArray): Flow<GroupEntity?> = MutableStateFlow(null)
    override fun observeMembers(groupId: ByteArray): Flow<List<GroupMemberEntity>> = MutableStateFlow(emptyList())
    override suspend fun create(name: String, family: Boolean, members: List<ByteArray>): Long = 1
    override suspend fun addMembers(groupId: ByteArray, users: List<ByteArray>) = rec("add " + users.joinToString(",") { name(it) })
    override suspend fun removeMember(groupId: ByteArray, user: ByteArray) = rec("remove ${name(user)}")
    override suspend fun rename(groupId: ByteArray, name: String) = rec("rename $name")
    /** setAdmin takes this long (a slow signature + outbox write). */
    var setAdminDelayMs = 0L
    /** Start/end of every setAdmin and leave, to check that writes never overlap. */
    val spans = java.util.Collections.synchronizedList(mutableListOf<String>())
    override suspend fun setAdmin(groupId: ByteArray, user: ByteArray, admin: Boolean) {
        spans += "start admin"; kotlinx.coroutines.delay(setAdminDelayMs); rec("admin ${name(user)} $admin"); spans += "end admin"
    }
    override suspend fun leave(groupId: ByteArray) { spans += "start leave"; rec("leave"); spans += "end leave" }
    override suspend fun conversationOf(groupId: ByteArray): Long? = 1
    override fun observeContacts(): Flow<List<ContactEntity>> = MutableStateFlow(contacts).map { it }
    override suspend fun myId(): ByteArray = ME
    override suspend fun myName(): String = "Me"
}
