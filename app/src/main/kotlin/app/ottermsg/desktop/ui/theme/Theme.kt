package app.ottermsg.desktop.ui.theme

import androidx.compose.foundation.LocalContextMenuRepresentation
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLocalization
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.conv_copy
import app.ottermsg.desktop.res.menu_cut
import app.ottermsg.desktop.res.menu_paste
import app.ottermsg.desktop.res.menu_select_all
import java.util.concurrent.TimeUnit
import org.jetbrains.compose.resources.stringResource

/** The phone's palette (core:ui Color.kt, guide §3), as raw ARGB so it stays testable without Compose. */
data class OtterPalette(
    val background: Long, val surface: Long, val surfaceVariant: Long, val onSurface: Long, val onSurfaceVariant: Long,
    val primary: Long, val onPrimary: Long, val outgoingContainer: Long, val onOutgoingContainer: Long,
    val outline: Long, val divider: Long, val error: Long, val errorContainer: Long, val warning: Long, val warningContainer: Long,
) {
    companion object {
        val Light = OtterPalette(
            background = 0xFFFAF7F2, surface = 0xFFFFFFFF, surfaceVariant = 0xFFECEFEA, onSurface = 0xFF202724,
            onSurfaceVariant = 0xFF5D6963, primary = 0xFF006B60, onPrimary = 0xFFFFFFFF, outgoingContainer = 0xFFDCF1E3,
            onOutgoingContainer = 0xFF17382D, outline = 0xFF738079, divider = 0xFFDFE4DE, error = 0xFFB3261E,
            errorContainer = 0xFFFCEAE7, warning = 0xFF775800, warningContainer = 0xFFFFF2CC,
        )
        val Dark = OtterPalette(
            background = 0xFF151B19, surface = 0xFF202925, surfaceVariant = 0xFF2A3530, onSurface = 0xFFF0F4F1,
            onSurfaceVariant = 0xFFB8C5BD, primary = 0xFF83D5C4, onPrimary = 0xFF00382F, outgoingContainer = 0xFF25463A,
            onOutgoingContainer = 0xFFE0F4E7, outline = 0xFF89988F, divider = 0xFF39463F, error = 0xFFFFB4AB,
            errorContainer = 0xFF4B2522, warning = 0xFFE7C86B, warningContainer = 0xFF40371C,
        )
    }
}

/** Colours Material's scheme has no slot for (outgoing bubbles, dividers, warnings). */
@Immutable
data class OtterExtraColors(
    val outgoingContainer: Color, val onOutgoingContainer: Color, val divider: Color,
    val warning: Color, val warningContainer: Color, val dark: Boolean = false,
)

/** The phone's spacing scale (core:ui Dimens, guide §5). */
object Dimens {
    val s4 = 4.dp; val s8 = 8.dp; val s12 = 12.dp; val s16 = 16.dp; val s24 = 24.dp; val s32 = 32.dp
    val screenGutter = 16.dp; val minTouch = 48.dp; val icon = 24.dp; val topBarHeight = 64.dp
    val cardRadius = 20.dp; val bubbleRadius = 20.dp; val inputRadius = 24.dp
    val avatarTopBar = 40.dp; val avatarList = 48.dp; val avatarProfile = 64.dp
    /** Single-column screens (onboarding, key state) are centred at most this wide in a large window. */
    val formMaxWidth = 560.dp
}

private fun s(size: Int, line: Int, w: Int) = TextStyle(fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(w))

/** The phone's type scale (core:ui Type.kt, guide §4). */
val OtterTypography = Typography(
    titleLarge = s(22, 28, 600), headlineSmall = s(24, 32, 600), bodyLarge = s(16, 24, 400), titleMedium = s(16, 24, 500),
    labelLarge = s(14, 20, 600), bodyMedium = s(14, 20, 400), bodySmall = s(12, 16, 400), titleSmall = s(14, 20, 600),
)

enum class ThemeMode { SYSTEM, LIGHT, DARK }

private val LocalExtra = staticCompositionLocalOf { extra(OtterPalette.Light) }

private fun extra(p: OtterPalette) = OtterExtraColors(Color(p.outgoingContainer), Color(p.onOutgoingContainer),
    Color(p.divider), Color(p.warning), Color(p.warningContainer), dark = p == OtterPalette.Dark)

private fun scheme(p: OtterPalette, dark: Boolean) = (if (dark) darkColorScheme() else lightColorScheme()).copy(
    background = Color(p.background), onBackground = Color(p.onSurface),
    surface = Color(p.surface), onSurface = Color(p.onSurface),
    surfaceVariant = Color(p.surfaceVariant), onSurfaceVariant = Color(p.onSurfaceVariant),
    primary = Color(p.primary), onPrimary = Color(p.onPrimary),
    primaryContainer = Color(p.outgoingContainer), onPrimaryContainer = Color(p.onOutgoingContainer),
    outline = Color(p.outline), outlineVariant = Color(p.divider),
    error = Color(p.error), errorContainer = Color(p.errorContainer), onErrorContainer = Color(p.error),
    // dialogs and menus sit on the palette's surface, not Material's default purple-tinted containers
    surfaceContainerLowest = Color(p.surface), surfaceContainerLow = Color(p.surface), surfaceContainer = Color(p.surface),
    surfaceContainerHigh = Color(p.surface), surfaceContainerHighest = Color(p.surfaceVariant),
)

/**
 * The system's light/dark preference. Linux (GNOME): `gsettings get org.gnome.desktop.interface color-scheme`
 * mentions "dark"; anything else (other desktops, Windows for now, a failing command) reads as light.
 */
object SystemDarkMode {
    fun detect(run: (List<String>) -> String? = ::runCommand): Boolean =
        run(listOf("gsettings", "get", "org.gnome.desktop.interface", "color-scheme"))?.contains("dark", ignoreCase = true) == true

    private fun runCommand(cmd: List<String>): String? = try {
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        if (!p.waitFor(2, TimeUnit.SECONDS)) { p.destroyForcibly(); null } else p.inputStream.bufferedReader().readText()
    } catch (_: Exception) {
        null
    }
}

/** Otter's theme: the phone's own palette in light and dark (no dynamic colour). [systemDark] is asked once for SYSTEM. */
@Composable
fun OtterTheme(mode: ThemeMode = ThemeMode.SYSTEM, systemDark: () -> Boolean = { SystemDarkMode.detect() }, content: @Composable () -> Unit) {
    val sys = remember(mode) { mode == ThemeMode.SYSTEM && systemDark() }
    val dark = when (mode) { ThemeMode.SYSTEM -> sys; ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }
    val p = if (dark) OtterPalette.Dark else OtterPalette.Light
    val cut = stringResource(Res.string.menu_cut); val copy = stringResource(Res.string.conv_copy)
    val paste = stringResource(Res.string.menu_paste); val selectAll = stringResource(Res.string.menu_select_all)
    val textMenu = remember(cut, copy, paste, selectAll) { textMenuLocalization(cut, copy, paste, selectAll) }
    val menu = remember(textMenu) { GnomeContextMenu(textMenu) }
    CompositionLocalProvider(LocalExtra provides extra(p), LocalLocalization provides textMenu, LocalContextMenuRepresentation provides menu) {
        MaterialTheme(colorScheme = scheme(p, dark), typography = OtterTypography, content = content)
    }
}

object OtterTheme {
    val extraColors: OtterExtraColors @Composable get() = LocalExtra.current
}
