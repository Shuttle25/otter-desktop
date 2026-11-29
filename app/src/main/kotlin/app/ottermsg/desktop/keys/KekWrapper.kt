package app.ottermsg.desktop.keys

import app.ottermsg.core.database.key.KeyWrapper
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** The wrapped secret does not open under this KEK (other KEK, or the blob was damaged). */
class WrongKek : Exception("the key does not open this secret")

/** D153: AES-256-GCM under a 32-byte KEK. Output: nonce(12) ‖ ciphertext+tag(16). */
class KekWrapper(private val kek: () -> ByteArray) : KeyWrapper {
    override fun wrap(plain: ByteArray): ByteArray {
        val nonce = ByteArray(NONCE).also(random::nextBytes)
        return nonce + cipher(Cipher.ENCRYPT_MODE, nonce).doFinal(plain)
    }

    override fun unwrap(wrapped: ByteArray): ByteArray {
        if (wrapped.size < NONCE + TAG) throw WrongKek()
        return try {
            cipher(Cipher.DECRYPT_MODE, wrapped.copyOf(NONCE)).doFinal(wrapped, NONCE, wrapped.size - NONCE)
        } catch (e: GeneralSecurityException) {
            throw WrongKek()
        }
    }

    private fun cipher(mode: Int, nonce: ByteArray): Cipher {
        val k = kek()
        require(k.size == 32) { "the KEK must be 32 bytes" }
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, SecretKeySpec(k, "AES"), GCMParameterSpec(TAG * 8, nonce)) }
    }

    private companion object {
        const val NONCE = 12
        const val TAG = 16
        val random = SecureRandom()
    }
}
