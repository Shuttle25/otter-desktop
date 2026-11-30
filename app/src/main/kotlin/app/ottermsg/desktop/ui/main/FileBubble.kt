package app.ottermsg.desktop.ui.main

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import app.ottermsg.core.data.media.FileKind
import app.ottermsg.core.data.media.FileNames
import app.ottermsg.core.data.media.FileState
import app.ottermsg.core.data.media.FileUi
import app.ottermsg.desktop.files.RiskyTypes
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.theme.Dimens
import app.ottermsg.desktop.ui.theme.OtterTheme
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private val FILE_TILE = 44.dp
private val FILE_MIN_WIDTH = 240.dp
private val THUMB_BLUR = 8.dp

/** The sender's 64 px thumbnail stretched over a tile is blocky: blurred, it reads as a preview of what is coming. */
fun Modifier.thumbSoftened(thumb: Boolean): Modifier = if (thumb) blur(THUMB_BLUR) else this
/** Long edge of an original photo decoded for its bubble (the bubble is ≤ 400 dp; 2× for HiDPI). */
const val ORIGINAL_PX = 800

/** What the round button (and a click on the bubble) does for a file in its state. */
enum class FileAction { Download, Cancel, Retry, Open, None }

fun fileAction(f: FileUi?): FileAction = when (f?.state) {
    FileState.REMOTE -> FileAction.Download
    FileState.MOVING -> FileAction.Cancel
    FileState.FAILED -> FileAction.Retry
    FileState.READY -> FileAction.Open
    else -> FileAction.None
}

/** A line of text: a resource with its arguments, or (res = null) the first argument as is. */
data class TextLine(val res: StringResource?, val args: List<String> = emptyList())

/** «2,4 МБ · PDF» (no type for names without a short extension). */
fun sizeAndType(name: String, size: Long): TextLine {
    val ext = FileNames.extension(name).uppercase().takeIf { it.isNotEmpty() && it.length <= 5 }
    return if (ext == null) TextLine(null, listOf(FileNames.humanSize(size))) else TextLine(Res.string.file_size_type, listOf(FileNames.humanSize(size), ext))
}

/** «84 из 240 МБ»: the first unit is dropped when both are the same. */
fun movedOf(done: Long, total: Long): Pair<String, String> {
    val a = FileNames.humanSize(done); val b = FileNames.humanSize(total)
    return (if (a.substringAfterLast(' ') == b.substringAfterLast(' ')) a.substringBeforeLast(' ') else a) to b
}

/** «Не удалось отправить» / «Не удалось загрузить», or the node's quota reason (D147). */
fun failedText(f: FileUi): StringResource = when {
    f.quota -> Res.string.file_quota
    f.outgoing -> Res.string.file_send_failed
    else -> Res.string.file_failed
}

/** The phone's state line under the name; null when the name line already says it all (INVALID). */
fun fileStateLine(f: FileUi): TextLine? = when (f.state) {
    FileState.REMOTE, FileState.READY -> sizeAndType(f.name, f.size)
    FileState.MOVING -> {
        val (done, total) = movedOf((f.size * f.progress.coerceIn(0f, 1f).toDouble()).toLong(), f.size)
        TextLine(if (f.outgoing) Res.string.file_uploading else Res.string.file_downloading, listOf(done, total))
    }
    FileState.FAILED -> TextLine(failedText(f))
    FileState.GONE -> TextLine(Res.string.file_gone)
    FileState.NOT_IN_BACKUP -> TextLine(Res.string.file_not_in_backup)
    FileState.INVALID -> null
}

@Composable
fun text(l: TextLine): String = if (l.res == null) l.args.firstOrNull().orEmpty() else stringResource(l.res, *l.args.toTypedArray())

fun fileKindIcon(kind: FileKind): ImageVector = when (kind) {
    FileKind.PDF -> Icons.Outlined.PictureAsPdf
    FileKind.DOCUMENT -> Icons.Outlined.Description
    FileKind.TABLE -> Icons.Outlined.TableChart
    FileKind.ARCHIVE -> Icons.Outlined.Archive
    FileKind.AUDIO -> Icons.Outlined.AudioFile
    FileKind.VIDEO -> Icons.Outlined.VideoFile
    FileKind.IMAGE -> Icons.Outlined.Image
    FileKind.APP -> Icons.Outlined.WarningAmber
    FileKind.OTHER -> Icons.Outlined.InsertDriveFile
}

/** The round button's actions. */
class FileButtons(val onDownload: () -> Unit = {}, val onCancel: () -> Unit = {}, val onRetry: () -> Unit = {}, val onOpen: () -> Unit = {})

/**
 * D147 on the desktop: the file part of a bubble — an original photo's small thumbnail with «без сжатия», then the
 * tile (a round button while there is something to do) with the name and the state line. [f] is null until its
 * parts are read (the row still shows).
 */
@Composable
fun FileContent(localId: Long, f: FileUi?, maxW: Dp, onContainer: Color, metaColor: Color, images: PhotoImages, buttons: FileButtons) {
    val original = f?.original == true
    val here = original && f?.state == FileState.READY
    val bytes = f?.takeIf { it.original }?.thumb
    // the photo itself once it is here (the thumbnail is only 64 px); the thumbnail, softened, until then
    val picture by produceState<Pair<ImageBitmap, Boolean>?>(null, localId, here, bytes?.contentHashCode()) {
        val full = if (here) images.original(localId, ORIGINAL_PX) else null
        value = full?.let { it to true } ?: images.thumb(localId, bytes)?.let { it to false }
    }
    Column(Modifier.testTag("file_$localId")) {
        picture?.let { (img, sharp) -> OriginalThumb(img, sharp, min(maxW, PhotoMaxWidth) - 8.dp) }
        Row(Modifier.widthIn(min = min(FILE_MIN_WIDTH, maxW)).padding(start = Dimens.s12, end = Dimens.s12, top = Dimens.s8),
            horizontalArrangement = Arrangement.spacedBy(Dimens.s12), verticalAlignment = Alignment.CenterVertically) {
            FileTile(localId, f, buttons)
            Column(Modifier.weight(1f, fill = false)) {
                val invalid = f == null || f.state == FileState.INVALID
                val title = when {
                    f == null -> ""
                    invalid -> stringResource(Res.string.file_invalid)
                    else -> f.name
                }
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = if (invalid) FontWeight.Normal else FontWeight.SemiBold,
                    color = onContainer, maxLines = if (invalid) 2 else 1,
                    overflow = if (invalid) TextOverflow.Ellipsis else TextOverflow.MiddleEllipsis)
                f?.let(::fileStateLine)?.let { Text(text(it), style = MaterialTheme.typography.bodySmall, color = metaColor, maxLines = 3) }
                if (f?.state == FileState.FAILED) {
                    Text(stringResource(Res.string.file_retry), style = MaterialTheme.typography.labelLarge,
                        color = if (f.outgoing) onContainer else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clip(RoundedCornerShape(Dimens.s4)).clickable(role = Role.Button, onClick = buttons.onRetry)
                            .padding(vertical = Dimens.s4))
                }
            }
        }
    }
}

/**
 * An original-quality photo sent as a file, with «без сжатия» (aspect 1:2 … 4:3 shown): the photo itself when [sharp],
 * else the sender's 64 px thumbnail, blurred so it reads as a preview rather than a broken picture.
 */
@Composable
private fun OriginalThumb(image: ImageBitmap, sharp: Boolean, width: Dp) {
    val ratio = if (image.width > 0 && image.height > 0) (image.height.toFloat() / image.width).coerceIn(0.5f, 1.33f) else 0.75f
    Box(Modifier.padding(4.dp).width(width).height(min(width * ratio, PhotoMaxHeight)).clip(RoundedCornerShape(PhotoRadius))
        .background(MaterialTheme.colorScheme.surfaceVariant).testTag(if (sharp) "original_photo" else "original_thumb")) {
        Image(image, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().thumbSoftened(!sharp))
        Text(stringResource(Res.string.file_original), style = MaterialTheme.typography.labelMedium, color = Color.White,
            modifier = Modifier.align(Alignment.BottomStart).padding(Dimens.s8)
                .background(Color.Black.copy(alpha = PHOTO_SCRIM_ALPHA), RoundedCornerShape(Dimens.s8))
                .padding(horizontal = Dimens.s8, vertical = 2.dp))
    }
}

@Composable
private fun FileTile(localId: Long, f: FileUi?, buttons: FileButtons) {
    val cs = MaterialTheme.colorScheme
    @Composable
    fun Round(tag: String, onClick: () -> Unit, content: @Composable () -> Unit) =
        Box(Modifier.size(FILE_TILE).clip(CircleShape).background(cs.primary).clickable(role = Role.Button, onClick = onClick)
            .testTag("${tag}_$localId"), contentAlignment = Alignment.Center) { content() }
    when (fileAction(f)) {
        FileAction.Download -> Round("file_download", buttons.onDownload) {
            Icon(Icons.Outlined.Download, contentDescription = stringResource(Res.string.file_download), tint = cs.onPrimary)
        }
        FileAction.Cancel -> Round("file_cancel", buttons.onCancel) {
            val p = f!!.progress.coerceIn(0f, 1f)
            if (p > 0f) CircularProgressIndicator(progress = { p }, color = cs.onPrimary, trackColor = Color.Transparent,
                strokeWidth = 3.dp, modifier = Modifier.size(FILE_TILE - 6.dp))
            else CircularProgressIndicator(color = cs.onPrimary, strokeWidth = 3.dp, modifier = Modifier.size(FILE_TILE - 6.dp))
            Icon(Icons.Outlined.Close, contentDescription = stringResource(Res.string.file_cancel), tint = cs.onPrimary, modifier = Modifier.size(20.dp))
        }
        FileAction.Retry -> Round("file_retry", buttons.onRetry) {
            Icon(Icons.Outlined.Refresh, contentDescription = stringResource(Res.string.file_retry), tint = cs.onPrimary)
        }
        FileAction.Open, FileAction.None -> {
            val extra = OtterTheme.extraColors
            val risky = f != null && RiskyTypes.risky(f.name)
            val bg = if (risky) extra.warningContainer else cs.surfaceVariant
            val ink = if (risky) extra.warning else cs.primary
            val open = fileAction(f) == FileAction.Open
            Box(Modifier.size(FILE_TILE).clip(RoundedCornerShape(Dimens.s12)).background(bg)
                .then(if (open) Modifier.clickable(role = Role.Button, onClick = buttons.onOpen) else Modifier)
                .testTag("file_tile_$localId"), contentAlignment = Alignment.Center) {
                Icon(if (risky) Icons.Outlined.WarningAmber else fileKindIcon(f?.kind ?: FileKind.OTHER),
                    contentDescription = if (open) stringResource(Res.string.file_open) else null, tint = ink)
            }
        }
    }
}
