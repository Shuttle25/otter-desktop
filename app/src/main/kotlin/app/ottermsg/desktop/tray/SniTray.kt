@file:Suppress("FunctionName", "unused") // D-Bus member names are fixed by the specifications

package app.ottermsg.desktop.tray

import java.awt.EventQueue
import java.awt.image.BufferedImage
import java.util.logging.Logger
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.Struct
import org.freedesktop.dbus.Tuple
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.Position
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.exceptions.DBusExecutionException
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant

/*
 * The Linux tray icon as a StatusNotifierItem (the protocol of GNOME's AppIndicator extension, KDE, Cinnamon, …) with a
 * com.canonical.dbusmenu menu. The desktop shell draws the icon and the menu itself, so the menu looks like every other
 * app's tray menu (AWT's own tray menu is an old X11 popup). Windows, and desktops without a StatusNotifierWatcher, keep
 * the AWT [TrayController].
 */

/** What the window code needs from a tray icon, whichever kind it is. */
interface AppTray : java.io.Closeable {
    fun setUnread(unread: Int)
}

/** The tray menu, independent of D-Bus: rows with ids (0 is the root), labels and separators. */
data class TrayMenu(val items: List<Item>) {
    sealed interface Item { val id: Int }
    data class Action(override val id: Int, val label: String, val run: () -> Unit) : Item
    data class Separator(override val id: Int) : Item

    fun action(id: Int) = items.firstOrNull { it.id == id } as? Action

    /** dbusmenu properties of [item]; labels escape `_`, which dbusmenu reads as a mnemonic marker. */
    fun props(item: Item?): Map<String, Variant<*>> = when (item) {
        null -> mapOf("children-display" to Variant("submenu"))
        is Action -> mapOf("label" to Variant(item.label.replace("_", "__")), "enabled" to Variant(true), "visible" to Variant(true))
        is Separator -> mapOf("type" to Variant("separator"), "visible" to Variant(true))
    }

    companion object {
        const val ROOT = 0
        fun of(openLabel: String, quitLabel: String, onOpen: () -> Unit, onQuit: () -> Unit) =
            TrayMenu(listOf(Action(1, openLabel, onOpen), Separator(2), Action(3, quitLabel, onQuit)))
    }
}

/** StatusNotifierItem pixmaps: ARGB32 in network byte order, row by row. */
object SniPixmap {
    fun argbBytes(img: BufferedImage): ByteArray {
        val out = ByteArray(img.width * img.height * 4)
        var i = 0
        for (y in 0 until img.height) for (x in 0 until img.width) {
            val p = img.getRGB(x, y)
            out[i++] = (p ushr 24).toByte(); out[i++] = (p ushr 16).toByte(); out[i++] = (p ushr 8).toByte(); out[i++] = p.toByte()
        }
        return out
    }
}

// --- D-Bus types (signatures from the StatusNotifierItem and dbusmenu specifications) ---

/** (iiay) */
@JvmSuppressWildcards
class Pixmap(@field:Position(0) @JvmField val width: Int, @field:Position(1) @JvmField val height: Int,
             @field:Position(2) @JvmField val data: ByteArray) : Struct()

/** (sa(iiay)ss) */
@JvmSuppressWildcards
class ToolTip(@field:Position(0) @JvmField val iconName: String, @field:Position(1) @JvmField val icon: List<Pixmap>,
              @field:Position(2) @JvmField val title: String, @field:Position(3) @JvmField val text: String) : Struct()

/** (ia{sv}av): a menu row with its children, each wrapped in a variant. */
@JvmSuppressWildcards
class LayoutItem(@field:Position(0) @JvmField val id: Int, @field:Position(1) @JvmField val props: Map<String, Variant<*>>,
                 @field:Position(2) @JvmField val children: List<Variant<*>>) : Struct()

/** (u(ia{sv}av)): generic, because dbus-java reads a multi-value return's types from the Tuple's type arguments. */
class LayoutResult<R, L>(@field:Position(0) @JvmField val revision: R, @field:Position(1) @JvmField val layout: L) : Tuple()

/** (ia{sv}) */
@JvmSuppressWildcards
class ItemProps(@field:Position(0) @JvmField val id: Int, @field:Position(1) @JvmField val props: Map<String, Variant<*>>) : Struct()

/** (isvu) */
@JvmSuppressWildcards
class MenuEvent(@field:Position(0) @JvmField val id: Int, @field:Position(1) @JvmField val eventId: String,
                @field:Position(2) @JvmField val data: Variant<*>, @field:Position(3) @JvmField val timestamp: UInt32) : Struct()

/** (aiai), generic like [LayoutResult]. */
class AboutToShowResult<U, E>(@field:Position(0) @JvmField val updatesNeeded: U, @field:Position(1) @JvmField val idErrors: E) : Tuple()

@DBusInterfaceName("org.kde.StatusNotifierWatcher")
interface StatusNotifierWatcher : DBusInterface {
    fun RegisterStatusNotifierItem(service: String)
}

@DBusInterfaceName("org.kde.StatusNotifierItem")
interface StatusNotifierItem : DBusInterface {
    fun Activate(x: Int, y: Int)
    fun SecondaryActivate(x: Int, y: Int)
    fun ContextMenu(x: Int, y: Int)
    fun Scroll(delta: Int, orientation: String)

    class NewIcon(path: String) : DBusSignal(path)
    class NewToolTip(path: String) : DBusSignal(path)
}

@DBusInterfaceName("com.canonical.dbusmenu")
@JvmSuppressWildcards
interface DbusMenu : DBusInterface {
    fun GetLayout(parentId: Int, recursionDepth: Int, propertyNames: List<String>): LayoutResult<UInt32, LayoutItem>
    fun GetGroupProperties(ids: List<Int>, propertyNames: List<String>): List<ItemProps>
    fun GetProperty(id: Int, name: String): Variant<*>
    fun Event(id: Int, eventId: String, data: Variant<*>, timestamp: UInt32)
    fun EventGroup(events: List<MenuEvent>): List<Int>
    fun AboutToShow(id: Int): Boolean
    fun AboutToShowGroup(ids: List<Int>): AboutToShowResult<List<Int>, List<Int>>
}

/**
 * The exported objects: the item at [ITEM_PATH] and its menu at [MENU_PATH]. Calls arrive on D-Bus threads; the
 * actions run on the AWT thread, as the AWT tray's do.
 */
class SniTray private constructor(
    private val conn: DBusConnection,
    private val menu: TrayMenu,
    private val onToggle: () -> Unit,
    private val baseIcons: List<BufferedImage>,
) : AppTray {
    private val busName = "org.kde.StatusNotifierItem-${ProcessHandle.current().pid()}-1"
    @Volatile private var pixmaps: List<Pixmap> = render(0)
    @Volatile private var tooltip = TrayBadge.windowTitle(0)

    private val item = object : StatusNotifierItem, Properties {
        override fun getObjectPath() = ITEM_PATH
        override fun Activate(x: Int, y: Int) = onAwt(onToggle)
        override fun SecondaryActivate(x: Int, y: Int) = onAwt(onToggle)
        override fun ContextMenu(x: Int, y: Int) {} // the host shows [menu]
        override fun Scroll(delta: Int, orientation: String) {}

        @Suppress("UNCHECKED_CAST")
        override fun <A : Any?> Get(iface: String, name: String): A =
            (itemProps()[name] ?: throw DBusExecutionException("no property $name")) as A
        override fun <A : Any?> Set(iface: String, name: String, value: A) = throw DBusExecutionException("read-only")
        override fun GetAll(iface: String): Map<String, Variant<*>> = if (iface == ITEM_IFACE) itemProps() else emptyMap()
    }

    private val dbusMenu = object : DbusMenu, Properties {
        override fun getObjectPath() = MENU_PATH
        override fun GetLayout(parentId: Int, recursionDepth: Int, propertyNames: List<String>): LayoutResult<UInt32, LayoutItem> =
            LayoutResult(UInt32(REVISION), layout(parentId, recursionDepth))
        override fun GetGroupProperties(ids: List<Int>, propertyNames: List<String>) =
            (if (ids.isEmpty()) listOf(TrayMenu.ROOT) + menu.items.map { it.id } else ids).map { ItemProps(it, propsOf(it)) }
        override fun GetProperty(id: Int, name: String): Variant<*> =
            propsOf(id)[name] ?: throw DBusExecutionException("no property $name")
        override fun Event(id: Int, eventId: String, data: Variant<*>, timestamp: UInt32) {
            if (eventId == "clicked") menu.action(id)?.let { a -> onAwt(a.run) }
        }
        override fun EventGroup(events: List<MenuEvent>): List<Int> {
            events.forEach { Event(it.id, it.eventId, it.data, it.timestamp) }
            return emptyList()
        }
        override fun AboutToShow(id: Int) = false
        override fun AboutToShowGroup(ids: List<Int>): AboutToShowResult<List<Int>, List<Int>> = AboutToShowResult(emptyList(), emptyList())

        @Suppress("UNCHECKED_CAST")
        override fun <A : Any?> Get(iface: String, name: String): A =
            (menuProps()[name] ?: throw DBusExecutionException("no property $name")) as A
        override fun <A : Any?> Set(iface: String, name: String, value: A) = throw DBusExecutionException("read-only")
        override fun GetAll(iface: String): Map<String, Variant<*>> = if (iface == MENU_IFACE) menuProps() else emptyMap()
    }

    private fun propsOf(id: Int) = menu.props(if (id == TrayMenu.ROOT) null else menu.items.firstOrNull { it.id == id })

    private fun layout(parentId: Int, depth: Int): LayoutItem {
        if (parentId != TrayMenu.ROOT) return LayoutItem(parentId, propsOf(parentId), emptyList())
        val children = if (depth == 0) emptyList()
            else menu.items.map { Variant(LayoutItem(it.id, menu.props(it), emptyList()), LAYOUT_SIG) }
        return LayoutItem(TrayMenu.ROOT, menu.props(null), children)
    }

    private fun itemProps(): Map<String, Variant<*>> = mapOf(
        "Category" to Variant("Communications"), "Id" to Variant("otter"), "Title" to Variant("Otter"),
        "Status" to Variant("Active"), "WindowId" to Variant(0), "IconName" to Variant(""), "IconThemePath" to Variant(""),
        "IconPixmap" to Variant(pixmaps, PIXMAPS_SIG), "OverlayIconName" to Variant(""), "AttentionIconName" to Variant(""),
        "AttentionIconPixmap" to Variant(emptyList<Pixmap>(), PIXMAPS_SIG), "AttentionMovieName" to Variant(""),
        "ToolTip" to Variant(ToolTip("", emptyList(), tooltip, ""), "(sa(iiay)ss)"),
        "ItemIsMenu" to Variant(false), "Menu" to Variant(DBusPath(MENU_PATH)),
    )

    private fun menuProps(): Map<String, Variant<*>> = mapOf(
        "Version" to Variant(UInt32(3)), "TextDirection" to Variant("ltr"), "Status" to Variant("normal"),
        "IconThemePath" to Variant(emptyList<String>(), "as"),
    )

    private fun render(unread: Int) = baseIcons.map { b ->
        val img = TrayBadge.render(b, b.width, unread)
        Pixmap(img.width, img.height, SniPixmap.argbBytes(img))
    }

    private fun start(watcher: String) {
        conn.exportObject(ITEM_PATH, item)
        conn.exportObject(MENU_PATH, dbusMenu)
        conn.requestBusName(busName)
        conn.getRemoteObject(watcher, WATCHER_PATH, StatusNotifierWatcher::class.java).RegisterStatusNotifierItem(busName)
    }

    override fun setUnread(unread: Int) {
        pixmaps = render(unread)
        tooltip = TrayBadge.windowTitle(unread)
        runCatching { conn.sendMessage(StatusNotifierItem.NewIcon(ITEM_PATH)); conn.sendMessage(StatusNotifierItem.NewToolTip(ITEM_PATH)) }
            .onFailure { log.warning("tray icon not updated: ${it.javaClass.simpleName}") }
    }

    override fun close() {
        runCatching { conn.releaseBusName(busName) }
        runCatching { conn.unExportObject(ITEM_PATH); conn.unExportObject(MENU_PATH) }
        runCatching { conn.close() }
    }

    companion object {
        private val log = Logger.getLogger("SniTray")
        const val ITEM_PATH = "/StatusNotifierItem"
        const val MENU_PATH = "/MenuBar"
        const val ITEM_IFACE = "org.kde.StatusNotifierItem"
        const val MENU_IFACE = "com.canonical.dbusmenu"
        const val WATCHER = "org.kde.StatusNotifierWatcher"
        const val WATCHER_PATH = "/StatusNotifierWatcher"
        private const val LAYOUT_SIG = "(ia{sv}av)"
        private const val PIXMAPS_SIG = "a(iiay)"
        /** The menu never changes after it is built. */
        private const val REVISION = 1L
        /** Pixmap sizes offered; the host picks the closest to its panel. */
        private val SIZES = listOf(22, 32, 48)

        private fun onAwt(f: () -> Unit) = EventQueue.invokeLater(f)

        private fun connect(address: String?): DBusConnection =
            (if (address == null) DBusConnectionBuilder.forSessionBus() else DBusConnectionBuilder.forAddress(address)).withShared(false).build()

        /** Whether the session bus has a StatusNotifierWatcher with a host that shows items (Linux only; quick). */
        fun available(address: String? = null): Boolean = runCatching {
            connect(address).use { c ->
                val p = c.getRemoteObject(WATCHER, WATCHER_PATH, Properties::class.java)
                val v: Any? = p.Get<Any?>(WATCHER, "IsStatusNotifierHostRegistered")
                (if (v is Variant<*>) v.value else v) == true
            }
        }.getOrElse { false }

        /** Exports the item and its menu and registers them with the watcher; null when that fails (then AWT's tray). */
        fun start(openLabel: String, quitLabel: String, onToggle: () -> Unit, onOpen: () -> Unit, onQuit: () -> Unit,
                  address: String? = null): SniTray? {
            val icons = SIZES.mapNotNull { s -> OtterIcons.forSize(s)?.let { scaled(it, s) } }
            if (icons.isEmpty()) return null
            val conn = runCatching { connect(address) }.getOrElse { log.warning("tray: no session bus: ${it.javaClass.simpleName}"); return null }
            val t = SniTray(conn, TrayMenu.of(openLabel, quitLabel, onOpen, onQuit), onToggle, icons)
            return runCatching { t.start(WATCHER); t }.getOrElse {
                log.warning("tray: StatusNotifierItem not registered: ${it.javaClass.simpleName}: ${it.message}")
                t.close(); null
            }
        }

        private fun scaled(img: BufferedImage, size: Int): BufferedImage =
            if (img.width == size && img.height == size) img else TrayBadge.render(img, size, 0)
    }
}
