package app.ottermsg.desktop.platform

import app.ottermsg.core.data.media.FileNames
import app.ottermsg.core.data.media.MimeTypes

/** DSK2: [MimeTypes] from a fixed table of the common extensions, with the strings Android's MimeTypeMap gives. */
object DesktopMimeTypes : MimeTypes {
    private val TABLE = mapOf(
        "pdf" to "application/pdf", "txt" to "text/plain", "csv" to "text/csv", "html" to "text/html", "htm" to "text/html", "md" to "text/markdown",
        "json" to "application/json", "xml" to "text/xml",
        "zip" to "application/zip", "7z" to "application/x-7z-compressed", "rar" to "application/rar",
        "tar" to "application/x-tar", "gz" to "application/gzip",
        "doc" to "application/msword",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" to "application/vnd.ms-excel",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "ppt" to "application/vnd.ms-powerpoint",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "odt" to "application/vnd.oasis.opendocument.text", "ods" to "application/vnd.oasis.opendocument.spreadsheet",
        "odp" to "application/vnd.oasis.opendocument.presentation", "rtf" to "text/rtf", "epub" to "application/epub+zip",
        "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "webp" to "image/webp", "gif" to "image/gif",
        "bmp" to "image/bmp", "heic" to "image/heic", "heif" to "image/heif", "svg" to "image/svg+xml", "tif" to "image/tiff", "tiff" to "image/tiff",
        "mp4" to "video/mp4", "mov" to "video/quicktime", "mkv" to "video/x-matroska", "webm" to "video/webm",
        "avi" to "video/avi", "3gp" to "video/3gpp", "m4v" to "video/x-m4v",
        "mpg" to "video/mpeg", "mpeg" to "video/mpeg",
        "mp3" to "audio/mpeg", "m4a" to "audio/mp4", "aac" to "audio/aac", "ogg" to "audio/ogg", "opus" to "audio/ogg",
        "wav" to "audio/x-wav", "flac" to "audio/flac",
        "apk" to "application/vnd.android.package-archive", "exe" to "application/x-msdos-program",
        "msi" to "application/x-msi", "deb" to "application/vnd.debian.binary-package",
        "rpm" to "application/x-redhat-package-manager", "dmg" to "application/x-apple-diskimage",
        "iso" to "application/x-iso9660-image", "jar" to "application/java-archive", "sh" to "application/x-sh",
        "bat" to "application/x-msdos-program", "js" to "text/javascript",
    )

    override fun forName(name: String): String = TABLE[FileNames.extension(name)] ?: "application/octet-stream"
}
