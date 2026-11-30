package app.ottermsg.desktop.ui.panel

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.ottermsg.core.data.media.FileKind
import app.ottermsg.core.data.media.FileNames
import app.ottermsg.core.data.media.FileState
import app.ottermsg.core.data.media.FileUi
import app.ottermsg.core.data.media.MediaItem
import app.ottermsg.desktop.platform.Browser
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.main.ConversationModel
import app.ottermsg.desktop.ui.main.EmptyState
import app.ottermsg.desktop.ui.main.FileAction
import app.ottermsg.desktop.ui.main.PhotoImages
import app.ottermsg.desktop.ui.main.thumbSoftened
import app.ottermsg.desktop.ui.main.PhotoViewer
import app.ottermsg.desktop.ui.main.RiskyFileDialog
import app.ottermsg.desktop.ui.main.fileAction
import app.ottermsg.desktop.ui.main.fileKindIcon
import app.ottermsg.desktop.ui.theme.Dimens
import app.ottermsg.desktop.ui.theme.OtterTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private val MediaTab.label: StringResource get() = when (this) {
    MediaTab.PHOTOS -> Res.string.media_tab_photos
    MediaTab.FILES -> Res.string.media_tab_files
    MediaTab.LINKS -> Res.string.media_tab_links
    MediaTab.PLACES -> Res.string.media_tab_places
}

/**
 * D149 «Вложения» (mockups 4–6): Фото · Файлы · Ссылки · Места. Photos open in the viewer, files as their bubble does
 * (a risky received one asks first), links in the browser (http/https only); every item has «Показать в чате».
 */
@Composable
fun SharedMediaTabs(model: PanelModel, conv: ConversationModel, images: PhotoImages, tab: MediaTab, onShowInChat: (Long) -> Unit) {
    val shared = model.shared
    val photos by shared.photos.collectAsState()
    val files by shared.files.collectAsState()
    val query by shared.query.collectAsState()
    val links by shared.links.collectAsState()
    val places by shared.places.collectAsState()
    var viewer by remember { mutableStateOf<Long?>(null) }
    var risky by remember { mutableStateOf<Pair<Long, String>?>(null) }
    val you = stringResource(Res.string.media_you)
    val scope = rememberCoroutineScope()

    /** The bubble's click: open (a risky received file asks first), download, cancel or retry. */
    fun tapFile(id: Long, f: FileUi?, outgoing: Boolean, sender: String?) {
        when (fileAction(f)) {
            FileAction.Open -> if (f != null && !outgoing && app.ottermsg.desktop.files.RiskyTypes.risky(f.name)) risky = id to (sender ?: you)
                else conv.openFile(id)
            FileAction.Download -> conv.downloadFile(id)
            FileAction.Cancel -> conv.cancelFile(id)
            FileAction.Retry -> if (outgoing) conv.retry(id) else conv.downloadFile(id)
            FileAction.None -> {}
        }
    }

    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tab.ordinal, containerColor = MaterialTheme.colorScheme.background) {
            for (t in MediaTab.entries) {
                Tab(selected = tab == t, onClick = { model.selectTab(t) }, modifier = Modifier.testTag("tab_${t.name.lowercase()}"),
                    text = { Text(stringResource(t.label), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    selectedContentColor = MaterialTheme.colorScheme.primary, unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        when (tab) {
            MediaTab.PHOTOS -> PhotosTab(photos, images) { c ->
                if (c.item.kind == MediaItem.Kind.PHOTO) when (c.state) {
                    FileState.READY -> viewer = c.item.localId
                    FileState.REMOTE -> conv.downloadPhoto(c.item.localId)
                    FileState.FAILED -> if (c.item.outgoing) conv.retry(c.item.localId) else conv.downloadPhoto(c.item.localId)
                    else -> {}
                } else tapFile(c.item.localId, c.file, c.item.outgoing, c.sender)
            }
            MediaTab.FILES -> FilesTab(files, query, shared::onQuery, onShowInChat) { r -> tapFile(r.item.localId, r.file, r.item.outgoing, r.sender) }
            MediaTab.LINKS -> RowsTab(links, Res.string.media_empty_links, "media_links", key = { i, r -> "l${r.item.localId}:$i" }) { r ->
                LinkRowView(r, onShowInChat) {
                    val url = r.item.url
                    if (url != null && Browser.browsable(url) != null) scope.launch { withContext(Dispatchers.IO) { Browser.open(url) } }
                    else onShowInChat(r.item.localId)
                }
            }
            MediaTab.PLACES -> RowsTab(places, Res.string.media_empty_places, "media_places", key = { _, r -> r.item.localId }) { r ->
                PlaceRowView(r) { onShowInChat(r.item.localId) }
            }
        }
    }
    viewer?.let { id ->
        PhotoViewer(id, images, onSave = { conv.savePhoto(id) }, onClose = { viewer = null },
            onShowInChat = { viewer = null; onShowInChat(id) })
    }
    risky?.let { (id, sender) -> RiskyFileDialog(sender, onOpen = { risky = null; conv.openFile(id) }, onCancel = { risky = null }) }
}

@Composable
private fun MonthHeader(title: String) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(start = Dimens.screenGutter, end = Dimens.screenGutter, top = Dimens.s16, bottom = Dimens.s8)
            .semantics { heading() })
}

@Composable
private fun Empty(text: StringResource, tag: String) =
    Box(Modifier.fillMaxSize().testTag(tag)) { EmptyState(stringResource(text), "") }

private val TILE_GAP = 2.dp
private const val SCRIM = 0.45f

/** 3 columns with full-width month headers (mockup 4). */
@Composable
private fun PhotosTab(sections: List<Section<PhotoCell>>?, images: PhotoImages, onTap: (PhotoCell) -> Unit) {
    if (sections == null) return
    if (sections.isEmpty()) { Empty(Res.string.media_empty_photos, "media_empty"); return }
    LazyVerticalGrid(GridCells.Fixed(3), modifier = Modifier.fillMaxSize().testTag("media_photos"),
        horizontalArrangement = Arrangement.spacedBy(TILE_GAP), verticalArrangement = Arrangement.spacedBy(TILE_GAP),
        contentPadding = PaddingValues(bottom = Dimens.s16)) {
        for (s in sections) {
            item(key = "h" + s.title, span = { GridItemSpan(maxLineSpan) }, contentType = "header") { MonthHeader(s.title) }
            items(s.items, key = { it.item.localId }, contentType = { "tile" }) { c -> PhotoTile(c, images) { onTap(c) } }
        }
    }
}

@Composable
private fun PhotoTile(c: PhotoCell, images: PhotoImages, onClick: () -> Unit) {
    val compressed = c.item.kind == MediaItem.Kind.PHOTO
    val picture by produceState<Pair<ImageBitmap, Boolean>?>(null, c.item.localId, c.state, c.thumb) {
        val full = if (c.state != FileState.READY) null else if (compressed) images.photo(c.item.localId, TILE_PX)
            else images.original(c.item.localId, TILE_PX)
        value = full?.let { it to true } ?: images.thumb(c.item.localId, c.thumb)?.let { it to false }
    }
    val image = picture?.first
    val scrim = Color.Black.copy(alpha = SCRIM)
    val label = listOf(stringResource(Res.string.media_photo), c.date, c.sender ?: stringResource(Res.string.media_you)).joinToString(", ")
    Box(Modifier.aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant).testTag("media_photo_${c.item.localId}")
        .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }) {
        image?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().thumbSoftened(picture?.second == false)) }
            ?: Icon(Icons.Outlined.Image, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.Center))
        if (!compressed) Text(stringResource(Res.string.media_original), style = MaterialTheme.typography.bodySmall, color = Color.White,
            modifier = Modifier.align(Alignment.TopStart).padding(Dimens.s4).background(scrim, RoundedCornerShape(Dimens.s4))
                .padding(horizontal = Dimens.s4, vertical = 1.dp))
        when (c.state) {
            FileState.REMOTE, FileState.FAILED -> Box(Modifier.align(Alignment.Center).size(40.dp).clip(CircleShape).background(scrim),
                contentAlignment = Alignment.Center) {
                Icon(if (c.state == FileState.REMOTE) Icons.Outlined.Download else Icons.Outlined.Refresh, tint = Color.White,
                    contentDescription = stringResource(if (c.state == FileState.REMOTE) Res.string.media_download else Res.string.media_retry))
            }
            FileState.MOVING -> Box(Modifier.align(Alignment.Center).size(40.dp).clip(CircleShape).background(scrim), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
            }
            FileState.NOT_IN_BACKUP -> Text(stringResource(Res.string.media_not_in_backup), style = MaterialTheme.typography.bodySmall,
                color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().background(scrim).padding(horizontal = Dimens.s4, vertical = 2.dp))
            else -> {}
        }
    }
}

/** «Поиск по названию» and the file rows (mockup 5). */
@Composable
private fun FilesTab(sections: List<Section<FileRow>>?, query: String, onQuery: (String) -> Unit, onShowInChat: (Long) -> Unit,
                     onTap: (FileRow) -> Unit) {
    if (sections == null) return
    if (sections.isEmpty() && query.isEmpty()) { Empty(Res.string.media_empty_files, "media_empty"); return }
    LazyColumn(Modifier.fillMaxSize().testTag("media_files"), contentPadding = PaddingValues(bottom = Dimens.s16)) {
        item(key = "search") {
            OutlinedTextField(query, onQuery, singleLine = true, placeholder = { Text(stringResource(Res.string.media_search)) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.screenGutter, vertical = Dimens.s8).testTag("media_search"))
        }
        if (sections.isEmpty()) item(key = "none") {
            Text(stringResource(Res.string.media_search_none), style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(Dimens.screenGutter).testTag("media_search_none"))
        }
        sections(sections, key = { _, r -> r.item.localId }) { r -> FileRowView(r, onShowInChat) { onTap(r) } }
    }
}

/** Month headers and rows; [key] gets the row's index in its section (a message may hold several links). */
private fun <T> LazyListScope.sections(sections: List<Section<T>>, key: (Int, T) -> Any, row: @Composable (T) -> Unit) {
    for (s in sections) {
        item(key = "h" + s.title, contentType = "header") { MonthHeader(s.title) }
        itemsIndexed(s.items, key = { i, r -> key(i, r) }, contentType = { _, _ -> "row" }) { _, r -> row(r) }
    }
}

@Composable
private fun <T> RowsTab(sections: List<Section<T>>?, empty: StringResource, tag: String, key: (Int, T) -> Any, row: @Composable (T) -> Unit) {
    if (sections == null) return
    if (sections.isEmpty()) { Empty(empty, "media_empty"); return }
    LazyColumn(Modifier.fillMaxSize().testTag(tag), contentPadding = PaddingValues(bottom = Dimens.s16)) { sections(sections, key, row) }
}

private val ROW_TILE = 44.dp

/** The leading square of a row: kind icon, amber for risky files. */
@Composable
private fun RowTile(icon: ImageVector, warning: Boolean = false) {
    val extra = OtterTheme.extraColors
    Box(Modifier.size(ROW_TILE).clip(RoundedCornerShape(Dimens.s12))
        .background(if (warning) extra.warningContainer else MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = if (warning) extra.warning else MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ListRow(onClick: () -> Unit, tag: String, leading: @Composable () -> Unit, trailing: @Composable () -> Unit = {},
                    content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button, onClick = onClick)
        .padding(start = Dimens.screenGutter, end = Dimens.s4, top = Dimens.s8, bottom = Dimens.s8).testTag(tag),
        verticalAlignment = Alignment.CenterVertically) {
        leading()
        Spacer(Modifier.width(Dimens.s12))
        Column(Modifier.weight(1f)) { content() }
        Spacer(Modifier.width(Dimens.s4))
        trailing()
    }
}

@Composable
private fun ShowInChat(localId: Long, onShowInChat: (Long) -> Unit) {
    IconButton(onClick = { onShowInChat(localId) }, modifier = Modifier.testTag("show_in_chat_$localId")) {
        Icon(Icons.AutoMirrored.Outlined.Chat, contentDescription = stringResource(Res.string.media_show_in_chat),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Meta(text: String, maxLines: Int = 1) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = maxLines,
        overflow = TextOverflow.Ellipsis)

@Composable
private fun FileRowView(r: FileRow, onShowInChat: (Long) -> Unit, onClick: () -> Unit) {
    val f = r.file
    val sender = r.sender ?: stringResource(Res.string.media_you)
    ListRow(onClick, "media_file_${r.item.localId}",
        leading = { RowTile(if (r.risky) Icons.Outlined.WarningAmber else fileKindIcon(f?.kind ?: FileKind.OTHER), warning = r.risky) },
        trailing = { FileTrailing(f?.state, f?.progress ?: 0f); ShowInChat(r.item.localId, onShowInChat) }) {
        Text(f?.name.orEmpty(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis)
        Meta(stringResource(Res.string.media_file_meta, FileNames.humanSize(f?.size ?: 0), r.date, sender), maxLines = 2)
        if (r.risky) Text(stringResource(Res.string.media_risky_line), style = MaterialTheme.typography.bodySmall,
            color = OtterTheme.extraColors.warning, modifier = Modifier.testTag("risky_line_${r.item.localId}"))
        if (f?.quota == true) Text(stringResource(Res.string.file_quota), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error)
    }
}

/** Download mark / «35 %» / ✓ / «Недоступен» (mockup 5). */
@Composable
private fun FileTrailing(state: FileState?, progress: Float) {
    val cs = MaterialTheme.colorScheme
    when (state) {
        FileState.REMOTE -> Icon(Icons.Outlined.Download, contentDescription = stringResource(Res.string.media_download), tint = cs.primary)
        FileState.MOVING -> Text("${(progress.coerceIn(0f, 1f) * 100).toInt()} %", style = MaterialTheme.typography.labelLarge, color = cs.primary)
        FileState.READY -> Icon(Icons.Outlined.Check, contentDescription = stringResource(Res.string.media_downloaded), tint = cs.primary)
        FileState.FAILED -> Icon(Icons.Outlined.Refresh, contentDescription = stringResource(Res.string.media_retry), tint = cs.primary)
        FileState.GONE, FileState.NOT_IN_BACKUP, FileState.INVALID ->
            Text(stringResource(Res.string.media_unavailable), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        null -> {}
    }
}

/** Domain, the link, «snippet» and «sender · date»; nothing is fetched (mockup 6). */
@Composable
private fun LinkRowView(r: LinkRow, onShowInChat: (Long) -> Unit, onClick: () -> Unit) {
    val sender = r.sender ?: stringResource(Res.string.media_you)
    ListRow(onClick, "media_link_${r.item.localId}", leading = { RowTile(if (r.item.url != null) Icons.Outlined.Link else Icons.Outlined.AlternateEmail) },
        trailing = { ShowInChat(r.item.localId, onShowInChat) }) {
        Text(r.domain, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (r.item.url != null) Text(r.item.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        val snippet = r.item.snippet.trim()
        if (snippet.isNotEmpty() && snippet != r.item.text) Text(stringResource(Res.string.media_snippet, snippet),
            style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Meta(stringResource(Res.string.media_meta, sender, r.date))
    }
}

/** Coordinates, «sender · date» and the pin / live / ended label; a click shows the message in the chat (no map yet). */
@Composable
private fun PlaceRowView(r: PlaceRow, onClick: () -> Unit) {
    val sender = r.sender ?: stringResource(Res.string.media_you)
    val cs = MaterialTheme.colorScheme
    val live = r.status == PlaceStatus.LIVE
    ListRow(onClick, "media_place_${r.item.localId}", leading = { RowTile(Icons.Outlined.Place) },
        trailing = { ShowInChat(r.item.localId) { onClick() } }) {
        Text(r.coords, style = MaterialTheme.typography.titleMedium, maxLines = 1)
        Meta(stringResource(Res.string.media_meta, sender, r.date))
        Text(stringResource(when (r.status) {
            PlaceStatus.PIN -> Res.string.media_place_pin
            PlaceStatus.LIVE -> Res.string.media_place_live
            PlaceStatus.ENDED -> Res.string.media_place_ended
        }), style = MaterialTheme.typography.bodySmall, color = if (live) cs.onPrimaryContainer else cs.onSurfaceVariant,
            modifier = Modifier.padding(top = Dimens.s4).background(if (live) cs.primaryContainer else cs.surfaceVariant, RoundedCornerShape(Dimens.s8))
                .padding(horizontal = Dimens.s8, vertical = 2.dp))
    }
}
