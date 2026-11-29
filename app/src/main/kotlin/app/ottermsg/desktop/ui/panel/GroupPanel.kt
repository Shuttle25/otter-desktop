package app.ottermsg.desktop.ui.panel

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.main.Avatar
import app.ottermsg.desktop.ui.main.NewGroupUi
import app.ottermsg.desktop.ui.main.PhotoImages
import app.ottermsg.desktop.ui.main.hex
import app.ottermsg.desktop.ui.theme.Dimens
import app.ottermsg.desktop.ui.theme.DropMenu
import app.ottermsg.desktop.ui.theme.MenuItem
import app.ottermsg.desktop.ui.theme.MenuSeparator
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * D149 group info (mockup 7, the phone's GroupInfoScreen): avatar, name (an admin renames it), member count, «Без звука»,
 * the attachments card, «Добавить участников» (admins), the members with «Вы» and the admin badge (a click opens an
 * admin's actions), «Покинуть группу» with its confirmation.
 */
@Composable
fun GroupPanel(model: PanelModel, images: PhotoImages) {
    val ui by model.group.collectAsState()
    val profile by model.profile.collectAsState()
    val error by model.error.collectAsState()
    val counts by model.counts.collectAsState()
    val previews by model.previews.collectAsState()
    var renaming by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var confirmRemove by remember { mutableStateOf<MemberUi?>(null) }

    LazyColumn(Modifier.fillMaxSize().testTag("group_panel")) {
        item(key = "head") {
            Column(Modifier.fillMaxWidth().padding(Dimens.screenGutter), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Dimens.s8)) {
                Avatar(ui.name, ui.groupId, PROFILE_AVATAR, family = ui.family)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(ui.name, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f, fill = false).semantics { heading() }.testTag("group_name"))
                    if (ui.canManage) IconButton(onClick = { renaming = true }, modifier = Modifier.testTag("group_rename")) {
                        Icon(Icons.Outlined.Edit, contentDescription = stringResource(Res.string.group_rename))
                    }
                }
                Text(pluralStringResource(Res.plurals.conv_members, ui.memberCount, ui.memberCount),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("group_count"))
                if (!ui.iAmMember && ui.loaded) Text(stringResource(Res.string.group_not_member), style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (error) Text(stringResource(Res.string.group_action_failed), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center,
                    modifier = Modifier.clickable(onClick = model::dismissError).testTag("group_error"))
                if (profile.loaded) MuteTile(profile.muted, model::toggleMute, Modifier.fillMaxWidth().padding(top = Dimens.s8))
            }
        }
        if (counts.total > 0) item(key = "media") {
            MediaCard(counts.total, previews, images, onClick = { model.openMedia(MediaTab.PHOTOS) },
                modifier = Modifier.padding(horizontal = Dimens.screenGutter).padding(bottom = Dimens.s16))
        }
        if (ui.canManage) item(key = "add") {
            PanelRow(Icons.Outlined.PersonAdd, stringResource(Res.string.group_add_members), tag = "group_add", onClick = model::startAdding)
        }
        item(key = "div1") { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) }
        items(ui.members, key = { "m" + it.id.hex() }) { m ->
            val actions = memberActions(ui, m)
            MemberRow(m, actions, menuOpen = menuFor == m.id.hex(), onOpenMenu = { if (actions.isNotEmpty()) menuFor = m.id.hex() },
                onDismissMenu = { menuFor = null }, onAction = { a ->
                    menuFor = null
                    if (a == MemberAction.REMOVE) confirmRemove = m else model.perform(a, m)
                })
        }
        if (ui.iAmMember) {
            item(key = "div2") { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) }
            item(key = "leave") {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = model::askLeave)
                    .padding(horizontal = Dimens.screenGutter).testTag("group_leave"), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Outlined.ExitToApp, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(Dimens.s16))
                    Text(stringResource(Res.string.group_leave), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (renaming) RenameDialog(ui.name, onDismiss = { renaming = false }) { renaming = false; model.rename(it) }
    confirmRemove?.let { m ->
        AlertDialog(onDismissRequest = { confirmRemove = null },
            text = { Text(stringResource(Res.string.group_remove_confirm, m.name)) },
            confirmButton = { TextButton(onClick = { confirmRemove = null; model.perform(MemberAction.REMOVE, m) }, modifier = Modifier.testTag("remove_ok")) {
                Text(stringResource(Res.string.group_remove)) } },
            dismissButton = { TextButton(onClick = { confirmRemove = null }) { Text(stringResource(Res.string.group_cancel)) } })
    }
    LeaveDialogs(model, ui)
    AddMembersDialog(model)
}

@Composable
private fun LeaveDialogs(model: PanelModel, ui: GroupInfoUi) {
    val step by model.leave.collectAsState()
    when (step) {
        LeaveStep.CONFIRM -> AlertDialog(onDismissRequest = model::dismissLeave,
            text = { Text(stringResource(Res.string.group_leave_confirm)) },
            confirmButton = { TextButton(onClick = model::confirmLeave, modifier = Modifier.testTag("leave_ok")) { Text(stringResource(Res.string.group_leave)) } },
            dismissButton = { TextButton(onClick = model::dismissLeave, modifier = Modifier.testTag("leave_cancel")) { Text(stringResource(Res.string.group_cancel)) } })
        LeaveStep.PICK_ADMIN -> AlertDialog(onDismissRequest = model::dismissLeave,
            title = { Text(stringResource(Res.string.group_pick_admin_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(Res.string.group_pick_admin_text), style = MaterialTheme.typography.bodyMedium)
                    ui.members.filterNot { it.isMe }.forEach { m ->
                        Row(Modifier.fillMaxWidth().heightIn(min = Dimens.minTouch).clickable { model.leaveAfterPromoting(m.id) }
                            .testTag("pick_admin_${m.id.hex()}"), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(m.name, m.id, 32.dp); Spacer(Modifier.width(Dimens.s12)); Text(m.name)
                        }
                    }
                }
            },
            confirmButton = {}, dismissButton = { TextButton(onClick = model::dismissLeave) { Text(stringResource(Res.string.group_cancel)) } })
        null -> {}
    }
}

@Composable
private fun PanelRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, tag: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = Dimens.screenGutter)
        .testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(Dimens.s16))
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    }
}

/** A member: avatar, name or «Вы», the admin badge; an admin's click opens the anchored actions. */
@Composable
private fun MemberRow(m: MemberUi, actions: List<MemberAction>, menuOpen: Boolean, onOpenMenu: () -> Unit, onDismissMenu: () -> Unit,
                      onAction: (MemberAction) -> Unit) {
    val shown = if (m.isMe) stringResource(Res.string.group_you) else m.name
    Box {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .then(if (actions.isNotEmpty()) Modifier.clickable(role = Role.Button, onClick = onOpenMenu) else Modifier)
            .padding(horizontal = Dimens.screenGutter, vertical = Dimens.s4).testTag("member_${m.id.hex()}"),
            verticalAlignment = Alignment.CenterVertically) {
            Avatar(m.name, m.id, 40.dp)
            Spacer(Modifier.width(Dimens.s12))
            Text(shown, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (m.admin) Surface(shape = RoundedCornerShape(Dimens.s8), color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.testTag("admin_badge_${m.id.hex()}")) {
                Text(stringResource(Res.string.group_admin_badge), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = Dimens.s8, vertical = 2.dp))
            }
        }
        DropMenu(expanded = menuOpen, onDismiss = onDismissMenu) {
            for (a in actions) {
                if (a == MemberAction.REMOVE && actions.size > 1) MenuSeparator()
                MenuItem(stringResource(when (a) {
                    MemberAction.MAKE_ADMIN -> Res.string.group_make_admin
                    MemberAction.REMOVE_ADMIN -> Res.string.group_unadmin
                    MemberAction.REMOVE -> Res.string.group_remove
                }), onClick = { onAction(a) }, modifier = Modifier.testTag("member_action_${a.name.lowercase()}"),
                    color = if (a == MemberAction.REMOVE) MaterialTheme.colorScheme.error else Color.Unspecified)
            }
        }
    }
}

@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(current) }
    val t = text.trim()
    val valid = t.codePointCount(0, t.length) in 1..NewGroupUi.MAX_NAME
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.group_rename)) },
        text = { OutlinedTextField(text, { text = it.take(NewGroupUi.MAX_NAME) }, singleLine = true, modifier = Modifier.testTag("rename_field")) },
        confirmButton = { TextButton(onClick = { onSave(t) }, enabled = valid && t != current, modifier = Modifier.testTag("rename_save")) {
            Text(stringResource(Res.string.group_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.group_cancel)) } })
}

/** «Добавить участников»: contacts outside the group, search, multi-select, «Добавить (N)». */
@Composable
private fun AddMembersDialog(model: PanelModel) {
    val a by model.adding.collectAsState()
    val ui = a ?: return
    AlertDialog(onDismissRequest = model::closeAdding,
        title = { Text(stringResource(Res.string.group_add_members)) },
        text = {
            Column(Modifier.widthIn(min = 280.dp)) {
                OutlinedTextField(ui.query, model::onAddQuery, singleLine = true, placeholder = { Text(stringResource(Res.string.group_search)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth().testTag("add_search"))
                if (ui.contacts.isEmpty() && ui.query.isBlank()) Text(stringResource(Res.string.group_add_nobody),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = Dimens.s12))
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    ui.contacts.forEach { c ->
                        Row(Modifier.fillMaxWidth().heightIn(min = Dimens.minTouch).clickable { model.toggleAdd(c.id) }.testTag("add_${c.id.hex()}"),
                            verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(c.selected, onCheckedChange = { model.toggleAdd(c.id) })
                            Avatar(c.name, c.id, 32.dp); Spacer(Modifier.width(Dimens.s12))
                            Column(Modifier.weight(1f)) {
                                Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (c.username.isNotEmpty()) Text("@" + c.username, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = model::confirmAdd, enabled = ui.canAdd, modifier = Modifier.testTag("add_ok")) {
            Text(stringResource(Res.string.group_add_button, ui.selectedCount)) } },
        dismissButton = { TextButton(onClick = model::closeAdding) { Text(stringResource(Res.string.group_cancel)) } })
}
