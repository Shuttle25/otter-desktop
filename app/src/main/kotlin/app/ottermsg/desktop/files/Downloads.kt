package app.ottermsg.desktop.files

import com.sun.jna.platform.win32.KnownFolders
import com.sun.jna.platform.win32.Shell32Util
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import java.util.logging.Logger

/**
 * DSK2 (D156): «Сохранить в Загрузки». The plaintext is written straight into the user's Downloads folder under the
 * share's name, numbered when taken («file (1).pdf»); a failed save leaves nothing behind.
 */
class Downloads(
    private val folder: () -> File = { Downloads.folder() },
    private val source: PlainSource,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    /** Saves file [localId]; the saved file, or null. */
    suspend fun saveToDownloads(localId: Long): File? = withContext(io) {
        val plain = source(localId) ?: return@withContext null
        plain.use { p -> save(p.name) { p.writeTo(it) } }
    }

    /** Saves the plaintext stream [input] (a photo, decrypted on the fly) as [name]; the saved file, or null. The caller closes it. */
    suspend fun saveStream(name: String, input: java.io.InputStream): File? = withContext(io) { save(name) { input.copyTo(it) } }

    /** Saves [bytes] (a photo) as [name]; the saved file, or null. */
    suspend fun saveBytes(name: String, bytes: ByteArray): File? = withContext(io) { save(name) { it.write(bytes) } }

    private fun save(name: String, write: (OutputStream) -> Unit): File? {
        var f: File? = null
        return runCatching {
            val dir = folder().also { it.mkdirs() }
            f = DiskNames.createUnique(dir, DiskNames.safe(name))
            f!!.outputStream().use(write)
            f
        }.onFailure { f?.delete(); log.warning("save to Downloads failed (${it.javaClass.simpleName})") }.getOrNull()
    }

    companion object {
        private val log = Logger.getLogger("Downloads")

        /**
         * The Downloads folder: `-Dotter.downloadsDir` (testing), then Windows `FOLDERID_Downloads` (fallback
         * `%USERPROFILE%\Downloads`); Linux `$XDG_DOWNLOAD_DIR`, `xdg-user-dir DOWNLOAD` (when it names more than the
         * home folder), else `~/Downloads`.
         */
        fun folder(
            props: (String) -> String? = System::getProperty,
            env: (String) -> String? = System::getenv,
            home: File = File(System.getProperty("user.home")),
            windows: Boolean = System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true),
            xdgUserDir: () -> String? = ::xdgUserDir,
            knownFolder: () -> String? = ::windowsDownloads,
        ): File {
            props("otter.downloadsDir")?.takeIf { it.isNotBlank() }?.let { return File(it) }
            if (windows) {
                knownFolder()?.takeIf { it.isNotBlank() }?.let { return File(it) }
                return File(env("USERPROFILE")?.takeIf { it.isNotBlank() }?.let(::File) ?: home, "Downloads")
            }
            env("XDG_DOWNLOAD_DIR")?.takeIf { it.isNotBlank() }?.let { return File(it) }
            xdgUserDir()?.trim()?.takeIf { it.isNotEmpty() && File(it).absoluteFile != home.absoluteFile }?.let { return File(it) }
            return File(home, "Downloads")
        }

        private fun xdgUserDir(): String? = runCatching {
            val p = ProcessBuilder("xdg-user-dir", "DOWNLOAD").redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            if (!p.waitFor(3, TimeUnit.SECONDS)) { p.destroy(); null } else if (p.exitValue() == 0) out.lineSequence().firstOrNull() else null
        }.getOrNull()

        private fun windowsDownloads(): String? = runCatching { Shell32Util.getKnownFolderPath(KnownFolders.FOLDERID_Downloads) }.getOrNull()
    }
}
