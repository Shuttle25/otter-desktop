package app.ottermsg.desktop.ui.main

import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Badge
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import kotlinx.coroutines.launch
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.unit.dp
import app.ottermsg.desktop.files.RiskyTypes
import java.awt.datatransfer.DataFlavor
import org.jetbrains.compose.resources.getString
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import app.ottermsg.core.data.calls.CallOutcome
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.theme.Dimens
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * The middle pane: header (avatar, title, members, bell, info panel toggle; back arrow in a narrow window), the
 * messages and the composer (Enter sends, Shift+Enter adds a line) or the notice that replaces it. The pin strip (D161)
 * sits under the header; its list button calls [onOpenPins].
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun Conversation(
    model: ConversationModel, onBack: (() -> Unit)?, panelOpen: Boolean, onTogglePanel: () -> Unit,
    composerFocus: FocusRequester = remember { FocusRequester() },
    onOpenPins: () -> Unit = {},
) {
    val ui by model.ui.collectAsState()
    val sending by model.sending.collectAsState()
    val clipboard = LocalClipboardManager.current
    var confirmDelete by remember { mutableStateOf<Long?>(null) }
    var viewer by remember(model) { mutableStateOf<Long?>(null) }
    var risky by remember(model) { mutableStateOf<MessageUi?>(null) }
    var dropping by remember { mutableStateOf(false) }
    var pinAsk by remember(model) { mutableStateOf<Long?>(null) }
    var unpinAsk by remember(model) { mutableStateOf<Long?>(null) }
    val pinIndex by model.pinIndex.collectAsState()
    val images = remember(model) {
        object : PhotoImages {
            override suspend fun photo(localId: Long, maxPx: Int) = model.photo(localId, maxPx)
            override fun corrupt(localId: Long) = model.photoCorrupt(localId)
            override suspend fun thumb(localId: Long, bytes: ByteArray?) = model.thumb(localId, bytes)
            override suspend fun original(localId: Long, maxPx: Int) = model.original(localId, maxPx)
        }
    }
    val actions = remember(model) {
        BubbleActions(onCopy = { clipboard.setText(AnnotatedString(it)) }, onRetry = model::retry, onDelete = { confirmDelete = it },
            images = images, onDownloadPhoto = model::downloadPhoto, onOpenPhoto = { viewer = it }, onSavePhoto = model::savePhoto,
            onDownloadFile = model::downloadFile, onCancelFile = model::cancelFile, onSaveFile = model::saveFile,
            onOpenFile = { m -> if (!m.outgoing && RiskyTypes.risky(m.file?.name ?: m.fileName.orEmpty())) risky = m else model.openFile(m.localId) },
            // D161: shared pins ask first; the news chat and a group I left pin only here
            onPin = { id -> if (model.ui.value.canSharePins) pinAsk = id else model.pin(id, shared = false) },
            onUnpin = { id ->
                val u = model.ui.value
                if (unpinAsks(u.pins, u.canSharePins, id)) unpinAsk = id else model.unpin(id, everyone = false)
            })
    }
    val canAttach = ui.loaded && ui.canWrite
    val dropTarget = remember(model) {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) { dropping = true }
            override fun onExited(event: DragAndDropEvent) { dropping = false }
            override fun onEnded(event: DragAndDropEvent) { dropping = false }
            override fun onDrop(event: DragAndDropEvent): Boolean {
                dropping = false
                val files = transferFiles(event.awtTransferable) ?: return false
                model.onDropped(files)
                return true
            }
        }
    }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(model) { model.fileEvents.collect { snackbar.showSnackbar(fileEventText(it)) } }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
        .then(if (canAttach) Modifier.dragAndDropTarget(shouldStartDragAndDrop = { e ->
            runCatching { e.awtTransferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor) }.getOrDefault(false)
        }, target = dropTarget) else Modifier)) {
        ConversationHeader(ui, onBack, panelOpen, onTogglePanel, model::toggleMute)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        if (ui.pins.isNotEmpty()) {
            PinStrip(ui.pins, pinIndex, onTap = model::onPinStripTap, onOpenList = onOpenPins)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            Messages(ui, model, actions)
            if (dropping) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)).testTag("drop_hint"),
                contentAlignment = Alignment.Center) {
                Text(stringResource(Res.string.attach_drop), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
        when {
            !ui.loaded -> {}
            ui.canWrite -> Composer(model.text, sending, model::onText, model::send, composerFocus,
                onPhoto = { model.pickPhoto(it) }, onFile = model::pickFile,
                onPaste = {
                    val img = clipboardImage()
                    val files = if (img == null) clipboardFiles() else null
                    when {
                        img != null -> { model.pasteImage(img); true }
                        files != null -> { model.onDropped(files); true }
                        else -> false
                    }
                })
            ui.peerRemoved -> ComposerNotice(stringResource(Res.string.conv_peer_removed))
            ui.peerRekeying -> ComposerNotice(stringResource(Res.string.conv_peer_rekeying))
            !ui.isNews -> ComposerNotice(stringResource(Res.string.conv_not_member))
        }
    }
    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 72.dp))
    }
    AttachDialogs(model)
    viewer?.let { id -> PhotoViewer(id, images, onSave = { model.savePhoto(id) }, onClose = { viewer = null }) }
    risky?.let { m ->
        RiskyFileDialog(m.authorName, onOpen = { risky = null; model.openFile(m.localId) }, onCancel = { risky = null })
    }
    LaunchedEffect(model, ui.loaded && ui.canWrite) { if (ui.loaded && ui.canWrite) runCatching { composerFocus.requestFocus() } }
    pinAsk?.let { id ->
        PinChoiceDialog(if (ui.isGroup) null else ui.title, ui.isGroup,
            onChoice = { shared -> pinAsk = null; model.pin(id, shared) }, onDismiss = { pinAsk = null })
    }
    unpinAsk?.let { id ->
        UnpinChoiceDialog(onChoice = { everyone -> unpinAsk = null; model.unpin(id, everyone) }, onDismiss = { unpinAsk = null })
    }
    confirmDelete?.let { id ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            text = { Text(stringResource(Res.string.conv_delete_confirm)) },
            confirmButton = { TextButton(onClick = { confirmDelete = null; model.delete(id) }) { Text(stringResource(Res.string.conv_delete_ok)) } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(Res.string.conv_cancel)) } },
        )
    }
}

/** The sheets and the strip choice of the attach flow. */
@Composable
private fun AttachDialogs(model: ConversationModel) {
    val photo by model.pendingPhoto.collectAsState()
    val file by model.pendingFile.collectAsState()
    val original by model.photoOriginal.collectAsState()
    val edit by model.photoEdit.collectAsState()
    val strip by model.stripChoice.collectAsState()
    val busy by model.attachSending.collectAsState()
    when {
        strip != null -> StripChoiceDialog(model::compressInstead, model::sendAsIs, model::dismissStripChoice)
        photo != null -> PhotoSheet(photo!!, model.text.value, original, busy, model::setPhotoOriginal, model::sendPhoto, model::cancelPhoto,
            edit = edit, onEdit = model::setPhotoEdit)
        file != null -> FileSheet(file!!, model.text.value, busy, model::sendFile, model::closeFileSheet)
    }
}

suspend fun fileEventText(e: FileEvent): String = when (e) {
    FileEvent.TooLarge -> getString(Res.string.file_too_large)
    FileEvent.NoSpace -> getString(Res.string.file_no_space)
    FileEvent.Unreadable -> getString(Res.string.file_unreadable)
    FileEvent.NotMember -> getString(Res.string.file_not_member)
    FileEvent.PhotoUnreadable -> getString(Res.string.photo_unreadable)
    FileEvent.EditFailed -> getString(Res.string.photo_edit_failed)
    FileEvent.NoApp -> getString(Res.string.file_no_app)
    is FileEvent.Saved -> getString(Res.string.saved_downloads, e.name)
    FileEvent.SaveFailed -> getString(Res.string.save_failed)
}

@Composable
fun conversationTitle(ui: ConversationUi): String = if (ui.isNews) stringResource(Res.string.news_title) else ui.title

@Composable
private fun ConversationHeader(ui: ConversationUi, onBack: (() -> Unit)?, panelOpen: Boolean, onTogglePanel: () -> Unit, onToggleMute: () -> Unit) {
    val title = conversationTitle(ui)
    Row(Modifier.fillMaxWidth().heightIn(min = Dimens.topBarHeight).padding(horizontal = Dimens.s8),
        verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(Res.string.ui_back))
        }
        Spacer(Modifier.width(Dimens.s8))
        Avatar(title, ui.seed, Dimens.avatarTopBar, family = ui.family, news = ui.isNews)
        Spacer(Modifier.width(Dimens.s12))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() }.testTag("conversation_title"))
            if (ui.isGroup) Text(pluralStringResource(Res.plurals.conv_members, ui.memberCount, ui.memberCount),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (ui.loaded) IconButton(onClick = onToggleMute, modifier = Modifier.testTag("bell")) {
            Icon(if (ui.muted) Icons.Outlined.NotificationsOff else Icons.Outlined.Notifications,
                stringResource(if (ui.muted) Res.string.conv_unmute else Res.string.conv_mute))
        }
        IconToggleButton(checked = panelOpen, onCheckedChange = { onTogglePanel() }, modifier = Modifier.testTag("panel_toggle")) {
            Icon(Icons.Outlined.Info, stringResource(if (panelOpen) Res.string.main_panel_close else Res.string.main_panel_open))
        }
    }
}

@Composable
private fun Messages(ui: ConversationUi, model: ConversationModel, actions: BubbleActions) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val reversed = remember(ui.items) { ui.items.asReversed() } // reverseLayout: index 0 is the newest
    val atBottom by remember { derivedStateOf { listState.firstVisibleItemIndex <= 1 } }
    // the phone's counter: new incoming messages while scrolled up show on the «↓ N» button instead of moving the list
    var newWhileAway by remember { mutableIntStateOf(0) }
    var lastSeenIncoming by remember { mutableStateOf(ui.lastIncomingId) }
    LaunchedEffect(model) { model.sent.collect { listState.scrollToItem(0) } }
    LaunchedEffect(ui.lastIncomingId) {
        if (ui.lastIncomingId != lastSeenIncoming) {
            newWhileAway = awayCountAfterIncoming(newWhileAway, atBottom)
            if (atBottom) listState.animateScrollToItem(0)
            lastSeenIncoming = ui.lastIncomingId
        }
    }
    LaunchedEffect(atBottom) { if (atBottom) newWhileAway = 0 }
    // «Показать в чате»: once the message is in the list, scroll it into the middle of the view
    val jump by model.jumpTo.collectAsState()
    val highlight by model.highlight.collectAsState()
    val pinned = remember(ui.pins) { ui.pins.mapTo(HashSet()) { it.localId } }
    LaunchedEffect(jump, reversed) {
        val id = jump ?: return@LaunchedEffect
        val index = reversed.indexOfFirst { it is ConversationItem.Bubble && it.message.localId == id }
        if (index < 0) return@LaunchedEffect
        val offset = -(listState.layoutInfo.viewportSize.height / 3)
        listState.scrollToItem(index + 1, offset) // + the spacer at index 0
        model.jumpDone(id)
    }
    Box(Modifier.fillMaxSize()) {
    if (ui.loaded && ui.items.isEmpty()) {
        EmptyState(stringResource(Res.string.conv_empty_title), if (ui.canWrite) stringResource(Res.string.conv_empty_text) else "",
            art = Res.drawable.otter_empty_chat)
    }
    LazyColumn(state = listState, reverseLayout = true, modifier = Modifier.fillMaxSize().testTag("messages")) {
        item { Spacer(Modifier.height(Dimens.s8)) }
        items(reversed, key = { it.key }) { item ->
            when (item) {
                is ConversationItem.DateChip -> DateSeparator(item.date)
                is ConversationItem.Bubble -> {
                    val m = item.message
                    when {
                        m.call != null -> CallLine(callLineText(m.call.outcome, m.call.durationS), m.outgoing,
                            missed = m.call.outcome == CallOutcome.MISSED.code)
                        m.memberNote != null -> SystemLine(stringResource(
                            if (m.memberNote == "duplicate_invite") Res.string.conv_member_duplicate else Res.string.conv_member_removed))
                        m.resetName != null -> SystemLine(stringResource(Res.string.conv_system_reset, m.resetName))
                        m.keyChangedName != null -> SystemLine(stringResource(Res.string.conv_system_key_changed, m.keyChangedName))
                        m.event != null -> SystemLine(groupEventText(m.event, ui.me, ui::nameOf))
                        m.pinLine != null -> SystemLine(pinLineText(m.pinLine))
                        else -> HighlightBox(m.localId == highlight, m.localId) {
                            MessageBubble(m, item.firstInGroup, actions, pinned = m.localId in pinned)
                        }
                    }
                }
            }
        }
    }
    if (!atBottom) {
        SmallFloatingActionButton(onClick = { scope.launch { listState.animateScrollToItem(0) } },
            modifier = Modifier.align(Alignment.BottomEnd).padding(Dimens.s16).testTag("jump_down")) {
            BadgedBox(badge = { if (newWhileAway > 0) Badge { Text("$newWhileAway", modifier = Modifier.testTag("jump_count")) } }) {
                Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = stringResource(Res.string.conv_jump))
            }
        }
    }
    }
}

/** A soft tint behind the message «Показать в чате» jumped to; it fades out. */
@Composable
private fun HighlightBox(on: Boolean, localId: Long, content: @Composable () -> Unit) {
    val color by animateColorAsState(if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else Color.Transparent, tween(400))
    Box(Modifier.fillMaxWidth().background(color).then(if (on) Modifier.testTag("highlight_$localId") else Modifier)) { content() }
}

/** The «↓ N» count after a new incoming message: reset at the bottom (the list follows), else one more. */
internal fun awayCountAfterIncoming(count: Int, atBottom: Boolean): Int = if (atBottom) 0 else count + 1

/** True for the key press that sends: Enter without Shift (Ctrl/Alt+Enter are left alone too). */
internal fun isSendKey(key: Key, shift: Boolean, ctrl: Boolean, alt: Boolean) =
    (key == Key.Enter || key == Key.NumPadEnter) && !shift && !ctrl && !alt

/** [v] with a line break in place of its selection. */
internal fun insertNewline(v: TextFieldValue): TextFieldValue {
    val start = minOf(v.selection.start, v.selection.end)
    val end = maxOf(v.selection.start, v.selection.end)
    val t = v.text.substring(0, start) + "\n" + v.text.substring(end)
    return TextFieldValue(t, TextRange(start + 1))
}

/** The composer: a growing 1–6 line field (Enter sends, Shift+Enter adds a line) and the round send button. */
@Composable
fun Composer(source: StateFlow<String>, sending: Boolean, onText: (String) -> Unit, onSend: () -> Unit, focus: FocusRequester,
             onPhoto: (java.io.File) -> Unit = {}, onFile: (java.nio.file.Path) -> Unit = {}, onPaste: () -> Boolean = { false }) {
    val text by source.collectAsState()
    var value by remember { mutableStateOf(TextFieldValue(source.value, TextRange(source.value.length))) }
    // the model's text changed from outside (draft loaded, cleared after sending): follow it. Compared with the
    // model's current value, not the collected one, so fast typing is never rolled back to a stale text.
    LaunchedEffect(text) { val now = source.value; if (value.text != now) value = TextFieldValue(now, TextRange(now.length)) }
    Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.s12, vertical = Dimens.s8),
        verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Dimens.s8)) {
        AttachButton(onPhoto, onFile)
        TextField(
            value = value,
            onValueChange = { value = it; onText(it.text) },
            placeholder = { Text(stringResource(Res.string.conv_message_hint)) },
            minLines = 1, maxLines = 6,
            shape = RoundedCornerShape(Dimens.inputRadius),
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent,
                focusedContainerColor = MaterialTheme.colorScheme.surface, unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            ),
            modifier = Modifier.weight(1f).focusRequester(focus).testTag("composer").onPreviewKeyEvent { e ->
                // Ctrl+V with an image (or copied files) on the clipboard opens the photo / file sheet; text pastes as usual
                if (e.type == KeyEventType.KeyDown && e.key == Key.V && (e.isCtrlPressed || e.isMetaPressed) && !e.isShiftPressed) return@onPreviewKeyEvent onPaste()
                if (e.type != KeyEventType.KeyDown || (e.key != Key.Enter && e.key != Key.NumPadEnter)) return@onPreviewKeyEvent false
                when {
                    isSendKey(e.key, e.isShiftPressed, e.isCtrlPressed, e.isAltPressed) -> { onSend(); true }
                    e.isShiftPressed -> { value = insertNewline(value); onText(value.text); true }
                    else -> false
                }
            },
        )
        FilledIconButton(onClick = onSend, enabled = value.text.isNotBlank() && !sending, shape = CircleShape,
            modifier = Modifier.size(Dimens.minTouch).testTag("send")) {
            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(Res.string.conv_send))
        }
    }
}

@Composable
private fun ComposerNotice(text: String) {
    Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(Dimens.screenGutter),
        contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
