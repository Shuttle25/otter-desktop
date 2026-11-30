package app.ottermsg.desktop.di

import app.ottermsg.core.data.account.AccountRepository
import app.ottermsg.core.data.account.SeedVault
import app.ottermsg.core.data.avatar.AvatarRepository
import app.ottermsg.core.data.backup.BackupManager
import app.ottermsg.core.data.backup.Restorer
import app.ottermsg.core.data.di.ApplicationScope
import app.ottermsg.core.data.directory.DirectorySync
import app.ottermsg.core.data.directory.PersonFinder
import app.ottermsg.core.data.group.GroupStore
import app.ottermsg.core.data.invite.InviteRepository
import app.ottermsg.core.data.location.LiveShares
import app.ottermsg.core.data.media.FileTransfers
import app.ottermsg.core.data.media.MediaFiles
import app.ottermsg.core.data.media.MediaSweeper
import app.ottermsg.core.data.media.MediaTransfers
import app.ottermsg.core.data.media.PhotoTransfers
import app.ottermsg.core.data.media.PickedFileSender
import app.ottermsg.core.data.media.SharedMediaSource
import app.ottermsg.core.data.messaging.ConversationStore
import app.ottermsg.core.data.messaging.MessageRepository
import app.ottermsg.core.data.network.NetworkStatus
import app.ottermsg.core.data.pins.PinStore
import app.ottermsg.core.data.news.NewsRepository
import app.ottermsg.core.data.profile.ProfileRepository
import app.ottermsg.core.data.push.ActiveConversation
import app.ottermsg.core.data.push.AppVisibility
import app.ottermsg.core.data.registration.Registrar
import app.ottermsg.core.data.security.AppLock
import app.ottermsg.core.data.settings.Settings
import app.ottermsg.core.data.sync.ForegroundSync
import app.ottermsg.core.data.sync.SyncEngine
import app.ottermsg.core.database.OtterDatabase
import app.ottermsg.desktop.platform.DesktopDirs
import dagger.Component
import kotlinx.coroutines.CoroutineScope
import javax.inject.Singleton

/** D152: the desktop's engine graph; the screens take what they need from here. */
@Singleton
@Component(modules = [DesktopModule::class])
interface DesktopComponent {
    fun conversations(): ConversationStore
    fun messages(): MessageRepository
    fun fileSender(): PickedFileSender
    fun personFinder(): PersonFinder
    /** Task 8: `synced` keeps the no-chats state from flashing before the first directory sync. */
    fun directorySync(): DirectorySync
    fun groups(): GroupStore
    /** D161: pinned messages of the open conversation. */
    fun pins(): PinStore
    /** D162: stored profile photos (mine and contacts'). */
    fun avatars(): AvatarRepository
    fun registrar(): Registrar
    fun restorer(): Restorer
    fun sharedMedia(): SharedMediaSource
    fun fileTransfers(): FileTransfers
    fun mediaTransfers(): MediaTransfers
    fun mediaFiles(): MediaFiles
    /** D156: photo state, download and decrypted bytes (shared with the phone). */
    fun photoTransfers(): PhotoTransfers
    fun desktopDirs(): DesktopDirs
    fun syncEngine(): SyncEngine
    fun foregroundSync(): ForegroundSync
    fun accounts(): AccountRepository
    fun settings(): Settings
    fun appLock(): AppLock
    fun news(): NewsRepository
    fun backups(): BackupManager
    fun invites(): InviteRepository
    fun profile(): ProfileRepository
    fun activeConversation(): ActiveConversation
    fun appVisibility(): AppVisibility
    fun seedVault(): SeedVault
    fun mediaSweeper(): MediaSweeper
    fun liveShares(): LiveShares
    fun messageAlerts(): DesktopMessageAlerts
    fun database(): OtterDatabase
    /** Task 11: «Состояние сети» (nodes, endpoint history). */
    fun networkStatus(): NetworkStatus
    @ApplicationScope fun appScope(): CoroutineScope

    @Component.Factory
    interface Factory { fun create(module: DesktopModule): DesktopComponent }
}
