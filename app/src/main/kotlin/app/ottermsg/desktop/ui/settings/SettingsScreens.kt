package app.ottermsg.desktop.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import app.ottermsg.core.data.media.PhotoEdit
import app.ottermsg.desktop.platform.OrientedPhoto
import app.ottermsg.desktop.platform.PhotoDecoder
import app.ottermsg.desktop.ui.main.AvatarViewer
import app.ottermsg.desktop.ui.main.LocalLocked
import app.ottermsg.desktop.ui.main.PhotoEditor
import app.ottermsg.desktop.ui.main.pickUnlessLocked
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.ottermsg.core.data.account.ProfileError
import app.ottermsg.core.data.media.FileNames
import app.ottermsg.core.data.network.NodeRow
import app.ottermsg.core.network.ConnectionState
import app.ottermsg.desktop.prefs.Language
import app.ottermsg.desktop.prefs.NotificationPreview
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.components.PrimaryButton
import app.ottermsg.desktop.ui.components.SecondaryButton
import app.ottermsg.desktop.ui.main.Avatar
import app.ottermsg.desktop.ui.theme.Dimens
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Settings in the conversation area: the current [SettingsModel.page]; the back arrow is [SettingsModel.back], then [onClose]. */
@Composable
fun SettingsPane(model: SettingsModel, onClose: () -> Unit) {
    val page by model.page.collectAsState()
    val back = { if (!model.back()) onClose() }
    when (page) {
        SettingsPage.ROOT -> SettingsRoot(model, onBack = onClose)
        SettingsPage.PROFILE -> ProfilePage(model, back)
        SettingsPage.INVITE -> InvitePage(model, back)
        SettingsPage.NOTIFICATIONS -> NotificationsPage(model, back)
        SettingsPage.APPEARANCE -> AppearancePage(model, back)
        SettingsPage.PHOTOS -> PhotosPage(model, back)
        SettingsPage.APP_LOCK -> model.appLock.collectAsState().value?.let { AppLockPage(it, back) }
        SettingsPage.BACKUP -> model.backup.collectAsState().value?.let { BackupPage(it, back) }
        SettingsPage.PHRASE -> model.phrase.collectAsState().value?.let { RecoveryPhrasePage(it, back) }
        SettingsPage.NETWORK -> NetworkPage(model, back)
        SettingsPage.ABOUT -> AboutPage(model, back)
    }
}

fun themeLabel(mode: Int): StringResource = when (mode) {
    1 -> Res.string.appearance_light
    2 -> Res.string.appearance_dark
    else -> Res.string.appearance_system
}

fun languageLabel(l: Language): StringResource = when (l) {
    Language.SYSTEM -> Res.string.language_system
    Language.RU -> Res.string.language_ru
    Language.EN -> Res.string.language_en
}

fun connectionLabel(state: ConnectionState): StringResource = when (state) {
    is ConnectionState.Online -> Res.string.settings_online
    ConnectionState.Connecting -> Res.string.settings_connecting
    else -> Res.string.settings_offline
}

/** «Код аккаунта» (D111): the user id as 32 hex digits in 8 groups of 4. */
fun accountCode(userId: ByteArray): String = userId.joinToString("") { "%02x".format(it) }.chunked(4).joinToString(" ")

/** The phone's one plain list of rows (no section headers), «Звонки…» and «Запрет скриншотов» left out (no calls, no FLAG_SECURE). */
@Composable
private fun SettingsRoot(model: SettingsModel, onBack: () -> Unit) {
    val me by model.me.collectAsState()
    val theme by model.themeMode.collectAsState()
    val lockOn by model.lockOn.collectAsState()
    val listed by model.listed.collectAsState()
    val connection by model.connection.collectAsState()
    val autostart by model.autostart.collectAsState()
    SettingsPageFrame(stringResource(Res.string.settings_title), onBack, "settings_root") {
        me?.let { m ->
            Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).clickable { model.open(SettingsPage.PROFILE) }.testTag("settings_profile")
                .padding(horizontal = Dimens.screenGutter, vertical = Dimens.s8), verticalAlignment = Alignment.CenterVertically) {
                Avatar(m.displayName, m.userId, Dimens.avatarList)
                Spacer(Modifier.width(Dimens.s16))
                Column(Modifier.weight(1f)) {
                    Text(m.displayName, style = MaterialTheme.typography.titleMedium)
                    Text("@${m.username}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        SettingsRow(stringResource(Res.string.settings_invite), icon = Icons.Outlined.PersonAdd, tag = "settings_invite") { model.open(SettingsPage.INVITE) }
        SettingsRow(stringResource(Res.string.settings_notifications), icon = Icons.Outlined.Notifications, tag = "settings_notifications") {
            model.open(SettingsPage.NOTIFICATIONS)
        }
        SettingsRow(stringResource(Res.string.settings_appearance), subtitle = stringResource(themeLabel(theme)), icon = Icons.Outlined.Palette,
            tag = "settings_appearance") { model.open(SettingsPage.APPEARANCE) }
        SettingsRow(stringResource(Res.string.settings_photos), icon = Icons.Outlined.PhotoLibrary, tag = "settings_photos") { model.open(SettingsPage.PHOTOS) }
        SettingsRow(stringResource(Res.string.settings_app_lock),
            subtitle = stringResource(if (lockOn) Res.string.settings_app_lock_on else Res.string.settings_app_lock_off),
            icon = Icons.Outlined.Lock, tag = "settings_app_lock") { model.open(SettingsPage.APP_LOCK) }
        SwitchRow(stringResource(Res.string.settings_catalog_listed), stringResource(Res.string.settings_catalog_listed_sub), listed,
            model::setListed, icon = Icons.Outlined.TravelExplore, tag = "settings_listed")
        SwitchRow(stringResource(Res.string.settings_autostart),
            stringResource(if (model.autostartAvailable) Res.string.settings_autostart_sub else Res.string.settings_autostart_unavailable),
            autostart, model::setAutostart, icon = Icons.Outlined.PowerSettingsNew, tag = "settings_autostart", enabled = model.autostartAvailable)
        SettingsRow(stringResource(Res.string.settings_backup), icon = Icons.Outlined.CloudDone, tag = "settings_backup") { model.open(SettingsPage.BACKUP) }
        SettingsRow(stringResource(Res.string.settings_phrase), icon = Icons.Outlined.Key, tag = "settings_phrase") { model.open(SettingsPage.PHRASE) }
        SettingsRow(stringResource(connectionLabel(connection)), subtitle = connectionSubtitle(connection),
            icon = if (connection is ConnectionState.Online) Icons.Outlined.Wifi else Icons.Outlined.WifiOff, tag = "settings_network") {
            model.open(SettingsPage.NETWORK)
        }
        SettingsRow(stringResource(Res.string.settings_about), icon = Icons.Outlined.Info, tag = "settings_about") { model.open(SettingsPage.ABOUT) }
        Text(stringResource(Res.string.about_app, model.version) + " (${model.engineCommit})", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.screenGutter, vertical = Dimens.s24))
    }
}

@Composable
private fun CopyButton(text: String, label: String = stringResource(Res.string.settings_copy), tag: String = "copy") {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(2_000); copied = false } }
    TextButton(onClick = { clipboard.setText(AnnotatedString(text)); copied = true }, modifier = Modifier.testTag(tag)) {
        Text(if (copied) stringResource(Res.string.settings_copied) else label)
    }
}

/**
 * The profile page. D162: «Выбрать фото» (the system's file dialog, images only) opens the round 1:1 [PhotoEditor], whose
 * «Готово» saves my photo; «Удалить фото» (only with a photo) asks first; a click on the big avatar opens the
 * [AvatarViewer] when a photo is set. No «Сделать фото»: the desktop has no camera.
 */
@Composable
private fun ProfilePage(model: SettingsModel, onBack: () -> Unit) {
    val me by model.me.collectAsState()
    val pending by model.profilePending.collectAsState()
    val error by model.nameError.collectAsState()
    val saved by model.nameSaved.collectAsState()
    val photo by model.photo.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val savedText = stringResource(Res.string.profile_photo_saved)
    val failedText = stringResource(Res.string.profile_photo_failed)
    LaunchedEffect(model) { model.photoResults.collect { snackbar.showSnackbar(if (it == PhotoResult.Saved) savedText else failedText) } }
    var editing by remember { mutableStateOf<EditingPhoto?>(null) }
    var confirmRemove by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val locked = LocalLocked.current
    val chooseTitle = stringResource(Res.string.profile_photo_choose)
    fun choose() {
        val file = pickUnlessLocked({ model.choosePhoto(chooseTitle) }, locked) ?: return
        scope.launch {
            val decoded = withContext(Dispatchers.IO) { PhotoDecoder.decodeOriented(file) }
            if (decoded == null) model.photoUnreadable() else editing = EditingPhoto(file, decoded, decoded.image.toComposeImageBitmap())
        }
    }
    Box(Modifier.fillMaxSize()) {
        SettingsPageFrame(stringResource(Res.string.profile_title), onBack, "settings_profile_page") {
            val m = me ?: return@SettingsPageFrame
            var name by remember(m.userId.contentHashCode()) { mutableStateOf(m.displayName) }
            Column(Modifier.fillMaxWidth().padding(top = Dimens.s24), horizontalAlignment = Alignment.CenterHorizontally) {
                val cd = stringResource(Res.string.profile_photo_cd)
                Box(Modifier.clip(CircleShape).testTag("profile_avatar")
                    .let { if (photo != null) it.clickable(onClickLabel = cd) { viewing = true } else it }) {
                    Avatar(m.displayName, m.userId, Dimens.avatarProfile)
                }
                Row(Modifier.padding(top = Dimens.s8), horizontalArrangement = Arrangement.spacedBy(Dimens.s8)) {
                    TextButton(onClick = ::choose, modifier = Modifier.heightIn(min = Dimens.minTouch).testTag("profile_photo_choose")) {
                        Text(chooseTitle)
                    }
                    if (photo != null) TextButton(onClick = { confirmRemove = true },
                        modifier = Modifier.heightIn(min = Dimens.minTouch).testTag("profile_photo_remove")) {
                        Text(stringResource(Res.string.profile_photo_remove), color = MaterialTheme.colorScheme.error)
                    }
                }
                Spacer(Modifier.height(Dimens.s4))
                Text(m.displayName, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Text("@${m.username}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (pending) Text(stringResource(Res.string.profile_pending), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = Dimens.screenGutter, vertical = Dimens.s8))
            }
            PageBody {
                OutlinedTextField(name, { name = it; model.clearNameError() }, singleLine = true,
                    label = { Text(stringResource(Res.string.profile_name)) },
                    isError = error != null,
                    supportingText = {
                        Text(stringResource(when (error) {
                            ProfileError.Empty -> Res.string.profile_name_empty
                            ProfileError.TooLong -> Res.string.profile_name_too_long
                            null -> if (saved) Res.string.profile_name_saved else Res.string.profile_name_hint
                        }))
                    },
                    modifier = Modifier.fillMaxWidth().testTag("profile_name"))
                PrimaryButton(stringResource(Res.string.profile_name_save), { model.saveName(name) },
                    enabled = name.trim() != m.displayName, modifier = Modifier.testTag("profile_save"))
            }
            SettingsRow(stringResource(Res.string.profile_username), subtitle = "@${m.username} · ${stringResource(Res.string.profile_username_fixed)}")
            val code = accountCode(m.userId)
            Row(Modifier.fillMaxWidth().padding(end = Dimens.s8), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(horizontal = Dimens.screenGutter, vertical = Dimens.s8)) {
                    Text(stringResource(Res.string.profile_account_code), style = MaterialTheme.typography.titleMedium)
                    SelectionContainer { Text(code, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Text(stringResource(Res.string.profile_account_code_hint), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                CopyButton(code.replace(" ", ""), tag = "copy_account_code")
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = Dimens.s24))
    }
    editing?.let { e ->
        PhotoEditor(e.bitmap, e.photo.fullWidth, e.photo.fullHeight, PhotoEdit(), fixedRatio = 1f, round = true,
            onCancel = { editing = null }, onDone = { edit -> editing = null; model.savePhoto(e.file, edit) })
    }
    if (confirmRemove) AlertDialog(
        onDismissRequest = { confirmRemove = false },
        containerColor = MaterialTheme.colorScheme.surface,
        text = { Text(stringResource(Res.string.profile_photo_remove_q)) },
        confirmButton = {
            TextButton(onClick = { confirmRemove = false; model.removePhoto() }, modifier = Modifier.testTag("profile_photo_remove_ok")) {
                Text(stringResource(Res.string.profile_photo_remove))
            }
        },
        dismissButton = {
            TextButton(onClick = { confirmRemove = false }, modifier = Modifier.testTag("profile_photo_remove_cancel")) {
                Text(stringResource(Res.string.conv_cancel))
            }
        },
    )
    if (viewing) AvatarViewer(load = { model.photo.value }, onClose = { viewing = false })
}

/** D162: the chosen photo open in the round editor: the file, its oriented decode and the same picture for Compose. */
private class EditingPhoto(val file: File, val photo: OrientedPhoto, val bitmap: ImageBitmap)

@Composable
private fun InvitePage(model: SettingsModel, onBack: () -> Unit) {
    val invite by model.invite.collectAsState()
    SettingsPageFrame(stringResource(Res.string.invite_title), onBack, "settings_invite_page") {
        PageBody {
            when (val i = invite) {
                InviteUi.Creating -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(Dimens.s16))
                    Text(stringResource(Res.string.invite_creating), style = MaterialTheme.typography.bodyLarge)
                }
                is InviteUi.Ready -> {
                    Text(stringResource(Res.string.invite_text), style = MaterialTheme.typography.bodyLarge)
                    SelectionContainer {
                        Text(i.link, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("invite_link"))
                    }
                    Text(stringResource(Res.string.invite_validity), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // a full-width button like the other pages' main action (a TextButton sat indented off the text column)
                    val clipboard = LocalClipboardManager.current
                    var copied by remember { mutableStateOf(false) }
                    LaunchedEffect(copied) { if (copied) { delay(2_000); copied = false } }
                    PrimaryButton(stringResource(if (copied) Res.string.settings_copied else Res.string.invite_copy),
                        { clipboard.setText(AnnotatedString(i.link)); copied = true }, modifier = Modifier.testTag("invite_copy"))
                }
                is InviteUi.Failed -> {
                    Text(stringResource(if (i.noRights) Res.string.invite_no_rights else Res.string.invite_error),
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
                    if (!i.noRights) SecondaryButton(stringResource(Res.string.invite_retry), model::createInvite)
                }
            }
        }
    }
}

@Composable
private fun NotificationsPage(model: SettingsModel, onBack: () -> Unit) {
    val on by model.notificationsOn.collectAsState()
    val preview by model.preview.collectAsState()
    SettingsPageFrame(stringResource(Res.string.settings_notifications), onBack, "settings_notifications_page") {
        SwitchRow(stringResource(Res.string.notif_show), null, on, model::setNotificationsOn, tag = "notif_show")
        Section(stringResource(Res.string.notif_preview))
        RadioRow(stringResource(Res.string.notif_preview_full), preview == NotificationPreview.FULL,
            { model.setPreview(NotificationPreview.FULL) }, tag = "notif_full")
        RadioRow(stringResource(Res.string.notif_preview_hidden), preview == NotificationPreview.HIDDEN,
            { model.setPreview(NotificationPreview.HIDDEN) }, tag = "notif_hidden")
        Text(stringResource(Res.string.notif_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Dimens.screenGutter, vertical = Dimens.s16))
    }
}

@Composable
private fun AppearancePage(model: SettingsModel, onBack: () -> Unit) {
    val mode by model.themeMode.collectAsState()
    val language by model.language.collectAsState()
    SettingsPageFrame(stringResource(Res.string.settings_appearance), onBack, "settings_appearance_page") {
        Section(stringResource(Res.string.appearance_theme))
        (0..2).forEach { m -> RadioRow(stringResource(themeLabel(m)), (if (mode in 0..2) mode else 0) == m, { model.setThemeMode(m) }, tag = "theme_$m") }
        Section(stringResource(Res.string.appearance_language))
        Language.entries.forEach { l -> RadioRow(stringResource(languageLabel(l)), language == l, { model.setLanguage(l) }, tag = "language_${l.name}") }
    }
}

@Composable
private fun PhotosPage(model: SettingsModel, onBack: () -> Unit) {
    val auto by model.photoAuto.collectAsState()
    val sizes by model.sizes.collectAsState()
    SettingsPageFrame(stringResource(Res.string.settings_photos), onBack, "settings_photos_page") {
        Section(stringResource(Res.string.photos_auto))
        RadioRow(stringResource(Res.string.photos_auto_on), auto, { model.setPhotoAuto(true) }, tag = "photos_auto_on")
        RadioRow(stringResource(Res.string.photos_auto_manual), !auto, { model.setPhotoAuto(false) }, tag = "photos_auto_manual")
        Section(stringResource(Res.string.photos_cache))
        Row(Modifier.fillMaxWidth().padding(start = Dimens.screenGutter, end = Dimens.s8), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(sizes?.first?.let(FileNames::humanSize) ?: "…", style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("cache_size"))
                Text(stringResource(Res.string.photos_cache_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = model::clearCache, modifier = Modifier.testTag("cache_clear")) { Text(stringResource(Res.string.photos_cache_clear)) }
        }
        Section(stringResource(Res.string.photos_stored))
        Text(sizes?.second?.let(FileNames::humanSize) ?: "…", style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = Dimens.screenGutter, vertical = Dimens.s8))
    }
}

private val hm = DateTimeFormatter.ofPattern("HH:mm")
private val dayHm = DateTimeFormatter.ofPattern("dd.MM HH:mm")

/** «HH:mm» today, «dd.MM HH:mm» on another day (the phone's TimeText). */
fun shortTime(ms: Long, nowMs: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
    val t = Instant.ofEpochMilli(ms).atZone(zone)
    return if (t.toLocalDate() == Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()) hm.format(t) else dayHm.format(t)
}

fun dateTime(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(Locale.getDefault())
        .format(Instant.ofEpochMilli(ms).atZone(zone))

@Composable
private fun NetworkPage(model: SettingsModel, onBack: () -> Unit) {
    val net by model.network.collectAsState()
    val connection by model.connection.collectAsState()
    LaunchedEffect(connection) { model.loadNetwork() }
    SettingsPageFrame(stringResource(Res.string.network_title), onBack, "settings_network_page") {
        net?.code?.takeIf { it.isNotEmpty() }?.let { SettingsRow(stringResource(Res.string.network_code), subtitle = it) }
        Section(stringResource(Res.string.network_now))
        SettingsRow(when (val c = connection) {
            is ConnectionState.Online -> stringResource(Res.string.network_online, c.nodeLabel, c.url.substringBefore("://").uppercase())
            ConnectionState.Connecting -> stringResource(Res.string.network_connecting)
            else -> stringResource(Res.string.network_offline)
        }, icon = if (connection is ConnectionState.Online) Icons.Outlined.Wifi else Icons.Outlined.WifiOff)
        val nodes = net?.nodes.orEmpty()
        if (nodes.isNotEmpty()) Section(stringResource(Res.string.network_nodes))
        nodes.forEachIndexed { i, n ->
            if (i > 0) HorizontalDivider(Modifier.padding(horizontal = Dimens.screenGutter), color = MaterialTheme.colorScheme.outlineVariant)
            NodeBlock(n)
        }
    }
}

@Composable
private fun NodeBlock(n: NodeRow) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Dimens.screenGutter, vertical = Dimens.s8)) {
        Text(n.label, style = MaterialTheme.typography.titleMedium)
        n.version?.let { Text(stringResource(Res.string.network_node_version, it), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant) }
        n.endpoints.forEach { e ->
            val parts = buildList {
                add(e.name)
                if (e.neverTried) add(stringResource(Res.string.network_never))
                e.lastSuccessMs?.let { add(stringResource(Res.string.network_last_ok, shortTime(it))) }
                e.lastFailureMs?.let { add(stringResource(Res.string.network_last_fail, shortTime(it))) }
                e.rttMs?.let { add(stringResource(Res.string.network_rtt, it.toInt())) }
                if (e.failures > 0) add(stringResource(Res.string.network_failures, e.failures))
            }
            Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AboutPage(model: SettingsModel, onBack: () -> Unit) {
    val net by model.network.collectAsState()
    SettingsPageFrame(stringResource(Res.string.settings_about), onBack, "settings_about_page") {
        PageBody {
            Text(stringResource(Res.string.about_app, model.version), style = MaterialTheme.typography.titleLarge, modifier = Modifier.testTag("about_app"))
            SelectionContainer {
                Text(stringResource(Res.string.about_engine, model.engineCommit), style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.testTag("about_engine"))
            }
            net?.code?.takeIf { it.isNotEmpty() }?.let {
                Text(stringResource(Res.string.network_code) + ": " + it, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
