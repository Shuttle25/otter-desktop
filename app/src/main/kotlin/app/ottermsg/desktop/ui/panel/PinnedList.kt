package app.ottermsg.desktop.ui.panel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.main.EmptyState
import app.ottermsg.desktop.ui.main.Hint
import app.ottermsg.desktop.ui.main.PinUi
import app.ottermsg.desktop.ui.main.UnpinChoiceDialog
import app.ottermsg.desktop.ui.main.pinSnippetText
import app.ottermsg.desktop.ui.main.unpinAsks
import app.ottermsg.desktop.ui.theme.Dimens
import org.jetbrains.compose.resources.stringResource
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * D161 «Закреплённые сообщения» (the phone's PinnedListScreen in the right panel): the chat's visible pins, newest first —
 * the sender («Вы» for mine), the date and time, two lines of the message and an «Открепить» button (a crossed pin). A click
 * shows the message in the chat ([onOpen]). Unpinning follows the message menu ([unpinAsks]): a shared pin where [canShare]
 * asks «Открепить у всех» / «Только у меня», any other is unpinned here at once ([onUnpin] with everyone = false).
 */
@Composable
fun PinnedList(
    pins: List<PinUi>, canShare: Boolean, onOpen: (Long) -> Unit, onUnpin: (localId: Long, everyone: Boolean) -> Unit,
    zone: ZoneId = ZoneId.systemDefault(),
) {
    if (pins.isEmpty()) {
        Box(Modifier.fillMaxSize().testTag("pins_empty")) { EmptyState(stringResource(Res.string.pins_empty), "") }
        return
    }
    val format = remember { DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.getDefault()) }
    val you = stringResource(Res.string.pins_you)
    val unpinLabel = stringResource(Res.string.unpin_action)
    var unpinChoice by remember { mutableStateOf<Long?>(null) }
    LazyColumn(Modifier.fillMaxSize().testTag("pins_list")) {
        items(pins, key = { it.localId }) { p ->
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).heightIn(min = 56.dp).pointerHoverIcon(PointerIcon.Hand)
                    .clickable(role = Role.Button) { onOpen(p.localId) }.testTag("pin_row_${p.localId}")
                    .padding(start = Dimens.s16, top = Dimens.s12, bottom = Dimens.s12)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (p.outgoing) you else p.senderName, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Spacer(Modifier.width(Dimens.s8))
                        Text(format.format(Instant.ofEpochMilli(p.sentMs).atZone(zone)), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(pinSnippetText(p.snippet), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Hint(unpinLabel) {
                    IconButton(onClick = { if (unpinAsks(pins, canShare, p.localId)) unpinChoice = p.localId else onUnpin(p.localId, false) },
                        modifier = Modifier.padding(end = Dimens.s4).pointerHoverIcon(PointerIcon.Hand).testTag("pin_unpin_${p.localId}")) {
                        UnpinIcon(unpinLabel)
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
    unpinChoice?.let { id ->
        UnpinChoiceDialog(onChoice = { everyone -> unpinChoice = null; onUnpin(id, everyone) }, onDismiss = { unpinChoice = null })
    }
}

/** A push pin crossed out (the phone's UnpinIcon: material icons have no «unpin» glyph). */
@Composable
private fun UnpinIcon(contentDescription: String) {
    val color = LocalContentColor.current
    Icon(Icons.Outlined.PushPin, contentDescription, Modifier.drawWithContent {
        drawContent()
        val w = 2.dp.toPx()
        drawLine(color, Offset(size.width * 0.12f, size.height * 0.12f), Offset(size.width * 0.88f, size.height * 0.88f), w)
    })
}
