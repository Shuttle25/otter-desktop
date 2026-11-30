package app.ottermsg.desktop.files

import app.ottermsg.core.data.media.FileTransfers
import app.ottermsg.core.data.media.MultiPartReader
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.attribute.FileAttribute
import java.nio.file.attribute.PosixFilePermissions

/**
 * DSK2 (D156): a stored file's plaintext on its way out of Otter (opened, saved to Downloads): its sanitized [name]
 * and a writer. Decrypted on demand by the engine ([FileTransfers.openForSave]); closed after use.
 */
class PlainFile(val name: String, private val write: (OutputStream) -> Unit, private val onClose: () -> Unit = {}) : Closeable {
    fun writeTo(out: OutputStream) = write(out)
    override fun close() = onClose()

    companion object {
        private const val STEP = 256 * 1024

        /** The engine's reader as a [PlainFile]; the reader is closed with it. */
        fun of(name: String, reader: MultiPartReader) = PlainFile(name, { out -> copy(reader, out) }, reader::close)

        /** File [localId] of the engine, or null when it isn't a readable file. */
        suspend fun from(transfers: FileTransfers, localId: Long): PlainFile? =
            transfers.openForSave(localId)?.let { (share, reader) -> of(share.name, reader) }

        private fun copy(reader: MultiPartReader, out: OutputStream) {
            val buf = ByteArray(STEP)
            var pos = 0L
            while (true) {
                val n = reader.read(pos, buf)
                if (n < 0) break
                out.write(buf, 0, n)
                pos += n
            }
        }
    }
}

/** A decrypting [MultiPartReader] read front to back as a stream (closing it closes the reader). */
class ReaderStream(private val reader: MultiPartReader) : java.io.InputStream() {
    private var pos = 0L
    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
    }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        val buf = if (off == 0) b else ByteArray(len)
        val n = reader.read(pos, buf, len)
        if (n <= 0) return -1
        if (off != 0) System.arraycopy(buf, 0, b, off, n)
        pos += n
        return n
    }
    override fun available(): Int = (reader.size - pos).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
    override fun close() = reader.close()
}

/** Opens file [localId]'s plaintext, or null. */
typealias PlainSource = suspend (Long) -> PlainFile?

internal object DiskNames {
    private val WINDOWS_BAD = Regex("[<>:\"|?*\\\\/]")
    private val RESERVED = Regex("^(con|prn|aux|nul|com[0-9]|lpt[0-9])(\\..*)?$", RegexOption.IGNORE_CASE)

    /** The engine's sanitized name made safe on every desktop file system (Windows' forbidden characters and names). */
    fun safe(name: String): String {
        val s = WINDOWS_BAD.replace(name, "_").trimEnd('.', ' ').ifBlank { "file" }
        return if (RESERVED.matches(s)) "_$s" else s
    }

    /** «file.pdf», then «file (1).pdf», «file (2).pdf» … (a name without a dot gets the number at the end). */
    fun numbered(name: String, i: Int): String {
        if (i == 0) return name
        val dot = name.lastIndexOf('.')
        val (base, ext) = if (dot > 0) name.substring(0, dot) to name.substring(dot) else name to ""
        return "$base ($i)$ext"
    }

    /**
     * Creates a new file in [dir] named after [name] (numbered when taken, never overwriting), with [attrs] from the
     * start. Atomic: two saves of the same name never share a file.
     */
    fun createUnique(dir: File, name: String, vararg attrs: FileAttribute<*>): File {
        for (i in 0..9999) {
            val f = File(dir, numbered(name, i))
            try { Files.createFile(f.toPath(), *attrs); return f } catch (_: FileAlreadyExistsException) {}
        }
        throw IOException("no free name")
    }

    fun ownerOnlyFile(dir: File): Array<FileAttribute<*>> =
        if (dir.toPath().fileSystem.supportedFileAttributeViews().contains("posix"))
            arrayOf(PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))) else emptyArray()
}
