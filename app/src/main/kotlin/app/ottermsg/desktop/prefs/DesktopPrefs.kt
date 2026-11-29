package app.ottermsg.desktop.prefs

import app.ottermsg.desktop.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.util.Locale
import java.util.Properties
import java.util.logging.Logger

/** «Язык» (desktop only): as the system, or one of the app's two languages. */
enum class Language(val tag: String?) { SYSTEM(null), RU("ru"), EN("en") }

/** What a message notification shows (desktop only; the phone hides the text on the lock screen by itself). */
enum class NotificationPreview {
    /** The sender and the text. */
    FULL,
    /** Only «Новое сообщение». */
    HIDDEN,
}

/**
 * DSK2 Task 11: the desktop's own preferences, in `ui.properties` in the data folder. Only what the window needs before
 * the database is open (language, a copy of the theme for the start-password screen) and what the phone has no key for
 * (the notification preview). Nothing secret is kept here; settings the phone has (theme, notifications on/off, photo
 * auto-download, app lock) stay in the engine's Settings so a restored backup carries them.
 */
class DesktopPrefs(private val file: File?) {
    private val _language = MutableStateFlow(Language.SYSTEM)
    val language: StateFlow<Language> = _language
    private val _theme = MutableStateFlow(ThemeMode.SYSTEM)
    /** A copy of the engine's `theme_mode` (MainWindow mirrors it here), so the screens before unlocking match. */
    val theme: StateFlow<ThemeMode> = _theme
    private val _preview = MutableStateFlow(NotificationPreview.FULL)
    val preview: StateFlow<NotificationPreview> = _preview

    init { load() }

    fun setLanguage(v: Language) { if (_language.value != v) { _language.value = v; save() } }
    fun setTheme(v: ThemeMode) { if (_theme.value != v) { _theme.value = v; save() } }
    fun setPreview(v: NotificationPreview) { if (_preview.value != v) { _preview.value = v; save() } }

    private fun load() {
        val f = file ?: return
        if (!f.isFile) return
        val p = Properties()
        runCatching { f.inputStream().use { p.load(it) } }.onFailure { log.warning("prefs not read: ${it.javaClass.simpleName}"); return }
        _language.value = enumOr(p.getProperty(LANGUAGE), Language.SYSTEM)
        _theme.value = enumOr(p.getProperty(THEME), ThemeMode.SYSTEM)
        _preview.value = enumOr(p.getProperty(PREVIEW), NotificationPreview.FULL)
    }

    @Synchronized private fun save() {
        val f = file ?: return
        val p = Properties()
        p.setProperty(LANGUAGE, _language.value.name)
        p.setProperty(THEME, _theme.value.name)
        p.setProperty(PREVIEW, _preview.value.name)
        runCatching {
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.outputStream().use { p.store(it, null) }
            if (tmp.toPath().fileSystem.supportedFileAttributeViews().contains("posix"))
                Files.setPosixFilePermissions(tmp.toPath(), PosixFilePermissions.fromString("rw-------"))
            try {
                Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }.onFailure { log.warning("prefs not saved: ${it.javaClass.simpleName}") }
    }

    companion object {
        private const val LANGUAGE = "language"
        private const val THEME = "theme"
        private const val PREVIEW = "notification_preview"
        private val log = Logger.getLogger("DesktopPrefs")

        fun at(dataRoot: File) = DesktopPrefs(File(dataRoot, "ui.properties"))
        /** Tests and previews: nothing on disk. */
        fun inMemory() = DesktopPrefs(null)

        private inline fun <reified E : Enum<E>> enumOr(v: String?, default: E): E =
            enumValues<E>().firstOrNull { it.name == v } ?: default
    }
}

/** Applies [Language] to the JVM's default locale (the string resources follow it). The system's own is kept from the first use. */
object Languages {
    private val system: Locale = Locale.getDefault()

    fun localeOf(l: Language): Locale = l.tag?.let { Locale.forLanguageTag(it) } ?: system

    /**
     * Sets the JVM's default locale for every category on purpose: the texts, and also dates, times and numbers
     * (DateTimeFormatter, String.format) follow the chosen language, as they would with the system's own.
     */
    fun apply(l: Language) { Locale.setDefault(localeOf(l)) }
}

/** What Task 12's notifications read: whether to show any (the phone's «Показывать уведомления») and what. */
data class NotificationPolicy(val show: Boolean, val preview: NotificationPreview)

/** Task 12's hook: [policy] over the engine's `notifications_enabled` and the desktop's [DesktopPrefs.preview]. */
class NotificationPrefs(enabled: Flow<Boolean>, prefs: DesktopPrefs) {
    val policy: Flow<NotificationPolicy> = combine(enabled, prefs.preview) { on, p -> NotificationPolicy(on, p) }
}
