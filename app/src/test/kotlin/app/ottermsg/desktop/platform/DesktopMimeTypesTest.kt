package app.ottermsg.desktop.platform

import org.junit.Assert.assertEquals
import org.junit.Test

class DesktopMimeTypesTest {
    private val m = DesktopMimeTypes

    @Test fun knownExtensionsCaseInsensitive() {
        assertEquals("application/pdf", m.forName("Report.PDF"))
        assertEquals("image/jpeg", m.forName("a.jpg"))
        assertEquals("image/jpeg", m.forName("a.JPEG"))
        assertEquals("application/vnd.openxmlformats-officedocument.wordprocessingml.document", m.forName("cv.docx"))
        assertEquals("application/vnd.android.package-archive", m.forName("otter.apk"))
        assertEquals("audio/mpeg", m.forName("song.mp3"))
        assertEquals("video/mp4", m.forName("clip.mp4"))
        assertEquals("application/gzip", m.forName("logs.tar.gz"))
    }

    @Test fun everyListedExtensionIsMapped() {
        val exts = "pdf txt csv html json xml zip 7z rar tar gz doc docx xls xlsx ppt pptx odt ods odp rtf epub jpg jpeg png " +
            "webp gif bmp heic heif svg mp4 mov mkv webm avi 3gp mp3 m4a aac ogg opus wav flac apk exe msi deb rpm dmg iso jar sh bat js tif tiff md m4v mpg mpeg"
        exts.split(' ').forEach { e -> check(m.forName("f.$e") != "application/octet-stream") { e } }
    }

    @Test fun unknownOrMissingIsOctetStream() {
        assertEquals("application/octet-stream", m.forName("data.xyz"))
        assertEquals("application/octet-stream", m.forName("run.ps1"))
        assertEquals("image/tiff", m.forName("scan.TIF"))
        assertEquals("text/markdown", m.forName("README.md"))
        assertEquals("video/x-m4v", m.forName("a.m4v"))
        assertEquals("video/mpeg", m.forName("a.mpg"))
        assertEquals("application/octet-stream", m.forName("README"))
        assertEquals("application/octet-stream", m.forName(""))
    }
}
