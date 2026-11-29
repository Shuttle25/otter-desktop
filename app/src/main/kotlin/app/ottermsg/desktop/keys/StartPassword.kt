package app.ottermsg.desktop.keys

import java.io.File
import java.security.SecureRandom
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters

/**
 * D153: the KEK derived from a start password when there is no OS key store. Argon2id (m=64 MiB, t=3, p=1) over
 * `start.salt`; `start.check` holds a constant sealed under a KEK subkey so a wrong password is caught before the database.
 */
class StartPassword(private val keysDir: File) {
    private val saltFile get() = File(keysDir, "start.salt")
    private val checkFile get() = File(keysDir, "start.check")

    fun isSet(): Boolean = saltFile.exists() && checkFile.exists()

    /** Creates a fresh salt and verifier for [pw]; returns the KEK. */
    fun set(pw: CharArray): ByteArray {
        require(pw.isNotEmpty()) { "empty start password" }
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val kek = derive(pw, salt)
        writeAtomically(saltFile, salt)
        writeAtomically(checkFile, withCheckKey(kek) { it.wrap(CHECK) })
        return kek
    }

    /** The KEK for [pw], or null when the password is wrong. */
    fun unlock(pw: CharArray): ByteArray? {
        check(isSet()) { "no start password set" }
        val kek = derive(pw, saltFile.readBytes())
        val ok = try { withCheckKey(kek) { it.unwrap(checkFile.readBytes()) }.contentEquals(CHECK) } catch (_: WrongKek) { false }
        if (!ok) kek.fill(0)
        return kek.takeIf { ok }
    }

    /** The verifier is sealed under a subkey, not the KEK itself. */
    private inline fun <T> withCheckKey(kek: ByteArray, f: (KekWrapper) -> T): T {
        val k = DesktopKeys.hmac(kek, "otter-desktop start check")
        try { return f(KekWrapper { k }) } finally { k.fill(0) }
    }

    private fun derive(pw: CharArray, salt: ByteArray): ByteArray {
        val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withSalt(salt).withMemoryAsKB(64 * 1024).withIterations(3).withParallelism(1).build()
        return ByteArray(32).also { Argon2BytesGenerator().apply { init(params) }.generateBytes(pw, it) }
    }

    private companion object {
        val CHECK = "otter-desktop start password v1".toByteArray()
    }
}
