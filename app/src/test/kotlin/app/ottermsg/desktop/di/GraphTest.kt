package app.ottermsg.desktop.di

import app.ottermsg.desktop.engine.EngineHost
import app.ottermsg.desktop.keys.FakeSecretStore
import app.ottermsg.desktop.platform.DesktopDirs
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GraphTest {
    @get:Rule val tmp = TemporaryFolder()
    private var host: EngineHost? = null

    @After fun tearDown() { host?.stop() }

    private fun boot(): DesktopComponent {
        val root = tmp.newFolder("data")
        val h = EngineHost(DesktopDirs(root, tmp.newFolder("cache")), FakeSecretStore(), allowPlaintext = false, versionCode = 1)
        host = h
        val b = h.boot()
        assertTrue("boot: $b", b is EngineHost.Boot.Ready)
        return (b as EngineHost.Boot.Ready).component
    }

    @Test fun everyEntryResolves() {
        val c = boot()
        val entries = listOf(
            c::conversations, c::messages, c::fileSender, c::personFinder, c::groups, c::registrar, c::restorer,
            c::sharedMedia, c::fileTransfers, c::mediaTransfers, c::mediaFiles, c::syncEngine, c::foregroundSync, c::accounts,
            c::settings, c::appLock, c::news, c::backups, c::invites, c::profile, c::activeConversation, c::appVisibility,
            c::seedVault, c::mediaSweeper, c::liveShares, c::messageAlerts, c::database, c::appScope,
        )
        for (e in entries) assertNotNull(e.name, e())
        // singletons stay single: the screens and the engine must share one instance
        assertSame(c.syncEngine(), c.syncEngine())
        assertSame(c.messages(), c.conversations())
        assertSame(c.messages(), c.fileSender())
    }

    @Test fun freshInstallHasNoAccount() {
        val c = boot()
        assertNull(runBlocking { c.accounts().load() })
    }

    @Test fun databaseIsEncryptedUnderTheDataFolder() {
        val c = boot()
        runBlocking { c.settings().setPushAvailable(false) } // forces the file to be written
        val f = host!!.databaseFile
        assertEquals(tmp.root.resolve("data"), f.parentFile)
        assertTrue(f.exists())
        val head = f.readBytes().copyOf(16).decodeToString()
        assertTrue("plaintext SQLite header", !head.startsWith("SQLite format 3"))
    }

    @Test fun startAndStopWithoutAccount() {
        boot()
        host!!.start()
        host!!.stop()
        host = null
    }
}
