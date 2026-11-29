package app.ottermsg.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.ottermsg.desktop.engine.EngineHost
import app.ottermsg.desktop.files.OpenFiles
import app.ottermsg.desktop.keys.DesktopKeys
import app.ottermsg.desktop.platform.DesktopDirs
import app.ottermsg.desktop.platform.DesktopTls
import app.ottermsg.desktop.ui.AppModel
import app.ottermsg.desktop.ui.AppRoot
import app.ottermsg.desktop.ui.ProvideLanguage
import app.ottermsg.desktop.prefs.DesktopPrefs
import app.ottermsg.desktop.prefs.Languages
import app.ottermsg.desktop.ui.HostEngine
import app.ottermsg.desktop.ui.main.AppWork
import app.ottermsg.desktop.ui.main.LocalWindowKeys
import app.ottermsg.desktop.ui.main.LocalWindowShown
import app.ottermsg.desktop.ui.main.WindowKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.merge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.tray_open
import app.ottermsg.desktop.res.tray_quit
import app.ottermsg.desktop.tray.AppShell
import app.ottermsg.desktop.tray.AppTray
import app.ottermsg.desktop.tray.Autostart
import app.ottermsg.desktop.tray.CloseAction
import app.ottermsg.desktop.tray.FreedesktopNotifications
import app.ottermsg.desktop.tray.NotificationSink
import app.ottermsg.desktop.tray.OtterIcons
import app.ottermsg.desktop.tray.SniTray
import app.ottermsg.desktop.tray.TrayBadge
import app.ottermsg.desktop.tray.TrayController
import app.ottermsg.desktop.tray.closeAction
import org.jetbrains.compose.resources.stringResource
import kotlin.concurrent.thread
import app.ottermsg.desktop.ui.theme.OtterTheme
import java.awt.Dimension
import java.awt.Frame
import java.io.File
import java.util.logging.Level
import java.util.logging.Logger
import kotlin.system.exitProcess

/** 0.1.0 (DSK2). */
const val VERSION_CODE = 1

/** Launch options. All are for debugging and loopback testing; the defaults are what users get. */
data class LaunchOptions(
    /** `-Dotter.allowPlaintext=true` or `OTTER_ALLOW_PLAINTEXT=1`: allow ws:// node addresses. */
    val allowPlaintext: Boolean,
    /** `-Dotter.dataDir=/path`: everything (cache too) under this folder instead of the user's data folder. */
    val dataDir: File?,
    /** `-Dotter.keyStore=os|none`: whether the OS key store may be used (default `os`; its items are per data folder). */
    val useOsKeyStore: Boolean,
) {
    fun dirs(): DesktopDirs = dataDir?.let { DesktopDirs(it, File(it, "cache")) } ?: DesktopDirs.forThisUser()

    companion object {
        fun from(props: (String) -> String? = System::getProperty, env: (String) -> String? = System::getenv): LaunchOptions {
            val dataDir = props("otter.dataDir")?.takeIf { it.isNotBlank() }?.let { File(it).absoluteFile }
            return LaunchOptions(
                allowPlaintext = props("otter.allowPlaintext") == "true" || env("OTTER_ALLOW_PLAINTEXT") == "1",
                dataDir = dataDir,
                useOsKeyStore = props("otter.keyStore") != "none",
            )
        }
    }
}

private val log = Logger.getLogger("Main")

private fun isLinux() = System.getProperty("os.name").orEmpty().startsWith("Linux", ignoreCase = true)

/**
 * D155: the tray icon while the desktop shows one (null otherwise: closing the window then quits). Linux with a
 * StatusNotifierWatcher (GNOME's AppIndicator extension, KDE, …): [SniTray], whose icon and menu the shell draws like
 * every other app's. Elsewhere AWT's tray, whose balloons are the notifications when nothing better was found
 * (Windows; Linux without the freedesktop service).
 */
@Composable
private fun rememberTray(shell: AppShell, onToggle: () -> Unit, onOpen: () -> Unit, onQuit: () -> Unit): AppTray? {
    val sni = remember { isLinux() && SniTray.available() }
    val supported = remember { sni || TrayController.supported() }
    if (!supported) return null
    val open = stringResource(Res.string.tray_open)
    val quit = stringResource(Res.string.tray_quit)
    val toggle by rememberUpdatedState(onToggle)
    val show by rememberUpdatedState(onOpen)
    val exit by rememberUpdatedState(onQuit)
    var tray by remember { mutableStateOf<AppTray?>(null) }
    DisposableEffect(open, quit) {
        val t: AppTray? = (if (sni) SniTray.start(open, quit, onToggle = { toggle() }, onOpen = { show() }, onQuit = { exit() }) else null)
            ?: runCatching {
                TrayController(open, quit, onToggle = { toggle() }, onOpen = { show() }, onQuit = { exit() },
                    onOpenChat = { cid -> shell.opener.request(cid); show() })
            }.onFailure { log.warning("tray icon not added: ${it.javaClass.simpleName}") }.getOrNull()
        tray = t
        val sink = t as? NotificationSink
        if (sink != null) shell.target.compareAndSet(NotificationSink.NONE, sink) // the freedesktop service, when found, stays
        onDispose {
            if (sink != null) shell.target.compareAndSet(sink, NotificationSink.NONE)
            t?.close()
            if (tray === t) tray = null
        }
    }
    return tray
}

fun main() {
    val opts = LaunchOptions.from()
    val dirs = opts.dirs()
    val instance = when (val r = SingleInstance.claim(dirs.dataRoot)) {
        is SingleInstance.Result.Other -> exitProcess(0) // the running Otter was asked to show itself
        is SingleInstance.Result.First -> r.instance
    }
    if (opts.allowPlaintext) log.warning("plaintext node connections allowed (testing only)")
    DesktopTls.install() // before the engine exists: its TLS contexts take the default provider
    // Task 11: language and the theme's copy, readable before the database is open
    val prefs = DesktopPrefs.at(dirs.dataRoot)
    Languages.apply(prefs.language.value)
    // D156: decrypted copies of opened files go on any JVM exit (a normal quit also clears them below)
    Runtime.getRuntime().addShutdownHook(Thread { OpenFiles.clear() })
    var first = true
    // built lazily, on IO inside the first boot: choosing the key store may show a keyring prompt
    val engine = HostEngine {
        val d = if (first) dirs.also { first = false } else opts.dirs()
        val store = if (opts.useOsKeyStore) DesktopKeys.chooseStore(d.dataRoot) else null
        EngineHost(d, store, opts.allowPlaintext, VERSION_CODE)
    }
    // sends and draft saves outlive the window: drained below before the engine stops, cancelled after it stopped
    val work = AppWork(CoroutineScope(SupervisorJob() + Dispatchers.Main))
    val windowKeys = WindowKeys()
    // D155: notifications (Linux: the freedesktop service, found off the UI thread), the tray icon, the unread badge
    val shell = AppShell()
    val showNow = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    // the probe may finish after quit began: then nothing is made (no click monitor left running)
    val notifyLock = Any()
    var quitting = false
    var freedesktop: FreedesktopNotifications? = null
    if (isLinux()) thread(isDaemon = true, name = "otter-notify-probe") {
        if (!FreedesktopNotifications.available()) { log.info("no freedesktop notification service"); return@thread }
        val icon = FreedesktopNotifications.iconFile(dirs.cache, OtterIcons.bytes(256))
        synchronized(notifyLock) {
            if (quitting) return@thread
            val fd = FreedesktopNotifications("Otter", icon, onClick = { cid -> shell.opener.request(cid); showNow.tryEmit(Unit) })
            freedesktop = fd
            shell.target.set(fd)
        }
    }
    // D155: an autostart entry follows the app when it moved (a new install path)
    thread(isDaemon = true, name = "otter-autostart") {
        runCatching { Autostart.forThisSystem().refresh() }.onFailure { log.warning("autostart not refreshed: ${it.javaClass.simpleName}") }
    }
    val windowIcon = OtterIcons.forSize(256)?.let { BitmapPainter(it.toComposeImageBitmap()) }
    application(exitProcessOnExit = false) {
        val state: WindowState = rememberWindowState(size = DpSize(1100.dp, 720.dp))
        var visible by remember { mutableStateOf(true) }
        fun hide() { shell.shown.value = false; visible = false }
        val unread by shell.unread.collectAsState()
        val tray = rememberTray(shell, onToggle = { if (visible) hide() else showNow.tryEmit(Unit) },
            onOpen = { showNow.tryEmit(Unit) }, onQuit = ::exitApplication)
        LaunchedEffect(tray, unread) { tray?.setUnread(unread) }
        Window(onCloseRequest = {
            when (closeAction(tray != null)) {
                CloseAction.HIDE -> hide() // Otter keeps running (connected) in the tray
                CloseAction.QUIT -> exitApplication()
            }
        }, state = state, visible = visible, title = TrayBadge.windowTitle(unread), icon = windowIcon,
            onPreviewKeyEvent = windowKeys::onPreview, onKeyEvent = windowKeys::onKey) {
            LaunchedEffect(Unit) { window.minimumSize = Dimension(480, 600) }
            LaunchedEffect(instance) {
                merge(instance.showRequests, showNow).collect {
                    visible = true
                    shell.shown.value = true
                    state.isMinimized = false
                    window.isVisible = true
                    if (window.extendedState and Frame.ICONIFIED != 0) window.extendedState = window.extendedState and Frame.ICONIFIED.inv()
                    window.toFront(); window.requestFocus()
                }
            }
            val scope = rememberCoroutineScope()
            val model = remember { AppModel(engine, scope) }
            val language by prefs.language.collectAsState()
            val theme by prefs.theme.collectAsState()
            CompositionLocalProvider(LocalWindowKeys provides windowKeys, LocalWindowShown provides visible) {
                ProvideLanguage(language) {
                    OtterTheme(theme) { AppRoot(model, scope, onQuit = ::exitApplication, work = work, prefs = prefs, shell = shell) }
                }
            }
        }
    }
    shell.target.set(NotificationSink.NONE)
    synchronized(notifyLock) { quitting = true; freedesktop }?.close()
    // the open chat's unsaved draft and any send still in flight, before the engine goes (bounded)
    if (!runBlocking { work.finish() }) log.warning("quit: pending sends or drafts did not finish in time")
    OpenFiles.clear() // D156: decrypted copies of opened files never outlive the app
    try { engine.stop() } catch (e: Exception) { log.warning("engine stop failed: ${e.javaClass.simpleName}") }
    work.close()
    instance.close()
    exitProcess(0)
}
