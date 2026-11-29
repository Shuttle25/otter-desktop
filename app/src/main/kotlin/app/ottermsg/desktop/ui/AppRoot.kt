package app.ottermsg.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.ottermsg.desktop.di.DesktopComponent
import app.ottermsg.desktop.prefs.DesktopPrefs
import app.ottermsg.desktop.tray.AppShell
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.app_booting
import app.ottermsg.desktop.ui.keystate.KeyStoreLostScreen
import app.ottermsg.desktop.ui.main.AppWork
import app.ottermsg.desktop.ui.main.MainWindow
import app.ottermsg.desktop.ui.keystate.KeyStoreUnavailableScreen
import app.ottermsg.desktop.ui.keystate.StartPasswordScreen
import app.ottermsg.desktop.ui.onboarding.OnboardingRoute
import app.ottermsg.desktop.ui.theme.Dimens
import kotlinx.coroutines.CoroutineScope
import org.jetbrains.compose.resources.stringResource

/**
 * The window's content: one screen per [AppState]. [scope] outlives the screens (registration, restore and unlocking
 * keep running when a screen changes). [main] renders the signed-in app ([MainWindow]); [onQuit] is Ctrl+Q there.
 * [work] is the app-lifetime work (sends, drafts) that Main.kt drains on quit before the engine stops.
 */
@Composable
fun AppRoot(
    model: AppModel, scope: CoroutineScope, onQuit: () -> Unit = {},
    work: AppWork = remember(scope) { AppWork(scope) },
    prefs: DesktopPrefs = remember { DesktopPrefs.inMemory() },
    /** D155: notifications, the chat a notification asked for, the unread badge (null in tests). */
    shell: AppShell? = null,
    main: @Composable (DesktopComponent, String) -> Unit = { c, _ -> MainWindow(c, work, onQuit, prefs, shell) },
) {
    LaunchedEffect(model) { if (model.state.value == AppState.Booting) model.boot() }
    val state by model.state.collectAsState()
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when (val s = state) {
            AppState.Booting -> Booting()
            is AppState.StartPassword -> StartPasswordScreen(s, model::submitStartPassword, model::clearStartPasswordError, model::restoreFromBackup)
            is AppState.KeyStoreLost -> KeyStoreLostScreen(s.busy, wrongKey = false, onRestore = model::restoreFromBackup, error = s.error)
            is AppState.WrongKey -> KeyStoreLostScreen(s.busy, wrongKey = true, onRestore = model::restoreFromBackup, error = s.error)
            is AppState.KeyStoreUnavailable -> KeyStoreUnavailableScreen(s.busy, model::retry)
            is AppState.Onboarding -> OnboardingRoute(s.model, scope)
            is AppState.Main -> main(s.component, s.username)
        }
    }
}

@Composable
private fun Booting() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Dimens.s16)) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            Text(stringResource(Res.string.app_booting), style = MaterialTheme.typography.bodyLarge)
        }
    }
}
