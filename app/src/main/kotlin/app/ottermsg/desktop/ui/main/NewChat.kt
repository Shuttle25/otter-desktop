package app.ottermsg.desktop.ui.main

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.PersonSearch
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.ottermsg.core.database.entity.ContactEntity
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.components.OtterTopBar
import app.ottermsg.desktop.ui.theme.Dimens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * «Новая переписка» in the left pane: «Новая группа», the catalog searched by name or `@username`, and «Найти @name»
 * for a valid username nobody listed has exactly. A found account opens the person card. [onOpen] gets the chat.
 */
@Composable
fun NewChat(model: NewChatModel, scope: CoroutineScope, onBack: () -> Unit, onOpen: (Long) -> Unit, onNewGroup: () -> Unit) {
    LaunchedEffect(model) { model.run() }
    val s by model.state.collectAsState()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val find = { scope.launch { model.find() }; Unit }
    val open = { id: ByteArray -> scope.launch { runCatching { model.open(id) }.onSuccess(onOpen) }; Unit }
    Column(Modifier.fillMaxSize()) {
        OtterTopBar(stringResource(Res.string.newchat_title), onBack = onBack)
        OutlinedTextField(s.query, model::onQuery, singleLine = true,
            label = { Text(stringResource(Res.string.newchat_search), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.s12, vertical = Dimens.s8).focusRequester(focus)
                .testTag("newchat_search").onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && e.key == Key.Enter && s.offer != null && !s.searching) { find(); true } else false
                })
        s.failed?.let {
            Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = Dimens.s16).semantics { liveRegion = LiveRegionMode.Polite }.testTag("lookup_failed"))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            if (s.query.isBlank()) {
                item { ActionRow(stringResource(Res.string.newchat_group), Icons.Outlined.GroupAdd, onNewGroup) }
                item { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) }
            }
            s.offer?.let { name ->
                item { ActionRow(stringResource(Res.string.newchat_find, name), Icons.Outlined.PersonSearch, { if (!s.searching) find() }) }
            }
            val list = s.shown.orEmpty()
            if (s.shown != null && list.isEmpty() && s.query.isBlank()) item {
                Text(stringResource(Res.string.newchat_empty), style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(Dimens.s16))
            }
            items(list, key = { it.userId.contentHashCode() }) { c -> ContactRow(c) { open(c.userId) } }
        }
    }
    s.person?.let { p ->
        AlertDialog(
            onDismissRequest = model::dismissPerson,
            icon = { Avatar(p.contact.displayName, p.contact.userId, Dimens.avatarProfile) },
            title = { Text(p.contact.displayName) },
            text = { if (p.contact.username.isNotEmpty()) Text("@" + p.contact.username) },
            confirmButton = {
                TextButton(onClick = { open(p.contact.userId) }, modifier = Modifier.testTag("person_write")) {
                    Text(stringResource(if (p.hasChat) Res.string.person_open_chat else Res.string.person_write))
                }
            },
            dismissButton = { TextButton(onClick = model::dismissPerson) { Text(stringResource(Res.string.conv_cancel)) } },
        )
    }
}

@Composable
fun ActionRow(text: String, icon: ImageVector, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(horizontal = Dimens.s16),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.s16)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ContactRow(c: ContactEntity, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClick = onClick)
        .padding(horizontal = Dimens.s16, vertical = Dimens.s8).semantics(mergeDescendants = true) {}.testTag("contact_${c.username}"),
        verticalAlignment = Alignment.CenterVertically) {
        Avatar(c.displayName, c.userId)
        Spacer(Modifier.width(Dimens.s12))
        Column {
            Text(c.displayName, style = MaterialTheme.typography.titleMedium)
            if (c.username.isNotEmpty()) Text("@" + c.username, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
