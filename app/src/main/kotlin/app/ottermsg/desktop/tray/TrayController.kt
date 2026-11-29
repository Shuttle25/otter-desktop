package app.ottermsg.desktop.tray

import app.ottermsg.core.database.model.ConversationSummary
import app.ottermsg.desktop.res.Res
import java.awt.AlphaComposite
import java.awt.Color
import java.awt.EventQueue
import java.awt.Font
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.RenderingHints
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.util.logging.Logger
import javax.imageio.ImageIO
import kotlinx.coroutines.runBlocking

/** What closing the main window does (D155). */
enum class CloseAction { HIDE, QUIT }

/** With a tray icon the window hides and Otter keeps running (connected); without one closing it quits, as before. */
fun closeAction(trayShown: Boolean): CloseAction = if (trayShown) CloseAction.HIDE else CloseAction.QUIT

/** The unread badge (tray icon, window title). */
object TrayBadge {
    /** Unread messages of the chats that are not muted (D146: a muted chat's badge is grey on the phone, not counted). */
    fun total(chats: List<ConversationSummary>): Int = chats.filter { !it.muted }.sumOf { it.unread.coerceAtLeast(0) }

    fun windowTitle(unread: Int): String = if (unread > 0) "Otter ($unread)" else "Otter"

    /** [base] scaled to [size] with a red badge at the top right: the count when it fits (one digit, ≥ 24 px), else a dot. */
    fun render(base: BufferedImage, size: Int, unread: Int): BufferedImage {
        val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.drawImage(base, 0, 0, size, size, null)
            if (unread > 0) {
                val digit = size >= 24 && unread <= 9
                val d = if (digit) (size * 0.55).toInt() else (size * 0.42).toInt().coerceAtLeast(6)
                val x = size - d; val y = 0
                // a thin clear ring keeps the badge apart from the icon
                g.composite = AlphaComposite.Clear
                g.fillOval(x - 1, y - 1, d + 2, d + 2)
                g.composite = AlphaComposite.SrcOver
                g.color = BADGE
                g.fillOval(x, y, d, d)
                if (digit) {
                    g.color = Color.WHITE
                    g.font = Font(Font.SANS_SERIF, Font.BOLD, (d * 0.8).toInt())
                    val s = unread.toString()
                    val fm = g.fontMetrics
                    g.drawString(s, x + (d - fm.stringWidth(s)) / 2, y + (d - fm.height) / 2 + fm.ascent)
                }
            }
        } finally { g.dispose() }
        return img
    }

    private val BADGE = Color(0xD9, 0x30, 0x25)
}

/** The Otter icon in the sizes trays use (composeResources `files/icon/otter_N.png`). */
object OtterIcons {
    val SIZES = listOf(16, 22, 24, 32, 48, 256)

    fun bytes(size: Int): ByteArray? = runCatching { runBlocking { Res.readBytes("files/icon/otter_$size.png") } }.getOrNull()

    /** The smallest icon at least [size] px (scaled down by [TrayBadge.render]), the largest when none is. */
    fun forSize(size: Int): BufferedImage? {
        val s = SIZES.firstOrNull { it >= size } ?: SIZES.last()
        return bytes(s)?.let { runCatching { ImageIO.read(ByteArrayInputStream(it)) }.getOrNull() }
    }
}

/**
 * D155: the tray icon (AWT [SystemTray]: the notification area on Windows, an XEmbed tray on Linux desktops without a
 * StatusNotifierWatcher; [SniTray] where there is one) with «Открыть» and
 * «Выйти». A left click shows or hides the window (Windows: shows it); the icon carries the unread badge. [notify] shows a balloon
 * (Windows; on Linux the freedesktop service is used instead); a click on the balloon opens its chat.
 * Build on the AWT thread only when [supported].
 */
class TrayController(
    openLabel: String, quitLabel: String,
    private val onToggle: () -> Unit,
    private val onOpen: () -> Unit,
    private val onQuit: () -> Unit,
    private val onOpenChat: (Long) -> Unit,
) : AppTray, NotificationSink {
    private val tray = SystemTray.getSystemTray()
    private val size = tray.trayIconSize.let { maxOf(it.width, it.height) }.coerceIn(16, 256)
    private val base = OtterIcons.forSize(size) ?: BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
    private val icon = TrayIcon(TrayBadge.render(base, size, 0), "Otter")
    @Volatile private var balloonChat: Long? = null
    @Volatile private var balloonAt = 0L

    init {
        icon.isImageAutoSize = false
        icon.popupMenu = PopupMenu().apply {
            add(MenuItem(openLabel).apply { addActionListener { onOpen() } })
            addSeparator()
            add(MenuItem(quitLabel).apply { addActionListener { onQuit() } })
        }
        icon.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (e.button != MouseEvent.BUTTON1 || e.clickCount != 1) return
                // Windows: a click opens (a double click is two of them, a toggle would undo itself); Linux: shows or hides
                if (WINDOWS) onOpen() else onToggle()
            }
        })
        // a click on a recent balloon opens its chat; other actions (a double click, every left click on Linux) are
        // already handled above
        icon.addActionListener {
            val chat = balloonChat?.takeIf { System.currentTimeMillis() - balloonAt < BALLOON_MS }
            balloonChat = null
            if (chat != null) onOpenChat(chat)
        }
        tray.add(icon)
    }

    override fun setUnread(unread: Int) = EventQueue.invokeLater {
        icon.image = TrayBadge.render(base, size, unread)
        icon.toolTip = TrayBadge.windowTitle(unread)
    }

    override fun show(key: Long, title: String, body: String) = EventQueue.invokeLater {
        balloonChat = key
        balloonAt = System.currentTimeMillis()
        icon.displayMessage(title, body, TrayIcon.MessageType.NONE)
    }
    /** A balloon can't be taken back; a later click just won't open a chat that was read meanwhile. */
    override fun close(key: Long) { if (balloonChat == key) balloonChat = null }
    override fun closeAll() { balloonChat = null }

    override fun close() { runCatching { tray.remove(icon) } }

    companion object {
        private val log = Logger.getLogger("TrayController")
        /** A balloon is gone from the screen by then: a later action is no click on it. */
        const val BALLOON_MS = 15_000L
        private val WINDOWS = System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)

        /** Whether this desktop shows tray icons (false on GNOME without the AppIndicator extension). */
        fun supported(): Boolean = runCatching { SystemTray.isSupported() }.getOrElse { log.warning("tray: ${it.javaClass.simpleName}"); false }
    }
}
