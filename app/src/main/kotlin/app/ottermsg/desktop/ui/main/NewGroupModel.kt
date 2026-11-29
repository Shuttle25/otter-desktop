package app.ottermsg.desktop.ui.main

import app.ottermsg.core.data.group.GroupStore
import app.ottermsg.core.database.entity.ContactEntity
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.newgroup_failed
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import java.util.logging.Logger

data class PickContact(val id: ByteArray, val name: String, val username: String, val selected: Boolean)

data class NewGroupUi(
    val name: String = "", val family: Boolean = false, val query: String = "",
    val contacts: List<PickContact> = emptyList(), val selectedCount: Int = 0, val creating: Boolean = false,
    val error: StringResource? = null,
) {
    val nameValid: Boolean get() = name.trim().let { it.codePointCount(0, it.length) in 1..MAX_NAME }
    val canCreate: Boolean get() = nameValid && selectedCount >= 1 && !creating
    companion object { const val MAX_NAME = 64 }
}

/** The phone's pickList: by display name or username, case-insensitive. */
fun pickList(all: List<ContactEntity>, selected: Set<List<Byte>>, query: String): List<PickContact> {
    val q = query.trim().removePrefix("@").lowercase()
    return all.filter { q.isEmpty() || it.displayName.lowercase().contains(q) || it.username.lowercase().contains(q) }
        .map { PickContact(it.userId, it.displayName, it.username, it.userId.toList() in selected) }
}

/**
 * «Новая группа» (the phone's NewGroupViewModel): a name (1–64 characters), «Семейная группа», at least one member
 * from the family catalog. [create] works offline (the updates go out through the outbox).
 */
class NewGroupModel(private val groups: GroupStore, private val io: CoroutineDispatcher = Dispatchers.IO) {
    private var all: List<ContactEntity> = emptyList()
    private var selected: Set<List<Byte>> = emptySet()
    private val _state = MutableStateFlow(NewGroupUi())
    val state: StateFlow<NewGroupUi> = _state

    /** Keeps the picker in step with the catalog until cancelled. */
    suspend fun run() { groups.observeContacts().collect { all = it; recompute() } }

    private fun recompute() {
        val s = _state.value
        _state.value = s.copy(contacts = pickList(all, selected, s.query), selectedCount = selected.size)
    }

    fun onName(v: String) { _state.value = _state.value.copy(name = v.take(NewGroupUi.MAX_NAME), error = null) }
    fun onFamily(v: Boolean) { _state.value = _state.value.copy(family = v) }
    fun onQuery(v: String) { _state.value = _state.value.copy(query = v); recompute() }
    fun toggle(id: ByteArray) {
        val k = id.toList()
        selected = if (k in selected) selected - listOf(k) else selected + listOf(k)
        _state.value = _state.value.copy(error = null)
        recompute()
    }

    /** Creates the group; its conversation id, or null when it is not valid yet, already being created, or failed. */
    suspend fun create(): Long? {
        val s = _state.value
        if (!s.canCreate) return null
        _state.value = s.copy(creating = true, error = null)
        return try {
            withContext(io) { groups.create(s.name.trim(), s.family, selected.map { it.toByteArray() }) }
        } catch (e: Exception) {
            log.warning("group not created: ${e.javaClass.simpleName}")
            _state.value = _state.value.copy(error = Res.string.newgroup_failed)
            null
        } finally {
            _state.value = _state.value.copy(creating = false)
        }
    }

    private companion object { val log: Logger = Logger.getLogger("NewGroupModel") }
}
