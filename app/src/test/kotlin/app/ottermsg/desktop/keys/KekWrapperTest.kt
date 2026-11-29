package app.ottermsg.desktop.keys

import java.security.SecureRandom
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class KekWrapperTest {
    private val kek = ByteArray(32).also(SecureRandom()::nextBytes)
    private val w = KekWrapper { kek }
    private val secret = ByteArray(32) { it.toByte() }

    @Test fun roundTrip() {
        val wrapped = w.wrap(secret)
        assertEquals(12 + 32 + 16, wrapped.size)
        assertArrayEquals(secret, w.unwrap(wrapped))
    }

    @Test(expected = WrongKek::class) fun tamperFails() {
        val wrapped = w.wrap(secret)
        wrapped[20] = (wrapped[20].toInt() xor 1).toByte()
        w.unwrap(wrapped)
    }

    @Test(expected = WrongKek::class) fun otherKekFails() {
        KekWrapper { ByteArray(32) }.unwrap(w.wrap(secret))
    }

    @Test(expected = WrongKek::class) fun truncatedFails() { w.unwrap(ByteArray(5)) }

    @Test fun twoWrapsDiffer() { assertFalse(w.wrap(secret).contentEquals(w.wrap(secret))) }
}
