package app.ottermsg.desktop.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.ottermsg.core.data.backup.BackupState
import app.ottermsg.core.data.backup.PasswordPolicy
import app.ottermsg.core.data.security.AppLock
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.components.PrimaryButton
import app.ottermsg.desktop.ui.components.SecondaryButton
import app.ottermsg.desktop.ui.lock.PinCheckEntry
import app.ottermsg.desktop.ui.lock.PinEntry
import app.ottermsg.desktop.ui.theme.Dimens
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

fun timeoutLabel(ms: Long): StringResource = when {
    ms <= 0 -> Res.string.lock_t0
    ms <= 60_000 -> Res.string.lock_t1
    ms <= 5 * 60_000 -> Res.string.lock_t5
    else -> Res.string.lock_t30
}

@Composable
fun AppLockPage(model: AppLockSettingsModel, onBack: () -> Unit) {
    val ui by model.ui.collectAsState()
    SettingsPageFrame(stringResource(Res.string.settings_app_lock), onBack, "settings_app_lock_page") {
        val pad = Modifier.fillMaxWidth().padding(vertical = Dimens.s24)
        when (ui.step) {
            AppLockSettingsModel.Step.NEW_PIN, AppLockSettingsModel.Step.REPEAT_PIN,
            AppLockSettingsModel.Step.CHANGE_NEW, AppLockSettingsModel.Step.CHANGE_REPEAT -> Column(pad, horizontalAlignment = Alignment.CenterHorizontally) {
                val repeat = ui.step == AppLockSettingsModel.Step.REPEAT_PIN || ui.step == AppLockSettingsModel.Step.CHANGE_REPEAT
                PinEntry(stringResource(if (repeat) Res.string.lock_repeat_pin else Res.string.lock_new_pin),
                    if (ui.mismatch) stringResource(Res.string.lock_mismatch) else null, model.entry, model::submitNew)
            }
            AppLockSettingsModel.Step.CHECK_FOR_DISABLE, AppLockSettingsModel.Step.CHECK_FOR_CHANGE ->
                Column(pad, horizontalAlignment = Alignment.CenterHorizontally) {
                    PinCheckEntry(stringResource(Res.string.lock_current_pin), model.checker, model::submitCheck)
                }
            AppLockSettingsModel.Step.MAIN -> if (!ui.enabled) PageBody {
                LockMessage(ui.message)
                Text(stringResource(Res.string.lock_explain), style = MaterialTheme.typography.bodyLarge)
                PrimaryButton(stringResource(Res.string.lock_enable), model::turnOn, modifier = Modifier.testTag("lock_enable"))
            } else {
                Box(Modifier.padding(horizontal = Dimens.screenGutter)) { LockMessage(ui.message) }
                Section(stringResource(Res.string.lock_timeout))
                AppLock.TIMEOUTS_MS.forEach { ms ->
                    RadioRow(stringResource(timeoutLabel(ms)), ui.timeoutMs == ms, { model.setTimeout(ms) }, tag = "lock_timeout_$ms")
                }
                Text(stringResource(Res.string.lock_timeout_hint), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = Dimens.screenGutter, vertical = Dimens.s4))
                Spacer(Modifier.height(Dimens.s8))
                SettingsRow(stringResource(Res.string.lock_change), tag = "lock_change", onClick = model::startChange)
                SettingsRow(stringResource(Res.string.lock_disable), tag = "lock_disable", onClick = model::startDisable)
            }
        }
    }
}

@Composable
private fun LockMessage(message: StringResource?) {
    val m = message ?: return
    val good = m == Res.string.lock_changed
    Text(stringResource(m), style = MaterialTheme.typography.bodyMedium,
        color = if (good) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(vertical = Dimens.s8).testTag("lock_message").semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
fun BackupPage(model: BackupModel, onBack: () -> Unit) {
    val state by model.state.collectAsState()
    val online by model.online.collectAsState()
    val form by model.form.collectAsState()
    val message by model.message.collectAsState()
    SettingsPageFrame(stringResource(Res.string.settings_backup), onBack, "settings_backup_page") {
        PageBody {
            message?.let {
                Text(stringResource(it), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("backup_message").semantics { liveRegion = LiveRegionMode.Polite })
            }
            val s = state
            when {
                form.open -> PasswordForm(form, running = (s as? BackupState.On)?.running == true, model)
                s == null -> Unit
                s is BackupState.Off -> {
                    Text(stringResource(Res.string.backup_off_text), style = MaterialTheme.typography.bodyLarge)
                    PrimaryButton(stringResource(Res.string.backup_enable), model::openForm, modifier = Modifier.testTag("backup_enable"))
                }
                s is BackupState.On -> {
                    Text(if (s.lastMs > 0) stringResource(Res.string.backup_last, dateTime(s.lastMs)) else stringResource(Res.string.backup_never),
                        style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("backup_last"))
                    BackupModel.errorText(s.error)?.let {
                        Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    }
                    if (s.running) Busy(stringResource(Res.string.backup_running))
                    PrimaryButton(stringResource(Res.string.backup_now), model::runNow, enabled = online && !s.running,
                        modifier = Modifier.testTag("backup_now"))
                    SecondaryButton(stringResource(Res.string.backup_change), model::openForm, enabled = !s.running,
                        modifier = Modifier.testTag("backup_change"))
                }
            }
        }
    }
}

@Composable
private fun PasswordForm(form: BackupModel.Form, running: Boolean, model: BackupModel) {
    var visible by remember { mutableStateOf(false) }
    val transform = if (visible) VisualTransformation.None else PasswordVisualTransformation()
    val toggle = @Composable {
        IconButton(onClick = { visible = !visible }) {
            Icon(if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, contentDescription = stringResource(Res.string.backup_show))
        }
    }
    Text(stringResource(Res.string.backup_rule), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedTextField(form.pw, model::onPw, label = { Text(stringResource(Res.string.backup_password)) }, singleLine = true, enabled = !form.busy,
        visualTransformation = transform, trailingIcon = toggle, modifier = Modifier.fillMaxWidth().testTag("backup_pw"))
    if (form.pw.isNotEmpty()) Strength(PasswordPolicy.score(form.pw))
    val mismatch = form.repeat.isNotEmpty() && form.repeat != form.pw
    OutlinedTextField(form.repeat, model::onRepeat, label = { Text(stringResource(Res.string.backup_password_repeat)) }, singleLine = true,
        enabled = !form.busy, visualTransformation = transform, isError = mismatch,
        supportingText = { if (mismatch) Text(stringResource(Res.string.backup_mismatch)) },
        modifier = Modifier.fillMaxWidth().testTag("backup_repeat"))
    if (form.busy) Busy(stringResource(if (running) Res.string.backup_running else Res.string.backup_preparing))
    PrimaryButton(stringResource(Res.string.backup_enable), model::submit, enabled = BackupModel.canSubmit(form), modifier = Modifier.testTag("backup_submit"))
    SecondaryButton(stringResource(Res.string.backup_cancel), model::closeForm, enabled = !form.busy)
}

@Composable
private fun Strength(score: Int) {
    val label = stringResource(Res.string.backup_strength, stringResource(BackupModel.strengthLabel(score)))
    val color = if (score >= 3) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    Column(Modifier.semantics(mergeDescendants = true) { contentDescription = label }) {
        LinearProgressIndicator(progress = { score / 4f }, color = color, trackColor = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth().height(Dimens.s8))
        Spacer(Modifier.height(Dimens.s8))
        Text(label, style = MaterialTheme.typography.bodySmall, color = color)
    }
}

@Composable
private fun Busy(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(Dimens.s24), color = MaterialTheme.colorScheme.primary, strokeWidth = 2.dp)
        Spacer(Modifier.width(Dimens.s16))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** The words in two numbered columns (1–12, 13–24) under the warning; before that the PIN or a confirmation. */
@Composable
fun RecoveryPhrasePage(model: RecoveryPhraseModel, onBack: () -> Unit) {
    val ui by model.ui.collectAsState()
    SettingsPageFrame(stringResource(Res.string.settings_phrase), onBack, "settings_phrase_page") {
        when (val u = ui) {
            is RecoveryPhraseModel.Ui.Shown -> {
                Text(stringResource(Res.string.phrase_warning), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.screenGutter, vertical = Dimens.s16))
                val words = u.words
                val half = (words.size + 1) / 2
                Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.screenGutter, vertical = Dimens.s8).testTag("phrase_words"),
                    horizontalArrangement = Arrangement.spacedBy(Dimens.s16)) {
                    listOf(0 until half, half until words.size).forEach { range ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dimens.s8)) {
                            range.forEach { i -> Text("${i + 1}. ${words[i]}", style = MaterialTheme.typography.titleMedium) }
                        }
                    }
                }
            }
            RecoveryPhraseModel.Ui.Pin -> Column(Modifier.fillMaxWidth().padding(vertical = Dimens.s24), horizontalAlignment = Alignment.CenterHorizontally) {
                PinCheckEntry(stringResource(Res.string.phrase_enter_pin), model.checker, model::submitPin)
            }
            RecoveryPhraseModel.Ui.Confirm -> PageBody {
                Text(stringResource(Res.string.phrase_warning), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(Res.string.phrase_confirm), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                PrimaryButton(stringResource(Res.string.phrase_show), model::show, modifier = Modifier.testTag("phrase_show"))
            }
        }
    }
}
