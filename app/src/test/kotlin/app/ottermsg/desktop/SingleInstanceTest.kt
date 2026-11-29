package app.ottermsg.desktop

import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SingleInstanceTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun secondLaunchAsksTheFirstToShowItself() = runBlocking {
        val root = tmp.newFolder("data")
        val first = SingleInstance.claim(root) as SingleInstance.Result.First
        first.instance.use { inst ->
            assertTrue(File(root, "instance.port").readText().toInt() > 0)
            val shown = async { withTimeout(5_000) { inst.showRequests.first() } }
            yield()
            assertEquals(SingleInstance.Result.Other(notified = true), SingleInstance.claim(root))
            shown.await()
        }
        assertFalse("the port file goes with the instance", File(root, "instance.port").exists())
        // once the first is gone, the next launch is the first again
        val again = SingleInstance.claim(root)
        assertTrue(again is SingleInstance.Result.First)
        (again as SingleInstance.Result.First).instance.close()
    }

    @Test fun otherDataFoldersDoNotInterfere() {
        val a = SingleInstance.claim(tmp.newFolder("a")) as SingleInstance.Result.First
        val b = SingleInstance.claim(tmp.newFolder("b")) as SingleInstance.Result.First
        a.instance.close(); b.instance.close()
    }

    @Test fun aStalePortFileGivesUpInTime() {
        val root = tmp.newFolder("stale")
        val first = SingleInstance.claim(root) as SingleInstance.Result.First
        first.instance.use {
            File(root, "instance.port").writeText("1") // nobody listens there
            assertEquals(SingleInstance.Result.Other(notified = false), SingleInstance.claim(root, notifyTimeoutMs = 300))
        }
    }
}

class SingleInstanceInputTest {
    @get:org.junit.Rule val tmp = TemporaryFolder()

    private fun send(root: File, bytes: ByteArray) {
        val port = File(root, "instance.port").readText().toInt()
        java.net.Socket(java.net.InetAddress.getLoopbackAddress(), port).use { s ->
            runCatching { s.getOutputStream().apply { write(bytes); flush() } }
        }
    }

    @Test fun garbageAndOversizedRequestsAreIgnored() = runBlocking {
        val root = tmp.newFolder("data")
        val inst = (SingleInstance.claim(root) as SingleInstance.Result.First).instance
        inst.use {
            val shown = mutableListOf<Unit>()
            val job = launch(kotlinx.coroutines.Dispatchers.Default) { inst.showRequests.collect { shown += it } }
            kotlinx.coroutines.delay(100)
            send(root, "hello\n".toByteArray())
            send(root, ByteArray(1 shl 20) { 's'.code.toByte() }) // 1 MiB, no newline
            send(root, ("show" + " ".repeat(40) + "\n").toByteArray()) // too long, even though it starts with show
            send(root, byteArrayOf(0, -1, 10))
            kotlinx.coroutines.delay(300)
            assertTrue(shown.isEmpty())
            send(root, "show\n".toByteArray()) // still serving
            withTimeout(5_000) { while (shown.isEmpty()) kotlinx.coroutines.delay(20) }
            job.cancel()
        }
    }
}
