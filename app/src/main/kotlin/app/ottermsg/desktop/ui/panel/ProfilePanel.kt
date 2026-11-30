package app.ottermsg.desktop.ui.panel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.main.Avatar
import app.ottermsg.desktop.ui.main.AvatarViewer
import app.ottermsg.desktop.ui.main.LocalAvatarPhotos
import app.ottermsg.desktop.ui.main.hex
import app.ottermsg.desktop.ui.main.PhotoImages
import app.ottermsg.desktop.ui.theme.Dimens
import org.jetbrains.compose.resources.stringResource

val PROFILE_AVATAR = 88.dp

/**
 * D149 «Профиль» of a 1:1 chat (mockup 3): avatar, name, @username, «Без звука», the attachments card and a row per kind
 * with its count. No «Позвонить»: calls are not supported on the desktop. D162: a click on the contact's photo opens the
 * [AvatarViewer].
 */
@Composable
fun ProfilePanel(model: PanelModel, images: PhotoImages) {
    val ui by model.profile.collectAsState()
    val c by model.counts.collectAsState()
    val previews by model.previews.collectAsState()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Dimens.screenGutter, vertical = Dimens.s16),
        verticalArrangement = Arrangement.spacedBy(Dimens.s16)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Dimens.s4)) {
            val name = if (ui.isNews) stringResource(Res.string.news_title) else ui.name
            // D162: a click on the contact's photo shows it full-window
            val photos = LocalAvatarPhotos.current
            val hasPhoto = !ui.isNews && photos.small(ui.seed) != null
            // keyed on the contact: switching chats with the viewer open must not open it on the next one
            var viewing by remember(ui.seed.hex()) { mutableStateOf(false) }
            Box(Modifier.clip(CircleShape).testTag("panel_avatar")
                .let { if (hasPhoto) it.clickable(onClickLabel = stringResource(Res.string.profile_photo_cd)) { viewing = true } else it }) {
                Avatar(name, ui.seed, PROFILE_AVATAR, news = ui.isNews)
            }
            if (viewing) AvatarViewer(load = { photos.full(ui.seed) }, onClose = { viewing = false })
            Spacer(Modifier.height(Dimens.s4))
            Text(name, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() }.testTag("profile_name"))
            if (ui.username.isNotEmpty()) Text("@" + ui.username, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("profile_username"))
        }
        if (ui.loaded) MuteTile(ui.muted, model::toggleMute, Modifier.fillMaxWidth())
        if (c.total > 0) MediaCard(c.total, previews, images, onClick = { model.openMedia(MediaTab.PHOTOS) })
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(Dimens.cardRadius), color = MaterialTheme.colorScheme.surface) {
            if (c.total == 0) {
                Text(stringResource(Res.string.profile_no_media), style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(Dimens.s16).testTag("profile_no_media"))
            } else Column {
                val rows = listOf(
                    Triple(MediaTab.PHOTOS, c.photos, Icons.Outlined.Image to Res.string.media_tab_photos),
                    Triple(MediaTab.FILES, c.files, Icons.Outlined.Description to Res.string.media_tab_files),
                    Triple(MediaTab.LINKS, c.links, Icons.Outlined.Link to Res.string.media_tab_links),
                    Triple(MediaTab.PLACES, c.places, Icons.Outlined.Place to Res.string.media_tab_places),
                ).filter { it.second > 0 }
                rows.forEachIndexed { i, (tab, n, look) ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 56.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    CountRow(look.first, stringResource(look.second), n, "count_${tab.name.lowercase()}") { model.openMedia(tab) }
                }
            }
        }
    }
}
