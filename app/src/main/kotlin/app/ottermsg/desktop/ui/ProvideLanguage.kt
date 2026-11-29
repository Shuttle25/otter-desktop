package app.ottermsg.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import app.ottermsg.desktop.prefs.Language
import app.ottermsg.desktop.prefs.Languages
import app.ottermsg.desktop.ui.settings.SettingsPage

/** The Settings page open when the window's content was rebuilt for a new language (it opens there again). */
class SettingsMemory { @Volatile var page: SettingsPage? = null }

val LocalSettingsMemory = staticCompositionLocalOf<SettingsMemory?> { null }

/**
 * «Язык» (Task 11): sets the JVM's default locale to [language] and rebuilds [content] (the string resources read the
 * locale when they are first composed). The open Settings page survives through [LocalSettingsMemory]; the app's
 * state machine and the engine live above this.
 */
@Composable
fun ProvideLanguage(language: Language, content: @Composable () -> Unit) {
    val memory = remember { SettingsMemory() }
    remember(language) { Languages.apply(language); language }
    CompositionLocalProvider(LocalSettingsMemory provides memory) {
        key(language) { content() }
    }
}
