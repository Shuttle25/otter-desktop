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
import app.ottermsg.desktop.ui.AppModel
import app.ottermsg.desktop.ui.AppRoot
import app.ottermsg.desktop.ui.ProvideLanguage
import app.ottermsg.desktop.prefs.DesktopPrefs
import app.ottermsg.desktop.prefs.Languages
import app.ottermsg.desktop.ui.HostEngine
import app.ottermsg.desktop.ui.main.AppWork
import app.ottermsg.desktop.ui.main.LocalWindowKeys
import app.ottermsg.desktop.ui.main.WindowKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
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

fun main() {
    val opts = LaunchOptions.from()
    val dirs = opts.dirs()
    val instance = when (val r = SingleInstance.claim(dirs.dataRoot)) {
        is SingleInstance.Result.Other -> exitProcess(0) // the running Otter was asked to show itself
        is SingleInstance.Result.First -> r.instance
    }
    if (opts.allowPlaintext) log.warning("plaintext node connections allowed (testing only)")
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
    application(exitProcessOnExit = false) {
        val state: WindowState = rememberWindowState(size = DpSize(1100.dp, 720.dp))
        Window(onCloseRequest = ::exitApplication, state = state, title = "Otter",
            onPreviewKeyEvent = windowKeys::onPreview, onKeyEvent = windowKeys::onKey) {
            LaunchedEffect(Unit) { window.minimumSize = Dimension(480, 600) }
            LaunchedEffect(instance) {
                instance.showRequests.collect {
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
            CompositionLocalProvider(LocalWindowKeys provides windowKeys) {
                ProvideLanguage(language) {
                    OtterTheme(theme) { AppRoot(model, scope, onQuit = ::exitApplication, work = work, prefs = prefs) }
                }
            }
        }
    }
    // the open chat's unsaved draft and any send still in flight, before the engine goes (bounded)
    if (!runBlocking { work.finish() }) log.warning("quit: pending sends or drafts did not finish in time")
    OpenFiles.clear() // D156: decrypted copies of opened files never outlive the app
    try { engine.stop() } catch (e: Exception) { log.log(Level.WARNING, "engine stop", e) }
    work.close()
    instance.close()
    exitProcess(0)
}
