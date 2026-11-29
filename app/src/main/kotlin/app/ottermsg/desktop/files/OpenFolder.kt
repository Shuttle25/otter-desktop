package app.ottermsg.desktop.files

import app.ottermsg.desktop.platform.DesktopDirs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.security.SecureRandom
import java.util.logging.Logger

/**
 * DSK2 (D156): «Открыть» for a received or sent file. Another app needs the plaintext on disk, so it is decrypted into
 * a private folder ([dir], 0700): `~/.cache/otter-desktop/open` on Linux, `%LOCALAPPDATA%\Otter\open` on Windows. Each
 * file gets its own random subfolder (0700) so it keeps the share's name; the file is 0600. Copies older than an hour
 * are swept at start and every 10 minutes, and everything goes on lock and quit ([clear]). On Windows there are no
 * POSIX modes: privacy rests on the ACL of `%LOCALAPPDATA%` (the user's own profile, not readable by other users).
 */
class OpenFolder(
    val dir: File,
    private val source: PlainSource,
    private val launcher: (File) -> Boolean = ::launch,
    private val now: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    /** Decrypts file [localId] and hands it to the system's app for its type; false when either step fails. */
    suspend fun open(localId: Long): Boolean = withContext(io) {
        val f = decrypt(localId) ?: return@withContext false
        runCatching { launcher(f) }.getOrDefault(false).also { opened -> if (!opened) f.parentFile.deleteRecursively() }
    }

    /** The plaintext copy of file [localId] in its own subfolder, or null (nothing is left behind on failure). */
    suspend fun decrypt(localId: Long): File? = withContext(io) {
        val plain = source(localId) ?: return@withContext null
        plain.use { p ->
            val sub = File(ensureDir(), randomName())
            runCatching {
                DesktopDirs.privateDir(sub)
                val f = DiskNames.createUnique(sub, DiskNames.safe(p.name), *DiskNames.ownerOnlyFile(sub))
                ownerOnly(f)
                f.outputStream().use { p.writeTo(it) }
                f
            }.onFailure { sub.deleteRecursively(); log.warning("open: not written (${it.javaClass.simpleName})") }.getOrNull()
        }
    }

    /** Deletes copies last changed more than [olderThanMs] ago (another app may still read the newer ones). */
    fun sweep(olderThanMs: Long = SWEEP_AGE_MS) {
        val cut = now() - olderThanMs
        dir.listFiles()?.forEach { e -> if (newest(e) < cut) e.deleteRecursively() }
    }

    /** Lock and quit: every copy goes. */
    fun clear() { dir.listFiles()?.forEach { it.deleteRecursively() } }

    /** [sweep] now and every 10 minutes until cancelled. */
    suspend fun sweepForever() {
        while (true) {
            withContext(io) { runCatching { sweep() } }
            delay(SWEEP_EVERY_MS)
        }
    }

    private fun ensureDir(): File = dir.also { DesktopDirs.privateDir(it) }

    private fun newest(f: File): Long = if (f.isDirectory) maxOf(f.lastModified(), f.listFiles()?.maxOfOrNull(::newest) ?: 0L) else f.lastModified()

    private fun ownerOnly(f: File) {
        val p = f.toPath()
        if (p.fileSystem.supportedFileAttributeViews().contains("posix")) Files.setPosixFilePermissions(p, PosixFilePermissions.fromString("rw-------"))
    }

    companion object {
        const val SWEEP_AGE_MS = 60 * 60 * 1000L
        const val SWEEP_EVERY_MS = 10 * 60 * 1000L
        private val log = Logger.getLogger("OpenFolder")
        private val random = SecureRandom()

        private fun randomName() = ByteArray(8).also(random::nextBytes).joinToString("") { "%02x".format(it) }

        /** Next to the cache: `~/.cache/otter-desktop/open`, `%LOCALAPPDATA%\Otter\open` (`<dataDir>/open` with `-Dotter.dataDir`). */
        fun dirFor(dirs: DesktopDirs): File = File(dirs.cache.absoluteFile.parentFile, "open")

        /** java.awt.Desktop; on Linux without it (or when it fails) `xdg-open`. */
        fun launch(f: File): Boolean {
            val desktop = runCatching { Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN) }.getOrDefault(false)
            if (desktop && runCatching { Desktop.getDesktop().open(f) }.isSuccess) return true
            if (System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)) return false
            return runCatching { ProcessBuilder("xdg-open", f.absolutePath).redirectErrorStream(true).start(); true }.getOrDefault(false)
        }
    }
}

/** The running app's [OpenFolder] (set once signed in): lock (Task 11) and quit (Task 12) call [clear]. */
object OpenFiles {
    @Volatile var folder: OpenFolder? = null
    fun clear() { runCatching { folder?.clear() } }
}
