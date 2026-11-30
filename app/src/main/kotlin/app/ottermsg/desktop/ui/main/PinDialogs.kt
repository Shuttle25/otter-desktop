package app.ottermsg.desktop.ui.main

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import org.jetbrains.compose.resources.stringResource

/**
 * «Закрепить сообщение?» (D161): 1:1 «У обоих» (a name can't be declined: «у Анна») / group «У всех», then «Только у меня» and
 * «Отмена», stacked (long labels). [onChoice] gets shared = true for the first choice.
 */
@Composable
fun PinChoiceDialog(peerName: String?, isGroup: Boolean, onChoice: (shared: Boolean) -> Unit, onDismiss: () -> Unit) {
    val everyone = stringResource(if (isGroup || peerName == null) Res.string.pin_for_all else Res.string.pin_for_both)
    ChoiceDialog(stringResource(Res.string.pin_title), everyone, onFirst = { onChoice(true) }, onSecond = { onChoice(false) }, onDismiss)
}

/** «Открепить сообщение?» for a shared pin (D161): «Открепить у всех» / «Только у меня» / «Отмена». */
@Composable
fun UnpinChoiceDialog(onChoice: (everyone: Boolean) -> Unit, onDismiss: () -> Unit) {
    ChoiceDialog(stringResource(Res.string.unpin_title), stringResource(Res.string.unpin_for_all),
        onFirst = { onChoice(true) }, onSecond = { onChoice(false) }, onDismiss)
}

@Composable
private fun ChoiceDialog(title: String, first: String, onFirst: () -> Unit, onSecond: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(title) },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = onFirst, modifier = Modifier.testTag("pin_choice_all")) { Text(first) }
                TextButton(onClick = onSecond, modifier = Modifier.testTag("pin_choice_me")) { Text(stringResource(Res.string.pin_only_me)) }
                TextButton(onClick = onDismiss) { Text(stringResource(Res.string.conv_cancel)) }
            }
        },
    )
}
