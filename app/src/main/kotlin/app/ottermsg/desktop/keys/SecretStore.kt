package app.ottermsg.desktop.keys

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions

/**
 * D153: an OS-protected store for a few small secrets (the KEK). Names are short identifiers, never secret.
 * [load] returns null only when the store answered that the item does not exist; a store that cannot answer (locked,
 * prompt dismissed, IPC error) throws.
 */
interface SecretStore {
    fun available(): Boolean
    fun load(name: String): ByteArray?
    fun save(name: String, value: ByteArray)
    fun delete(name: String)
}

internal fun requireSecretName(name: String) =
    require(Regex("[a-z0-9][a-z0-9_-]{0,63}").matches(name)) { "bad secret name" }

private fun posix(f: File) = f.toPath().fileSystem.supportedFileAttributeViews().contains("posix")

/** Creates [dir] if needed; owner-only (0700) on POSIX. */
internal fun privateDir(dir: File) {
    Files.createDirectories(dir.toPath())
    if (posix(dir)) Files.setPosixFilePermissions(dir.toPath(), PosixFilePermissions.fromString("rwx------"))
}

/** Owner read/write only (0600) on POSIX; elsewhere the best java.io.File can do. */
internal fun makePrivate(file: File) {
    if (posix(file)) Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString("rw-------"))
    else { file.setReadable(false, false); file.setReadable(true, true); file.setWritable(false, false); file.setWritable(true, true) }
}

/** Writes [bytes] to [file] via a private temp file, fsync and rename. */
internal fun writeAtomically(file: File, bytes: ByteArray) {
    file.parentFile.mkdirs()
    val tmp = File(file.parentFile, file.name + ".tmp")
    tmp.delete()
    tmp.createNewFile()
    makePrivate(tmp)
    FileOutputStream(tmp).use { it.write(bytes); it.fd.sync() }
    try {
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } catch (e: java.io.IOException) {
        tmp.delete()
        throw IllegalStateException("cannot write ${file.name}")
    }
}
