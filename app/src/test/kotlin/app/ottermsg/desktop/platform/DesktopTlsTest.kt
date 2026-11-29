package app.ottermsg.desktop.platform

import app.ottermsg.core.network.PinnedTrustManager
import app.ottermsg.core.network.spkiPin
import java.net.InetAddress
import java.net.Socket
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Principal
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.CertificateParsingException
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509KeyManager
import kotlin.concurrent.thread
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.DERBitString
import org.bouncycastle.asn1.DEROctetString
import org.bouncycastle.asn1.DERSequence
import org.bouncycastle.asn1.x500.RDN
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.Extensions
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.asn1.x509.Time
import org.bouncycastle.asn1.x509.V3TBSCertificateGenerator
import org.bouncycastle.asn1.x9.X9ObjectIdentifiers
import org.conscrypt.Conscrypt
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.BeforeClass
import org.junit.Test

/** Pinned TLS to a node whose certificate has an empty subject and issuer, as otter-server issues for a bare IP. */
class DesktopTlsTest {
    companion object {
        private val keys: KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        private val der: ByteArray = nodeStyleCertificate(keys)

        @BeforeClass @JvmStatic fun install() { assertTrue(DesktopTls.install()) }

        /** Like Go's `pinning.IssueCert` with no host names: self-signed, empty names, the IP only in the SAN. */
        private fun nodeStyleCertificate(kp: KeyPair): ByteArray {
            val empty = X500Name(arrayOf<RDN>())
            val alg = AlgorithmIdentifier(X9ObjectIdentifiers.ecdsa_with_SHA256)
            val now = System.currentTimeMillis()
            val tbs = V3TBSCertificateGenerator().apply {
                setSerialNumber(ASN1Integer(1)); setSignature(alg); setIssuer(empty); setSubject(empty)
                setStartDate(Time(Date(now - 3_600_000))); setEndDate(Time(Date(now + 86_400_000)))
                setSubjectPublicKeyInfo(SubjectPublicKeyInfo.getInstance(kp.public.encoded))
                setExtensions(Extensions(arrayOf(Extension(Extension.subjectAlternativeName, true,
                    DEROctetString(GeneralNames(GeneralName(GeneralName.iPAddress, "127.0.0.1")))))))
            }.generateTBSCertificate()
            val sig = Signature.getInstance("SHA256withECDSA").apply { initSign(kp.private); update(tbs.getEncoded("DER")) }.sign()
            return DERSequence(arrayOf(tbs, alg, DERBitString(sig))).encoded
        }
    }

    @Volatile private var serverError: Throwable? = null

    /** A one-connection TLS server (Conscrypt can hold the certificate the JDK cannot parse); returns its port. */
    private fun serveOnce(): Int {
        val provider = Conscrypt.newProvider()
        val cert = CertificateFactory.getInstance("X.509", provider).generateCertificate(der.inputStream()) as X509Certificate
        val km = object : X509KeyManager {
            override fun chooseServerAlias(t: String?, i: Array<out Principal>?, s: Socket?) = "node"
            override fun getCertificateChain(alias: String?) = arrayOf(cert)
            override fun getPrivateKey(alias: String?): PrivateKey = keys.private
            override fun getClientAliases(t: String?, i: Array<out Principal>?) = null
            override fun chooseClientAlias(t: Array<out String>?, i: Array<out Principal>?, s: Socket?) = null
            override fun getServerAliases(t: String?, i: Array<out Principal>?) = arrayOf("node")
        }
        val ctx = SSLContext.getInstance("TLS", provider).apply { init(arrayOf(km), null, null) }
        val server = ctx.serverSocketFactory.createServerSocket(0, 1, InetAddress.getLoopbackAddress()) as SSLServerSocket
        thread(isDaemon = true) {
            server.use { s -> runCatching { (s.accept() as SSLSocket).use { it.startHandshake() } }
                .onFailure { serverError = it } }
        }
        return server.localPort
    }

    private fun handshake(ctx: SSLContext, port: Int) =
        (ctx.socketFactory.createSocket("127.0.0.1", port) as SSLSocket).use { it.startHandshake(); it.session.protocol }

    private fun pin(): ByteArray = spkiPin(CertificateFactory.getInstance("X.509", Conscrypt.newProvider())
        .generateCertificate(der.inputStream()) as X509Certificate)

    @Test fun theEnginesPinnedContextConnects() {
        val got = runCatching { handshake(PinnedTrustManager(listOf(pin())).sslContext(), serveOnce()) }
        assertTrue("client: $got, server: $serverError", got.getOrNull() == "TLSv1.3")
    }

    @Test fun aWrongPinIsStillRefused() {
        val ctx = PinnedTrustManager(listOf(ByteArray(32))).sslContext()
        try { handshake(ctx, serveOnce()); fail("connected with a wrong pin") } catch (_: SSLHandshakeException) {}
    }

    @Test fun theJdksOwnParserRefusesTheCertificate() { // why DesktopTls exists (SunJSSE parses with this factory)
        try {
            CertificateFactory.getInstance("X.509", "SUN").generateCertificate(der.inputStream()); fail("the JDK parsed an empty issuer name")
        } catch (e: java.security.cert.CertificateException) {
            assertTrue(e.toString(), generateSequence<Throwable>(e) { it.cause }.any { it is CertificateParsingException || "issuer" in it.message.orEmpty() })
        }
    }

    @Test fun keysSavedBeforeConscryptStillOpen() { // KekWrapper/DesktopKeys take the default provider: AES-GCM and HMAC
        val k = javax.crypto.spec.SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
        val spec = javax.crypto.spec.GCMParameterSpec(128, ByteArray(12) { 7 })
        val sealed = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding", "SunJCE").apply { init(javax.crypto.Cipher.ENCRYPT_MODE, k, spec) }
            .doFinal("db key".toByteArray())
        val now = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding").apply { init(javax.crypto.Cipher.DECRYPT_MODE, k, spec) }
        assertTrue(now.provider.name == "Conscrypt" && String(now.doFinal(sealed)) == "db key")
        val mac = { p: String? -> (if (p == null) javax.crypto.Mac.getInstance("HmacSHA256") else javax.crypto.Mac.getInstance("HmacSHA256", p))
            .apply { init(javax.crypto.spec.SecretKeySpec(ByteArray(32), "HmacSHA256")) }.doFinal("kek".toByteArray()) }
        assertTrue(mac("SunJCE").contentEquals(mac(null)))
    }
}
