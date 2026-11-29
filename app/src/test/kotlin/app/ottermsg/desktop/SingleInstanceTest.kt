package app.ottermsg.desktop

import kotlinx.coroutines.async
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
