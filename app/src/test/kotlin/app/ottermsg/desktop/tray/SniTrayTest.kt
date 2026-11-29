package app.ottermsg.desktop.tray

import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.types.Variant
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

class SniTrayModelTest {
    @Test fun pixelsAreArgbInNetworkOrder() {
        val img = BufferedImage(2, 1, BufferedImage.TYPE_INT_ARGB).apply { setRGB(0, 0, 0x80112233.toInt()); setRGB(1, 0, 0xFF00FF00.toInt()) }
        assertArrayEquals(byteArrayOf(0x80.toByte(), 0x11, 0x22, 0x33, 0xFF.toByte(), 0, 0xFF.toByte(), 0), SniPixmap.argbBytes(img))
    }

    @Test fun menuRowsAndMnemonicEscaping() {
        val m = TrayMenu.of("Open_it", "Quit", {}, {})
        assertEquals(listOf(1, 2, 3), m.items.map { it.id })
        assertEquals("Open__it", m.props(m.items[0])["label"]!!.value)
        assertEquals("separator", m.props(m.items[1])["type"]!!.value)
        assertEquals("submenu", m.props(null)["children-display"]!!.value)
    }
}

/** The tray on a private bus, read with GLib's `gdbus` (GNOME Shell reads it through GLib too). */
class SniTrayBusTest {
    private var daemon: Process? = null
    private lateinit var address: String
    private lateinit var watcherConn: DBusConnection
    private val registered = LinkedBlockingQueue<String>()
    private var tray: SniTray? = null

    private val watcher = object : StatusNotifierWatcher, Properties {
        override fun getObjectPath() = SniTray.WATCHER_PATH
        override fun RegisterStatusNotifierItem(service: String) { registered.add(service) }
        @Suppress("UNCHECKED_CAST")
        override fun <A : Any?> Get(iface: String, name: String): A = Variant(name == "IsStatusNotifierHostRegistered") as A
        override fun <A : Any?> Set(iface: String, name: String, value: A) {}
        override fun GetAll(iface: String): Map<String, Variant<*>> = mapOf("IsStatusNotifierHostRegistered" to Variant(true))
    }

    @Before fun bus() {
        assumeTrue(File("/usr/bin/dbus-daemon").canExecute() && File("/usr/bin/gdbus").canExecute())
        val p = ProcessBuilder("dbus-daemon", "--session", "--nofork", "--print-address=1").start()
        daemon = p
        address = p.inputStream.bufferedReader().readLine().trim()
        watcherConn = DBusConnectionBuilder.forAddress(address).withShared(false).build()
        watcherConn.exportObject(SniTray.WATCHER_PATH, watcher)
        watcherConn.requestBusName(SniTray.WATCHER)
    }

    @After fun stop() {
        tray?.close()
        if (::watcherConn.isInitialized) runCatching { watcherConn.close() }
        daemon?.destroy()
    }

    private fun gdbus(vararg args: String): String {
        val p = ProcessBuilder(listOf("gdbus", "call", "--address", address) + args).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        assertTrue("gdbus timed out", p.waitFor(10, TimeUnit.SECONDS))
        assertEquals("gdbus failed: $out", 0, p.exitValue())
        return out.trim()
    }

    @Test fun registersAndServesTheItemAndItsMenu() {
        assertTrue(SniTray.available(address))
        val quit = CountDownLatch(1)
        tray = SniTray.start("Open", "Quit", onToggle = {}, onOpen = {}, onQuit = { quit.countDown() }, address = address)
        val name = registered.poll(5, TimeUnit.SECONDS)
        assertTrue("not registered", name != null && name.startsWith("org.kde.StatusNotifierItem-"))

        fun prop(iface: String, path: String, p: String) =
            gdbus("--dest", name!!, "--object-path", path, "--method", "org.freedesktop.DBus.Properties.Get", iface, p)
        assertEquals("(<'Active'>,)", prop(SniTray.ITEM_IFACE, SniTray.ITEM_PATH, "Status"))
        assertEquals("(<objectpath '/MenuBar'>,)", prop(SniTray.ITEM_IFACE, SniTray.ITEM_PATH, "Menu"))
        val icon = prop(SniTray.ITEM_IFACE, SniTray.ITEM_PATH, "IconPixmap")
        assertTrue(icon, icon.startsWith("(<[(22, 22, [byte 0x") && "(32, 32," in icon && "(48, 48," in icon)
        assertFalse("double-wrapped: $icon", icon.startsWith("(<<"))
        assertEquals("(<uint32 3>,)", prop(SniTray.MENU_IFACE, SniTray.MENU_PATH, "Version"))

        val layout = gdbus("--dest", name, "--object-path", SniTray.MENU_PATH, "--method", "com.canonical.dbusmenu.GetLayout", "--", "0", "-1", "[]")
        assertTrue(layout, layout.startsWith("(uint32 1, (0, {'children-display': <'submenu'>}, [<(1, {"))
        assertTrue(layout, "'label': <'Open'>" in layout && "'type': <'separator'>" in layout && "'label': <'Quit'>" in layout)

        gdbus("--dest", name, "--object-path", SniTray.MENU_PATH, "--method", "com.canonical.dbusmenu.Event", "--", "3", "clicked", "<0>", "0")
        assertTrue("Quit not run", quit.await(5, TimeUnit.SECONDS))

        tray!!.setUnread(3) // the icon is re-rendered and NewIcon goes out without errors
        assertTrue(prop(SniTray.ITEM_IFACE, SniTray.ITEM_PATH, "ToolTip").contains("Otter (3)"))
    }

    @Test fun noWatcherMeansNotAvailable() {
        watcherConn.releaseBusName(SniTray.WATCHER)
        assertFalse(SniTray.available(address))
    }
}
