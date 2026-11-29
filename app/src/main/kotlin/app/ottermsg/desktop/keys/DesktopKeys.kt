package app.ottermsg.desktop.keys

import app.ottermsg.desktop.platform.DesktopDirs
import app.ottermsg.core.database.key.DatabaseKeyProvider
import app.ottermsg.core.database.key.KeyWrapper
import java.io.File
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** The OS key store could not be used (locked, IPC/DPAPI error, native library missing). The message has no secrets. */
class KeyStoreUnavailableException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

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
 *
 * Threading: [state], [dbKey] and [seedWrapper] may block on the OS key store, including a keyring unlock prompt that
 * waits for the user; call them off the UI thread. Store failures (errors, missing native library) surface as
 * [KeyState.KeyStoreUnavailable] from [state] and [KeyStoreUnavailableException] from the key getters.
 */
class DesktopKeys(private val keysDir: File, private val noBackupDir: File, private val store: SecretStore?) {
    private val modeFile = File(keysDir, MODE_FILE)
    private val dbKeyFile = File(noBackupDir, "db.key")
    private val startPassword = StartPassword(keysDir)
    private var kek: ByteArray? = null
    private var dbKeys: DatabaseKeyProvider? = null
    private var seed: KeyWrapper? = null

    init { DesktopDirs.privateDir(keysDir); DesktopDirs.privateDir(noBackupDir) }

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
                val k = try { storeCall { store.load(KEK) } } catch (_: KeyStoreUnavailableException) { return KeyState.KeyStoreUnavailable }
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
        if (s == KeyState.KeyStoreUnavailable) throw KeyStoreUnavailableException("the key store is not available")
        check(s == KeyState.Ready) { "keys are not available: $s" }
        kek?.let { return it }
        // first run with an OS store (mode == null, no db.key): create the KEK, check the store kept it, then record the mode
        val st = store!!
        val k = storeCall { st.load(KEK) ?: ByteArray(32).also(SecureRandom()::nextBytes).also { st.save(KEK, it) } }
        if (storeCall { st.load(KEK) }?.contentEquals(k) != true) throw KeyStoreUnavailableException("the key store did not keep the key")
        writeAtomically(modeFile, MODE_OS.toByteArray())
        kek = k
        return k
    }

    private fun mode(): String? = readMode(modeFile)

    /** Runs a store operation; any failure, including a [LinkageError] from loading the native library, becomes typed. */
    private inline fun <T> storeCall(op: () -> T): T = try {
        op()
    } catch (e: Exception) {
        throw KeyStoreUnavailableException("the key store failed: ${e.javaClass.simpleName}", e)
    } catch (e: LinkageError) {
        throw KeyStoreUnavailableException("the key store library is missing: ${e.javaClass.simpleName}", e)
    }

    companion object {
        private const val KEK = "kek"
        private const val MODE_OS = "os"
        private const val MODE_PASSWORD = "password"
        /** `keys/mode`, relative to the keys directory (`<dataDir>/keys`). */
        private const val KEYS_DIR = "keys"
        private const val MODE_FILE = "mode"

        private fun readMode(f: File): String? = f.takeIf { it.exists() }?.readText()?.trim()

        /**
         * The store for `<dataDir>/keys` ([app.ottermsg.desktop.platform.DesktopDirs.keysDir]): DPAPI on Windows; on Linux
         * the Secret Service (items of this data folder only), unprobed in `os` mode (errors then surface as [KeyState.KeyStoreUnavailable]), none in
         * `password` mode, and on first run only if a probe round trip works (else null: start password mode).
         */
        fun chooseStore(dataDir: File): SecretStore? {
            val keysDir = File(dataDir, KEYS_DIR)
            if (DpapiStore.isWindows()) return DpapiStore(keysDir)
            return when (readMode(File(keysDir, MODE_FILE))) {
                MODE_OS -> LibsecretStore(dataDir)
                MODE_PASSWORD -> null
                else -> LibsecretStore(dataDir).takeIf { it.available() }
            }
        }

        internal fun hmac(key: ByteArray, label: String): ByteArray =
            Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(label.toByteArray())
    }
}
