package app.ottermsg.desktop.keys

import app.ottermsg.core.database.key.DatabaseKeyProvider
import app.ottermsg.core.database.key.KeyWrapper
import java.io.File
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

sealed class KeyState {
    /** The KEK is at hand: [DesktopKeys.dbKey] and [DesktopKeys.seedWrapper] work. */
    data object Ready : KeyState()
    /** No OS key store: the user sets ([firstTime]) or enters the start password. */
    data class NeedsStartPassword(val firstTime: Boolean) : KeyState()
    /** Keys were sealed by the OS key store, but its item (or the store) is gone: the database can't be opened. */
    data object KeyStoreLost : KeyState()
}

/**
 * D153: keys at rest. A 32-byte KEK lives in the OS key store ([store], item `kek`) or is derived from a start password
 * when there is none; `keys/mode` records which (`os` / `password`), so a vanished keyring reads as [KeyState.KeyStoreLost]
 * instead of a silent switch. The KEK never touches disk; it wraps (via subkeys) the engine's random database key in
 * `<noBackupDir>/db.key` and the recovery seed ([seedWrapper] for SeedVault).
 */
class DesktopKeys(private val keysDir: File, private val noBackupDir: File, private val store: SecretStore?) {
    private val modeFile = File(keysDir, "mode")
    private val startPassword = StartPassword(keysDir)
    private var kek: ByteArray? = null

    @Synchronized
    fun state(): KeyState {
        if (kek != null) return KeyState.Ready
        return when (mode()) {
            null -> if (store != null) KeyState.Ready else KeyState.NeedsStartPassword(firstTime = true)
            MODE_OS -> if (store?.load(KEK) != null) KeyState.Ready else KeyState.KeyStoreLost
            else -> KeyState.NeedsStartPassword(firstTime = false)
        }
    }

    fun dbKey(): ByteArray = DatabaseKeyProvider(File(noBackupDir, "db.key").also { noBackupDir.mkdirs() }, subWrapper("db")).getOrCreate()

    fun seedWrapper(): KeyWrapper = subWrapper("seed")

    @Synchronized
    fun setStartPassword(pw: CharArray) {
        check(state() == KeyState.NeedsStartPassword(firstTime = true)) { "start password can only be set on first run" }
        kek = startPassword.set(pw)
        writeAtomically(modeFile, MODE_PASSWORD.toByteArray())
    }

    @Synchronized
    fun unlockWithStartPassword(pw: CharArray): Boolean {
        check(mode() == MODE_PASSWORD) { "not in start password mode" }
        kek = startPassword.unlock(pw) ?: return false
        return true
    }

    private fun subWrapper(label: String): KeyWrapper {
        val sub = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(requireKek(), "HmacSHA256")) }
            .doFinal("otter-desktop $label key".toByteArray())
        return KekWrapper { sub }
    }

    @Synchronized
    private fun requireKek(): ByteArray {
        kek?.let { return it }
        val s = state()
        check(s == KeyState.Ready) { "keys are not available: $s" }
        val st = store!!
        kek = st.load(KEK) ?: ByteArray(32).also(SecureRandom()::nextBytes).also { st.save(KEK, it) }.also {
            check(st.load(KEK)?.contentEquals(it) == true) { "the key store did not keep the key" }
            writeAtomically(modeFile, MODE_OS.toByteArray())
        }
        return kek!!
    }

    private fun mode(): String? = modeFile.takeIf { it.exists() }?.readText()?.trim()

    companion object {
        private const val KEK = "kek"
        private const val MODE_OS = "os"
        private const val MODE_PASSWORD = "password"

        /** DPAPI on Windows, the Secret Service when it works, else null (start password mode). */
        fun chooseStore(dataDir: File): SecretStore? = when {
            DpapiStore.isWindows() -> DpapiStore(File(dataDir, "keys"))
            else -> LibsecretStore().takeIf { it.available() }
        }
    }
}
