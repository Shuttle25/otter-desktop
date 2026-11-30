package app.ottermsg.desktop.ui.main

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.RotateLeft
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import app.ottermsg.core.data.media.CropGeometry
import app.ottermsg.core.data.media.CropGeometry.Handle
import app.ottermsg.core.data.media.PhotoEdit
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.desktop.ui.theme.Dimens
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import java.awt.Cursor
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

const val PHOTO_EDITOR_TAG = "photo_editor"
const val PHOTO_EDITOR_CANVAS_TAG = "photo_editor_canvas"
const val PHOTO_EDITOR_FRAME_TAG = "photo_editor_frame"

private enum class Ratio(val label: StringResource?, val text: String?, val value: (w: Int, h: Int) -> Float?) {
    FREE(Res.string.photo_ratio_free, null, { _, _ -> null }),
    ORIGINAL(Res.string.photo_ratio_original, null, { w, h -> w.toFloat() / h }),
    SQUARE(null, "1:1", { _, _ -> 1f }), R4_3(null, "4:3", { _, _ -> 4f / 3f }),
    R3_4(null, "3:4", { _, _ -> 3f / 4f }), R16_9(null, "16:9", { _, _ -> 16f / 9f });
    /** After a quarter turn the frame turns with the photo: 4:3 ↔ 3:4; 16:9 has no 9:16 chip, so it becomes free. */
    fun afterTurn(): Ratio = when (this) { R4_3 -> R3_4; R3_4 -> R4_3; R16_9 -> FREE; else -> this }
}

private val Dim = Color.Black.copy(alpha = 0.55f)
private const val MAX_ZOOM = 4f

/**
 * D159 editor (the phone's PhotoEditorScreen) on a black full-window overlay. [preview] = the oriented preview
 * (≤ 2048 px); [fullWidth]×[fullHeight] = the oriented full-size photo (limits and ratios are computed in its pixels).
 * The result is only a [PhotoEdit]; nothing is re-encoded here. The mouse drags the frame and its handles; the wheel
 * zooms the view 1–4× around the pointer, and dragging beside the frame then pans. Esc = «Отмена», Enter = «Готово».
 * D162: [fixedRatio] locks the frame to that width/height in pixels (no ratio chips; «Сбросить» goes back to the
 * largest centred frame of that ratio); [round] draws the frame as a circle with the photo dimmed outside it.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PhotoEditor(preview: ImageBitmap, fullWidth: Int, fullHeight: Int, initial: PhotoEdit,
                onCancel: () -> Unit, onDone: (PhotoEdit) -> Unit, fixedRatio: Float? = null, round: Boolean = false) {
    // the starting point of «Сбросить»: the whole photo, or (fixed ratio) the largest centred frame of that ratio
    val base = remember(fixedRatio, fullWidth, fullHeight) {
        if (fixedRatio == null) PhotoEdit() else PhotoEdit(crop = CropGeometry.forRatio(fixedRatio, fullWidth, fullHeight))
    }
    var edit by remember { mutableStateOf(if (fixedRatio != null && initial.isIdentity) base else initial) }
    val unchanged = edit == base
    var ratio by remember { mutableStateOf(Ratio.FREE) }
    var dragging by remember { mutableStateOf<Handle?>(null) }
    var hover by remember { mutableStateOf<Handle?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val (dw, dh) = CropGeometry.displaySize(fullWidth, fullHeight, edit.rotation)
    // turns and the mirror are drawn (a canvas transform), never re-rendered: the preview can be 2048 px a side
    val turns = ((edit.rotation % 4) + 4) % 4
    val shownW = if (turns % 2 == 1) preview.height else preview.width
    val shownH = if (turns % 2 == 1) preview.width else preview.height
    fun rotate() {
        var e = CropGeometry.rotateCcw(edit)
        if (fixedRatio != null) {   // the frame turns with the photo; keep the locked ratio if rounding moved it
            val (tw, th) = CropGeometry.displaySize(fullWidth, fullHeight, e.rotation)
            if (abs(e.crop.width * tw / (e.crop.height * th) - fixedRatio) > 0.01f) e = e.copy(crop = CropGeometry.forRatio(fixedRatio, tw, th))
        }
        edit = e; ratio = ratio.afterTurn(); zoom = 1f; pan = Offset.Zero
    }
    fun flip() { edit = CropGeometry.flip(edit); pan = Offset(-pan.x, pan.y) }
    fun reset() { edit = base; ratio = Ratio.FREE; zoom = 1f; pan = Offset.Zero }

    val rotateLabel = stringResource(Res.string.photo_edit_rotate)
    val flipLabel = stringResource(Res.string.photo_edit_flip)
    val resetLabel = stringResource(Res.string.photo_edit_reset)
    val photoLabel = stringResource(Res.string.photo_edit_photo)
    val focus = remember { FocusRequester() }

    Popup(popupPositionProvider = WindowCorner, properties = PopupProperties(focusable = true)) {
    Column(Modifier.fillMaxSize().background(Color.Black).testTag(PHOTO_EDITOR_TAG).focusRequester(focus).focusable()
        // before the buttons: Enter is «Готово» even after a click left the focus on «Повернуть» (Space still presses it)
        .onPreviewKeyEvent { e ->
            when {
                e.type != KeyEventType.KeyDown -> false
                e.key == Key.Escape -> { onCancel(); true }
                e.key == Key.Enter || e.key == Key.NumPadEnter -> { onDone(edit); true }
                else -> false
            }
        }) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.s8, vertical = Dimens.s4), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = Dimens.minTouch).testTag("photo_edit_cancel")) {
                Text(stringResource(Res.string.photo_edit_cancel), color = Color.White)
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = ::reset, enabled = !unchanged, modifier = Modifier.heightIn(min = Dimens.minTouch).testTag("photo_edit_reset")) {
                Text(resetLabel, color = if (unchanged) Color.White.copy(alpha = 0.38f) else Color.White)
            }
            Spacer(Modifier.weight(1f))
            Button(onClick = { onDone(edit) }, modifier = Modifier.heightIn(min = Dimens.minTouch).testTag("photo_edit_done"),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary)) { Text(stringResource(Res.string.photo_edit_done)) }
        }

        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds().padding(Dimens.s24)) {
            val boxW = constraints.maxWidth.toFloat(); val boxH = constraints.maxHeight.toFloat()
            val fit = min(boxW / shownW, boxH / shownH)
            val bw = shownW * fit; val bh = shownH * fit
            val img = Rect(Offset((boxW - bw * zoom) / 2f + pan.x, (boxH - bh * zoom) / 2f + pan.y), Size(bw * zoom, bh * zoom))
            val c = edit.crop
            val frame = Rect(img.left + c.left * img.width, img.top + c.top * img.height,
                img.left + c.right * img.width, img.top + c.bottom * img.height)
            val density = LocalDensity.current
            // gestures read the latest geometry, not the values of the first composition
            val latestImg by rememberUpdatedState(img)
            val latestFrame by rememberUpdatedState(frame)
            val latestRatio by rememberUpdatedState(fixedRatio ?: ratio.value(dw, dh))
            val latestSize by rememberUpdatedState(IntSize(dw, dh))
            val latestBox by rememberUpdatedState(Size(boxW, boxH))
            val latestBase by rememberUpdatedState(Size(bw, bh))
            fun clampPan(p: Offset, z: Float): Offset {
                if (z <= 1f) return Offset.Zero
                val maxX = latestBase.width * (z - 1f) / 2f; val maxY = latestBase.height * (z - 1f) / 2f
                return Offset(p.x.coerceIn(-maxX, maxX), p.y.coerceIn(-maxY, maxY))
            }

            Canvas(Modifier.fillMaxSize().testTag(PHOTO_EDITOR_CANVAS_TAG)
                .semantics {
                    contentDescription = photoLabel
                    customActions = listOf(
                        CustomAccessibilityAction(rotateLabel) { rotate(); true },
                        CustomAccessibilityAction(flipLabel) { flip(); true },
                        CustomAccessibilityAction(resetLabel) { reset(); true },
                    )
                }
                .pointerHoverIcon(cursorFor(dragging ?: hover, zoom > 1f))
                .onPointerEvent(PointerEventType.Move) { hover = hitHandle(it.changes.first().position, latestFrame, HIT.toPx()) }
                .onPointerEvent(PointerEventType.Exit) { hover = null }
                .onPointerEvent(PointerEventType.Scroll) { ev ->
                    // the wheel zooms the view around the pointer; the photo point under it stays put
                    val ch = ev.changes.first()
                    val dy = ch.scrollDelta.y
                    if (dy == 0f) return@onPointerEvent
                    val z = (zoom * 1.15f.pow(-dy)).coerceIn(1f, MAX_ZOOM)
                    val im = latestImg; val p = ch.position; val box = latestBox; val b = latestBase
                    val left = p.x - (p.x - im.left) * z / zoom; val top = p.y - (p.y - im.top) * z / zoom
                    pan = clampPan(Offset(left - (box.width - b.width * z) / 2f, top - (box.height - b.height * z) / 2f), z)
                    zoom = z
                    ch.consume()
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val handle = hitHandle(down.position, latestFrame, HIT.toPx())
                        val panning = handle == null && zoom > 1f
                        dragging = handle
                        var last = down.position
                        do {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.first()
                            val d = ch.position - last; last = ch.position
                            if (d != Offset.Zero) {
                                if (handle != null) {
                                    val size = latestSize; val im = latestImg
                                    edit = edit.copy(crop = CropGeometry.drag(edit.crop, handle, d.x * size.width / im.width,
                                        d.y * size.height / im.height, latestRatio, size.width, size.height))
                                } else if (panning) pan = clampPan(pan + d, zoom)
                            }
                            if (handle != null || panning) ch.consume()
                        } while (ev.changes.any { it.pressed })
                        dragging = null
                    }
                }) {
                if (turns == 0 && !edit.flipH) {
                    drawImage(preview, dstOffset = IntOffset(img.left.roundToInt(), img.top.roundToInt()),
                        dstSize = IntSize(img.width.roundToInt(), img.height.roundToInt()), filterQuality = FilterQuality.Medium)
                } else {
                    // the untouched preview, centred on the turned rectangle: turned counter-clockwise, then mirrored
                    val w = if (turns % 2 == 1) img.height else img.width; val h = if (turns % 2 == 1) img.width else img.height
                    withTransform({
                        if (edit.flipH) scale(-1f, 1f, pivot = img.center)
                        rotate(-90f * turns, pivot = img.center)
                    }) {
                        drawImage(preview, dstOffset = IntOffset((img.center.x - w / 2f).roundToInt(), (img.center.y - h / 2f).roundToInt()),
                            dstSize = IntSize(w.roundToInt(), h.roundToInt()), filterQuality = FilterQuality.Medium)
                    }
                }
                if (round) {
                    // D162: dim everything outside the circle inscribed in the frame; a plain circle outline, no handles
                    drawPath(Path().apply { addRect(img); addOval(frame); fillType = PathFillType.EvenOdd }, Dim)
                    if (dragging != null) thirds(frame)
                    drawOval(Color.White, frame.topLeft, frame.size, style = Stroke(2.dp.toPx()))
                } else {
                    // dim the photo outside the frame
                    drawRect(Dim, Offset(img.left, img.top), Size(img.width, frame.top - img.top))
                    drawRect(Dim, Offset(img.left, frame.bottom), Size(img.width, img.bottom - frame.bottom))
                    drawRect(Dim, Offset(img.left, frame.top), Size(frame.left - img.left, frame.height))
                    drawRect(Dim, Offset(frame.right, frame.top), Size(img.right - frame.right, frame.height))
                    if (dragging != null) thirds(frame)
                    drawRect(Color.White, frame.topLeft, frame.size, style = Stroke(2.dp.toPx()))
                    corners(frame)
                }
            }
            // invisible box over the frame: its bounds are the frame on screen (tests)
            with(density) {
                Box(Modifier.offset(x = frame.left.toDp(), y = frame.top.toDp())
                    .size(frame.width.toDp(), frame.height.toDp()).testTag(PHOTO_EDITOR_FRAME_TAG))
            }
        }

        if (fixedRatio == null) Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.s16),
            horizontalArrangement = Arrangement.spacedBy(Dimens.s8, Alignment.CenterHorizontally)) {
            Ratio.entries.forEach { r ->
                FilterChip(selected = r == ratio,
                    onClick = { ratio = r; edit = edit.copy(crop = CropGeometry.forRatio(r.value(dw, dh), dw, dh)) },
                    label = { Text(r.text ?: stringResource(r.label!!)) },
                    colors = FilterChipDefaults.filterChipColors(
                        labelColor = Color.White, selectedLabelColor = Color.Black,
                        selectedContainerColor = Color.White, containerColor = Color.Transparent))
            }
        }

        Row(Modifier.fillMaxWidth().padding(vertical = Dimens.s8), horizontalArrangement = Arrangement.spacedBy(Dimens.s32, Alignment.CenterHorizontally)) {
            ToolButton(Icons.AutoMirrored.Outlined.RotateLeft, rotateLabel, "photo_edit_rotate", ::rotate)
            ToolButton(Icons.Outlined.Flip, flipLabel, "photo_edit_flip", ::flip)
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }
}

/** The handle hit radius around the frame's edges (the phone's 24 dp is for fingers). */
private val HIT = 12.dp

@Composable
private fun ToolButton(icon: ImageVector, label: String, tag: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.heightIn(min = 64.dp).testTag(tag)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null, tint = Color.White)
            Text(label, color = Color.White, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Resize cursors on the handles, move inside the frame, a hand beside it while zoomed (it pans). */
private fun cursorFor(h: Handle?, zoomed: Boolean): PointerIcon = when (h) {
    Handle.TOP_LEFT -> PointerIcon(Cursor(Cursor.NW_RESIZE_CURSOR))
    Handle.TOP_RIGHT -> PointerIcon(Cursor(Cursor.NE_RESIZE_CURSOR))
    Handle.BOTTOM_LEFT -> PointerIcon(Cursor(Cursor.SW_RESIZE_CURSOR))
    Handle.BOTTOM_RIGHT -> PointerIcon(Cursor(Cursor.SE_RESIZE_CURSOR))
    Handle.LEFT -> PointerIcon(Cursor(Cursor.W_RESIZE_CURSOR))
    Handle.RIGHT -> PointerIcon(Cursor(Cursor.E_RESIZE_CURSOR))
    Handle.TOP -> PointerIcon(Cursor(Cursor.N_RESIZE_CURSOR))
    Handle.BOTTOM -> PointerIcon(Cursor(Cursor.S_RESIZE_CURSOR))
    Handle.MOVE -> PointerIcon(Cursor(Cursor.MOVE_CURSOR))
    null -> if (zoomed) PointerIcon.Hand else PointerIcon.Default
}

/** Corners first, then edges, then inside the frame (move); null outside. [touch] = the hit radius. */
private fun hitHandle(p: Offset, f: Rect, touch: Float): Handle? {
    if (p.x < f.left - touch || p.x > f.right + touch || p.y < f.top - touch || p.y > f.bottom + touch) return null
    val l = abs(p.x - f.left) <= touch; val r = abs(p.x - f.right) <= touch
    val t = abs(p.y - f.top) <= touch; val b = abs(p.y - f.bottom) <= touch
    return when {
        l && t -> Handle.TOP_LEFT
        r && t -> Handle.TOP_RIGHT
        l && b -> Handle.BOTTOM_LEFT
        r && b -> Handle.BOTTOM_RIGHT
        l -> Handle.LEFT
        r -> Handle.RIGHT
        t -> Handle.TOP
        b -> Handle.BOTTOM
        f.contains(p) -> Handle.MOVE
        else -> null
    }
}

private fun DrawScope.thirds(f: Rect) {
    val c = Color.White.copy(alpha = 0.5f); val w = 1.dp.toPx()
    for (i in 1..2) {
        val x = f.left + f.width * i / 3f; val y = f.top + f.height * i / 3f
        drawLine(c, Offset(x, f.top), Offset(x, f.bottom), w)
        drawLine(c, Offset(f.left, y), Offset(f.right, y), w)
    }
}

/** L-shaped corner handles (22 dp long, 4 dp thick) and short edge handles at the middle of each side. */
private fun DrawScope.corners(f: Rect) {
    val len = 22.dp.toPx(); val th = 4.dp.toPx()
    val len2 = min(len, min(f.width, f.height) / 2f)
    fun l(a: Offset, b: Offset) = drawLine(Color.White, a, b, th)
    l(f.topLeft, f.topLeft + Offset(len2, 0f)); l(f.topLeft, f.topLeft + Offset(0f, len2))
    l(f.topRight, f.topRight - Offset(len2, 0f)); l(f.topRight, f.topRight + Offset(0f, len2))
    l(f.bottomLeft, f.bottomLeft + Offset(len2, 0f)); l(f.bottomLeft, f.bottomLeft - Offset(0f, len2))
    l(f.bottomRight, f.bottomRight - Offset(len2, 0f)); l(f.bottomRight, f.bottomRight - Offset(0f, len2))
    val e = len2 / 2f
    l(Offset(f.center.x - e, f.top), Offset(f.center.x + e, f.top))
    l(Offset(f.center.x - e, f.bottom), Offset(f.center.x + e, f.bottom))
    l(Offset(f.left, f.center.y - e), Offset(f.left, f.center.y + e))
    l(Offset(f.right, f.center.y - e), Offset(f.right, f.center.y + e))
}
