package app.ottermsg.desktop.ui.main

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.theme.Dimens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.skia.Image as SkiaImage

const val AVATAR_VIEWER_TAG = "avatar_viewer"
const val AVATAR_VIEWER_IMAGE_TAG = "avatar_viewer_image"

/**
 * D162: a profile photo (mine or a contact's) on a black full-window overlay, fitted, decoded from the full JPEG that
 * [load] returns. «Закрыть», Esc or a click closes it; no save or share. Nothing to show (removed meanwhile, or not
 * decodable) closes it at once, like the phone's viewer.
 */
@Composable
fun AvatarViewer(load: suspend () -> ByteArray?, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val close by rememberUpdatedState(onClose)
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(Unit) {
        // a failed load (the engine closing, a database error) shows nothing, so it closes like a missing photo
        image = loadOrNull(load)?.let { jpeg -> withContext(Dispatchers.Default) { decodeFull(jpeg) } }
        if (image == null) close()
    }
    Popup(popupPositionProvider = WindowCorner, onDismissRequest = onClose, properties = PopupProperties(focusable = true),
        onKeyEvent = { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { onClose(); true } else false }) {
        Box(Modifier.fillMaxSize().background(Color.Black).testTag(AVATAR_VIEWER_TAG).focusRequester(focus).focusable()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)) {
            val img = image
            if (img != null) Image(img, contentDescription = stringResource(Res.string.profile_photo_cd), contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(horizontal = Dimens.s24, vertical = 64.dp).testTag(AVATAR_VIEWER_IMAGE_TAG))
            else CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).padding(Dimens.s8).testTag("avatar_viewer_close")) {
                Icon(Icons.Outlined.Close, contentDescription = stringResource(Res.string.avatar_viewer_close), tint = Color.White)
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/** The whole JPEG (a profile photo is ≤ 640 px a side), or null if it can't be decoded. */
private fun decodeFull(jpeg: ByteArray): ImageBitmap? =
    runCatching { SkiaImage.makeFromEncoded(jpeg).use { it.toComposeImageBitmap() } }.getOrNull() // the bitmap is a copy

/** [load]'s bytes, or null when it fails; cancellation still cancels. */
private suspend fun loadOrNull(load: suspend () -> ByteArray?): ByteArray? =
    try { load() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
