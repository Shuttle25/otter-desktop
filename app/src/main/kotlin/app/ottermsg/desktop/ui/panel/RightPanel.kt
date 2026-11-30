package app.ottermsg.desktop.ui.panel

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.main.ConversationModel
import app.ottermsg.desktop.ui.main.PhotoImages
import app.ottermsg.desktop.ui.main.thumbSoftened
import app.ottermsg.desktop.ui.main.conversationTitle
import app.ottermsg.desktop.ui.theme.Dimens
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** The panel's photo pictures: the open conversation's (decoded once, shared with the bubbles). */
fun imagesOf(conv: ConversationModel): PhotoImages = object : PhotoImages {
    override suspend fun photo(localId: Long, maxPx: Int) = conv.photo(localId, maxPx)
    override fun corrupt(localId: Long) = conv.photoCorrupt(localId)
    override suspend fun thumb(localId: Long, bytes: ByteArray?) = conv.thumb(localId, bytes)
    override suspend fun original(localId: Long, maxPx: Int) = conv.original(localId, maxPx)
}

/** Edge of the decoded picture behind a grid tile or a preview. */
const val TILE_PX = 256

/**
 * D149: the right panel of the open chat — the profile or the group info, «Вложения» and (D161) «Закреплённые сообщения». [single]: the panel fills the
 * window instead of the conversation (a back arrow, no close button). «Показать в чате» goes through [onShowInChat].
 */
@Composable
fun RightPanel(conv: ConversationModel, model: PanelModel, single: Boolean, onClose: () -> Unit, onShowInChat: (Long) -> Unit) {
    val page by model.page.collectAsState()
    val profile by model.profile.collectAsState()
    val ui by conv.ui.collectAsState()
    val images = remember(conv) { imagesOf(conv) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(model) {
        model.muteEvents.collect { snackbar.showSnackbar(getString(if (it) Res.string.profile_muted_done else Res.string.profile_unmuted_done)) }
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testTag("panel")) {
        Column(Modifier.fillMaxSize()) {
            when (val p = page) {
                PanelPage.Info -> {
                    PanelHeader(stringResource(if (profile.isGroup) Res.string.panel_group_title else Res.string.panel_profile_title),
                        subtitle = null, onBack = if (single) onClose else null, onClose = if (single) null else onClose)
                    if (profile.isGroup) GroupPanel(model, images) else ProfilePanel(model, images)
                }
                is PanelPage.Media -> {
                    PanelHeader(stringResource(Res.string.panel_media_title), subtitle = conversationTitle(ui).ifEmpty { null },
                        onBack = { model.back() }, onClose = if (single) null else onClose)
                    SharedMediaTabs(model, conv, images, p.tab, onShowInChat)
                }
                PanelPage.Pins -> {
                    PanelHeader(stringResource(Res.string.pins_title), subtitle = conversationTitle(ui).ifEmpty { null },
                        onBack = { model.back() }, onClose = if (single) null else onClose)
                    PinnedList(ui.pins, ui.canSharePins, onOpen = onShowInChat, onUnpin = conv::unpin)
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(Dimens.s16))
    }
}

@Composable
fun PanelHeader(title: String, subtitle: String?, onBack: (() -> Unit)?, onClose: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().heightIn(min = Dimens.topBarHeight).padding(start = if (onBack != null) Dimens.s4 else Dimens.s16, end = Dimens.s4),
        verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onClick = onBack, modifier = Modifier.testTag("panel_back")) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(Res.string.ui_back))
        }
        Column(Modifier.weight(1f).padding(start = if (onBack != null) Dimens.s4 else 0.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() }.testTag("panel_title"))
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onClose != null) IconButton(onClick = onClose, modifier = Modifier.testTag("panel_close")) {
            Icon(Icons.Outlined.Close, contentDescription = stringResource(Res.string.main_panel_close))
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

/** «Без звука» / «Включить уведомления»: a tonal tile with the icon over the label (the phone's ActionTile). */
@Composable
fun MuteTile(muted: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val icon = if (muted) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff
    val label = stringResource(if (muted) Res.string.profile_unmute else Res.string.profile_mute)
    Surface(modifier.heightIn(min = 72.dp).testTag("panel_mute"), shape = RoundedCornerShape(Dimens.cardRadius), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.clickable(role = Role.Button, onClick = onToggle).padding(Dimens.s12),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Dimens.s4)) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
        }
    }
}

/** «Медиа, файлы и ссылки · N» with the 4 newest previews (the phone's MediaSummaryCard). */
@Composable
fun MediaCard(count: Int, previews: List<PreviewUi>, images: PhotoImages, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth().testTag("media_card"), shape = RoundedCornerShape(Dimens.cardRadius), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.clickable(role = Role.Button, onClick = onClick).padding(Dimens.s16), verticalArrangement = Arrangement.spacedBy(Dimens.s12)) {
            Row(Modifier.fillMaxWidth().heightIn(min = Dimens.icon), verticalAlignment = Alignment.CenterVertically) {
                Text("${stringResource(Res.string.profile_media_all)} · $count", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (previews.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(Dimens.s8)) {
                for (i in 0 until PanelModel.PREVIEWS) {
                    val p = previews.getOrNull(i)
                    if (p == null) Spacer(Modifier.weight(1f)) else PreviewTile(p, images, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun PreviewTile(p: PreviewUi, images: PhotoImages, modifier: Modifier) {
    val picture by produceState<Pair<ImageBitmap, Boolean>?>(null, p.localId, p.ready, p.thumb) {
        val full = if (!p.ready) null else if (p.original) images.original(p.localId, TILE_PX) else images.photo(p.localId, TILE_PX)
        value = full?.let { it to true } ?: images.thumb(p.localId, p.thumb)?.let { it to false }
    }
    val image = picture?.first
    Box(modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center) {
        image?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().thumbSoftened(picture?.second == false)) }
            ?: Icon(if (p.file) Icons.Outlined.Description else Icons.Outlined.Image, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** «Фото 12» row of the profile's card. */
@Composable
fun CountRow(icon: ImageVector, title: String, count: Int, tag: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = Dimens.s16)
        .testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(Dimens.s16))
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Text(count.toString(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(Dimens.s4))
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
