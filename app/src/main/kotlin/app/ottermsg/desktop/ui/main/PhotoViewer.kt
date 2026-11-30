package app.ottermsg.desktop.ui.main

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.ottermsg.core.data.media.PhotoReaders
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.theme.Dimens
import org.jetbrains.compose.resources.stringResource

/** Places a popup at the window's top-left corner: with fillMaxSize it covers the whole window. */
internal object WindowCorner : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) = IntOffset.Zero
}

/**
 * The photo on a dark full-window overlay, fitted to the window (decoded at the window's size, ≤ 4096 px). Esc, the
 * close button or a click beside the photo closes it; «Сохранить в Загрузки» saves the decrypted photo; from «Вложения»
 * also «Показать в чате».
 */
@Composable
fun PhotoViewer(localId: Long, images: PhotoImages, onSave: () -> Unit, onClose: () -> Unit, onShowInChat: (() -> Unit)? = null) {
    val focus = remember { FocusRequester() }
    Popup(popupPositionProvider = WindowCorner, onDismissRequest = onClose, properties = PopupProperties(focusable = true),
        onKeyEvent = { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { onClose(); true } else false }) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.92f)).testTag("photo_viewer")
            .focusRequester(focus).focusable()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)) {
            val density = LocalDensity.current
            val maxPx = with(density) { maxOf(maxWidth, maxHeight).roundToPx() }.coerceIn(256, PhotoReaders.MAX_DECODED_EDGE)
            var image by remember(localId) { mutableStateOf<ImageBitmap?>(null) }
            var loaded by remember(localId) { mutableStateOf(false) }
            LaunchedEffect(localId, maxPx) { image = images.photo(localId, maxPx); loaded = true }
            when {
                image != null -> Image(image!!, contentDescription = stringResource(Res.string.photo_label), contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(horizontal = Dimens.s24, vertical = 64.dp))
                !loaded -> CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
                else -> Box(Modifier.align(Alignment.Center)) { PhotoLabel(stringResource(Res.string.photo_corrupt)) }
            }
            Row(Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(Dimens.s8), horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically) {
                if (onShowInChat != null) TextButton(onClick = onShowInChat, modifier = Modifier.testTag("viewer_show_in_chat")) {
                    Text(stringResource(Res.string.media_show_in_chat), color = Color.White)
                }
                if (image != null) TextButton(onClick = onSave, modifier = Modifier.testTag("viewer_save")) {
                    Icon(Icons.Outlined.Download, contentDescription = null, tint = Color.White)
                    Text(stringResource(Res.string.save_downloads), color = Color.White, modifier = Modifier.padding(start = Dimens.s8))
                }
                IconButton(onClick = onClose, modifier = Modifier.testTag("viewer_close")) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(Res.string.viewer_close), tint = Color.White)
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}
