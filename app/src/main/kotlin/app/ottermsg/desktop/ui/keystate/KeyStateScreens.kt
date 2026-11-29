package app.ottermsg.desktop.ui.keystate

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.AppState
import app.ottermsg.desktop.ui.components.BodyText
import app.ottermsg.desktop.ui.components.FormScaffold
import app.ottermsg.desktop.ui.components.HintText
import app.ottermsg.desktop.ui.components.PasswordField
import app.ottermsg.desktop.ui.components.PrimaryButton
import app.ottermsg.desktop.ui.components.ProgressRow
import app.ottermsg.desktop.ui.theme.Dimens
import org.jetbrains.compose.resources.stringResource

/**
 * D153: set (first run, twice) or enter the start password. The text lives in Compose state only while typed; it is
 * handed on as a CharArray that the model wipes.
 */
@Composable
fun StartPasswordScreen(state: AppState.StartPassword, onSubmit: (CharArray, CharArray?) -> Unit, onEdit: () -> Unit) {
    var pw by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    val canSubmit = !state.busy && pw.isNotEmpty() && (!state.firstTime || repeat.isNotEmpty())
    val submit = { if (canSubmit) onSubmit(pw.toCharArray(), if (state.firstTime) repeat.toCharArray() else null) }
    val error = state.error?.let { stringResource(it) }
    FormScaffold(
        title = stringResource(if (state.firstTime) Res.string.key_set_title else Res.string.key_unlock_title), onBack = null,
        bottom = { PrimaryButton(stringResource(if (state.firstTime) Res.string.key_set_do else Res.string.key_unlock_do), submit, enabled = canSubmit) },
    ) {
        BodyText(stringResource(if (state.firstTime) Res.string.key_set_text else Res.string.key_unlock_text))
        val mismatch = state.error == Res.string.key_password_mismatch
        PasswordField(pw, { pw = it; onEdit() }, stringResource(Res.string.key_password), enabled = !state.busy,
            isError = error != null && !mismatch,
            supportingText = if (error != null && !mismatch) error else if (state.firstTime) stringResource(Res.string.key_password_short) else null,
            onDone = if (state.firstTime) null else submit, modifier = Modifier.testTag("start_password"))
        if (state.firstTime) PasswordField(repeat, { repeat = it; onEdit() }, stringResource(Res.string.key_password_repeat),
            enabled = !state.busy, isError = mismatch, supportingText = if (mismatch) error else null, onDone = submit,
            modifier = Modifier.testTag("start_password_repeat"))
        if (state.busy) ProgressRow(stringResource(Res.string.key_checking))
    }
}

/** D153: the key store's item is gone (or the database does not open with the key): restore after moving the data aside. */
@Composable
fun KeyStoreLostScreen(busy: Boolean, wrongKey: Boolean, onRestore: () -> Unit) {
    FormScaffold(
        title = stringResource(if (wrongKey) Res.string.key_wrong_title else Res.string.key_lost_title), onBack = null,
        bottom = { PrimaryButton(stringResource(Res.string.key_lost_restore), onRestore, enabled = !busy) },
    ) {
        Spacer(Modifier.height(Dimens.s8))
        BodyText(stringResource(if (wrongKey) Res.string.key_wrong_text else Res.string.key_lost_text))
        HintText(stringResource(Res.string.key_lost_text_2))
        if (busy) ProgressRow(stringResource(Res.string.key_moving))
    }
}

/** D153: the key store did not answer (locked keyring, dismissed prompt): try again. */
@Composable
fun KeyStoreUnavailableScreen(busy: Boolean, onRetry: () -> Unit) {
    FormScaffold(
        title = stringResource(Res.string.key_unavailable_title), onBack = null,
        bottom = { PrimaryButton(stringResource(Res.string.key_unavailable_retry), onRetry, enabled = !busy) },
    ) {
        Spacer(Modifier.height(Dimens.s8))
        BodyText(stringResource(Res.string.key_unavailable_text))
        if (busy) ProgressRow(stringResource(Res.string.key_checking))
    }
}
