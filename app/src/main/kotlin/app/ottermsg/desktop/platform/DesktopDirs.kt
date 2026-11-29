package app.ottermsg.desktop.platform

import app.ottermsg.core.data.platform.AppDirs
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

/**
 * DSK2: the engine's folders on the desktop. Everything private lives under [dataRoot] (`files`, `no_backup`, `keys`);
 * [cache] is disposable. Created on construction, owner-only (0700) on POSIX systems.
 */
class DesktopDirs(val dataRoot: File, override val cache: File) : AppDirs {
    override val files = File(dataRoot, "files")
    override val noBackup = File(dataRoot, "no_backup")
    /** The key material of [app.ottermsg.desktop.keys.DesktopKeys] (D153). */
    val keysDir = File(dataRoot, "keys")

    init { listOf(dataRoot, files, noBackup, keysDir, cache).forEach(::privateDir) }

    companion object {
        private const val APP = "otter-desktop"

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

        private fun privateDir(d: File) {
            val p = d.toPath()
            Files.createDirectories(p)
            if (p.fileSystem.supportedFileAttributeViews().contains("posix"))
                Files.setPosixFilePermissions(p, PosixFilePermissions.fromString("rwx------"))
        }
    }
}
