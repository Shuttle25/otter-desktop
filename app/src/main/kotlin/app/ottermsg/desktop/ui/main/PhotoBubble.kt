package app.ottermsg.desktop.ui.main

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.theme.Dimens
import org.jetbrains.compose.resources.stringResource

/** Photo pictures for the bubbles and the viewer: decoded off the UI thread, cached (composables never decrypt). */
interface PhotoImages {
    suspend fun photo(localId: Long, maxPx: Int): ImageBitmap?
    fun corrupt(localId: Long): Boolean
    suspend fun thumb(localId: Long, bytes: ByteArray?): ImageBitmap?
    /** An original photo sent as a file, decoded from the file itself once it is here (null before). */
    suspend fun original(localId: Long, maxPx: Int): ImageBitmap? = null
}

object NoPhotoImages : PhotoImages {
    override suspend fun photo(localId: Long, maxPx: Int): ImageBitmap? = null
    override fun corrupt(localId: Long) = false
    override suspend fun thumb(localId: Long, bytes: ByteArray?): ImageBitmap? = null
}

val PhotoMaxWidth = 400.dp
val PhotoMaxHeight = 320.dp
val PhotoRadius = 16.dp
const val PHOTO_SCRIM_ALPHA = 0.55f

/** Height of a photo shown [width] wide: aspect kept, at most [PhotoMaxHeight] (center-crop beyond that). */
fun photoHeight(p: PhotoUi?, width: Dp): Dp {
    if (p == null || p.width <= 0 || p.height <= 0) return min(width * 0.75f, PhotoMaxHeight)
    return min(width * (p.height.toFloat() / p.width), PhotoMaxHeight)
}

/**
 * The image part of a photo bubble (the phone's PhotoContent): the sender's thumbnail until the photo itself is
 * decoded, with honest states — progress, «Скачать», «Не удалось загрузить» + «Повторить», «Фото недоступно»,
 * «Нет в резервной копии», «Фото повреждено». A click on a shown photo opens the viewer.
 */
@Composable
fun PhotoContent(localId: Long, p: PhotoUi?, width: Dp, images: PhotoImages, onDownload: () -> Unit, onOpen: () -> Unit) {
    val maxPx = with(LocalDensity.current) { width.roundToPx() }.coerceAtLeast(64)
    var image by remember(localId) { mutableStateOf<ImageBitmap?>(null) }
    var full by remember(localId) { mutableStateOf(false) }
    var corrupt by remember(localId) { mutableStateOf(false) }
    val state = p?.state
    LaunchedEffect(localId, state, maxPx) {
        if (state == PhotoState.Ready || state == PhotoState.Uploading) {
            images.photo(localId, maxPx)?.let { image = it; full = true; corrupt = false; return@LaunchedEffect }
            corrupt = images.corrupt(localId)
        }
        if (!full) image = images.thumb(localId, p?.thumb)
    }
    val shown = full && state == PhotoState.Ready
    Box(Modifier.padding(4.dp).width(width).height(photoHeight(p, width)).clip(RoundedCornerShape(PhotoRadius))
        .background(MaterialTheme.colorScheme.surfaceVariant)
        .then(if (shown) Modifier.clickable(role = Role.Image, onClick = onOpen) else Modifier)
        .testTag("photo_$localId"), contentAlignment = Alignment.Center) {
        image?.let {
            Image(it, contentDescription = stringResource(Res.string.photo_label), contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().thumbSoftened(!full))
        }
        when (state) {
            PhotoState.Uploading, PhotoState.Downloading -> Box(Modifier.size(48.dp).clip(RoundedCornerShape(24.dp))
                .background(Color.Black.copy(alpha = PHOTO_SCRIM_ALPHA)), contentAlignment = Alignment.Center) {
                val progress = p.progress
                if (progress != null && progress > 0f) CircularProgressIndicator(progress = { progress }, color = Color.White, modifier = Modifier.size(32.dp))
                else CircularProgressIndicator(color = Color.White, modifier = Modifier.size(32.dp))
            }
            PhotoState.Remote -> FilledTonalButton(onClick = onDownload, colors = photoButtonColors(), modifier = Modifier.testTag("photo_download_$localId")) {
                Text(stringResource(Res.string.photo_download))
            }
            PhotoState.Failed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                PhotoLabel(stringResource(Res.string.photo_failed))
                FilledTonalButton(onClick = onDownload, colors = photoButtonColors(), modifier = Modifier.padding(top = Dimens.s8)) {
                    Text(stringResource(Res.string.conv_retry))
                }
            }
            PhotoState.Gone -> PhotoLabel(stringResource(Res.string.photo_gone))
            PhotoState.NotInBackup -> PhotoLabel(stringResource(Res.string.photo_not_in_backup))
            PhotoState.Ready -> if (corrupt) PhotoLabel(stringResource(Res.string.photo_corrupt))
            null -> {}
        }
    }
}

@Composable
private fun photoButtonColors() = ButtonDefaults.filledTonalButtonColors(
    containerColor = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.primary)

@Composable
fun PhotoLabel(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = Color.White,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = PHOTO_SCRIM_ALPHA))
            .padding(horizontal = Dimens.s12, vertical = Dimens.s4))
}
