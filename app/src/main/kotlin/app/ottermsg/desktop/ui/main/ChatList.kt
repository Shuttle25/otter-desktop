package app.ottermsg.desktop.ui.main

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.theme.Dimens
import org.jetbrains.compose.resources.stringResource

/** The chat's title as shown: the news chat's is localized. */
@Composable
fun chatTitle(row: ChatRow): String = if (row.news) stringResource(Res.string.news_title) else row.title

/** The phone's preview line (feature/chats ChatRowItem). */
@Composable
fun previewText(row: ChatRow, me: ByteArray, names: Names): String {
    val body = when {
        row.location == LocationPreview.LIVE -> stringResource(Res.string.chats_preview_live_location)
        row.location == LocationPreview.PIN -> stringResource(Res.string.chats_preview_location)
        row.file -> if (row.preview.isNullOrBlank()) stringResource(Res.string.chats_preview_file)
            else stringResource(Res.string.chats_preview_file_caption, row.preview)
        !row.photo -> row.preview
        row.preview.isNullOrBlank() -> stringResource(Res.string.chats_preview_photo)
        else -> stringResource(Res.string.chats_preview_photo_caption, row.preview)
    }
    return when {
        row.callOutcome != null -> callLineText(row.callOutcome, row.callDurationS)
        row.resetBy != null -> stringResource(Res.string.chats_system_reset, row.resetBy)
        row.keyChangedBy != null -> stringResource(Res.string.chats_system_key_changed, row.keyChangedBy)
        row.event != null -> groupEventText(row.event, me, names::of)
        row.previewIsSystem -> stringResource(Res.string.chats_undecryptable)
        body == null -> ""
        row.outgoing -> stringResource(Res.string.chats_you, body)
        row.authorName != null -> stringResource(Res.string.chats_author, row.authorName, body)
        else -> body
    }.replace('\n', ' ')
}

/** The list of rows (or its empty state); [selected] is highlighted. */
@Composable
fun ChatList(state: ChatListState, selected: Long?, me: ByteArray, names: Names, onOpen: (Long) -> Unit,
             onToggleMute: (Long, Boolean) -> Unit, modifier: Modifier = Modifier, searching: Boolean = false) {
    when (state) {
        ChatListState.Loading -> Box(modifier.fillMaxSize())
        ChatListState.Empty -> EmptyState(stringResource(Res.string.chats_empty_title), stringResource(Res.string.chats_empty),
            art = Res.drawable.otter_no_chats, modifier = modifier)
        is ChatListState.Content -> if (state.rows.isEmpty() && searching) {
            Text(stringResource(Res.string.main_no_matches), style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier.padding(Dimens.screenGutter))
        } else LazyColumn(modifier.fillMaxSize().testTag("chat_list")) {
            items(state.rows, key = { it.id }) { row ->
                ChatRowItem(row, row.id == selected, me, names, onToggleMute) { onOpen(row.id) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun ChatRowItem(row: ChatRow, selected: Boolean, me: ByteArray, names: Names, onToggleMute: (Long, Boolean) -> Unit, onClick: () -> Unit) {
    val title = chatTitle(row)
    val preview = previewText(row, me, names)
    val statusLabel = row.status?.let { stringResource(deliveryStatusLabel(it)) }
    val unreadLabel = if (row.unread > 0) stringResource(Res.string.chats_unread, row.unread) else null
    val mutedLabel = if (row.muted) stringResource(Res.string.chats_muted_label) else null
    var menu by remember { mutableStateOf(false) }
    val badgeBg = if (row.muted) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primary
    val badgeFg = if (row.muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onPrimary
    Box {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 72.dp)
                .background(if (selected) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.background)
                .onPointerEvent(PointerEventType.Press) { if (it.buttons.isSecondaryPressed) menu = true }
                .clickable(onClick = onClick)
                .padding(horizontal = Dimens.s12, vertical = Dimens.s8)
                .testTag("chat_row_${row.id}")
                .semantics(mergeDescendants = true) {
                    this.selected = selected
                    contentDescription = listOfNotNull(title, mutedLabel, preview.ifEmpty { null }, statusLabel, row.time, unreadLabel)
                        .joinToString(", ")
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(title, row.seed, family = row.family, news = row.news)
            Spacer(Modifier.width(Dimens.s12))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false))
                        if (row.muted) Icon(Icons.Outlined.NotificationsOff, contentDescription = null,
                            modifier = Modifier.padding(start = Dimens.s4).size(16.dp).testTag("muted_${row.id}"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(row.time, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (row.status != null) {
                        DeliveryStatusIcon(row.status, ink = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(Dimens.s4))
                    }
                    Text(preview, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontStyle = if (row.previewIsSystem || row.event != null || row.resetBy != null || row.keyChangedBy != null)
                            FontStyle.Italic else FontStyle.Normal,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (row.unread > 0) {
                        Box(Modifier.padding(start = Dimens.s8).background(badgeBg, CircleShape).padding(horizontal = 7.dp, vertical = 1.dp)
                            .testTag("unread_${row.id}")) {
                            Text(row.unread.toString(), color = badgeFg, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text(stringResource(if (row.muted) Res.string.chats_unmute else Res.string.chats_mute)) },
                leadingIcon = { Icon(if (row.muted) Icons.Outlined.Notifications else Icons.Outlined.NotificationsOff, null) },
                onClick = { menu = false; onToggleMute(row.id, !row.muted) })
        }
    }
}
