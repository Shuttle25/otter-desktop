package app.ottermsg.desktop.platform

import java.awt.Desktop
import java.net.URI

/** D149: links from «Вложения» open in the system browser, and only `http`/`https` ones (never `file:`, `javascript:` …). */
object Browser {
    fun browsable(url: String): URI? {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
        return uri.takeIf { it.scheme?.lowercase() in setOf("http", "https") && !it.host.isNullOrEmpty() }
    }

    /** Desktop.browse; on Linux without it (or when it fails) `xdg-open`. False for a link that isn't browsable or nothing opened it. */
    fun open(url: String): Boolean {
        val uri = browsable(url) ?: return false
        val viaAwt = runCatching {
            Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE) && run { Desktop.getDesktop().browse(uri); true }
        }.getOrDefault(false)
        if (viaAwt) return true
        return runCatching { ProcessBuilder("xdg-open", uri.toASCIIString()).redirectErrorStream(true).start(); true }.getOrDefault(false)
    }
}
