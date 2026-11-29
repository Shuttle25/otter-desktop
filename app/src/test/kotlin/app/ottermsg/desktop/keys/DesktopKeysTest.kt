package app.ottermsg.desktop.keys

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class DesktopKeysTest {
    private val root = Files.createTempDirectory("keys").toFile()
    private val keysDir = File(root, "keys")
    private val noBackup = File(root, "nobackup")
    private val store = FakeSecretStore()

    private fun keys(s: SecretStore? = store) = DesktopKeys(keysDir, noBackup, s)

    @Test fun firstRunCreatesKekAndDbKey_secondRunSameKey() {
        val k1 = keys()
        assertEquals(KeyState.Ready, k1.state())
        val db = k1.dbKey()
        assertEquals(32, db.size)
        assertNotNull(store.items["kek"])
        assertTrue(File(noBackup, "db.key").exists())
        val k2 = keys()
        assertEquals(KeyState.Ready, k2.state())
        assertArrayEquals(db, k2.dbKey())
        assertNoPlainSecrets(db, store.items["kek"]!!)
    }

    @Test fun seedWrapperRoundTrip() {
        val k = keys()
        val seed = ByteArray(16) { it.toByte() }
        val enc = k.seedWrapper().wrap(seed)
        assertArrayEquals(seed, keys().seedWrapper().unwrap(enc))
        // the seed and the db key are wrapped under different subkeys
        val db = k.dbKey()
        val dbWrapped = File(noBackup, "db.key").readBytes()
        try { k.seedWrapper().unwrap(dbWrapped); throw AssertionError("seed wrapper opened the db key") } catch (_: WrongKek) {}
        assertArrayEquals(db, keys().dbKey())
    }

    @Test fun kekGoneFromStore_isKeyStoreLost() {
        keys().dbKey()
        store.items.clear()
        val k = keys()
        assertEquals(KeyState.KeyStoreLost, k.state())
        try { k.dbKey(); throw AssertionError("dbKey with a lost key store") } catch (_: IllegalStateException) {}
        assertTrue("db.key must stay for a later restore", File(noBackup, "db.key").exists())
        assertTrue(store.items.isEmpty())
    }

    @Test fun osModeButNoStoreNow_isKeyStoreLost() {
        keys().dbKey()
        assertEquals(KeyState.KeyStoreLost, keys(null).state())
    }

    @Test fun startPasswordMode() {
        val k1 = keys(null)
        assertEquals(KeyState.NeedsStartPassword(firstTime = true), k1.state())
        k1.setStartPassword("correct horse".toCharArray())
        assertEquals(KeyState.Ready, k1.state())
        val db = k1.dbKey()

        val k2 = keys(null)
        assertEquals(KeyState.NeedsStartPassword(firstTime = false), k2.state())
        assertFalse(k2.unlockWithStartPassword("wrong".toCharArray()))
        assertEquals(KeyState.NeedsStartPassword(firstTime = false), k2.state())
        assertTrue(k2.unlockWithStartPassword("correct horse".toCharArray()))
        assertEquals(KeyState.Ready, k2.state())
        assertArrayEquals(db, k2.dbKey())
        assertTrue(File(keysDir, "start.salt").exists())
        assertTrue(File(keysDir, "start.check").exists())
        // a key store appearing later does not switch modes behind the user's back
        assertEquals(KeyState.NeedsStartPassword(firstTime = false), keys(store).state())
        assertTrue(store.items.isEmpty())
        assertNoPlainSecrets(db)
    }

    @Test fun lockedStateRefusesKeys() {
        val k = keys(null)
        try { k.dbKey(); throw AssertionError("dbKey before a start password") } catch (_: IllegalStateException) {}
        assertFalse(File(noBackup, "db.key").exists())
    }

    @Test fun dbKeyWithoutMode_isKeyStoreLost_neverReKeyed() {
        noBackup.mkdirs()
        val stray = byteArrayOf(1, 2, 3)
        File(noBackup, "db.key").writeBytes(stray)
        for (s in listOf(store, null)) {
            val k = keys(s)
            assertEquals(KeyState.KeyStoreLost, k.state())
            try { k.dbKey(); throw AssertionError("re-keyed") } catch (_: IllegalStateException) {}
            try { k.setStartPassword("pw".toCharArray()); throw AssertionError("re-keyed") } catch (_: IllegalStateException) {}
        }
        assertTrue(store.items.isEmpty())
        assertFalse(File(keysDir, "mode").exists())
        assertArrayEquals(stray, File(noBackup, "db.key").readBytes())
    }

    @Test fun storeErrors_areUnavailable_notLost() {
        val db = keys().dbKey()
        store.failure = { SecretStoreException("Secret Service lookup failed: locked") }
        val k = keys()
        assertEquals(KeyState.KeyStoreUnavailable, k.state())
        try { k.dbKey(); throw AssertionError("dbKey while unavailable") } catch (_: IllegalStateException) {}
        store.failure = { RuntimeException("Win32Exception-like") }
        assertEquals(KeyState.KeyStoreUnavailable, k.state())
        store.failure = null // retry after the user unlocked the keyring
        assertEquals(KeyState.Ready, k.state())
        assertArrayEquals(db, k.dbKey())
        assertTrue(store.items.containsKey("kek"))
    }

    @Test fun missingNativeLibrary_isUnavailable() {
        val db = keys().dbKey()
        store.failure = { UnsatisfiedLinkError("libsecret-1") }
        val k = keys()
        assertEquals(KeyState.KeyStoreUnavailable, k.state())
        try { k.dbKey(); throw AssertionError("dbKey while unavailable") } catch (_: KeyStoreUnavailableException) {}
        store.failure = null
        assertArrayEquals(db, k.dbKey())
    }

    @Test fun firstRunStoreErrors_areTyped() {
        for (f in listOf<() -> Throwable>({ UnsatisfiedLinkError("libsecret-1") }, { SecretStoreException("locked") })) {
            store.failure = f
            val k = keys()
            assertEquals(KeyState.Ready, k.state()) // first run does not touch the store in state()
            try { k.dbKey(); throw AssertionError("dbKey with a failing store") } catch (_: KeyStoreUnavailableException) {}
            try { k.seedWrapper(); throw AssertionError("seedWrapper with a failing store") } catch (_: KeyStoreUnavailableException) {}
            assertFalse(File(keysDir, "mode").exists())
            assertFalse(File(noBackup, "db.key").exists())
        }
        store.failure = null
        assertEquals(32, keys().dbKey().size)
    }

    @Test fun kekLoadedOnceByState() {
        keys().dbKey()
        store.loads = 0
        val k = keys()
        assertEquals(KeyState.Ready, k.state())
        k.dbKey(); k.seedWrapper().wrap(byteArrayOf(1)); k.state()
        assertEquals(1, store.loads)
    }

    @Test fun parallelFirstRun_oneDbKey() {
        val k = keys()
        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        val results = (1..16).map { pool.submit<ByteArray> { start.await(); k.dbKey() } }
        start.countDown()
        val keys = results.map { it.get(30, TimeUnit.SECONDS) }
        pool.shutdown()
        keys.forEach { assertArrayEquals(keys[0], it) }
        assertArrayEquals(keys[0], keys().dbKey())
    }

    @Test fun privatePermissions() {
        keys().dbKey()
        fun perms(f: File) = PosixFilePermissions.toString(Files.getPosixFilePermissions(f.toPath()))
        assertEquals("rwx------", perms(keysDir))
        assertEquals("rwx------", perms(noBackup))
        assertEquals("rw-------", perms(File(noBackup, "db.key")))
        assertEquals("rw-------", perms(File(keysDir, "mode")))
    }

    @Test fun startPasswordIsWiped() {
        val pw = "secret pw".toCharArray()
        keys(null).setStartPassword(pw)
        assertTrue(pw.all { it == '\u0000' })
        val again = "secret pw".toCharArray()
        assertTrue(keys(null).unlockWithStartPassword(again))
        assertTrue(again.all { it == '\u0000' })
    }

    @Test fun chooseStoreFollowsMode_withoutProbing() {
        val dataDir = Files.createTempDirectory("data").toFile()
        val k = File(dataDir, "keys").apply { mkdirs() }
        File(k, "mode").writeText("os")
        assertTrue(DesktopKeys.chooseStore(dataDir) is LibsecretStore) // Linux; no probe item written
        File(k, "mode").writeText("password")
        assertEquals(null, DesktopKeys.chooseStore(dataDir))
    }

    @Test fun keyringItemsArePerDataFolder() {
        val a = Files.createTempDirectory("a").toFile()
        val id = LibsecretStore.rootId(a)
        assertTrue(id.matches(Regex("[0-9a-f]{16}")))
        assertEquals(id, LibsecretStore.rootId(File(a, "x/..")))
        assertFalse(id == LibsecretStore.rootId(Files.createTempDirectory("b").toFile()))
    }

    private fun assertNoPlainSecrets(vararg secrets: ByteArray) {
        val files = listOf(keysDir, noBackup).flatMap { it.walk().filter(File::isFile).toList() }
        assertTrue(files.isNotEmpty())
        for (f in files) {
            val content = f.readBytes()
            val text = String(content, Charsets.ISO_8859_1)
            for (s in secrets) {
                assertFalse("raw secret in ${f.name}", text.contains(String(s, Charsets.ISO_8859_1)))
                assertFalse("hex secret in ${f.name}", text.lowercase().contains(s.joinToString("") { "%02x".format(it) }))
                assertFalse("base64 secret in ${f.name}", text.contains(java.util.Base64.getEncoder().encodeToString(s)))
            }
        }
    }
}
