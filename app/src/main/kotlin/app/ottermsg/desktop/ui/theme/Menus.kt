package app.ottermsg.desktop.ui.theme

import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.ContextMenuRepresentation
import androidx.compose.foundation.ContextMenuState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.PlatformLocalization
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.roundToInt

/*
 * Menus that look like the rest of a GNOME desktop (a libadwaita popover menu): a 12 dp rounded card with 6 dp of
 * padding, 30 dp rows with a 6 dp rounded hover highlight, no icons, dimmed shortcut hints, opening at the pointer.
 * Every menu of the app goes through [MenuPopup]; the text fields' Cut/Copy/Paste menu too ([GnomeContextMenu]).
 */

/** Adwaita's popover colours (not the app palette: the menus should match the other apps on the desktop). */
@Immutable
data class MenuColors(val background: Color, val content: Color, val border: Color, val hover: Color, val pressed: Color,
                      val separator: Color, val dim: Color) {
    companion object {
        val Light = MenuColors(background = Color.White, content = Color(0xCC000000), border = Color(0x24000000),
            hover = Color(0x12000000), pressed = Color(0x29000000), separator = Color(0x26000000), dim = Color(0x8C000000))
        val Dark = MenuColors(background = Color(0xFF383838), content = Color.White, border = Color(0x80000000),
            hover = Color(0x12FFFFFF), pressed = Color(0x29FFFFFF), separator = Color(0x26FFFFFF), dim = Color(0x8CFFFFFF))
    }
}

private val CardShape = RoundedCornerShape(12.dp)
private val RowShape = RoundedCornerShape(6.dp)
/** GNOME's 11 pt interface font at 96 dpi. */
private val MenuText = TextStyle(fontSize = 14.67.sp, lineHeight = 20.sp)

@Composable
private fun menuColors() = if (OtterTheme.extraColors.dark) MenuColors.Dark else MenuColors.Light

/**
 * Where a menu opens. [atPoint]: its top-left corner at a point of the window (a right click), moved left/up when it
 * would leave the window, like GTK. [below]: under the anchor (a menu button), above it when there is no room below.
 */
object MenuPlacement {
    private val gapPx = 4

    fun atPoint(windowPoint: IntOffset): PopupPositionProvider = object : PopupPositionProvider {
        override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
            place(windowPoint, windowSize, popupContentSize)
    }

    /** [anchorPoint] is relative to the anchor's top-left (a text field's click position). */
    fun atAnchorPoint(anchorPoint: Offset): PopupPositionProvider = object : PopupPositionProvider {
        override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
            place(anchorBounds.topLeft + IntOffset(anchorPoint.x.roundToInt(), anchorPoint.y.roundToInt()), windowSize, popupContentSize)
    }

    val below: PopupPositionProvider = object : PopupPositionProvider {
        override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
            val x = anchorBounds.left.coerceAtMost(windowSize.width - popupContentSize.width).coerceAtLeast(0)
            val under = anchorBounds.bottom + gapPx
            val y = if (under + popupContentSize.height <= windowSize.height) under
                else (anchorBounds.top - gapPx - popupContentSize.height).coerceAtLeast(0)
            return IntOffset(x, y)
        }
    }

    /** The menu's top-left for a click at [p]: flipped to the left/up of the point when it would not fit. */
    fun place(p: IntOffset, window: IntSize, menu: IntSize): IntOffset {
        val x = if (p.x + menu.width <= window.width) p.x else (p.x - menu.width).coerceAtLeast(0)
        val y = if (p.y + menu.height <= window.height) p.y else (p.y - menu.height).coerceAtLeast(0)
        return IntOffset(x, y)
    }
}

/** A right-click menu's anchor: put [modifier] on the clicked element, then [openAt] with the click's local position. */
class ContextMenuAnchor {
    private var coords: LayoutCoordinates? = null
    var at by mutableStateOf<IntOffset?>(null)
        private set
    val modifier: Modifier = Modifier.onGloballyPositioned { coords = it }
    val isOpen get() = at != null

    fun openAt(local: Offset) {
        val c = coords
        val w = if (c != null && c.isAttached) c.localToWindow(local) else local
        at = IntOffset(w.x.roundToInt(), w.y.roundToInt())
    }
    fun close() { at = null }
}

@Composable fun rememberContextMenuAnchor() = remember { ContextMenuAnchor() }

/** The right-click menu of [anchor], open while [ContextMenuAnchor.openAt] was called and not closed since. */
@Composable
fun ContextMenu(anchor: ContextMenuAnchor, content: @Composable ColumnScope.() -> Unit) {
    val at = anchor.at ?: return
    MenuPopup(MenuPlacement.atPoint(at), onDismiss = anchor::close, content = content)
}

/** A menu button's menu, under the button (place it in the same Box as the button). */
@Composable
fun DropMenu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    if (expanded) MenuPopup(MenuPlacement.below, onDismiss, content = content)
}

/** The popover card itself; Escape closes it, the arrow keys move between rows. */
@Composable
fun MenuPopup(placement: PopupPositionProvider, onDismiss: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = menuColors()
    Popup(popupPositionProvider = placement, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        val focus = LocalFocusManager.current
        Column(modifier
            .onPreviewKeyEvent {
                if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (it.key) {
                    Key.Escape -> { onDismiss(); true }
                    Key.DirectionDown -> focus.moveFocus(FocusDirection.Next)
                    Key.DirectionUp -> focus.moveFocus(FocusDirection.Previous)
                    else -> false
                }
            }
            .shadow(6.dp, CardShape, ambientColor = Color(0x33000000), spotColor = Color(0x33000000))
            .background(c.background, CardShape).border(1.dp, c.border, CardShape)
            .padding(6.dp).width(IntrinsicSize.Max).widthIn(min = 120.dp, max = 360.dp),
            content = content)
    }
}

/** One row: [label] and an optional dimmed [shortcut] hint at the end. */
@Composable
fun MenuItem(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, shortcut: String? = null,
             color: Color = Color.Unspecified) {
    val c = menuColors()
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val bg = when { !enabled -> Color.Transparent; pressed -> c.pressed; hovered || focused -> c.hover; else -> Color.Transparent }
    val fg = (if (color == Color.Unspecified) c.content else color).let { if (enabled) it else it.copy(alpha = it.alpha * 0.5f) }
    Row(modifier.fillMaxWidth().heightIn(min = 30.dp).clip(RowShape).background(bg)
        .hoverable(interaction, enabled).clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
        .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MenuText, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (shortcut != null) {
            Spacer(Modifier.weight(1f).widthIn(min = 24.dp))
            Text(shortcut, style = MenuText, color = if (enabled) c.dim else c.dim.copy(alpha = c.dim.alpha * 0.5f), maxLines = 1)
        }
    }
}

/** A thin line between groups of rows. */
@Composable
fun MenuSeparator() {
    Box(Modifier.padding(vertical = 6.dp).fillMaxWidth().height(1.dp).background(menuColors().separator))
}

/**
 * The text fields' and selections' right-click menu (Cut/Copy/Paste/Select all) in the same look, with GTK's shortcut
 * hints; [localization] gives the labels so the hints can be matched to them.
 */
class GnomeContextMenu(private val localization: PlatformLocalization) : ContextMenuRepresentation {
    private fun shortcut(label: String) = when (label) {
        localization.cut -> "Ctrl+X"; localization.copy -> "Ctrl+C"; localization.paste -> "Ctrl+V"; localization.selectAll -> "Ctrl+A"
        else -> null
    }

    @Composable
    override fun Representation(state: ContextMenuState, items: () -> List<ContextMenuItem>) {
        val open = state.status as? ContextMenuState.Status.Open ?: return
        val list = remember(open) { items() }
        if (list.isEmpty()) return
        val close = { state.status = ContextMenuState.Status.Closed }
        MenuPopup(MenuPlacement.atAnchorPoint(open.rect.center), onDismiss = close) {
            for (item in list) MenuItem(item.label, onClick = { close(); item.onClick() }, shortcut = shortcut(item.label))
        }
    }
}

/** Russian/English labels for Compose's own text menu (it has English only). */
fun textMenuLocalization(cut: String, copy: String, paste: String, selectAll: String) = object : PlatformLocalization {
    override val cut = cut; override val copy = copy; override val paste = paste; override val selectAll = selectAll
}
