package app.ottermsg.desktop.keys

import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Talks to the real Secret Service: `OTTER_IT_KEYRING=1 ./gradlew :app:test --tests '*LibsecretStoreIT'`. */
class LibsecretStoreIT {
    @Test fun saveLoadDelete() {
        assumeTrue(System.getenv("OTTER_IT_KEYRING") == "1")
        val root = Files.createTempDirectory("otter-it").toFile()
        val store = LibsecretStore(root)
        val other = LibsecretStore(Files.createTempDirectory("otter-it2").toFile())
        assertTrue(store.available())
        val name = "it-" + UUID.randomUUID().toString().take(8)
        val value = ByteArray(32) { (it * 7).toByte() }
        try {
            assertNull(store.load(name))
            store.save(name, value)
            assertArrayEquals(value, store.load(name))
            assertNull("another data folder has its own items", other.load(name))
            store.save(name, byteArrayOf(1, 2))
            assertArrayEquals(byteArrayOf(1, 2), store.load(name))
        } finally {
            store.delete(name)
        }
        assertNull(store.load(name))
        store.delete(name) // deleting a missing item is fine
    }
}
