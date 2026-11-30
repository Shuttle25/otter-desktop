package app.ottermsg.desktop.ui.main

import app.ottermsg.core.data.directory.FoundPerson
import app.ottermsg.core.data.directory.PersonFinder
import app.ottermsg.core.data.directory.UsernameLookup
import app.ottermsg.core.data.group.GroupStore
import app.ottermsg.core.data.messaging.ConversationStore
import app.ottermsg.core.data.messaging.GroupView
import app.ottermsg.core.database.entity.ContactEntity
import app.ottermsg.core.database.entity.ConversationEntity
import app.ottermsg.core.database.entity.GroupEntity
import app.ottermsg.core.database.entity.GroupMemberEntity
import app.ottermsg.core.database.entity.MessageEntity
import app.ottermsg.core.database.model.ConversationSummary
import app.ottermsg.core.database.model.MessageKind
import app.ottermsg.core.database.model.MessageStatus
import app.ottermsg.core.network.ConnectionState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map

val ME = ByteArray(16) { 1 }
val ANNA = ByteArray(16) { 2 }
val BORIS = ByteArray(16) { 3 }

fun contact(id: ByteArray, username: String, name: String) = ContactEntity(id, username, name, ByteArray(32), ByteArray(33),
    verified = false, identityChanged = false, revoked = false, entryVersion = 1)

fun summary(id: Long, title: String, lastMs: Long, body: String? = "hi", unread: Int = 0, outgoing: Boolean = false,
            status: Int? = MessageStatus.SENT, kind: Int = MessageKind.TEXT, muted: Boolean = false, type: Int = 0,
            peer: ByteArray? = ByteArray(16) { id.toByte() }) =
    ConversationSummary(id, title, peer, unread, lastMs, body, status, outgoing, kind, type = type, muted = muted)

class FakeChatSource(
    val list: MutableStateFlow<List<ConversationSummary>> = MutableStateFlow(emptyList()),
    val synced: MutableStateFlow<Boolean> = MutableStateFlow(true),
    override val connection: MutableStateFlow<ConnectionState> = MutableStateFlow(ConnectionState.Offline),
    val contacts: MutableStateFlow<List<ContactEntity>> = MutableStateFlow(emptyList()),
) : ChatSource {
    val muted = mutableListOf<Pair<Long, Boolean>>()
    override fun summaries(): Flow<List<ConversationSummary>> = list
    override fun names(): Flow<Map<String, String>> = contacts.map { cs -> cs.associate { it.userId.hex() to it.displayName } }
    override val directorySynced: Flow<Boolean> get() = synced
    override suspend fun myId(): ByteArray = ME
    override suspend fun setMuted(conversationId: Long, muted: Boolean) { this.muted += conversationId to muted }
}

/** One direct conversation (id 1, with Anna) unless told otherwise. */
class FakeConversationStore(
    val conv: MutableStateFlow<ConversationEntity?> = MutableStateFlow(
        ConversationEntity(id = 1, peerUserId = ANNA, title = "Anna", lastActivityMs = 0)),
    val messages: MutableStateFlow<List<MessageEntity>> = MutableStateFlow(emptyList()),
    val group: MutableStateFlow<GroupView?> = MutableStateFlow(null),
    val contacts: MutableStateFlow<List<ContactEntity>> = MutableStateFlow(listOf(contact(ANNA, "anna", "Anna"))),
    val revoked: MutableStateFlow<Set<String>> = MutableStateFlow(emptySet()),
) : ConversationStore {
    val sent = mutableListOf<String>()
    val drafts = mutableListOf<String>()
    val retried = mutableListOf<Long>()
    val deleted = mutableListOf<Long>()
    var reads = 0
    var nextId = 100L

    override fun observeMessages(conversationId: Long): Flow<List<MessageEntity>> = messages
    override fun observeConversation(conversationId: Long): Flow<ConversationEntity?> = conv
    /** A slow node path: sendText suspends this long before storing. */
    var sendDelayMs = 0L
    override suspend fun sendText(conversationId: Long, text: String): Long? {
        if (sendDelayMs > 0) kotlinx.coroutines.delay(sendDelayMs)
        sent += text
        return nextId++
    }
    val photos = mutableListOf<Pair<java.io.File, String>>()
    /** D159: the edit each sendPhoto got. */
    val photoEdits = mutableListOf<app.ottermsg.core.data.media.PhotoEdit?>()
    var photoId: Long? = 300
    val live = MutableStateFlow<List<app.ottermsg.core.database.entity.LiveLocationEntity>>(emptyList())
    override suspend fun sendPhoto(conversationId: Long, source: java.io.File, caption: String, edit: app.ottermsg.core.data.media.PhotoEdit?): Long? {
        photos += source to caption; photoEdits += edit
        return photoId?.also { source.delete() } // as the engine: a queued photo's source is deleted
    }
    override fun observeLiveLocations(conversationId: Long): Flow<List<app.ottermsg.core.database.entity.LiveLocationEntity>> = live
    override suspend fun retry(localId: Long): Boolean { retried += localId; return true }
    override suspend fun deleteLocal(localId: Long) { deleted += localId }
    override suspend fun setDraft(conversationId: Long, draft: String) { drafts += draft }
    override suspend fun setMuted(conversationId: Long, muted: Boolean) { conv.value = conv.value?.copy(muted = muted) }
    override suspend fun markConversationRead(conversationId: Long) { reads++; conv.value = conv.value?.copy(unread = 0) }
    override fun observeGroup(conversationId: Long): Flow<GroupView?> = group
    override fun observeContacts(): Flow<List<ContactEntity>> = contacts
    override fun observeRevokedIds(): Flow<Set<String>> = revoked
    override suspend fun myId(): ByteArray = ME
}

fun message(localId: Long, outgoing: Boolean, body: String, sentMs: Long, status: Int = MessageStatus.SENT, kind: Int = MessageKind.TEXT,
            sender: ByteArray = if (outgoing) ME else ANNA, systemData: ByteArray? = null) =
    MessageEntity(localId, ByteArray(16) { localId.toByte() }, 1, sender, outgoing, sentMs, sentMs, body, status, kind, systemData = systemData)

class FakePersonFinder(var result: Pair<FoundPerson?, UsernameLookup.Result> = null to UsernameLookup.Result.NotFound) : PersonFinder {
    val finds = mutableListOf<String>()
    val chats = mutableListOf<ByteArray>()
    override suspend fun find(typed: String): Pair<FoundPerson?, UsernameLookup.Result> { finds += typed; return result }
    override suspend fun chatWith(userId: ByteArray): Long { chats += userId; return 7 }
}

class FakeGroupStore(val contacts: MutableStateFlow<List<ContactEntity>> = MutableStateFlow(
    listOf(contact(ANNA, "anna", "Anna"), contact(BORIS, "boris", "Борис")))) : GroupStore {
    val created = mutableListOf<Triple<String, Boolean, List<ByteArray>>>()
    var fail: Exception? = null
    override fun observeGroup(groupId: ByteArray): Flow<GroupEntity?> = MutableStateFlow(null)
    override fun observeMembers(groupId: ByteArray): Flow<List<GroupMemberEntity>> = MutableStateFlow(emptyList())
    override suspend fun create(name: String, family: Boolean, members: List<ByteArray>): Long {
        fail?.let { throw it }
        created += Triple(name, family, members); return 42
    }
    override suspend fun addMembers(groupId: ByteArray, users: List<ByteArray>) {}
    override suspend fun removeMember(groupId: ByteArray, user: ByteArray) {}
    override suspend fun rename(groupId: ByteArray, name: String) {}
    override suspend fun setAdmin(groupId: ByteArray, user: ByteArray, admin: Boolean) {}
    override suspend fun leave(groupId: ByteArray) {}
    override suspend fun conversationOf(groupId: ByteArray): Long? = null
    override fun observeContacts(): StateFlow<List<ContactEntity>> = contacts
    override suspend fun myId(): ByteArray = ME
    override suspend fun myName(): String = "Me"
}
