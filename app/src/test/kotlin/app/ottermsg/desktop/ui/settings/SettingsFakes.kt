package app.ottermsg.desktop.ui.settings

import app.ottermsg.core.data.Clock
import app.ottermsg.core.data.account.ProfileError
import app.ottermsg.core.data.backup.BackupManager
import app.ottermsg.core.data.backup.BackupState
import app.ottermsg.core.data.invite.CreatedInvite
import app.ottermsg.core.data.network.EndpointRow
import app.ottermsg.core.data.network.NodeRow
import app.ottermsg.core.data.security.AppLock
import app.ottermsg.core.data.security.AppLockStore
import app.ottermsg.core.data.security.PinHasher
import app.ottermsg.core.data.settings.Settings
import app.ottermsg.core.network.ConnectionState
import app.ottermsg.desktop.prefs.DesktopPrefs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

open class FakeLockStore : AppLockStore {
    var hash: ByteArray? = null
    var bio = false
    var timeout = AppLock.DEFAULT_TIMEOUT_MS
    var fails = 0
    var until = 0L
    override suspend fun pinHash() = hash
    override suspend fun setPinHash(v: ByteArray?) { hash = v }
    override suspend fun biometric() = bio
    override suspend fun setBiometric(v: Boolean) { bio = v }
    override suspend fun timeoutMs() = timeout
    override suspend fun setTimeoutMs(v: Long) { timeout = v }
    override suspend fun failures() = fails
    override suspend fun setFailures(v: Int) { fails = v }
    override suspend fun lockedUntilMs() = until
    override suspend fun setLockedUntilMs(v: Long) { until = v }
}

/** Not Argon2: the PIN's own bytes (tests only). */
object PlainHasher : PinHasher {
    override fun hash(pin: CharArray) = String(pin).encodeToByteArray()
    override fun verify(pin: CharArray, stored: ByteArray) = String(pin).encodeToByteArray().contentEquals(stored)
}

/** A real AppLock over a fake store and clock; [now] is changed by the test. */
class TestLock(var now: Long = 1_000_000L) {
    val store = FakeLockStore()
    val lock = AppLock(store, Clock { now }, PlainHasher)
}

val MY_ID = ByteArray(16) { 7 }

class FakeSettingsSource(
    override val connection: MutableStateFlow<ConnectionState> = MutableStateFlow(ConnectionState.Offline),
) : SettingsSource {
    val meFlow = MutableStateFlow<Me?>(Me("Anna", "anna", MY_ID))
    override val me: Flow<Me?> = meFlow
    override val profilePending: StateFlow<Boolean> = MutableStateFlow(false)
    val theme = MutableStateFlow(0)
    override var themeMode: Flow<Int> = theme
    override suspend fun setThemeMode(v: Int) { theme.value = v }
    val listedFlow = MutableStateFlow(false)
    override val listed: Flow<Boolean> = listedFlow
    override suspend fun setListed(v: Boolean) { listedFlow.value = v }
    val notif = MutableStateFlow(true)
    override val notificationsOn: Flow<Boolean> = notif
    override suspend fun setNotificationsOn(v: Boolean) { notif.value = v }
    val auto = MutableStateFlow(Settings.AUTO_WIFI)
    override val photoAuto: Flow<Int> = auto
    override suspend fun setPhotoAuto(v: Int) { auto.value = v }
    var cache = 5_000L
    override suspend fun sizes() = cache to 9_000L
    var cleared = 0
    override suspend fun clearCache() { cleared++; cache = 0 }
    val names = mutableListOf<String>()
    override suspend fun setDisplayName(name: String): ProfileError? {
        val n = name.trim()
        if (n.isEmpty()) return ProfileError.Empty
        if (n.length > 64) return ProfileError.TooLong
        names += n; meFlow.value = meFlow.value?.copy(displayName = n); return null
    }
    var invite: () -> CreatedInvite = { CreatedInvite("otter://invite#abc", 42L) }
    override suspend fun createInvite(): CreatedInvite = invite()
    override suspend fun networkCode() = "12345 67890 12345"
    override suspend fun nodes() = listOf(NodeRow("x", listOf(EndpointRow("k", "ws://127.0.0.1:9381", "ws:9381", false, 1L, null, 12, 0, 0)), "0.13.0"))
    /** D162: my photo; [setPhoto] stores what it gets (false when [acceptPhoto] is off). */
    val photoFlow = MutableStateFlow<ByteArray?>(null)
    override val photo: Flow<ByteArray?> = photoFlow
    val photosSet = mutableListOf<ByteArray>()
    var acceptPhoto = true
    var removed = 0
    override suspend fun setPhoto(jpeg: ByteArray): Boolean {
        if (!acceptPhoto) return false
        photosSet += jpeg; photoFlow.value = jpeg; return true
    }
    override suspend fun removePhoto() { removed++; photoFlow.value = null }
}

class FakeBackups : BackupControl {
    val stateFlow = MutableStateFlow<BackupState>(BackupState.Off)
    override val state: Flow<BackupState> = stateFlow
    val onlineFlow = MutableStateFlow(true)
    override val online: Flow<Boolean> = onlineFlow
    val passwords = mutableListOf<String>()
    var result = BackupManager.OK
    var runs = 0
    override suspend fun setPassword(password: String): Int {
        passwords += password
        if (result == BackupManager.OK || result == BackupManager.ERR_OFFLINE) stateFlow.value = BackupState.On(if (result == BackupManager.OK) 5L else 0L, false, 0)
        return result
    }
    override suspend fun runNow(): Int { runs++; return result }
}

/** 32 bytes of entropy → 24 words. */
val SEED = ByteArray(32) { it.toByte() }

fun settingsDeps(lock: TestLock, src: FakeSettingsSource = FakeSettingsSource(), backups: FakeBackups = FakeBackups(),
                 prefs: DesktopPrefs = DesktopPrefs.inMemory(), choosePhoto: (String) -> File? = { null }) =
    SettingsDeps(src, lock.lock, backups, seed = { SEED.copyOf() }, prefs = prefs, engineCommit = "abc1234", version = "0.1.0",
        choosePhoto = choosePhoto)
