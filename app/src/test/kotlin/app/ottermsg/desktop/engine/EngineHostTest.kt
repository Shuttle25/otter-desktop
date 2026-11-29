package app.ottermsg.desktop.engine

import app.ottermsg.desktop.di.DesktopComponent
import app.ottermsg.desktop.keys.FakeSecretStore
import app.ottermsg.desktop.platform.DesktopDirs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.logging.Handler
import java.util.logging.LogRecord
import java.util.logging.Logger

class EngineHostTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun host(stopTimeoutMs: Long = 5_000): Pair<EngineHost, DesktopComponent> {
        val h = EngineHost(DesktopDirs(tmp.newFolder("data"), tmp.newFolder("cache")), FakeSecretStore(), false, 1, stopTimeoutMs)
        val b = h.boot()
        check(b is EngineHost.Boot.Ready) { "boot: $b" }
        return h to b.component
    }

    @Test fun stopClosesTheDatabaseWhenTheEngineStops() {
        val (h, _) = host()
        h.start()
        h.stop()
        assertTrue(h.lastStopClosedDatabase)
    }

    @Test fun stopLeavesTheDatabaseOpenWhenTheEngineOutlivesTheTimeout() {
        val (h, c) = host(stopTimeoutMs = 200)
        val running = CountDownLatch(1)
        val release = CountDownLatch(1)
        // like a blocking libsignal DAO call on IO: cancellation can't interrupt it
        c.appScope().launch(Dispatchers.IO) { withContext(NonCancellable) { running.countDown(); release.await(10, TimeUnit.SECONDS) } }
        assertTrue(running.await(5, TimeUnit.SECONDS))
        h.stop()
        assertFalse(h.lastStopClosedDatabase)
        release.countDown()
    }

    @Test fun uncaughtEngineFailuresAreLoggedWithoutTheirMessage() {
        val (h, c) = host()
        val records = CopyOnWriteArrayList<LogRecord>()
        val logged = CountDownLatch(1)
        val handler = object : Handler() {
            override fun publish(r: LogRecord) { records += r; logged.countDown() }
            override fun flush() {}
            override fun close() {}
        }
        val logger = Logger.getLogger("Engine")
        logger.addHandler(handler)
        try {
            c.appScope().launch { throw IllegalStateException("secret-text") }
            assertTrue(logged.await(5, TimeUnit.SECONDS))
            val text = records.joinToString { it.message + (it.thrown?.toString() ?: "") }
            assertTrue(text, IllegalStateException::class.java.name in text)
            assertFalse(text, "secret-text" in text)
            assertTrue("the scope survives", c.appScope().isActive)
        } finally {
            logger.removeHandler(handler)
            h.stop()
        }
    }

    @Test fun stopWithoutStart() {
        val (h, _) = host()
        h.stop()
        assertTrue(h.lastStopClosedDatabase)
    }
}
