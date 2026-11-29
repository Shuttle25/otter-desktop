package app.ottermsg.desktop.ui.main

import androidx.compose.foundation.background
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
 * messages and the composer (Enter sends, Shift+Enter adds a line) or the notice that replaces it.
 */
@Composable
fun Conversation(
    model: ConversationModel, onBack: (() -> Unit)?, panelOpen: Boolean, onTogglePanel: () -> Unit,
    composerFocus: FocusRequester = remember { FocusRequester() },
) {
    val ui by model.ui.collectAsState()
    val sending by model.sending.collectAsState()
    val clipboard = LocalClipboardManager.current
    var confirmDelete by remember { mutableStateOf<Long?>(null) }
    val actions = remember(model) {
        BubbleActions(onCopy = { clipboard.setText(AnnotatedString(it)) }, onRetry = model::retry, onDelete = { confirmDelete = it })
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ConversationHeader(ui, onBack, panelOpen, onTogglePanel, model::toggleMute)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Box(Modifier.fillMaxWidth().weight(1f)) { Messages(ui, model, actions) }
        when {
            !ui.loaded -> {}
            ui.canWrite -> Composer(model.text, sending, model::onText, model::send, composerFocus)
            ui.peerRemoved -> ComposerNotice(stringResource(Res.string.conv_peer_removed))
            ui.peerRekeying -> ComposerNotice(stringResource(Res.string.conv_peer_rekeying))
            !ui.isNews -> ComposerNotice(stringResource(Res.string.conv_not_member))
        }
    }
    LaunchedEffect(model, ui.loaded && ui.canWrite) { if (ui.loaded && ui.canWrite) runCatching { composerFocus.requestFocus() } }
    confirmDelete?.let { id ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            text = { Text(stringResource(Res.string.conv_delete_confirm)) },
            confirmButton = { TextButton(onClick = { confirmDelete = null; model.delete(id) }) { Text(stringResource(Res.string.conv_delete_ok)) } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(Res.string.conv_cancel)) } },
        )
    }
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
    val reversed = remember(ui.items) { ui.items.asReversed() } // reverseLayout: index 0 is the newest
    LaunchedEffect(model) { model.sent.collect { listState.scrollToItem(0) } }
    LaunchedEffect(ui.lastIncomingId) { if (listState.firstVisibleItemIndex <= 2) listState.animateScrollToItem(0) }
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
                        else -> MessageBubble(m, item.firstInGroup, actions)
                    }
                }
            }
        }
    }
}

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
fun Composer(source: StateFlow<String>, sending: Boolean, onText: (String) -> Unit, onSend: () -> Unit, focus: FocusRequester) {
    val text by source.collectAsState()
    var value by remember { mutableStateOf(TextFieldValue(source.value, TextRange(source.value.length))) }
    // the model's text changed from outside (draft loaded, cleared after sending): follow it. Compared with the
    // model's current value, not the collected one, so fast typing is never rolled back to a stale text.
    LaunchedEffect(text) { val now = source.value; if (value.text != now) value = TextFieldValue(now, TextRange(now.length)) }
    Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.s12, vertical = Dimens.s8),
        verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Dimens.s8)) {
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
