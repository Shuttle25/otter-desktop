package app.ottermsg.desktop.ui.main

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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.components.ErrorBox
import app.ottermsg.desktop.ui.components.OtterTopBar
import app.ottermsg.desktop.ui.components.PrimaryButton
import app.ottermsg.desktop.ui.theme.Dimens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** «Новая группа» in the left pane: name, «Семейная группа», the member picker and «Создать». [onCreated] opens it. */
@Composable
fun NewGroup(model: NewGroupModel, scope: CoroutineScope, onBack: () -> Unit, onCreated: (Long) -> Unit) {
    LaunchedEffect(model) { model.run() }
    val ui by model.state.collectAsState()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(Modifier.fillMaxSize()) {
        OtterTopBar(stringResource(Res.string.newgroup_title), onBack = onBack)
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            item {
                OutlinedTextField(ui.name, model::onName, label = { Text(stringResource(Res.string.newgroup_name)) }, singleLine = true,
                    supportingText = { Text("${ui.name.length} / ${NewGroupUi.MAX_NAME}") },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.s12, vertical = Dimens.s8).focusRequester(focus)
                        .testTag("group_name"))
            }
            item {
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).toggleable(ui.family, role = Role.Switch, onValueChange = model::onFamily)
                    .padding(horizontal = Dimens.s16, vertical = Dimens.s8).testTag("group_family"),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(Res.string.newgroup_family), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(Res.string.newgroup_family_hint), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(Dimens.s12))
                    Switch(ui.family, onCheckedChange = null)
                }
            }
            item { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) }
            item {
                Text(stringResource(Res.string.newgroup_members, ui.selectedCount), style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = Dimens.s16, end = Dimens.s16, top = Dimens.s16))
                OutlinedTextField(ui.query, model::onQuery, label = { Text(stringResource(Res.string.newgroup_search)) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.s12, vertical = Dimens.s8))
            }
            items(ui.contacts, key = { it.id.contentHashCode() }) { c -> PickRow(c, model::toggle) }
        }
        Column(Modifier.fillMaxWidth().padding(Dimens.s12), verticalArrangement = Arrangement.spacedBy(Dimens.s8)) {
            ui.error?.let { ErrorBox(stringResource(it)) }
            PrimaryButton(stringResource(Res.string.newgroup_create), enabled = ui.canCreate,
                onClick = { scope.launch { model.create()?.let(onCreated) } }, modifier = Modifier.testTag("group_create"))
        }
    }
}

@Composable
private fun PickRow(c: PickContact, onToggle: (ByteArray) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(c.selected, role = Role.Checkbox) { onToggle(c.id) }
        .padding(horizontal = Dimens.s16, vertical = Dimens.s4).testTag("pick_${c.username}"),
        verticalAlignment = Alignment.CenterVertically) {
        Avatar(c.name, c.id, size = 40.dp)
        Spacer(Modifier.width(Dimens.s12))
        Column(Modifier.weight(1f)) {
            Text(c.name, style = MaterialTheme.typography.titleMedium)
            if (c.username.isNotEmpty()) Text("@" + c.username, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Checkbox(c.selected, onCheckedChange = null)
    }
}
