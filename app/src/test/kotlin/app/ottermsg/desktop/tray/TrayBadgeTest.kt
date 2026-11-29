package app.ottermsg.desktop.tray

import app.ottermsg.desktop.ui.main.summary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color

class TrayBadgeTest {
    @Test fun theCountLeavesMutedChatsOut() {
        val chats = listOf(summary(1, "Анна", 1, unread = 3), summary(2, "Шум", 2, unread = 40, muted = true), summary(3, "Борис", 3, unread = 2))
        assertEquals(5, TrayBadge.total(chats))
        assertEquals(0, TrayBadge.total(emptyList()))
    }

    @Test fun theWindowTitleCarriesTheCount() {
        assertEquals("Otter", TrayBadge.windowTitle(0))
        assertEquals("Otter (3)", TrayBadge.windowTitle(3))
    }

    @Test fun closingTheWindowHidesItOnlyWithATrayIcon() {
        assertEquals(CloseAction.HIDE, closeAction(trayShown = true))
        assertEquals(CloseAction.QUIT, closeAction(trayShown = false))
    }

    @Test fun theIconsLoadInEverySize() {
        OtterIcons.SIZES.forEach { s -> assertEquals(s, OtterIcons.forSize(s)!!.width) }
        assertEquals(22, OtterIcons.forSize(20)!!.width)
        assertEquals(256, OtterIcons.forSize(512)!!.width)
    }

    @Test fun theBadgeIsRedAtTheTopRightAndAbsentWithNothingUnread() {
        val base = OtterIcons.forSize(32)!!
        for (size in listOf(16, 22, 24, 32, 48)) {
            val none = TrayBadge.render(base, size, 0)
            assertEquals(size, none.width)
            listOf(1, 7, 12, 1000).forEach { n ->
                val img = TrayBadge.render(base, size, n)
                assertEquals(size, img.height)
                // somewhere in the top-right quarter the badge's red shows
                val red = (size / 2 until size).any { x -> (0 until size / 2).any { y -> isBadgeRed(img.getRGB(x, y)) } }
                assertTrue("size $size, $n unread", red)
            }
            val clean = (0 until size).none { x -> (0 until size).any { y -> isBadgeRed(none.getRGB(x, y)) } }
            assertTrue("no badge at $size", clean)
        }
    }

    private fun isBadgeRed(argb: Int): Boolean {
        val c = Color(argb, true)
        return c.alpha > 200 && c.red > 190 && c.green < 80 && c.blue < 80
    }
}
