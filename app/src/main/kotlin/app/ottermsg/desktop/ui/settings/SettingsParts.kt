package app.ottermsg.desktop.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.ottermsg.desktop.ui.components.OtterTopBar
import app.ottermsg.desktop.ui.theme.Dimens

/** Settings pages are at most this wide, centred in the conversation area. */
val SETTINGS_MAX_WIDTH = 640.dp

/** A page: the top bar with the back arrow and a scrolling column. */
@Composable
fun SettingsPageFrame(title: String, onBack: () -> Unit, tag: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().testTag(tag)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = SETTINGS_MAX_WIDTH)) { OtterTopBar(title, onBack) }
        }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = SETTINGS_MAX_WIDTH).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(bottom = Dimens.s24), content = content)
        }
    }
}

/** The phone's OtterSettingsRow: icon, title, optional subtitle, a chevron when it opens something. */
@Composable
fun SettingsRow(title: String, subtitle: String? = null, icon: ImageVector? = null, tag: String? = null, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = if (subtitle == null) 56.dp else 72.dp)
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
        .let { if (tag != null) it.testTag(tag) else it }
        .padding(horizontal = Dimens.screenGutter, vertical = Dimens.s8), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(Dimens.s16)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onClick != null) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit, icon: ImageVector? = null, tag: String? = null,
              enabled: Boolean = true) {
    Row(Modifier.fillMaxWidth().heightIn(min = if (subtitle == null) 56.dp else 72.dp)
        .toggleable(value = checked, onValueChange = onChange, role = Role.Switch, enabled = enabled)
        .let { if (tag != null) it.testTag(tag) else it }
        .padding(horizontal = Dimens.screenGutter, vertical = Dimens.s8), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(Dimens.s16)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit, tag: String? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
        .let { if (tag != null) it.testTag(tag) else it }
        .padding(horizontal = Dimens.screenGutter), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(Dimens.s16))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

/** A heading inside a page (the main list has none, as on the phone). */
@Composable
fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = Dimens.screenGutter, end = Dimens.screenGutter, top = Dimens.s24, bottom = Dimens.s8)
            .semantics { heading() })
}

/** Padded body content of a page (text, fields, buttons). */
@Composable
fun PageBody(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Dimens.screenGutter, vertical = Dimens.s16),
        verticalArrangement = Arrangement.spacedBy(Dimens.s16), content = content)
}
