package app.ottermsg.desktop.files

import app.ottermsg.core.data.media.PickedFile
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path

/** DSK2 (D156): a file chosen on the computer (file dialog, drag-and-drop) for [app.ottermsg.core.data.media.PickedFileSender]. */
class PathPickedFile(val path: Path) : PickedFile {
    /** The file's name and size; -1 when the size can't be read (the engine then measures while copying). */
    override fun nameAndSize(): Pair<String, Long> =
        (path.fileName?.toString() ?: "") to (runCatching { Files.size(path) }.getOrNull() ?: -1L)

    /** Null for anything that isn't a readable regular file (a folder, a vanished file). */
    override fun open(): InputStream? = runCatching {
        if (!Files.isRegularFile(path)) null else Files.newInputStream(path)
    }.getOrNull()
}
