package app.ottermsg.desktop.platform

import java.security.Security
import java.util.logging.Logger
import org.conscrypt.Conscrypt

/**
 * TLS to the nodes through Conscrypt, the phone's TLS engine. A node's self-signed certificate for a bare IP address has
 * an empty subject and issuer (otter-server `pinning.IssueCert`); the JDK's own X.509 parser refuses those ("Empty
 * issuer DN not allowed"), so every pinned connection failed before the pin was even checked. Conscrypt parses them as
 * Android does; trust stays the engine's [app.ottermsg.core.network.PinnedTrustManager] (the pin, never the name).
 *
 * Installed first, like on Android, because the engine's `SSLContext.getInstance("TLS")` takes the default provider.
 */
object DesktopTls {
    private val log = Logger.getLogger("DesktopTls")

    /** True when Conscrypt is the first security provider (now or already). Call before any connection is made. */
    @Synchronized fun install(): Boolean {
        if (Security.getProviders().firstOrNull()?.name == "Conscrypt") return true
        return runCatching {
            check(Conscrypt.isAvailable()) { "native library not loaded" }
            Security.removeProvider("Conscrypt") // present further down: move it to the front
            Security.insertProviderAt(Conscrypt.newProvider(), 1)
            true
        }.getOrElse {
            log.warning("Conscrypt not installed, node connections will fail: ${it.javaClass.simpleName}: ${it.message}")
            false
        }
    }
}
