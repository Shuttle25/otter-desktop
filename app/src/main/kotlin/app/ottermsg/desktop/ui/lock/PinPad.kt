package app.ottermsg.desktop.ui.lock

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.ottermsg.core.data.security.PinResult
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.theme.Dimens
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/** Dots for the digits typed so far; a screen reader hears «Введено n из m» (never the digits). */
@Composable
fun PinDots(entered: Int, max: Int, modifier: Modifier = Modifier) {
    val label = stringResource(Res.string.pin_entered, entered, max)
    Row(modifier.clearAndSetSemantics { contentDescription = label; liveRegion = LiveRegionMode.Polite }.testTag("pin_dots"),
        horizontalArrangement = Arrangement.spacedBy(Dimens.s12)) {
        repeat(max) { i ->
            val c = MaterialTheme.colorScheme.primary
            Box(Modifier.size(14.dp).let { if (i < entered) it.background(c, CircleShape) else it.border(1.5.dp, c, CircleShape) })
        }
    }
}

/** The phone's 3×4 pad: 1–9, then «Стереть», 0, «OK». */
@Composable
fun PinPad(onDigit: (Char) -> Unit, onErase: () -> Unit, onOk: () -> Unit, okEnabled: Boolean, enabled: Boolean = true) {
    val key = Modifier.size(width = 88.dp, height = 56.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Dimens.s8)) {
        for (row in listOf("123", "456", "789")) Row(horizontalArrangement = Arrangement.spacedBy(Dimens.s16)) {
            row.forEach { d ->
                TextButton(onClick = { onDigit(d) }, enabled = enabled, modifier = key.testTag("pin_$d")) {
                    Text(d.toString(), style = MaterialTheme.typography.headlineSmall)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.s16)) {
            IconButton(onClick = onErase, enabled = enabled, modifier = key.testTag("pin_erase")) {
                Icon(Icons.AutoMirrored.Outlined.Backspace, contentDescription = stringResource(Res.string.pin_erase))
            }
            TextButton(onClick = { onDigit('0') }, enabled = enabled, modifier = key.testTag("pin_0")) {
                Text("0", style = MaterialTheme.typography.headlineSmall)
            }
            TextButton(onClick = onOk, enabled = enabled && okEnabled, modifier = key.testTag("pin_ok")) {
                Text(stringResource(Res.string.pin_ok), style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}

private val digitKeys = mapOf(
    Key.Zero to '0', Key.One to '1', Key.Two to '2', Key.Three to '3', Key.Four to '4',
    Key.Five to '5', Key.Six to '6', Key.Seven to '7', Key.Eight to '8', Key.Nine to '9',
    Key.NumPad0 to '0', Key.NumPad1 to '1', Key.NumPad2 to '2', Key.NumPad3 to '3', Key.NumPad4 to '4',
    Key.NumPad5 to '5', Key.NumPad6 to '6', Key.NumPad7 to '7', Key.NumPad8 to '8', Key.NumPad9 to '9',
)

/** Keyboard input for a pad: digits, Backspace, Enter. Ctrl/Alt/Meta shortcuts pass through. */
fun pinKey(e: KeyEvent, input: PinInput, enabled: Boolean, onSubmit: () -> Unit): Boolean {
    if (e.type != KeyEventType.KeyDown || e.isCtrlPressed || e.isMetaPressed || e.isAltPressed) return false
    digitKeys[e.key]?.let { if (enabled) input.digit(it); return true }
    return when (e.key) {
        Key.Backspace -> { if (enabled) input.erase(); true }
        Key.Enter, Key.NumPadEnter -> { if (enabled && input.ready) onSubmit(); true }
        else -> false
    }
}

/**
 * Title, dots, a message line and the pad (the phone's PinEntry). «OK» (or Enter) submits from [PinInput.minLength]
 * digits: the PIN's length is not stored, so the pad never submits by itself. Typing digits on the keyboard works too.
 */
@Composable
fun PinEntry(title: String, message: String?, input: PinInput, onSubmit: () -> Unit, enabled: Boolean = true, modifier: Modifier = Modifier) {
    val entered by input.entered.collectAsState()
    val submit by rememberUpdatedState(onSubmit)
    val on by rememberUpdatedState(enabled)
    val focus = remember { FocusRequester() }
    Column(modifier.onPreviewKeyEvent { pinKey(it, input, on) { submit() } }.focusRequester(focus).focusable().testTag("pin_entry"),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(Dimens.s24))
        PinDots(entered, input.maxLength)
        Spacer(Modifier.height(Dimens.s16))
        Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
            if (message != null) Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center, modifier = Modifier.width(300.dp).testTag("pin_message").semantics { liveRegion = LiveRegionMode.Polite })
        }
        Spacer(Modifier.height(Dimens.s8))
        PinPad(onDigit = input::digit, onErase = input::erase, onOk = { submit() }, okEnabled = entered >= input.minLength, enabled = enabled)
    }
    LaunchedEffect(Unit) { delay(50); runCatching { focus.requestFocus() } }
}

/** A [PinEntry] over a [PinChecker]: «Неверный PIN. Осталось попыток: N» or the ticking «Повторите через m:ss». */
@Composable
fun PinCheckEntry(title: String, checker: PinChecker, onSubmit: () -> Unit, now: () -> Long = System::currentTimeMillis,
                  modifier: Modifier = Modifier) {
    val s by checker.state.collectAsState()
    val r = s.result
    var tick by remember { mutableLongStateOf(now()) }
    if (r is PinResult.Wait) LaunchedEffect(r) {
        tick = now()
        while (tick < r.untilMs) { delay(1000 - (r.untilMs - tick).mod(1000L)); tick = now() }
    }
    val message = when (r) {
        is PinResult.Wrong -> stringResource(Res.string.lock_wrong, r.triesLeft)
        is PinResult.Wait -> stringResource(Res.string.lock_wait, waitText(r.untilMs - tick))
        else -> null
    }
    PinEntry(title, message, checker.input, onSubmit, enabled = s.enabled, modifier = modifier)
}
