package app.ottermsg.desktop.ui.main

import app.ottermsg.core.data.directory.FoundPerson
import app.ottermsg.core.data.directory.PersonFinder
import app.ottermsg.core.data.directory.UsernameLookup
import app.ottermsg.core.database.entity.ContactEntity
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import java.io.IOException
import java.util.logging.Logger

/** The catalog filtered by name or `@username` (the phone's searchList, D136). */
fun searchList(all: List<ContactEntity>, query: String): List<ContactEntity> {
    val q = UsernameLookup.normalize(query)
    return all.filter { q.isEmpty() || it.displayName.lowercase().contains(q) || it.username.lowercase().contains(q) }
}

/** The name «Найти @name» offers: a valid username that none of [shown] has exactly (D137); null = no row. */
fun findOffer(shown: List<ContactEntity>, query: String): String? {
    val q = UsernameLookup.normalize(query)
    return q.takeIf { UsernameLookup.VALID.matches(it) && shown.none { c -> UsernameLookup.matches(c, it) } }
}

/** The text under the search field for a lookup that found nobody (null for none). */
fun lookupMessage(r: UsernameLookup.Result?): StringResource? = when (r) {
    UsernameLookup.Result.NotFound -> Res.string.lookup_not_found
    UsernameLookup.Result.Limited -> Res.string.lookup_limited
    UsernameLookup.Result.OldNode -> Res.string.lookup_old_node
    UsernameLookup.Result.Offline -> Res.string.lookup_offline
    UsernameLookup.Result.Self -> Res.string.lookup_self
    is UsernameLookup.Result.Found, null -> null
}

data class NewChatUi(
    val query: String = "",
    /** The catalog filtered by [query]; null until the store answers. */
    val shown: List<ContactEntity>? = null,
    /** «Найти @name» for this name, or null. */
    val offer: String? = null,
    val searching: Boolean = false,
    /** Why the last lookup found nobody (until the query changes). */
    val failed: StringResource? = null,
    /** A found account: the person card («Написать» / «Открыть чат»). */
    val person: FoundPerson? = null,
)

/**
 * «Написать» (the phone's NewChatViewModel): the family catalog (GroupStore.observeContacts, D136) searched by name or
 * `@username`, and the exact lookup «Найти @name» (PersonFinder, D137). [open] returns the direct conversation.
 */
class NewChatModel(
    contacts: Flow<List<ContactEntity>>,
    private val people: PersonFinder,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _state = MutableStateFlow(NewChatUi())
    private val catalog = contacts
    private var all: List<ContactEntity>? = null
    val state: StateFlow<NewChatUi> = _state

    /** Keeps [state] in step with the catalog until cancelled (the screen runs it while shown). */
    suspend fun run() {
        catalog.collect { list -> all = list; recompute() }
    }

    private fun recompute() {
        val list = all
        val q = _state.value.query
        val shown = list?.let { searchList(it, q) }
        _state.value = _state.value.copy(shown = shown, offer = shown?.let { findOffer(it, q) })
    }

    fun onQuery(q: String) {
        _state.value = _state.value.copy(query = q, failed = null)
        recompute()
    }

    /** «Найти @name»: the exact lookup; a hit opens the person card, a miss says why. */
    suspend fun find() {
        val s = _state.value
        if (s.searching || s.offer == null) return
        _state.value = s.copy(searching = true, failed = null)
        val (found, r) = try {
            withContext(io) { people.find(s.query) }
        } catch (e: IOException) {
            null to UsernameLookup.Result.Offline
        } catch (e: Exception) {
            log.warning("lookup failed: ${e.javaClass.simpleName}"); null to UsernameLookup.Result.Offline
        }
        _state.value = _state.value.copy(searching = false, person = found, failed = if (found == null) lookupMessage(r) else null)
    }

    fun dismissPerson() { _state.value = _state.value.copy(person = null) }

    /** The direct conversation with [userId] (created on first use). */
    suspend fun open(userId: ByteArray): Long {
        _state.value = _state.value.copy(person = null)
        return withContext(io) { people.chatWith(userId) }
    }

    private companion object { val log: Logger = Logger.getLogger("NewChatModel") }
}
