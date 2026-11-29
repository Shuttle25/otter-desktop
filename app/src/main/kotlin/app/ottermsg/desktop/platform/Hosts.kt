package app.ottermsg.desktop.platform

import app.ottermsg.core.data.calls.CallAlerts
import app.ottermsg.core.data.calls.CallState
import app.ottermsg.core.data.calls.MediaEngine
import app.ottermsg.core.data.calls.Peer
import app.ottermsg.core.data.location.Fix
import app.ottermsg.core.data.location.PositionSource
import app.ottermsg.core.data.media.FreeSpace
import app.ottermsg.core.data.media.GallerySink
import app.ottermsg.core.data.media.NetworkInfo
import app.ottermsg.core.data.network.CurrentNetwork
import app.ottermsg.proto.v1.AppUpdate
import app.ottermsg.core.data.news.InstalledVersion
import app.ottermsg.core.data.news.UpdateDownloader
import app.ottermsg.core.data.news.UpdateInstaller
import app.ottermsg.core.data.news.UpdateResult
import app.ottermsg.core.data.push.PushTokenSource
import app.ottermsg.core.data.sync.NetworkMonitor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import java.io.File

// DSK2: the desktop's small host implementations of engine seams.

/** No metered detection: the desktop treats every network as unmetered, so «Wi-Fi only» auto-download also runs when tethered. */
object DesktopNetworkInfo : NetworkInfo { override fun unmetered() = true }

/** The connectivity log sees the desktop network as "other", without an operator. */
object DesktopCurrentNetwork : CurrentNetwork { override fun current() = "other" to "" }

/** No network-switch callbacks on the desktop: the sync loop's own reconnects cover it. */
object DesktopNetworkMonitor : NetworkMonitor {
    override fun start(onChange: () -> Unit) {}
    override fun stop() {}
}

/** No gallery on the desktop: auto-save never asks for permission and saves nothing. */
object NoGallery : GallerySink {
    override fun needsPermission() = false
    override suspend fun save(localId: Long) = false
}

/** Free space: the smaller of the private files' and the cache's volumes (strip/pick temp copies go to the cache). */
class DesktopFreeSpace(private val dirs: DesktopDirs) : FreeSpace {
    override fun bytes() = minOf(dirs.files.usableSpace, dirs.cache.usableSpace)
}

/** The running desktop app's version code. */
class DesktopInstalledVersion(private val code: Int) : InstalledVersion { override fun code() = code }

/** APK updates are a phone thing; desktop updates come in DSK3: nothing to install. */
object NoUpdateInstaller : UpdateInstaller { override fun install(file: File) {} }

/** No APK downloads on the desktop (DSK3): every announced update reads as not on the server. */
object NoUpdateDownloader : UpdateDownloader {
    override suspend fun download(u: AppUpdate, progress: (Float) -> Unit): UpdateResult = UpdateResult.NotOnServer
}

/** No push provider on the desktop: no token, nothing to delete. */
object NoPushTokens : PushTokenSource {
    override suspend fun fetch(): String? = null
    override suspend fun delete() {}
}

/** No position source on the desktop: no fixes, no current position. */
object NoPosition : PositionSource {
    override fun fixes(intervalMs: Long): Flow<Fix> = emptyFlow()
    override suspend fun current(): Fix? = null
}

/** Calls are not supported on the desktop (0.1.0): creating a media engine throws. */
object NoCallMedia : MediaEngine.Factory {
    override fun create(): MediaEngine = throw UnsupportedOperationException("calls are not supported on desktop")
}

/** No call notifications on the desktop: the UI reads missed-call lines from the database. */
object DesktopCallAlerts : CallAlerts {
    override fun incoming(call: CallState.Incoming) {}
    override fun missed(peer: Peer, conversationId: Long) {}
    override fun released() {}
}
