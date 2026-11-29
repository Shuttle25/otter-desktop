package app.ottermsg.desktop.engine

import app.ottermsg.desktop.platform.DesktopDirs
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * D153: data that can no longer be opened (the key store's item is gone, or the database does not open with the key)
 * is moved aside, never deleted, so a fresh account can be restored next to it: `otter.db` → `otter.db.lost-<ts>` (and its
 * `-wal`/`-shm`/`-journal`), the wrapped database key, the key mode and the start password files, and the media folder.
 */
object LostData {
    private val TS: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC)

    /** Returns the paths moved; afterwards the folders look like a first run (the next [EngineHost] boots fresh). */
    fun moveAside(dirs: DesktopDirs, database: File, now: Instant = Instant.now()): List<File> {
        val suffix = ".lost-" + TS.format(now)
        val db = listOf("", "-wal", "-shm", "-journal").map { File(database.path + it) }
        val keys = listOf(File(dirs.noBackup, "db.key"), File(dirs.keysDir, "mode"), File(dirs.keysDir, "start.salt"),
            File(dirs.keysDir, "start.check"))
        val moved = mutableListOf<File>()
        for (f in db + keys + dirs.files) {
            if (!f.exists()) continue
            val to = File(f.path + suffix)
            Files.move(f.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
            moved += to
        }
        return moved
    }
}
