package app.ottermsg.desktop.ui.lock

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import app.ottermsg.desktop.ui.main.LocalWindowKeys
import app.ottermsg.desktop.ui.main.LocalLocked
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.theme.Dimens
import org.jetbrains.compose.resources.stringResource

/**
 * The lock screen (D121, the phone's AppUnlockContent without fingerprint): the whole window is Otter's name and the
 * PIN pad; nothing of the chats is composed behind it. A right PIN unlocks (AppLock.tryPin); wrong ones count down
 * the tries and then wait, as on the phone. Without a device credential there is no «Забыли PIN?» action, only how to
 * get out of it.
 */
@Composable
fun LockScreen(model: LockModel) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testTag("lock_screen"), contentAlignment = Alignment.Center) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = Dimens.s24, horizontal = Dimens.screenGutter),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(stringResource(Res.string.app_name), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(Dimens.s24))
            PinCheckEntry(stringResource(Res.string.lock_title), model.checker, onSubmit = model::submit)
            Spacer(Modifier.height(Dimens.s24))
            Text(stringResource(Res.string.lock_forgot), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 360.dp))
        }
    }
}

/**
 * The app lock in front of [content]: nothing until AppLock has read its state, the [LockScreen] while locked (the
 * content is not composed at all), else [content] with «Заблокировать» (null while the lock is off). [focused] is
 * applied during composition, so a window coming back after the timeout never draws one frame of chats.
 * Ctrl+Q still quits on the lock screen.
 */
@Composable
fun LockGate(model: LockModel, focused: Boolean, onQuit: () -> Unit, content: @Composable (onLock: (() -> Unit)?) -> Unit) {
    remember(focused) { model.setVisible(focused); focused }
    val initialized by model.initialized.collectAsState()
    val lockedState by model.locked.collectAsState()
    val enabled by model.enabled.collectAsState()
    val locked = lockedState || model.locked.value
    val quit by rememberUpdatedState(onQuit)
    val windowKeys = LocalWindowKeys.current
    when {
        !(initialized || model.initialized.value) -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testTag("lock_pending"))
        locked -> {
            DisposableEffect(windowKeys) {
                windowKeys?.preview = { e ->
                    e.type == KeyEventType.KeyDown && (e.isCtrlPressed || e.isMetaPressed) && e.key == Key.Q && run { quit(); true }
                }
                onDispose { windowKeys?.preview = null }
            }
            LockScreen(model)
        }
        else -> CompositionLocalProvider(LocalLocked provides { model.locked.value }) { content(if (enabled) model::lockNow else null) }
    }
}
