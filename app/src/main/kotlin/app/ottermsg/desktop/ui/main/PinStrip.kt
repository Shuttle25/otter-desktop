package app.ottermsg.desktop.ui.main

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.theme.Dimens
import org.jetbrains.compose.resources.stringResource

/** At most this many bar segments on the strip's left edge. */
private const val MAX_SEGMENTS = 4

/**
 * The pin strip under the conversation header (D161; the phone's PinStrip): a primary bar (segmented when several pins),
 * «Закреплённое сообщение» or «Закреплено · 2 из 3», one line of the message and the «Все закреплённые» list button. A click
 * on the strip ([onTap]) jumps to its message and moves to the next older pin; [index] = the shown pin (newest = 0).
 */
@Composable
fun PinStrip(pins: List<PinUi>, index: Int, onTap: () -> Unit, onOpenList: () -> Unit, modifier: Modifier = Modifier) {
    if (pins.isEmpty()) return
    val i = index.mod(pins.size)
    val label = if (pins.size == 1) stringResource(Res.string.pin_strip_one) else stringResource(Res.string.pin_strip_n, i + 1, pins.size)
    val cdLabel = if (pins.size == 1) stringResource(Res.string.pin_strip_one) else stringResource(Res.string.pin_strip_cd_n, i + 1, pins.size)
    val snippet = pinSnippetText(pins[i].snippet)
    val description = stringResource(Res.string.pin_strip_cd, cdLabel, snippet)
    val listLabel = stringResource(Res.string.pin_list_open)
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.heightIn(min = Dimens.minTouch), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).heightIn(min = Dimens.minTouch).pointerHoverIcon(PointerIcon.Hand)
                    .clickable(role = Role.Button, onClick = onTap)
                    .semantics(mergeDescendants = true) {
                        contentDescription = description
                        customActions = listOf(CustomAccessibilityAction(listLabel) { onOpenList(); true })
                    }
                    .testTag("pin_strip")
                    .padding(start = Dimens.s16, top = Dimens.s4, bottom = Dimens.s4),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PinBar(pins.size, i, Modifier.height(36.dp))
                Spacer(Modifier.width(Dimens.s12))
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Text(snippet, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
            Hint(listLabel) {
                IconButton(onClick = onOpenList, modifier = Modifier.padding(end = Dimens.s4).pointerHoverIcon(PointerIcon.Hand)
                    .testTag("pin_strip_list")) {
                    Icon(Icons.AutoMirrored.Outlined.List, contentDescription = listLabel)
                }
            }
        }
    }
}

/** The 3 dp bar: one segment per pin up to [MAX_SEGMENTS]; the current one primary, the others outline. */
@Composable
private fun PinBar(count: Int, current: Int, modifier: Modifier) {
    val segments = count.coerceAtMost(MAX_SEGMENTS)
    val on = if (count <= MAX_SEGMENTS) current else current * segments / count
    Column(modifier.width(3.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        repeat(segments) { s ->
            Box(Modifier.weight(1f).fillMaxWidth().fillMaxHeight()
                .background(if (s == on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, RoundedCornerShape(2.dp)))
        }
    }
}

/** A pin icon button's hover hint (D161): [label] in a small inverse bubble under the cursor. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Hint(label: String, content: @Composable () -> Unit) {
    TooltipArea(
        tooltip = {
            Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.inverseSurface) {
                Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.padding(horizontal = Dimens.s8, vertical = Dimens.s4))
            }
        },
        delayMillis = 600,
        tooltipPlacement = TooltipPlacement.CursorPoint(offset = DpOffset(0.dp, 16.dp)),
        content = content,
    )
}
