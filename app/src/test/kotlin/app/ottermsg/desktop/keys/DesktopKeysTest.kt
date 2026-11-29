package app.ottermsg.desktop.keys

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
