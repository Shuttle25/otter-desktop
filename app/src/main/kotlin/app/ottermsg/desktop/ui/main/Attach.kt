package app.ottermsg.desktop.ui.main

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.ottermsg.core.data.media.FileNames
import app.ottermsg.core.data.media.PhotoEdit
import app.ottermsg.desktop.platform.EditedImages
import app.ottermsg.desktop.platform.OrientedPhoto
import app.ottermsg.desktop.platform.PhotoDecoder
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.theme.Dimens
import app.ottermsg.desktop.ui.theme.DropMenu
import app.ottermsg.desktop.ui.theme.MenuItem
import app.ottermsg.desktop.ui.theme.OtterTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import java.awt.FileDialog
import androidx.compose.runtime.staticCompositionLocalOf
import app.ottermsg.desktop.platform.NativeDialogs
import java.awt.Frame
import java.awt.Image as AwtImage
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

/** The composer's 📎: «Фото» / «Файл», each through the system's file dialog. */
@Composable
fun AttachButton(onPhoto: (File) -> Unit, onFile: (Path) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val locked = LocalLocked.current
    val photoTitle = stringResource(Res.string.attach_pick_photo)
    val fileTitle = stringResource(Res.string.attach_pick_file)
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(Dimens.minTouch).testTag("attach")) {
            Icon(Icons.Outlined.AttachFile, contentDescription = stringResource(Res.string.attach))
        }
        DropMenu(expanded = open, onDismiss = { open = false }) {
            MenuItem(stringResource(Res.string.attach_photo), modifier = Modifier.testTag("attach_photo"),
                onClick = { open = false; pickUnlessLocked({ chooseFile(photoTitle, images = true) }, locked)?.let(onPhoto) })
            MenuItem(stringResource(Res.string.attach_file), modifier = Modifier.testTag("attach_file"),
                onClick = { open = false; pickUnlessLocked({ chooseFile(fileTitle, images = false) }, locked)?.let { onFile(it.toPath()) } })
        }
    }
}

private val windows = System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)

/** True while the app lock is closed (LockGate provides it): a file chosen meanwhile is dropped. */
val LocalLocked = staticCompositionLocalOf<() -> Boolean> { { false } }

/**
 * Shows a native picker as a [NativeDialogs] dialog (the app stays «here» while it is open); the chosen file is dropped
 * when the app locked meanwhile (its conversation is gone).
 */
fun <T : Any> pickUnlessLocked(pick: () -> T?, locked: () -> Boolean): T? = NativeDialogs.showing(pick)?.takeUnless { locked() }

/** AWT's native file dialog (modal; returns once closed); [images] limits it to the photo types. */
fun chooseFile(title: String, images: Boolean): File? {
    val parent = Frame.getFrames().firstOrNull { it.isActive } ?: Frame.getFrames().firstOrNull { it.isVisible }
    val d = FileDialog(parent, title, FileDialog.LOAD)
    if (images) {
        d.setFilenameFilter { _, name -> ConversationModel.isImageName(name) }
        if (windows) d.file = ConversationModel.IMAGE_EXTENSIONS.joinToString(";") { "*.$it" }
    }
    try {
        d.isVisible = true
        val name = d.file ?: return null
        return File(d.directory, name).takeIf { it.isFile }
    } finally { d.dispose() }
}

/** Files in a drop or on the clipboard (a file manager's copy), or null. */
fun transferFiles(t: Transferable?): List<File>? = runCatching {
    if (t == null || !t.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) null
    else (t.getTransferData(DataFlavor.javaFileListFlavor) as List<*>).filterIsInstance<File>().takeIf { it.isNotEmpty() }
}.getOrNull()

/** An image on the system clipboard (a screenshot, a copied picture), or null. */
fun clipboardImage(): BufferedImage? = runCatching {
    val cb = Toolkit.getDefaultToolkit().systemClipboard
    if (!cb.isDataFlavorAvailable(DataFlavor.imageFlavor)) return null
    val img = cb.getData(DataFlavor.imageFlavor) as? AwtImage ?: return null
    if (img is BufferedImage) img else {
        val w = img.getWidth(null); val h = img.getHeight(null)
        if (w <= 0 || h <= 0) return null
        BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).also { b -> b.createGraphics().apply { drawImage(img, 0, 0, null); dispose() } }
    }
}.getOrNull()

fun clipboardFiles(): List<File>? = runCatching { transferFiles(Toolkit.getDefaultToolkit().systemClipboard.getContents(null)) }.getOrNull()

/**
 * The photo sheet (the phone's PhotoPreview): the picture, a caption and «Без сжатия» (off by default; on sends the
 * original as a file without location and camera details). D159: «Изменить» opens the [PhotoEditor]; the picture
 * shows [edit] applied, with «Изменено» under it; [onEdit] gets the editor's result (null for no change).
 */
@Composable
fun PhotoSheet(p: PendingPhoto, initialCaption: String, original: Boolean, sending: Boolean,
               onOriginal: (Boolean) -> Unit, onSend: (String) -> Unit, onCancel: () -> Unit,
               edit: PhotoEdit? = null, onEdit: ((PhotoEdit?) -> Unit)? = null) {
    var caption by remember(p) { mutableStateOf(initialCaption) }
    var editing by remember(p) { mutableStateOf(false) }
    val decoded by produceState<OrientedPreview?>(null, p.file) { value = withContext(Dispatchers.IO) { orientedPreview(p.file) } }
    // the picture as it will be sent; produceState keeps the last value while a new edit renders (no flash of the name)
    val preview by produceState<ImageBitmap?>(null, decoded, edit) {
        val d = decoded
        value = if (d == null) null else if (edit == null) d.bitmap
            else withContext(Dispatchers.Default) { EditedImages.edited(d.photo.image, edit).toComposeImageBitmap() }
    }
    val d = decoded
    if (editing && d != null && onEdit != null) {
        PhotoEditor(d.bitmap, d.photo.fullWidth, d.photo.fullHeight, edit ?: PhotoEdit(), onCancel = { editing = false },
            onDone = { onEdit(it.takeUnless { e -> e.isIdentity }); editing = false })
        return
    }
    AlertDialog(
        onDismissRequest = { if (!sending) onCancel() },
        modifier = Modifier.widthIn(max = 560.dp).testTag("photo_sheet"),
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(stringResource(Res.string.attach_photo)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.s12)) {
                // the picture at its own aspect, rounded, centred (no letterbox bars); «Изменить» on its corner
                Box(Modifier.fillMaxWidth().heightIn(min = 120.dp, max = SHEET_PREVIEW_MAX), contentAlignment = Alignment.Center) {
                    Box(Modifier.widthIn(min = SHEET_PREVIEW_MIN_W).clip(RoundedCornerShape(PhotoRadius))
                        .background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                        preview?.let { Image(it, contentDescription = null, contentScale = ContentScale.Fit,
                            modifier = Modifier.heightIn(max = SHEET_PREVIEW_MAX).aspectRatio(it.width.toFloat() / it.height.coerceAtLeast(1))
                                .testTag("photo_preview")) }
                            ?: Text(p.file.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(Dimens.s16))
                        if (onEdit != null && d != null) {
                            val cd = stringResource(Res.string.photo_edit_cd)
                            Surface(onClick = { editing = true }, enabled = !sending, shape = CircleShape, color = Color.Black.copy(alpha = 0.55f),
                                contentColor = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(Dimens.s8).testTag("photo_edit")
                                    .semantics(mergeDescendants = true) { contentDescription = cd }) {
                                Row(Modifier.padding(horizontal = Dimens.s12, vertical = Dimens.s8), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(Dimens.s8)) {
                                    Icon(Icons.Outlined.Crop, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Text(stringResource(Res.string.photo_edit), style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
                if (edit != null) Text(stringResource(Res.string.photo_edited), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("photo_edited"))
                OutlinedTextField(caption, { caption = it }, label = { Text(stringResource(Res.string.attach_caption)) },
                    maxLines = 4, modifier = Modifier.fillMaxWidth().testTag("photo_caption"))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.s12)) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(Res.string.photo_original), style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface)
                        Text(stringResource(Res.string.photo_original_hint), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(original, onOriginal, modifier = Modifier.testTag("photo_original"))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSend(caption) }, enabled = !sending, modifier = Modifier.testTag("sheet_send")) {
                if (sending) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(stringResource(Res.string.attach_send))
            }
        },
        dismissButton = { TextButton(onClick = onCancel, enabled = !sending) { Text(stringResource(Res.string.conv_cancel)) } },
    )
}

private val SHEET_PREVIEW_MAX = 360.dp
/** Narrow pictures keep room for «Изменить» (the rest of the width shows the surface behind). */
private val SHEET_PREVIEW_MIN_W = 200.dp

/** D159: the sheet's decoded photo ([OrientedPhoto]) and the same picture for Compose (the editor's preview). */
private class OrientedPreview(val photo: OrientedPhoto, val bitmap: ImageBitmap)

private fun orientedPreview(file: File): OrientedPreview? =
    PhotoDecoder.decodeOriented(file)?.let { OrientedPreview(it, it.image.toComposeImageBitmap()) }

/** The file sheet: name, «size · EXT», a caption. */
@Composable
fun FileSheet(path: Path, initialCaption: String, sending: Boolean, onSend: (String) -> Unit, onCancel: () -> Unit) {
    var caption by remember(path) { mutableStateOf(initialCaption) }
    val name = path.fileName?.toString().orEmpty()
    val size by produceState(-1L, path) { value = withContext(Dispatchers.IO) { runCatching { Files.size(path) }.getOrDefault(-1L) } }
    AlertDialog(
        onDismissRequest = { if (!sending) onCancel() },
        modifier = Modifier.widthIn(max = 560.dp).testTag("file_sheet"),
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(stringResource(Res.string.attach_file)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.s12)) {
                Row(horizontalArrangement = Arrangement.spacedBy(Dimens.s12), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(Dimens.s12)).background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center) {
                        Icon(fileKindIcon(FileNames.kind(name)), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                    Column {
                        Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = TextOverflow.MiddleEllipsis)
                        if (size >= 0) Text(text(sizeAndType(name, size)), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                OutlinedTextField(caption, { caption = it }, label = { Text(stringResource(Res.string.attach_caption)) },
                    maxLines = 4, modifier = Modifier.fillMaxWidth().testTag("file_caption"))
            }
        },
        confirmButton = {
            TextButton(onClick = { onSend(caption) }, enabled = !sending, modifier = Modifier.testTag("sheet_send")) {
                if (sending) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(stringResource(Res.string.attach_send))
            }
        },
        dismissButton = { TextButton(onClick = onCancel, enabled = !sending) { Text(stringResource(Res.string.conv_cancel)) } },
    )
}

/** NeedsChoice (D147): this format's location can't be removed — «Сжать» / «Отправить как есть» / «Отмена». */
@Composable
fun StripChoiceDialog(onCompress: () -> Unit, onAsIs: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = MaterialTheme.colorScheme.surface,
        text = { Text(stringResource(Res.string.photo_strip_title), style = MaterialTheme.typography.bodyLarge) },
        confirmButton = {
            Row {
                TextButton(onClick = onCompress, modifier = Modifier.testTag("strip_compress")) { Text(stringResource(Res.string.photo_strip_compress)) }
                TextButton(onClick = onAsIs, modifier = Modifier.testTag("strip_as_is")) { Text(stringResource(Res.string.photo_strip_as_is)) }
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(Res.string.conv_cancel)) } },
    )
}

/** «Открыть файл приложения?» (the phone's RiskyFileDialog), naming the sender. */
@Composable
fun RiskyFileDialog(sender: String, onOpen: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        icon = { Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = OtterTheme.extraColors.warning) },
        title = { Text(stringResource(Res.string.risky_title)) },
        text = { Text(stringResource(Res.string.risky_text, sender)) },
        confirmButton = { TextButton(onClick = onOpen, modifier = Modifier.testTag("risky_open")) { Text(stringResource(Res.string.risky_open)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(Res.string.conv_cancel)) } },
        containerColor = MaterialTheme.colorScheme.surface,
    )
}
