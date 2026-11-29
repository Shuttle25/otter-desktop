package app.ottermsg.desktop.ui.onboarding

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.ottermsg.core.crypto.Bip39
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.components.BodyText
import app.ottermsg.desktop.ui.components.ErrorBox
import app.ottermsg.desktop.ui.components.FormScaffold
import app.ottermsg.desktop.ui.components.HintText
import app.ottermsg.desktop.ui.components.PasswordField
import app.ottermsg.desktop.ui.components.PrimaryButton
import app.ottermsg.desktop.ui.components.ProgressRow
import app.ottermsg.desktop.ui.components.SecondaryButton
import app.ottermsg.desktop.ui.theme.Dimens
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun WelcomeScreen(onJoin: () -> Unit, onRestore: () -> Unit) {
    FormScaffold(title = "", onBack = null, bottom = {
        PrimaryButton(stringResource(Res.string.onb_welcome_join), onJoin)
        SecondaryButton(stringResource(Res.string.onb_welcome_restore), onRestore)
    }) {
        Spacer(Modifier.height(Dimens.s16))
        Image(painterResource(Res.drawable.otter_welcome), contentDescription = null, contentScale = ContentScale.Fit,
            modifier = Modifier.size(200.dp).align(Alignment.CenterHorizontally).testTag("otter_illustration"))
        Text(stringResource(Res.string.onb_welcome_title), style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() })
        BodyText(stringResource(Res.string.onb_welcome_text))
        HintText(stringResource(Res.string.onb_welcome_privacy))
    }
}

/** The invite link (paste only on the desktop; scanning a QR code is the phone's). Also the restore flow's link step. */
@Composable
fun InviteScreen(
    state: OnboardingUiState, onLink: (String) -> Unit, onSubmit: () -> Unit, onBack: () -> Unit,
    title: StringResource = Res.string.onb_invite_title, text: StringResource = Res.string.onb_invite_text,
) {
    FormScaffold(title = stringResource(title), onBack = onBack,
        bottom = { PrimaryButton(stringResource(Res.string.onb_invite_continue), onSubmit, enabled = state.link.isNotBlank()) }) {
        BodyText(stringResource(text))
        OutlinedTextField(
            value = state.link, onValueChange = onLink,
            label = { Text(stringResource(Res.string.onb_invite_paste_label)) },
            isError = state.linkError != null,
            supportingText = state.linkError?.let { { Text(stringResource(it)) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            minLines = 2, maxLines = 4,
            modifier = Modifier.fillMaxWidth().testTag("invite_link"),
        )
    }
}

@Composable
fun ProfileScreen(state: OnboardingUiState, onName: (String) -> Unit, onUsername: (String) -> Unit, onSubmit: () -> Unit, onBack: () -> Unit) {
    val nameError = state.profileError == Res.string.onb_profile_name_required
    val usernameError = state.profileError != null && !nameError
    FormScaffold(title = stringResource(Res.string.onb_profile_title), onBack = onBack,
        bottom = { PrimaryButton(stringResource(Res.string.onb_invite_continue), onSubmit) }) {
        state.inviterName?.let { Text(stringResource(Res.string.onb_invite_from, it), style = MaterialTheme.typography.bodyLarge) }
        state.networkCode?.let { code ->
            SelectionContainer {
                Text(stringResource(Res.string.onb_network_code, code), style = MaterialTheme.typography.titleMedium)
            }
            HintText(stringResource(Res.string.onb_network_code_hint))
        }
        OutlinedTextField(
            value = state.displayName, onValueChange = onName, singleLine = true,
            label = { Text(stringResource(Res.string.onb_profile_name)) },
            isError = nameError, supportingText = if (nameError) { { Text(stringResource(Res.string.onb_profile_name_required)) } } else null,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth().testTag("display_name"),
        )
        OutlinedTextField(
            value = state.username, onValueChange = onUsername, singleLine = true,
            label = { Text(stringResource(Res.string.onb_profile_username)) },
            prefix = { Text("@") },
            isError = usernameError,
            supportingText = { Text(stringResource(if (usernameError) state.profileError!! else Res.string.onb_profile_username_hint)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            modifier = Modifier.fillMaxWidth().testTag("username"),
        )
    }
}

@Composable
fun PhraseScreen(words: List<String>, onDone: () -> Unit, onBack: () -> Unit) {
    FormScaffold(title = stringResource(Res.string.onb_phrase_title), onBack = onBack,
        bottom = { PrimaryButton(stringResource(Res.string.onb_phrase_done), onDone) }) {
        BodyText(stringResource(Res.string.onb_phrase_text))
        Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxWidth().padding(Dimens.s16), verticalArrangement = Arrangement.spacedBy(Dimens.s8)) {
                // numbered down each column, as written on paper: 1–12 left, 13–24 right
                for (row in 0 until 12) Row(Modifier.fillMaxWidth()) {
                    for (i in listOf(row, row + 12)) Text("${i + 1}. ${words[i]}", style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f).testTag("word_$i"))
                }
            }
        }
    }
}

@Composable
fun PhraseConfirmScreen(state: OnboardingUiState, onInput: (Int, String) -> Unit, onSubmit: () -> Unit, onBack: () -> Unit) {
    FormScaffold(title = stringResource(Res.string.onb_confirm_title), onBack = onBack,
        bottom = { PrimaryButton(stringResource(Res.string.onb_confirm_continue), onSubmit, enabled = state.confirmInputs.all { it.isNotBlank() }) }) {
        BodyText(stringResource(Res.string.onb_confirm_text))
        state.confirmPositions.forEachIndexed { i, pos ->
            OutlinedTextField(
                value = state.confirmInputs[i], onValueChange = { onInput(i, it) }, singleLine = true,
                label = { Text(stringResource(Res.string.onb_confirm_word, pos + 1)) },
                isError = state.confirmError,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
                    imeAction = if (i < 2) ImeAction.Next else ImeAction.Done),
                modifier = Modifier.fillMaxWidth().testTag("confirm_$i"),
            )
        }
        if (state.confirmError) Text(stringResource(Res.string.onb_confirm_wrong), color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun RegisteringScreen(state: OnboardingUiState, onRetry: () -> Unit, onBack: () -> Unit) {
    val error = state.registrationError
    FormScaffold(title = stringResource(Res.string.onb_registering).trimEnd('…'), onBack = if (state.registering) null else onBack,
        bottom = {
            if (!state.registering && error != null) {
                PrimaryButton(stringResource(Res.string.onb_retry), onRetry)
                OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.onb_back)) }
            }
        }) {
        if (state.registering || error == null) ProgressRow(stringResource(Res.string.onb_registering))
        else ErrorBox(stringResource(error))
    }
}

@Composable
fun RestoreMethodScreen(onChoose: (words: Boolean) -> Unit, onBack: () -> Unit) {
    FormScaffold(title = stringResource(Res.string.onb_restore_method_title), onBack = onBack, bottom = {}) {
        MethodCard(stringResource(Res.string.onb_restore_by_password), stringResource(Res.string.onb_restore_by_password_hint)) { onChoose(false) }
        MethodCard(stringResource(Res.string.onb_restore_by_words), stringResource(Res.string.onb_restore_by_words_hint)) { onChoose(true) }
    }
}

@Composable
private fun MethodCard(title: String, hint: String, onClick: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().heightIn(min = Dimens.minTouch).clickable(role = Role.Button, onClick = onClick)) {
        Column(Modifier.padding(Dimens.s16), verticalArrangement = Arrangement.spacedBy(Dimens.s4)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun RestorePasswordScreen(state: OnboardingUiState, onUsername: (String) -> Unit, onPassword: (String) -> Unit,
                          onSubmit: () -> Unit, onBack: () -> Unit) {
    val can = state.restoreUsername.isNotBlank() && state.restorePassword.isNotEmpty()
    FormScaffold(title = stringResource(Res.string.onb_restore_by_password), onBack = onBack, bottom = {
        PrimaryButton(stringResource(Res.string.onb_restore_do), onSubmit, enabled = can)
    }) {
        BodyText(stringResource(Res.string.onb_restore_by_password_hint))
        OutlinedTextField(state.restoreUsername, onUsername, singleLine = true, label = { Text(stringResource(Res.string.onb_restore_username)) },
            prefix = { Text("@") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
                keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth().testTag("restore_username"))
        PasswordField(state.restorePassword, onPassword, stringResource(Res.string.onb_restore_password),
            onDone = { if (can) onSubmit() }, modifier = Modifier.testTag("restore_password"))
        state.restoreError?.let { ErrorBox(stringResource(it)) }
    }
}

/** 24 numbered fields in two columns; a whole phrase pasted into field 1 fills all of them. */
@Composable
fun RestoreWordsScreen(state: OnboardingUiState, onWord: (Int, String) -> Unit, onSubmit: () -> Unit, onBack: () -> Unit) {
    FormScaffold(title = stringResource(Res.string.onb_restore_words_title), onBack = onBack, bottom = {
        PrimaryButton(stringResource(Res.string.onb_restore_do), onSubmit, enabled = state.restoreWords.all { Bip39.isWord(it) })
    }) {
        BodyText(stringResource(Res.string.onb_restore_words_text))
        for (row in 0 until 12) {
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.s8)) {
                for (col in 0 until 2) {
                    val i = col * 12 + row
                    val w = state.restoreWords[i]
                    OutlinedTextField(w, { onWord(i, it) }, singleLine = true, label = { Text("${i + 1}") },
                        isError = w.isNotEmpty() && !Bip39.isWord(w),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
                            imeAction = if (i < 23) ImeAction.Next else ImeAction.Done),
                        modifier = Modifier.weight(1f).testTag("restore_word_$i"))
                }
            }
        }
        state.restoreError?.let { ErrorBox(stringResource(it)) }
    }
}

@Composable
fun RestoringScreen() {
    FormScaffold(title = stringResource(Res.string.onb_restore_title), onBack = null, bottom = {}) {
        ProgressRow(stringResource(Res.string.onb_restore_searching))
    }
}

@Composable
fun RestoreHistoryScreen(state: OnboardingUiState, onPassword: (String) -> Unit, onRestore: () -> Unit, onSkip: () -> Unit) {
    FormScaffold(title = stringResource(Res.string.onb_restore_history_title), onBack = null, bottom = {
        PrimaryButton(stringResource(Res.string.onb_restore_history_do), onRestore, enabled = !state.restoring && state.restorePassword.isNotEmpty())
        SecondaryButton(stringResource(Res.string.onb_restore_history_skip), onSkip, enabled = !state.restoring)
    }) {
        BodyText(stringResource(Res.string.onb_restore_history_text))
        PasswordField(state.restorePassword, onPassword, stringResource(Res.string.onb_restore_password), enabled = !state.restoring)
        if (state.restoring) ProgressRow(stringResource(Res.string.onb_restore_searching))
        state.restoreError?.let { ErrorBox(stringResource(it)) }
    }
}
