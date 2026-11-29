package app.ottermsg.desktop.platform

import app.ottermsg.core.data.platform.AppDirs
import java.io.File
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

/**
 * DSK2: the engine's folders on the desktop. Everything private lives under [dataRoot] (`files`, `no_backup`, `keys`);
 * [cache] is disposable. Linux: XDG data/cache homes; Windows: `%LOCALAPPDATA%\Otter\{files,no_backup,keys,cache}`.
 * Created on construction, owner-only (created with mode 0700, never widened first) on POSIX systems.
 */
class DesktopDirs(val dataRoot: File, override val cache: File) : AppDirs {
    override val files = File(dataRoot, "files")
    override val noBackup = File(dataRoot, "no_backup")
    /** The key material of [app.ottermsg.desktop.keys.DesktopKeys] (D153). */
    val keysDir = File(dataRoot, "keys")

    init { listOf(dataRoot, files, noBackup, keysDir, cache).forEach(::privateDir) }

    companion object {
        private const val APP = "otter-desktop"
        private val OWNER_ONLY = PosixFilePermissions.fromString("rwx------")

        /**
         * Linux: `${XDG_DATA_HOME:-~/.local/share}/otter-desktop` and `${XDG_CACHE_HOME:-~/.cache}/otter-desktop/cache`;
         * Windows: `%LOCALAPPDATA%\Otter` with `cache` inside it.
         */
        fun forThisUser(
            env: Map<String, String> = System.getenv(),
            home: File = File(System.getProperty("user.home")),
            windows: Boolean = System.getProperty("os.name").startsWith("Windows", ignoreCase = true),
        ): DesktopDirs {
            fun dir(name: String, fallback: File) = env[name]?.takeIf { it.isNotBlank() }?.let(::File) ?: fallback
            if (windows) {
                val root = File(dir("LOCALAPPDATA", File(home, "AppData/Local")), "Otter")
                return DesktopDirs(root, File(root, "cache"))
            }
            val cacheApp = File(dir("XDG_CACHE_HOME", File(home, ".cache")), APP)
            privateDir(cacheApp)
            return DesktopDirs(File(dir("XDG_DATA_HOME", File(home, ".local/share")), APP), File(cacheApp, "cache"))
        }

        /**
         * Creates [d] owner-only (0700 on POSIX), or narrows an existing folder to exactly that. Missing parents that are
         * not Otter's (e.g. `~/.local/share`) are created with the default permissions.
         */
        /** Creates [p] (whose parent exists) atomically with mode 0700 on POSIX; throws [FileAlreadyExistsException] when taken. */
        internal fun createNewPrivateDir(p: java.nio.file.Path) {
            if (p.fileSystem.supportedFileAttributeViews().contains("posix"))
                Files.createDirectory(p, PosixFilePermissions.asFileAttribute(OWNER_ONLY))
            else Files.createDirectory(p)
        }

        internal fun privateDir(d: File) {
            val p = d.toPath().toAbsolutePath()
            p.parent?.let { Files.createDirectories(it) }
            if (!p.fileSystem.supportedFileAttributeViews().contains("posix")) { Files.createDirectories(p); return }
            try { createNewPrivateDir(p) } catch (_: FileAlreadyExistsException) { }
            // an existing folder (or one the umask narrowed further) is set to exactly 0700
            if (Files.getPosixFilePermissions(p) != OWNER_ONLY) Files.setPosixFilePermissions(p, OWNER_ONLY)
        }
    }
}
