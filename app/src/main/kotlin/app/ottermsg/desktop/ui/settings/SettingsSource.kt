package app.ottermsg.desktop.ui.settings

import app.ottermsg.core.crypto.NetworkCode
import app.ottermsg.core.data.account.DirectoryEntries
import app.ottermsg.core.data.account.ProfileError
import app.ottermsg.core.data.backup.BackupManager
import app.ottermsg.core.data.backup.BackupState
import app.ottermsg.core.data.invite.CreatedInvite
import app.ottermsg.core.data.media.PhotoPrep
import app.ottermsg.core.data.network.NodeRow
import app.ottermsg.core.data.security.AppLock
import app.ottermsg.core.data.settings.Settings
import app.ottermsg.core.network.ConnectionState
import app.ottermsg.desktop.BuildInfo
import app.ottermsg.desktop.di.DesktopComponent
import app.ottermsg.desktop.platform.DesktopPhotoPrep
import app.ottermsg.desktop.prefs.DesktopPrefs
import app.ottermsg.desktop.tray.Autostart
import app.ottermsg.desktop.ui.main.EngineMedia
import app.ottermsg.desktop.ui.main.chooseFile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import java.io.File

/** Who is signed in, as Settings shows it. */
data class Me(val displayName: String, val username: String, val userId: ByteArray) {
    override fun equals(other: Any?) = other is Me && displayName == other.displayName && username == other.username && userId.contentEquals(other.userId)
    override fun hashCode() = 31 * displayName.hashCode() + username.hashCode()
}

/**
 * What Settings reads and changes in the engine (a fake in tests). Every suspend call may block (database, files):
 * the models call them on IO. Writes keep the phone's keys (`theme_mode`, `catalog_listed`, `photo_auto_download`,
 * `notifications_enabled`), so a restored backup carries them.
 */
interface SettingsSource {
    val me: Flow<Me?>
    /** A name change waits for a node. */
    val profilePending: StateFlow<Boolean>
    val connection: StateFlow<ConnectionState>
    /** 0 as the system, 1 light, 2 dark (ThemeMode.ordinal). */
    val themeMode: Flow<Int>
    suspend fun setThemeMode(v: Int)
    val listed: Flow<Boolean>
    suspend fun setListed(v: Boolean)
    val notificationsOn: Flow<Boolean>
    suspend fun setNotificationsOn(v: Boolean)
    /** Settings.AUTO_WIFI / AUTO_ANY / AUTO_MANUAL. */
    val photoAuto: Flow<Int>
    suspend fun setPhotoAuto(v: Int)
    /** (temporary files, encrypted photos and files kept) in bytes. */
    suspend fun sizes(): Pair<Long, Long>
    /** Empties the cache folder and the decoded pictures; never the photos in chats (D24). */
    suspend fun clearCache()
    /** Null when saved. */
    suspend fun setDisplayName(name: String): ProfileError?
    /** Throws NotConnectedException, NoInviteRightsException or a network error. */
    suspend fun createInvite(): CreatedInvite
    /** `ddddd ddddd ddddd`, empty when not known. */
    suspend fun networkCode(): String
    /** The manifest's nodes with this computer's connection history («Состояние сети»). */
    suspend fun nodes(): List<NodeRow>
    /** D162: my profile photo (JPEG), or null. */
    val photo: Flow<ByteArray?>
    /** D162: stores my photo (it must pass AvatarRules.valid) and sends it to everyone; false if refused. */
    suspend fun setPhoto(jpeg: ByteArray): Boolean
    /** D162: removes my photo (initials for everyone after delivery). */
    suspend fun removePhoto()
}

/** What the backup page reads and does (the phone's BackupControl). */
interface BackupControl {
    val state: Flow<BackupState>
    val online: Flow<Boolean>
    suspend fun setPassword(password: String): Int
    suspend fun runNow(): Int
}

/** Everything Settings takes (fakes in tests). [seed] is the account seed for the recovery phrase: never stored or logged. */
class SettingsDeps(
    val source: SettingsSource,
    val lock: AppLock,
    val backups: BackupControl,
    val seed: suspend () -> ByteArray,
    val prefs: DesktopPrefs,
    val engineCommit: String = BuildInfo.ENGINE_COMMIT,
    val version: String = BuildInfo.VERSION,
    /** D155: «Запускать при входе в систему». */
    val autostart: Autostart = Autostart.NONE,
    /** D162: renders my edited photo. */
    val prep: PhotoPrep = DesktopPhotoPrep(),
    /** D162: «Выбрать фото»: the system's file dialog (images only) with this title; null when cancelled. */
    val choosePhoto: (title: String) -> File? = { chooseFile(it, images = true) },
)

/** [SettingsSource] over the engine graph. */
class EngineSettingsSource(private val c: DesktopComponent, private val media: EngineMedia?) : SettingsSource {
    private val s: Settings get() = c.settings()
    override val me: Flow<Me?> = c.accounts().account.map { a -> a?.let { Me(it.displayName, it.username, it.userId) } }
    override val profilePending: StateFlow<Boolean> get() = c.profile().pending
    override val connection: StateFlow<ConnectionState> get() = c.syncEngine().connection
    override val themeMode: Flow<Int> get() = s.observeThemeMode()
    override suspend fun setThemeMode(v: Int) = s.setThemeMode(v)
    override val listed: Flow<Boolean> get() = s.observeCatalogListed()
    override suspend fun setListed(v: Boolean) = c.profile().setListed(v)
    override val notificationsOn: Flow<Boolean> get() = s.observeNotificationsEnabled()
    override suspend fun setNotificationsOn(v: Boolean) = s.setNotificationsEnabled(v)
    override val photoAuto: Flow<Int> get() = s.observeInt(Settings.PHOTO_AUTO, Settings.AUTO_WIFI)
    override suspend fun setPhotoAuto(v: Int) = s.setPhotoAutoDownload(v)
    override suspend fun sizes() = c.mediaFiles().let { it.cacheBytes() to it.mediaBytes() }
    override suspend fun clearCache() { c.mediaFiles().clearCache(); media?.pictures?.clear() }
    override suspend fun setDisplayName(name: String): ProfileError? {
        DirectoryEntries.validate(name.trim())?.let { return it }
        return c.profile().setDisplayName(name).exceptionOrNull()?.let { it as? ProfileError ?: throw it }
    }
    override suspend fun createInvite(): CreatedInvite = c.invites().create()
    override suspend fun networkCode(): String = runCatching { NetworkCode.of(s.networkPub()) }.getOrDefault("")
    override suspend fun nodes(): List<NodeRow> = c.networkStatus().nodes()
    override val photo: Flow<ByteArray?> get() = c.avatars().observeMine()
    override suspend fun setPhoto(jpeg: ByteArray): Boolean = c.avatars().setMine(jpeg)
    override suspend fun removePhoto() = c.avatars().removeMine()
}

/** [BackupControl] over the engine's BackupManager. */
class EngineBackupControl(private val c: DesktopComponent) : BackupControl {
    private val backups: BackupManager get() = c.backups()
    override val state: Flow<BackupState> get() = backups.state
    override val online: Flow<Boolean> get() = c.syncEngine().connection.map { it is ConnectionState.Online }
    override suspend fun setPassword(password: String) = backups.setPassword(password)
    override suspend fun runNow() = backups.runNow()
}

fun settingsDeps(c: DesktopComponent, media: EngineMedia?, prefs: DesktopPrefs) = SettingsDeps(
    EngineSettingsSource(c, media), c.appLock(), EngineBackupControl(c),
    seed = { c.accounts().load()?.seed?.copyOf() ?: error("no account") }, prefs = prefs,
    autostart = Autostart.forThisSystem(),
)
