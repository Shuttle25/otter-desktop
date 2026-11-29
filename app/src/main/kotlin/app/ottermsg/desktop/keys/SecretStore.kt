package app.ottermsg.desktop.keys

import java.io.File

/** D153: an OS-protected store for a few small secrets (the KEK). Names are short identifiers, never secret. */
interface SecretStore {
    fun available(): Boolean
    fun load(name: String): ByteArray?
    fun save(name: String, value: ByteArray)
    fun delete(name: String)
}

internal fun requireSecretName(name: String) =
    require(Regex("[a-z0-9][a-z0-9_-]{0,63}").matches(name)) { "bad secret name" }

/** Writes [bytes] to [file] via a temp file and rename, readable by the owner only. */
internal fun writeAtomically(file: File, bytes: ByteArray) {
    file.parentFile.mkdirs()
    val tmp = File(file.parentFile, file.name + ".tmp")
    tmp.delete()
    tmp.createNewFile()
    tmp.setReadable(false, false); tmp.setReadable(true, true)
    tmp.setWritable(false, false); tmp.setWritable(true, true)
    tmp.writeBytes(bytes)
    if (!tmp.renameTo(file)) {
        file.delete()
        check(tmp.renameTo(file)) { "cannot write ${file.name}" }
    }
}
