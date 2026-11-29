package app.ottermsg.desktop.ui.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.onb_restore_link_hint
import app.ottermsg.desktop.res.onb_restore_link_title
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The join and restore flows over [model]. The engine calls run in [scope] (the app shell's, so leaving a screen never
 * cancels a registration halfway). Escape goes back where the phone's Back would.
 */
@Composable
fun OnboardingRoute(model: OnboardingModel, scope: CoroutineScope = rememberCoroutineScope()) {
    val state by model.state.collectAsState()
    val act: (suspend () -> Unit) -> () -> Unit = { f -> { scope.launch { f() } } }
    Box(Modifier.fillMaxSize().onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown && it.key == Key.Escape && model.canGoBack(state.step)) { model.back(); true } else false
    }) {
        when (state.step) {
            OnboardingStep.WELCOME -> WelcomeScreen(onJoin = model::start, onRestore = model::startRestore)
            OnboardingStep.INVITE -> InviteScreen(state, model::onLink, model::submitLink, model::back)
            OnboardingStep.PROFILE -> ProfileScreen(state, model::onDisplayName, model::onUsername, model::submitProfile, model::back)
            OnboardingStep.PHRASE -> PhraseScreen(state.words, model::phraseWritten, model::back)
            OnboardingStep.CONFIRM -> PhraseConfirmScreen(state, model::onConfirmInput, act(model::submitConfirm), model::back)
            OnboardingStep.REGISTERING, OnboardingStep.DONE -> RegisteringScreen(state, act(model::register), model::back)
            OnboardingStep.RESTORE_LINK -> InviteScreen(state, model::onLink, model::submitRestoreLink, model::back,
                title = Res.string.onb_restore_link_title, text = Res.string.onb_restore_link_hint)
            OnboardingStep.RESTORE_METHOD -> RestoreMethodScreen(model::chooseMethod, model::back)
            OnboardingStep.RESTORE_PASSWORD -> RestorePasswordScreen(state, model::onRestoreUsername, model::onRestorePassword,
                act(model::submitRestore), model::back)
            OnboardingStep.RESTORE_WORDS -> RestoreWordsScreen(state, model::onWord, act(model::submitRestore), model::back)
            OnboardingStep.RESTORING -> RestoringScreen()
            OnboardingStep.RESTORE_HISTORY -> RestoreHistoryScreen(state, model::onRestorePassword, act(model::addHistory), model::skipHistory)
        }
    }
}
