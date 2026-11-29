package app.ottermsg.desktop.keys

import com.sun.jna.platform.win32.Crypt32Util
import com.sun.jna.platform.win32.WinCrypt
import java.io.File

/**
 * D153, Windows: secrets sealed with DPAPI for the current user (`CryptProtectData`, no UI), one blob per name in
 * `<dir>/<name>.dpapi`. [protect]/[unprotect] are injectable so the file handling is testable off Windows.
 */
class DpapiStore(
    private val dir: File,
    private val protect: (ByteArray) -> ByteArray = { Crypt32Util.cryptProtectData(it, null, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, "", null) },
    private val unprotect: (ByteArray) -> ByteArray = { Crypt32Util.cryptUnprotectData(it, null, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, null) },
) : SecretStore {
    override fun available() = isWindows()

    override fun load(name: String): ByteArray? = file(name).takeIf { it.exists() }?.let { unprotect(it.readBytes()) }

    override fun save(name: String, value: ByteArray) = writeAtomically(file(name), protect(value))

    override fun delete(name: String) { file(name).delete() }

    private fun file(name: String): File { requireSecretName(name); return File(dir, "$name.dpapi") }

    companion object {
        fun isWindows() = System.getProperty("os.name").orEmpty().startsWith("Windows")
    }
}
