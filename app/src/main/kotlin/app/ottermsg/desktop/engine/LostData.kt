package app.ottermsg.desktop.engine

import app.ottermsg.desktop.platform.DesktopDirs
import java.io.File
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * D153: data that can no longer be opened (the key store's item is gone, the database does not open with the key, or the
 * start password is forgotten) is moved aside, never deleted, so a fresh account can be restored next to it. Everything
 * goes into one new folder `<dataRoot>/lost-<UTC ts>[-n]/`: the key files first (`keys/mode`, the start password files,
 * `no_backup/db.key`; a half-done move then still reads as KeyStoreLost, never as a fresh start over old data), then
 * `otter.db` with its `-wal`/`-shm`/`-journal`, then the media folder. If any move fails, the ones done are moved back
 * and the error is rethrown; if moving one back fails too, as a [PartlyMovedException] (some files stay in the new folder,
 * the user is told so). Afterwards the disposable cache (decrypted thumbnails, open copies) is emptied.
 */
object LostData {
    private val TS: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC)

    /** Returns the new folder; afterwards the data folder looks like a first run (the next [EngineHost] boots fresh). */
    fun moveAside(
        dirs: DesktopDirs, database: File, now: Instant = Instant.now(),
        undo: (Path, Path) -> Unit = { from, to -> Files.move(from, to, StandardCopyOption.ATOMIC_MOVE) },
        move: (Path, Path) -> Unit = { from, to -> Files.move(from, to, StandardCopyOption.ATOMIC_MOVE) },
    ): File {
        val sources = listOf(File(dirs.keysDir, "mode"), File(dirs.keysDir, "start.salt"), File(dirs.keysDir, "start.check"),
            File(dirs.noBackup, "db.key")) +
            listOf("", "-wal", "-shm", "-journal").map { File(database.path + it) } +
            dirs.files
        val lost = newFolder(dirs.dataRoot, "lost-" + TS.format(now))
        val done = mutableListOf<Pair<Path, Path>>()
        try {
            for (f in sources) {
                if (!f.exists()) continue
                val to = File(lost, f.name).toPath()
                move(f.toPath(), to)
                done += f.toPath() to to
            }
        } catch (e: Throwable) {
            var partly = false
            for ((from, to) in done.asReversed()) runCatching { undo(to, from) }
                .onFailure { e.addSuppressed(it); partly = true }
            if (lost.list()?.isEmpty() == true) lost.delete()
            throw if (partly) PartlyMovedException(lost, e) else e
        }
        dirs.cache.listFiles()?.forEach { it.deleteRecursively() }
        return lost
    }

    /** A move failed and so did moving some file back: part of the old data is in [folder]. */
    class PartlyMovedException(val folder: File, cause: Throwable) : java.io.IOException("old data partly moved", cause)

    /** `<root>/<name>`, or `<name>-2`, `-3`, … when taken; created owner-only. */
    private fun newFolder(root: File, name: String): File {
        var n = 1
        while (true) {
            val f = File(root, if (n == 1) name else "$name-$n")
            try {
                val p = f.toPath()
                if (p.fileSystem.supportedFileAttributeViews().contains("posix"))
                    Files.createDirectory(p, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
                else Files.createDirectory(p)
                return f
            } catch (_: FileAlreadyExistsException) {
                n++
            }
        }
    }
}
