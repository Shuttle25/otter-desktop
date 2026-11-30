package app.ottermsg.desktop.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import app.ottermsg.desktop.ui.theme.ContextMenu
import app.ottermsg.desktop.ui.theme.Dimens
import app.ottermsg.desktop.ui.theme.MenuItem
import app.ottermsg.desktop.ui.theme.MenuSeparator
import app.ottermsg.desktop.ui.theme.rememberContextMenuAnchor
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

/** What a right-click on a bubble offers, and the photo/file buttons (D156). */
class BubbleActions(
    val onCopy: (String) -> Unit = {},
    val onRetry: (Long) -> Unit = {},
    val onDelete: (Long) -> Unit = {},
    val images: PhotoImages = NoPhotoImages,
    val onDownloadPhoto: (Long) -> Unit = {},
    val onOpenPhoto: (Long) -> Unit = {},
    val onSavePhoto: (Long) -> Unit = {},
    val onDownloadFile: (Long) -> Unit = {},
    val onCancelFile: (Long) -> Unit = {},
    /** «Открыть»: the conversation asks first for a risky received file. */
    val onOpenFile: (MessageUi) -> Unit = {},
    val onSaveFile: (Long) -> Unit = {},
    /** D161 «Закрепить» / «Открепить»: the conversation asks «У обоих» / «Только у меня» where pins can be shared. */
    val onPin: (Long) -> Unit = {},
    val onUnpin: (Long) -> Unit = {},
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
 * Photos, files and locations (D156) sit above the caption; their menus add «Открыть» / «Сохранить в Загрузки» /
 * «Копировать координаты». A pinnable message offers «Закрепить», a [pinned] one «Открепить» (D161).
 */
@Composable
fun MessageBubble(m: MessageUi, firstInGroup: Boolean, actions: BubbleActions, pinned: Boolean = false) {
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
    val photoReady = m.photo && m.photoUi?.state == PhotoState.Ready
    val fileReady = m.file?.state == app.ottermsg.core.data.media.FileState.READY
    val coords = m.loc?.takeIf { it.known }?.let(::coordinates)
    val fileButtons = FileButtons(
        onDownload = { actions.onDownloadFile(m.localId) }, onCancel = { actions.onCancelFile(m.localId) },
        onRetry = { if (m.outgoing) actions.onRetry(m.localId) else actions.onDownloadFile(m.localId) },
        onOpen = { actions.onOpenFile(m) })
    val status = if (m.outgoing) m.status else null
    val failed = m.outgoing && m.status == MessageStatus.FAILED
    val showAuthor = m.inGroup && firstInGroup && !m.system
    val canCopy = !m.system && text.isNotEmpty()
    val menu = rememberContextMenuAnchor()
    val copyLabel = stringResource(Res.string.conv_copy)
    val retryLabel = stringResource(Res.string.conv_retry)
    val deleteLabel = stringResource(Res.string.conv_delete)
    val openLabel = stringResource(Res.string.file_open)
    val saveLabel = stringResource(Res.string.save_downloads)
    val copyCoordsLabel = stringResource(Res.string.loc_copy)
    val canPin = m.pinnable && !pinned
    val pinLabel = stringResource(Res.string.pin_action)
    val unpinLabel = stringResource(Res.string.unpin_action)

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
                        .then(menu.modifier)
                        .pointerInput(m.localId) {
                            awaitPointerEventScope {
                                while (true) {
                                    val e = awaitPointerEvent(PointerEventPass.Initial)
                                    if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) {
                                        e.changes.forEach { it.consume() }
                                        menu.openAt(e.changes.first().position)
                                    }
                                }
                            }
                        }
                        .semantics {
                            customActions = buildList {
                                if (canCopy) add(CustomAccessibilityAction(copyLabel) { actions.onCopy(text); true })
                                if (fileReady) add(CustomAccessibilityAction(openLabel) { actions.onOpenFile(m); true })
                                if (fileReady) add(CustomAccessibilityAction(saveLabel) { actions.onSaveFile(m.localId); true })
                                if (photoReady) add(CustomAccessibilityAction(saveLabel) { actions.onSavePhoto(m.localId); true })
                                if (coords != null) add(CustomAccessibilityAction(copyCoordsLabel) { actions.onCopy(coords); true })
                                if (failed) add(CustomAccessibilityAction(retryLabel) { actions.onRetry(m.localId); true })
                                if (canPin) add(CustomAccessibilityAction(pinLabel) { actions.onPin(m.localId); true })
                                if (pinned) add(CustomAccessibilityAction(unpinLabel) { actions.onUnpin(m.localId); true })
                                if (!m.news) add(CustomAccessibilityAction(deleteLabel) { actions.onDelete(m.localId); true })
                            }
                        },
                ) {
                    Column(Modifier.width(IntrinsicSize.Max)) {
                        if (showAuthor) Text(m.authorName, style = AuthorStyle, color = onContainer,
                            modifier = Modifier.padding(start = Dimens.s12, end = Dimens.s12, top = Dimens.s8))
                        when {
                            m.photo -> PhotoContent(m.localId, m.photoUi, min(maxW, PhotoMaxWidth) - 8.dp, actions.images,
                                onDownload = { actions.onDownloadPhoto(m.localId) }, onOpen = { actions.onOpenPhoto(m.localId) })
                            m.fileName != null -> FileContent(m.localId, m.file, maxW, onContainer, metaColor, actions.images, fileButtons)
                            m.location -> LocationCard(m.localId, m.loc, onContainer, metaColor)
                        }
                        Column(Modifier.fillMaxWidth().padding(horizontal = Dimens.s12)
                            .padding(top = if (m.photo || m.fileName != null || m.location) Dimens.s4 else Dimens.s8, bottom = Dimens.s8)) {
                            if (text.isNotEmpty()) SelectionContainer {
                                Text(text, style = MaterialTheme.typography.bodyLarge, color = onContainer,
                                    fontStyle = if (m.system) FontStyle.Italic else FontStyle.Normal)
                            }
                            MessageMeta(timeOf(m.sentMs), status, color = metaColor, modifier = Modifier.align(Alignment.End))
                        }
                    }
                }
                ContextMenu(menu) {
                    fun act(f: () -> Unit) = { menu.close(); f() }
                    if (fileReady) MenuItem(openLabel, act { actions.onOpenFile(m) })
                    if (fileReady) MenuItem(saveLabel, act { actions.onSaveFile(m.localId) }, Modifier.testTag("menu_save"))
                    if (photoReady) MenuItem(saveLabel, act { actions.onSavePhoto(m.localId) }, Modifier.testTag("menu_save"))
                    if (canCopy) MenuItem(copyLabel, act { actions.onCopy(text) })
                    if (coords != null) MenuItem(copyCoordsLabel, act { actions.onCopy(coords) })
                    if (failed) MenuItem(retryLabel, act { actions.onRetry(m.localId) })
                    if (canPin) MenuItem(pinLabel, act { actions.onPin(m.localId) }, Modifier.testTag("menu_pin"))
                    if (pinned) MenuItem(unpinLabel, act { actions.onUnpin(m.localId) }, Modifier.testTag("menu_unpin"))
                    if (!m.news) {
                        if (fileReady || photoReady || canCopy || coords != null || failed || canPin || pinned) MenuSeparator()
                        MenuItem(deleteLabel, act { actions.onDelete(m.localId) })
                    }
                }
            }
            if (failed) Row(horizontalArrangement = Arrangement.spacedBy(Dimens.s4)) {
                TextButton(onClick = { actions.onRetry(m.localId) }, modifier = Modifier.testTag("retry_${m.localId}")) { Text(retryLabel) }
                TextButton(onClick = { actions.onDelete(m.localId) }) { Text(stringResource(Res.string.conv_delete_ok)) }
            }
        }
    }
}
