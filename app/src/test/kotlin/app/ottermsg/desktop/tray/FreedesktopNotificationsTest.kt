package app.ottermsg.desktop.tray

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FreedesktopNotificationsTest {
    private val calls = mutableListOf<List<String>>()
    private var nextId = 41L
    private val runner = CommandRunner { args ->
        synchronized(calls) { calls += args }
        if (args.last() == "int32 -1") "(uint32 ${++nextId},)\n" else "()\n"
    }
    private val clicked = mutableListOf<Long>()
    private val n = FreedesktopNotifications("Otter", "/c/otter.png", onClick = { clicked += it }, runner = runner, monitor = false)

    @Test fun gvariantStringsAreQuotedAndEscaped() {
        assertEquals("'plain'", FreedesktopNotifications.gvString("plain"))
        assertEquals("'it\\'s \\\\ ok'", FreedesktopNotifications.gvString("it's \\ ok"))
        assertEquals("'a\\nb\\u0007'", FreedesktopNotifications.gvString("a\nb\u0007"))
        assertEquals("'тест 📎'", FreedesktopNotifications.gvString("тест 📎"))
    }

    @Test fun bodiesAreNeverMarkup() {
        assertEquals("&lt;b&gt;x&lt;/b&gt; &amp;amp;", FreedesktopNotifications.markupEscape("<b>x</b> &amp;"))
    }

    @Test fun showReplacesTheChatsLastNotificationAndReadClosesIt() {
        n.show(7, "Анна", "Привет")
        n.drain()
        assertEquals(listOf("gdbus", "call", "--session", "--dest", "org.freedesktop.Notifications", "--object-path",
            "/org/freedesktop/Notifications", "--method", "org.freedesktop.Notifications.Notify",
            "'Otter'", "0", "'/c/otter.png'", "'Анна'", "'Привет'", "['default', 'Open']", "{'category': <'im.received'>}", "int32 -1"), calls[0])
        n.show(7, "Анна", "Привет\nЕщё")
        n.drain()
        assertEquals("42", calls[1][10]) // replaces_id = the first one's id
        n.onRead(7)
        n.drain()
        assertEquals(FreedesktopNotifications.closeArgs(43), calls[2])
        n.onRead(7) // nothing shown any more: no call
        n.drain()
        assertEquals(3, calls.size)
    }

    private fun NotificationSink.onRead(key: Long) = close(key)

    @Test fun closeAllClosesEveryChat() {
        n.show(1, "a", "b"); n.show(2, "c", "d"); n.drain()
        n.closeAll(); n.drain()
        val closes = calls.filter { "org.freedesktop.Notifications.CloseNotification" in it }.map { it.last() }.toSet()
        assertEquals(setOf("42", "43"), closes)
    }

    @Test fun aClickOpensItsChatOnce() {
        n.show(7, "Анна", "Привет"); n.drain()
        n.onSignal("/org/freedesktop/Notifications: org.freedesktop.Notifications.ActionInvoked (uint32 99, 'default')")
        assertTrue(clicked.isEmpty()) // not ours
        n.onSignal("/org/freedesktop/Notifications: org.freedesktop.Notifications.ActionInvoked (uint32 42, 'default')")
        assertEquals(listOf(7L), clicked)
        n.onSignal("/org/freedesktop/Notifications: org.freedesktop.Notifications.ActionInvoked (uint32 42, 'default')")
        assertEquals(listOf(7L), clicked)
    }

    @Test fun aDismissedNotificationIsForgotten() {
        n.show(7, "Анна", "Привет"); n.drain()
        n.onSignal("/org/freedesktop/Notifications: org.freedesktop.Notifications.NotificationClosed (uint32 42, uint32 2)")
        n.show(7, "Анна", "Ещё"); n.drain()
        assertEquals("0", calls[1][10])
    }

    @Test fun theIdOfNotifysAnswer() {
        assertEquals(157L, FreedesktopNotifications.parseId("(uint32 157,)\n"))
        assertNull(FreedesktopNotifications.parseId("Error: GDBus.Error"))
    }

    @Test fun aFailedCallPostsNothingAndKeepsGoing() {
        val failing = FreedesktopNotifications("Otter", null, {}, runner = { null }, monitor = false)
        failing.show(1, "a", "b"); failing.drain()
        failing.close(1); failing.drain()
    }
}
