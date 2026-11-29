package app.ottermsg.desktop.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import app.ottermsg.core.database.model.MessageStatus
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.theme.Dimens
import app.ottermsg.desktop.ui.theme.OtterTheme
import org.jetbrains.compose.resources.stringResource
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val AuthorStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
private val BubbleMaxWidth = 560.dp
private const val BUBBLE_MAX_FRACTION = 0.75f

fun timeOf(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(ms).atZone(zone))

/** What a right-click on a bubble offers. */
class BubbleActions(
    val onCopy: (String) -> Unit = {},
    val onRetry: (Long) -> Unit = {},
    val onDelete: (Long) -> Unit = {},
)

/** Time and (outgoing) ticks under the text, never over it. */
@Composable
fun MessageMeta(time: String, status: Int?, color: Color, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Dimens.s4), verticalAlignment = Alignment.CenterVertically) {
        Text(time, style = MaterialTheme.typography.bodySmall, color = color)
        if (status != null) DeliveryStatusIcon(status, ink = color)
    }
}

/**
 * One message: outgoing right on the outgoing colour, incoming left on surface; selectable text; right-click menu
 * Copy / Retry (failed) / Delete for me. A failed own message also shows «Повторить» and «Удалить» under it.
 * Photos, files and locations are placeholders until Task 9.
 */
@Composable
fun MessageBubble(m: MessageUi, firstInGroup: Boolean, actions: BubbleActions) {
    val extra = OtterTheme.extraColors
    val container = when {
        m.system -> MaterialTheme.colorScheme.surfaceVariant
        m.outgoing -> extra.outgoingContainer
        else -> MaterialTheme.colorScheme.surface
    }
    val onContainer = when {
        m.system -> MaterialTheme.colorScheme.onSurfaceVariant
        m.outgoing -> extra.onOutgoingContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val metaColor = if (m.outgoing) onContainer else MaterialTheme.colorScheme.onSurfaceVariant
    val text = if (m.system) stringResource(Res.string.conv_undecryptable) else m.text
    val placeholder = when {
        m.photo -> stringResource(Res.string.conv_photo)
        m.location -> stringResource(Res.string.conv_location)
        m.fileName != null -> if (m.fileName.isEmpty()) stringResource(Res.string.conv_file_unnamed) else stringResource(Res.string.conv_file, m.fileName)
        else -> null
    }
    val status = if (m.outgoing) m.status else null
    val failed = m.outgoing && m.status == MessageStatus.FAILED
    val showAuthor = m.inGroup && firstInGroup && !m.system
    val canCopy = !m.system && text.isNotEmpty()
    var menu by remember { mutableStateOf(false) }
    val copyLabel = stringResource(Res.string.conv_copy)
    val retryLabel = stringResource(Res.string.conv_retry)
    val deleteLabel = stringResource(Res.string.conv_delete)

    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = Dimens.s16)
        .padding(top = if (firstInGroup) Dimens.s8 else 2.dp)) {
        val maxW = min(maxWidth * BUBBLE_MAX_FRACTION, BubbleMaxWidth)
        Column(Modifier.fillMaxWidth(), horizontalAlignment = when {
            m.outgoing -> Alignment.End; m.system -> Alignment.CenterHorizontally; else -> Alignment.Start
        }) {
            Box {
                Surface(
                    color = container, shape = RoundedCornerShape(Dimens.bubbleRadius),
                    modifier = Modifier.widthIn(max = maxW).testTag("bubble_${m.localId}")
                        .pointerInput(m.localId) {
                            awaitPointerEventScope {
                                while (true) {
                                    val e = awaitPointerEvent(PointerEventPass.Initial)
                                    if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) {
                                        e.changes.forEach { it.consume() }
                                        menu = true
                                    }
                                }
                            }
                        }
                        .semantics {
                            customActions = buildList {
                                if (canCopy) add(CustomAccessibilityAction(copyLabel) { actions.onCopy(text); true })
                                if (failed) add(CustomAccessibilityAction(retryLabel) { actions.onRetry(m.localId); true })
                                if (!m.news) add(CustomAccessibilityAction(deleteLabel) { actions.onDelete(m.localId); true })
                            }
                        },
                ) {
                    Column(Modifier.padding(horizontal = Dimens.s12, vertical = Dimens.s8)) {
                        if (showAuthor) Text(m.authorName, style = AuthorStyle, color = onContainer)
                        if (placeholder != null) Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = onContainer)
                        if (text.isNotEmpty()) SelectionContainer {
                            Text(text, style = MaterialTheme.typography.bodyLarge, color = onContainer,
                                fontStyle = if (m.system) FontStyle.Italic else FontStyle.Normal)
                        }
                        MessageMeta(timeOf(m.sentMs), status, color = metaColor, modifier = Modifier.align(Alignment.End))
                    }
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (canCopy) DropdownMenuItem(text = { Text(copyLabel) }, onClick = { menu = false; actions.onCopy(text) })
                    if (failed) DropdownMenuItem(text = { Text(retryLabel) }, onClick = { menu = false; actions.onRetry(m.localId) })
                    if (!m.news) DropdownMenuItem(text = { Text(deleteLabel) }, onClick = { menu = false; actions.onDelete(m.localId) })
                }
            }
            if (failed) Row(horizontalArrangement = Arrangement.spacedBy(Dimens.s4)) {
                TextButton(onClick = { actions.onRetry(m.localId) }, modifier = Modifier.testTag("retry_${m.localId}")) { Text(retryLabel) }
                TextButton(onClick = { actions.onDelete(m.localId) }) { Text(stringResource(Res.string.conv_delete_ok)) }
            }
        }
    }
}
