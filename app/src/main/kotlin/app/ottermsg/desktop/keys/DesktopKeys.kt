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
    /** The OS key store did not answer (locked keyring, dismissed unlock prompt, D-Bus/DPAPI error): offer a retry. */
    data object KeyStoreUnavailable : KeyState()
}

/**
 * D153: keys at rest. A 32-byte KEK lives in the OS key store ([store], item `kek`) or is derived from a start password
 * when there is none; `keys/mode` records which (`os` / `password`), so a vanished keyring reads as [KeyState.KeyStoreLost]
 * instead of a silent switch, and a `db.key` without a mode is never re-keyed. The KEK never touches disk; it wraps
 * (via subkeys) the engine's random database key in `<noBackupDir>/db.key` and the recovery seed ([seedWrapper]).
 */
class DesktopKeys(private val keysDir: File, private val noBackupDir: File, private val store: SecretStore?) {
    private val modeFile = File(keysDir, "mode")
    private val dbKeyFile = File(noBackupDir, "db.key")
    private val startPassword = StartPassword(keysDir)
    private var kek: ByteArray? = null
    private var dbKeys: DatabaseKeyProvider? = null
    private var seed: KeyWrapper? = null

    init { privateDir(keysDir); privateDir(noBackupDir) }

    @Synchronized
    fun state(): KeyState {
        if (kek != null) return KeyState.Ready
        return when (mode()) {
            null -> when {
                dbKeyFile.exists() -> KeyState.KeyStoreLost // keys from an unknown origin: never re-key over them
                store != null -> KeyState.Ready
                else -> KeyState.NeedsStartPassword(firstTime = true)
            }
            MODE_OS -> {
                if (store == null) return KeyState.KeyStoreLost
                val k = try { store.load(KEK) } catch (_: Exception) { return KeyState.KeyStoreUnavailable }
                if (k == null) KeyState.KeyStoreLost else { kek = k; KeyState.Ready }
            }
            else -> KeyState.NeedsStartPassword(firstTime = false)
        }
    }

    @Synchronized
    fun dbKey(): ByteArray {
        val p = dbKeys ?: DatabaseKeyProvider(dbKeyFile, subWrapper("db")).also { dbKeys = it }
        return p.getOrCreate().also { makePrivate(dbKeyFile) }
    }

    @Synchronized
    fun seedWrapper(): KeyWrapper = seed ?: subWrapper("seed").also { seed = it }

    @Synchronized
    fun setStartPassword(pw: CharArray) {
        try {
            check(state() == KeyState.NeedsStartPassword(firstTime = true)) { "start password can only be set on first run" }
            kek = startPassword.set(pw)
            writeAtomically(modeFile, MODE_PASSWORD.toByteArray())
        } finally {
            pw.fill('\u0000')
        }
    }

    @Synchronized
    fun unlockWithStartPassword(pw: CharArray): Boolean {
        try {
            check(mode() == MODE_PASSWORD) { "not in start password mode" }
            kek = startPassword.unlock(pw) ?: return false
            return true
        } finally {
            pw.fill('\u0000')
        }
    }

    private fun subWrapper(label: String): KeyWrapper {
        val sub = hmac(requireKek(), "otter-desktop $label key")
        return KekWrapper { sub }
    }

    private fun requireKek(): ByteArray {
        kek?.let { return it }
        val s = state()
        check(s == KeyState.Ready) { "keys are not available: $s" }
        kek?.let { return it }
        // first run with an OS store (mode == null, no db.key): create the KEK, check the store kept it, then record the mode
        val st = store!!
        val k = st.load(KEK) ?: ByteArray(32).also(SecureRandom()::nextBytes).also { st.save(KEK, it) }
        check(st.load(KEK)?.contentEquals(k) == true) { "the key store did not keep the key" }
        writeAtomically(modeFile, MODE_OS.toByteArray())
        kek = k
        return k
    }

    private fun mode(): String? = modeFile.takeIf { it.exists() }?.readText()?.trim()

    companion object {
        private const val KEK = "kek"
        private const val MODE_OS = "os"
        private const val MODE_PASSWORD = "password"

        /**
         * The store for `<dataDir>/keys` ([app.ottermsg.desktop.platform.DesktopDirs.keysDir]): DPAPI on Windows; on Linux
         * the Secret Service, unprobed in `os` mode (errors then surface as [KeyState.KeyStoreUnavailable]), none in
         * `password` mode, and on first run only if a probe round trip works (else null: start password mode).
         */
        fun chooseStore(dataDir: File): SecretStore? {
            if (DpapiStore.isWindows()) return DpapiStore(File(dataDir, "keys"))
            return when (File(dataDir, "keys/mode").takeIf { it.exists() }?.readText()?.trim()) {
                MODE_OS -> LibsecretStore()
                MODE_PASSWORD -> null
                else -> LibsecretStore().takeIf { it.available() }
            }
        }

        internal fun hmac(key: ByteArray, label: String): ByteArray =
            Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(label.toByteArray())
    }
}
