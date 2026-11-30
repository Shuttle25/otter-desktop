package app.ottermsg.desktop.di

import app.ottermsg.core.data.Clock
import app.ottermsg.core.data.account.SeedVault
import app.ottermsg.core.data.backup.RestoreManager
import app.ottermsg.core.data.backup.Restorer
import app.ottermsg.core.data.calls.CallAlerts
import app.ottermsg.core.data.calls.CallInbox
import app.ottermsg.core.data.calls.CallLink
import app.ottermsg.core.data.calls.CallManager
import app.ottermsg.core.data.calls.CallSignaling
import app.ottermsg.core.data.calls.CallStarter
import app.ottermsg.core.data.calls.CallTransport
import app.ottermsg.core.data.calls.MediaEngine
import app.ottermsg.core.data.calls.SyncCallLink
import app.ottermsg.core.data.di.AllowPlaintext
import app.ottermsg.core.data.di.ApplicationScope
import app.ottermsg.core.data.di.CacheDir
import app.ottermsg.core.data.directory.PersonFinder
import app.ottermsg.core.data.directory.RealPersonFinder
import app.ottermsg.core.data.group.GroupRepository
import app.ottermsg.core.data.pins.PinRepository
import app.ottermsg.core.data.pins.PinStore
import app.ottermsg.core.data.group.GroupStore
import app.ottermsg.core.data.invite.OnlineApi
import app.ottermsg.core.data.location.PositionSource
import app.ottermsg.core.data.location.SendTrigger
import app.ottermsg.core.data.media.EngineTransferLink
import app.ottermsg.core.data.media.ExifStripper
import app.ottermsg.core.data.media.FileSealer
import app.ottermsg.core.data.media.FileShareCheck
import app.ottermsg.core.data.media.FreeSpace
import app.ottermsg.core.data.media.GallerySink
import app.ottermsg.core.data.media.MimeTypes
import app.ottermsg.core.data.media.NetworkInfo
import app.ottermsg.core.data.media.PhotoPrep
import app.ottermsg.core.data.media.PickedFileSender
import app.ottermsg.core.data.media.SharedMedia
import app.ottermsg.core.data.media.SharedMediaSource
import app.ottermsg.core.data.media.TransferLink
import app.ottermsg.core.data.messaging.ConversationStore
import app.ottermsg.core.data.messaging.MessageRepository
import app.ottermsg.core.data.messaging.Outbox
import app.ottermsg.core.data.network.CurrentNetwork
import app.ottermsg.core.data.network.RoomEndpointStats
import app.ottermsg.core.data.network.RoomNetLog
import app.ottermsg.core.data.news.InstalledVersion
import app.ottermsg.core.data.news.UpdateDownloader
import app.ottermsg.core.data.news.UpdateInstaller
import app.ottermsg.core.data.platform.AppDirs
import app.ottermsg.core.data.push.MessageAlerts
import app.ottermsg.core.data.push.PushTokenSource
import app.ottermsg.core.data.registration.NodeConnector
import app.ottermsg.core.data.registration.Registrar
import app.ottermsg.core.data.registration.Registration
import app.ottermsg.core.data.registration.TransportConnector
import app.ottermsg.core.data.security.AppLockStore
import app.ottermsg.core.data.security.Argon2PinHasher
import app.ottermsg.core.data.security.PinHasher
import app.ottermsg.core.data.security.SettingsAppLockStore
import app.ottermsg.core.data.sync.ManifestUpdater
import app.ottermsg.core.data.sync.NetworkMonitor
import app.ottermsg.core.data.sync.NewsKeys
import app.ottermsg.core.data.sync.SigContexts
import app.ottermsg.core.data.sync.SyncEngine
import app.ottermsg.core.database.OtterDatabase
import app.ottermsg.core.database.key.KeyWrapper
import app.ottermsg.core.network.EndpointStats
import app.ottermsg.core.network.NetLog
import app.ottermsg.core.network.NodeSelector
import app.ottermsg.core.network.OkHttpTransport
import app.ottermsg.core.network.Transport
import app.ottermsg.desktop.platform.DesktopCallAlerts
import app.ottermsg.desktop.platform.DesktopCurrentNetwork
import app.ottermsg.desktop.platform.DesktopDirs
import app.ottermsg.desktop.platform.DesktopExifStripper
import app.ottermsg.desktop.platform.DesktopFreeSpace
import app.ottermsg.desktop.platform.DesktopInstalledVersion
import app.ottermsg.desktop.platform.DesktopMimeTypes
import app.ottermsg.desktop.platform.DesktopNetworkInfo
import app.ottermsg.desktop.platform.DesktopNetworkMonitor
import app.ottermsg.desktop.platform.DesktopPhotoPrep
import app.ottermsg.desktop.platform.DesktopThumbDecoder
import app.ottermsg.desktop.platform.NoCallMedia
import app.ottermsg.desktop.platform.NoGallery
import app.ottermsg.desktop.platform.NoPosition
import app.ottermsg.desktop.platform.NoPushTokens
import app.ottermsg.desktop.platform.NoUpdateDownloader
import app.ottermsg.desktop.platform.NoUpdateInstaller
import dagger.Module
import dagger.Provides
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.util.logging.Logger
import javax.inject.Singleton

/**
 * Uncaught failures of the engine's app scope are logged, never thrown into a thread. Only the exception classes
 * and stack frames are logged, not messages, which may carry user data.
 */
internal object EngineErrors {
    val log: Logger = Logger.getLogger("Engine")
    val handler = CoroutineExceptionHandler { _, e -> log.severe("uncaught in the engine scope: ${describe(e)}") }

    fun describe(e: Throwable): String = buildString {
        var t: Throwable? = e
        var depth = 0
        while (t != null && depth < 4) {
            if (depth > 0) append(" <- caused by ")
            append(t.javaClass.name)
            t.stackTrace.take(8).forEach { append("\n    at ").append(it) }
            t = t.cause.takeIf { it !== t }
            depth++
        }
    }
}

/**
 * D151/D152: the desktop's engine graph, plain Dagger. Mirrors the phone's DataModule + DatabaseModule + AppModule +
 * NotificationModule + CallModule + PositionModule with the desktop's host implementations. Runtime values (folders,
 * the opened database, the seed's key wrapper, build flags) come in through the constructor. Phone-only bindings
 * (PhotoStore, FileStore, FileSender: Uri-based) are absent: the desktop uses FileTransfers and [PickedFileSender].
 */
@Module
class DesktopModule(
    private val dirs: DesktopDirs,
    private val database: OtterDatabase,
    private val seedWrapper: KeyWrapper,
    private val allowPlaintext: Boolean,
    private val installedVersionCode: Int,
    private val alerts: DesktopMessageAlerts = DesktopMessageAlerts(),
) {
    // DataModule
    @Provides fun clock(): Clock = Clock { System.currentTimeMillis() }
    @Provides @Singleton fun transport(): Transport = OkHttpTransport()
    @Provides @Singleton fun endpointStats(s: RoomEndpointStats): EndpointStats = s
    @Provides @Singleton fun netLog(l: RoomNetLog): NetLog = l
    @Provides @Singleton fun nodeSelector(transport: Transport, stats: EndpointStats, clock: Clock, netLog: NetLog): NodeSelector =
        NodeSelector(transport, stats, clock::now, netLog = netLog)
    @Provides @Singleton fun connector(selector: NodeSelector): NodeConnector = TransportConnector(selector)
    @Provides @Singleton fun seedVault(): SeedVault = SeedVault(seedWrapper)
    @Provides @Singleton @ApplicationScope fun appScope(): CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default + EngineErrors.handler)
    @Provides fun appLockStore(s: SettingsAppLockStore): AppLockStore = s
    @Provides fun pinHasher(): PinHasher = Argon2PinHasher
    @Provides fun onlineApi(engine: SyncEngine): OnlineApi = engine
    @Provides fun registrar(r: Registration): Registrar = r
    @Provides fun restorer(r: RestoreManager): Restorer = r
    @Provides fun conversationStore(r: MessageRepository): ConversationStore = r
    @Provides fun pickedFileSender(r: MessageRepository): PickedFileSender = r
    @Provides fun personFinder(f: RealPersonFinder): PersonFinder = f
    @Provides fun groupStore(r: GroupRepository): GroupStore = r
    /** D161: pinned messages (the repository is already in the graph for the receivers). */
    @Provides fun pinStore(r: PinRepository): PinStore = r
    @Provides fun networkInfo(): NetworkInfo = DesktopNetworkInfo
    @Provides fun appDirs(): AppDirs = dirs
    @Provides fun desktopDirs(): DesktopDirs = dirs
    @Provides fun currentNetwork(): CurrentNetwork = DesktopCurrentNetwork
    @Provides fun networkMonitor(): NetworkMonitor = DesktopNetworkMonitor
    @Provides fun gallerySink(): GallerySink = NoGallery
    @Provides fun fileSealer(): FileSealer = FileSealer()
    @Provides fun fileShareCheck(): FileShareCheck = FileShareCheck(mimes = DesktopMimeTypes, thumbs = DesktopThumbDecoder)
    @Provides fun mimeTypes(): MimeTypes = DesktopMimeTypes
    @Provides fun photoPrep(): PhotoPrep = DesktopPhotoPrep()
    @Provides fun exifStripper(): ExifStripper = DesktopExifStripper
    @Provides fun freeSpace(): FreeSpace = DesktopFreeSpace(dirs)
    @Provides @CacheDir fun cacheDir(): File = dirs.cache
    @Provides fun updateDownloader(): UpdateDownloader = NoUpdateDownloader
    @Provides fun callInbox(m: CallManager): CallInbox = m
    @Provides fun callStarter(m: CallManager): CallStarter = m
    @Provides fun callTransport(s: CallSignaling): CallTransport = s
    @Provides fun callLink(l: SyncCallLink): CallLink = l
    @Provides fun transferLink(l: EngineTransferLink): TransferLink = l
    @Provides fun sharedMedia(m: SharedMedia): SharedMediaSource = m
    @Provides fun newsKeys(m: ManifestUpdater): NewsKeys = m
    @Provides fun sigContexts(m: ManifestUpdater): SigContexts = m

    // AppModule
    @Provides @AllowPlaintext fun allowPlaintext(): Boolean = allowPlaintext
    @Provides fun installedVersion(): InstalledVersion = DesktopInstalledVersion(installedVersionCode)
    @Provides fun updateInstaller(): UpdateInstaller = NoUpdateInstaller
    @Provides fun pushTokens(): PushTokenSource = NoPushTokens
    /**
     * The phone sends a queued live-location record with one expedited wake (WakeScheduler.wakeNow → a WAKE lease, whose
     * session runs the outbox). The desktop holds the connection while it runs: nudging the outbox worker is enough
     * (a no-op while offline; the next session sends what is due).
     */
    @Provides fun sendTrigger(outbox: Outbox): SendTrigger = SendTrigger { outbox.kick() }

    // NotificationModule, CallModule, PositionModule
    @Provides fun messageAlerts(): MessageAlerts = alerts
    @Provides fun desktopMessageAlerts(): DesktopMessageAlerts = alerts
    @Provides fun mediaEngines(): MediaEngine.Factory = NoCallMedia
    @Provides fun callAlerts(): CallAlerts = DesktopCallAlerts
    @Provides fun positionSource(): PositionSource = NoPosition

    // DatabaseModule
    @Provides fun database(): OtterDatabase = database
    @Provides fun accountDao(db: OtterDatabase) = db.accountDao()
    @Provides fun manifestDao(db: OtterDatabase) = db.manifestDao()
    @Provides fun contactDao(db: OtterDatabase) = db.contactDao()
    @Provides fun conversationDao(db: OtterDatabase) = db.conversationDao()
    @Provides fun messageDao(db: OtterDatabase) = db.messageDao()
    @Provides fun outboxDao(db: OtterDatabase) = db.outboxDao()
    @Provides fun seenEnvelopeDao(db: OtterDatabase) = db.seenEnvelopeDao()
    @Provides fun signalKvDao(db: OtterDatabase) = db.signalKvDao()
    @Provides fun settingsDao(db: OtterDatabase) = db.settingsDao()
    @Provides fun endpointStatDao(db: OtterDatabase) = db.endpointStatDao()
    @Provides fun groupDao(db: OtterDatabase) = db.groupDao()
    @Provides fun messageRecipientDao(db: OtterDatabase) = db.messageRecipientDao()
    @Provides fun attachmentDao(db: OtterDatabase) = db.attachmentDao()
    @Provides fun netLogDao(db: OtterDatabase) = db.netLogDao()
    @Provides fun rekeyDao(db: OtterDatabase) = db.rekeyDao()
    @Provides fun liveLocationDao(db: OtterDatabase) = db.liveLocationDao()
}
