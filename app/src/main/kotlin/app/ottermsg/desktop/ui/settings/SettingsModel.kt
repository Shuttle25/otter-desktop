package app.ottermsg.desktop.ui.settings

import app.ottermsg.core.data.account.ProfileError
import app.ottermsg.core.data.avatar.AvatarRules
import app.ottermsg.core.data.media.PhotoEdit
import app.ottermsg.core.data.invite.NoInviteRightsException
import app.ottermsg.core.data.network.NodeRow
import app.ottermsg.core.data.settings.Settings
import app.ottermsg.core.network.ConnectionState
import app.ottermsg.desktop.prefs.Language
import app.ottermsg.desktop.prefs.NotificationPreview
import app.ottermsg.desktop.ui.theme.ThemeMode
import app.ottermsg.desktop.ui.main.AppWork
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.logging.Logger

/** Settings' pages; [parent] is where Esc and the back arrow go (ROOT closes Settings). */
enum class SettingsPage(val parent: SettingsPage?) {
    ROOT(null), PROFILE(ROOT), INVITE(ROOT), NOTIFICATIONS(ROOT), APPEARANCE(ROOT), PHOTOS(ROOT), APP_LOCK(ROOT),
    BACKUP(ROOT), PHRASE(ROOT), NETWORK(ROOT), ABOUT(ROOT),
}

sealed interface InviteUi {
    data object Creating : InviteUi
    data class Ready(val link: String, val expiresMs: Long) : InviteUi
    /** [noRights]: the admin withdrew the right to invite; else not connected or the node failed. */
    data class Failed(val noRights: Boolean) : InviteUi
}

data class NetworkUi(val code: String, val nodes: List<NodeRow>)

/**
 * DSK2 Task 11: Settings (the phone's list, «телефон» → «компьютер» where it means this device). Pages replace one
 * another in the conversation area; [back] steps out of a page's own steps first (a PIN step, the backup password form),
 * then to [SettingsPage.parent]. The security pages' models live while their page is open ([appLock], [backup],
 * [phrase]); leaving the recovery phrase drops its words. Engine writes run in [work] on [io].
 */
class SettingsModel(
    private val deps: SettingsDeps,
    parent: CoroutineScope,
    private val work: AppWork = AppWork(parent),
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
    start: SettingsPage = SettingsPage.ROOT,
) {
    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]))
    private val src = deps.source
    private val prefs = deps.prefs
    val version: String get() = deps.version
    val engineCommit: String get() = deps.engineCommit

    private val _page = MutableStateFlow(start)
    val page: StateFlow<SettingsPage> = _page

    val me: StateFlow<Me?> = src.me.stateIn(scope, SharingStarted.Eagerly, null)
    val profilePending: StateFlow<Boolean> get() = src.profilePending
    val connection: StateFlow<ConnectionState> get() = src.connection
    /** Starts at the stored mode (the desktop copy) so the row never flashes or sticks on «как в системе» before the engine answers. */
    val themeMode: StateFlow<Int> = src.themeMode.stateIn(scope, SharingStarted.Eagerly, prefs.theme.value.ordinal)
    val listed: StateFlow<Boolean> = src.listed.stateIn(scope, SharingStarted.Eagerly, false)
    val notificationsOn: StateFlow<Boolean> = src.notificationsOn.stateIn(scope, SharingStarted.Eagerly, true)
    /** The desktop is always unmetered: «Автоматически» is AUTO_WIFI or AUTO_ANY, «Вручную» AUTO_MANUAL. */
    val photoAuto: StateFlow<Boolean> = src.photoAuto.map { it != Settings.AUTO_MANUAL }.stateIn(scope, SharingStarted.Eagerly, true)
    val language: StateFlow<Language> get() = prefs.language
    val preview: StateFlow<NotificationPreview> get() = prefs.preview
    val lockOn: StateFlow<Boolean> get() = deps.lock.enabled
    /** D155: false when run from Gradle or an IDE (no installed launcher): the switch is disabled with a hint. */
    val autostartAvailable: Boolean get() = deps.autostart.available
    private val _autostart = MutableStateFlow(false)
    val autostart: StateFlow<Boolean> = _autostart

    private val _sizes = MutableStateFlow<Pair<Long, Long>?>(null)
    val sizes: StateFlow<Pair<Long, Long>?> = _sizes
    private val _nameError = MutableStateFlow<ProfileError?>(null)
    val nameError: StateFlow<ProfileError?> = _nameError
    private val _nameSaved = MutableStateFlow(false)
    /** The last «Сохранить» went through. */
    val nameSaved: StateFlow<Boolean> = _nameSaved
    private val _invite = MutableStateFlow<InviteUi>(InviteUi.Creating)
    val invite: StateFlow<InviteUi> = _invite
    private val _network = MutableStateFlow<NetworkUi?>(null)
    val network: StateFlow<NetworkUi?> = _network

    private val _appLock = MutableStateFlow<AppLockSettingsModel?>(null)
    val appLock: StateFlow<AppLockSettingsModel?> = _appLock
    private val _backup = MutableStateFlow<BackupModel?>(null)
    val backup: StateFlow<BackupModel?> = _backup
    private val _phrase = MutableStateFlow<RecoveryPhraseModel?>(null)
    val phrase: StateFlow<RecoveryPhraseModel?> = _phrase
    private var pageJob: Job? = null

    /** D162: my profile photo (JPEG), or null. */
    val photo: StateFlow<ByteArray?> = src.photo.stateIn(scope, SharingStarted.Eagerly, null)
    private val _photoResults = MutableSharedFlow<PhotoResult>(extraBufferCapacity = 4)
    /** D162: «Фото обновлено» / «Не удалось сохранить фото» for the profile page's snackbar. */
    val photoResults: SharedFlow<PhotoResult> = _photoResults

    init {
        enter(start)
        if (deps.autostart.available) scope.launch { runCatching { withContext(io) { deps.autostart.isEnabled() } }.onSuccess { _autostart.value = it } }
    }

    fun open(p: SettingsPage) {
        if (p == _page.value) return
        leave(_page.value)
        _page.value = p
        enter(p)
    }

    /** False on the root page: the caller closes Settings. */
    fun back(): Boolean {
        val p = _page.value
        when (p) {
            SettingsPage.APP_LOCK -> if (_appLock.value?.back() == true) return true
            SettingsPage.BACKUP -> if (_backup.value?.back() == true) return true
            else -> Unit
        }
        open(p.parent ?: return false)
        return true
    }

    private fun enter(p: SettingsPage) {
        val pageScope = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))
        pageJob = pageScope.coroutineContext[Job]
        when (p) {
            SettingsPage.PHOTOS -> refreshSizes()
            SettingsPage.INVITE -> createInvite()
            SettingsPage.NETWORK, SettingsPage.ABOUT -> loadNetwork()
            SettingsPage.PROFILE -> { _nameError.value = null; _nameSaved.value = false }
            SettingsPage.APP_LOCK -> _appLock.value = AppLockSettingsModel(deps.lock, pageScope, io, work, now)
            SettingsPage.BACKUP -> _backup.value = BackupModel(deps.backups, pageScope, io, work)
            SettingsPage.PHRASE -> _phrase.value = RecoveryPhraseModel(deps.seed, deps.lock, pageScope, io, now)
            else -> Unit
        }
    }

    private fun leave(p: SettingsPage) {
        when (p) {
            SettingsPage.APP_LOCK -> { _appLock.value?.close(); _appLock.value = null }
            SettingsPage.BACKUP -> _backup.value = null
            SettingsPage.PHRASE -> { _phrase.value?.hide(); _phrase.value = null }
            else -> Unit
        }
        pageJob?.cancel(); pageJob = null
    }

    fun setThemeMode(v: Int) { if (v in 0..2) { prefs.setTheme(ThemeMode.entries[v]); work.launch { runCatching { withContext(io) { src.setThemeMode(v) } } } } }
    fun setLanguage(v: Language) = prefs.setLanguage(v)
    fun setPreview(v: NotificationPreview) = prefs.setPreview(v)
    /** Writes the autostart entry; the switch shows what the system then has. */
    fun setAutostart(v: Boolean) {
        if (!deps.autostart.available) return
        _autostart.value = v
        work.launch {
            runCatching { withContext(io) { deps.autostart.setEnabled(v) } }.onFailure { log.warning("autostart not changed: ${it.javaClass.simpleName}") }
            _autostart.value = runCatching { withContext(io) { deps.autostart.isEnabled() } }.getOrDefault(false)
        }
    }
    fun setListed(v: Boolean) { work.launch { runCatching { withContext(io) { src.setListed(v) } } } }
    fun setNotificationsOn(v: Boolean) { work.launch { runCatching { withContext(io) { src.setNotificationsOn(v) } } } }
    fun setPhotoAuto(auto: Boolean) {
        work.launch { runCatching { withContext(io) { src.setPhotoAuto(if (auto) Settings.AUTO_WIFI else Settings.AUTO_MANUAL) } } }
    }

    fun refreshSizes() { scope.launch { _sizes.value = runCatching { withContext(io) { src.sizes() } }.getOrNull() } }

    fun clearCache() {
        scope.launch {
            runCatching { withContext(io) { src.clearCache() } }.onFailure { log.warning("cache not cleared: ${it.javaClass.simpleName}") }
            refreshSizes()
        }
    }

    /** «Сохранить» on the profile page: saved on this computer at once, published when online (D39). */
    fun saveName(name: String) {
        _nameSaved.value = false
        work.launch {
            val e = try { withContext(io) { src.setDisplayName(name) } } catch (e: Exception) {
                log.warning("name not saved: ${e.javaClass.simpleName}"); null
            }
            _nameError.value = e
            _nameSaved.value = e == null
        }
    }

    /**
     * D162: makes my photo from [file] with [edit] ([makeAvatar] over [SettingsDeps.prep] at AvatarRules.EDGE), then stores
     * it and sends it to everyone; reports Saved/Failed in [photoResults]. False if it couldn't be made or was refused.
     */
    suspend fun setPhoto(file: File, edit: PhotoEdit): Boolean {
        val ok = try {
            withContext(io) {
                val jpeg = makeAvatar { q -> deps.prep.prepare(file, AvatarRules.EDGE, edit, q).jpeg }
                jpeg != null && src.setPhoto(jpeg)
            }
        } catch (e: Exception) {
            log.warning("photo not saved: ${e.javaClass.simpleName}"); false
        }
        _photoResults.tryEmit(if (ok) PhotoResult.Saved else PhotoResult.Failed)
        return ok
    }

    /** «Выбрать фото»: the system's file dialog (images only); blocks until it closes. */
    fun choosePhoto(title: String): File? = deps.choosePhoto(title)

    /** «Готово» in the round editor: [setPhoto] in the app's work (finishes even if Settings closes). */
    fun savePhoto(file: File, edit: PhotoEdit) { work.launch { setPhoto(file, edit) } }

    /** The chosen file is not a readable photo. */
    fun photoUnreadable() { _photoResults.tryEmit(PhotoResult.Failed) }

    /** D162: «Удалить фото» (after the confirmation). */
    fun removePhoto() {
        work.launch { runCatching { withContext(io) { src.removePhoto() } }.onFailure { log.warning("photo not removed: ${it.javaClass.simpleName}") } }
    }

    fun clearNameError() { _nameError.value = null; _nameSaved.value = false }

    fun createInvite() {
        _invite.value = InviteUi.Creating
        scope.launch {
            _invite.value = try {
                withContext(io) { src.createInvite() }.let { InviteUi.Ready(it.link, it.expiresMs) }
            } catch (e: NoInviteRightsException) {
                InviteUi.Failed(noRights = true)
            } catch (e: Exception) {
                log.info("invite not created: ${e.javaClass.simpleName}")
                InviteUi.Failed(noRights = false)
            }
        }
    }

    fun loadNetwork() {
        scope.launch {
            val code = runCatching { withContext(io) { src.networkCode() } }.getOrDefault("")
            val nodes = runCatching { withContext(io) { src.nodes() } }.getOrDefault(emptyList())
            _network.value = NetworkUi(code, nodes)
        }
    }

    /** The window lost focus: the recovery phrase is hidden again (the phone hides it on ON_STOP). */
    fun onHidden() { _phrase.value?.hide() }

    fun close() {
        leave(_page.value)
        scope.cancel()
    }

    private companion object { val log: Logger = Logger.getLogger("SettingsModel") }
}

/** «x · WS»: the node by label and transport, never by address (the phone's transportOf). */
fun connectionSubtitle(state: ConnectionState): String? =
    (state as? ConnectionState.Online)?.let { "${it.nodeLabel} · ${it.url.substringBefore("://").uppercase()}" }
