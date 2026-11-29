package app.ottermsg.desktop.e2e

import app.ottermsg.core.data.directory.UsernameLookup
import app.ottermsg.core.data.media.DownloadResult
import app.ottermsg.core.data.media.PickedFile
import app.ottermsg.core.data.media.SendFileResult
import app.ottermsg.core.database.entity.MessageEntity
import app.ottermsg.core.database.model.AttachmentState
import app.ottermsg.core.database.model.MessageKind
import app.ottermsg.core.network.ConnectionState
import app.ottermsg.desktop.di.DesktopComponent
import app.ottermsg.desktop.engine.EngineHost
import app.ottermsg.desktop.keys.FakeSecretStore
import app.ottermsg.desktop.platform.DesktopDirs
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.Timeout
import java.awt.image.BufferedImage
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.imageio.ImageIO

/**
 * DSK2: two desktop engines against a running throwaway two-node loopback network (plain ws://). Runs only when
 * OTTER_IT_INVITES names a folder with unused bootstrap invites `invite-1.txt` (A) and `invite-2.txt` (B).
 */
class TwoDesktopsIT {
    @get:Rule val tmp = TemporaryFolder()
    /** A hard bound: a blocked engine thread (not cancellable) must fail the run, not hang it. */
    @get:Rule val timeout: Timeout = Timeout.seconds(420)
    private val hosts = mutableListOf<EngineHost>()
    private val rng = SecureRandom()
    private val t0 = System.currentTimeMillis()

    private lateinit var invites: File

    @Before fun setUp() {
        val dir = System.getenv("OTTER_IT_INVITES")
        assumeTrue("OTTER_IT_INVITES not set", !dir.isNullOrBlank())
        invites = File(dir!!)
    }

    @After fun tearDown() { hosts.forEach { runCatching { it.stop() } } }

    private class Peer(val name: String, val host: EngineHost, val c: DesktopComponent)

    private fun peer(name: String): Peer {
        val root = tmp.newFolder(name)
        val h = EngineHost(DesktopDirs(File(root, "data"), File(root, "cache")), FakeSecretStore(), allowPlaintext = true, versionCode = 1)
        hosts += h
        val b = h.boot()
        check(b is EngineHost.Boot.Ready) { "boot $name: $b" }
        return Peer(name, h, b.component)
    }

    private fun step(what: String) = println("[IT +${(System.currentTimeMillis() - t0) / 1000.0}s] $what")

    private suspend fun register(p: Peer, invite: String, username: String) {
        val link = File(invites, invite).readText().trim()
        // as the phone's onboarding: a fresh random 32-byte seed (OnboardingViewModel)
        val seed = ByteArray(32).also(rng::nextBytes)
        val r = p.c.registrar().register(link, "IT ${p.name}", username, seed)
        check(r.isSuccess) { "register ${p.name}: ${r.exceptionOrNull()?.let { it.javaClass.simpleName + ": " + it.message }}" }
    }

    private suspend fun diag(vararg ps: Peer): String = buildString {
        for (p in ps) {
            appendLine("${p.name}: connection=${p.c.syncEngine().connection.value.javaClass.simpleName}")
            for (m in p.c.database().messageDao().all()) {
                val parts = p.c.database().attachmentDao().parts(m.localId).map { it.state }
                appendLine("  #${m.localId} conv=${m.conversationId} kind=${m.kind} out=${m.outgoing} status=${m.status} parts=$parts")
            }
        }
    }

    private suspend fun <T : Any> waitFor(what: String, timeoutMs: Long, vararg ps: Peer, probe: suspend () -> T?): T {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            probe()?.let { step("$what: ok"); return it }
            if (System.currentTimeMillis() > end) throw AssertionError("timed out after ${timeoutMs / 1000} s: $what\n${diag(*ps)}")
            delay(200)
        }
    }

    private suspend fun incoming(p: Peer, kind: Int, match: (MessageEntity) -> Boolean = { true }) =
        p.c.database().messageDao().all().firstOrNull { !it.outgoing && it.kind == kind && match(it) }

    private class FilePick(private val f: File) : PickedFile {
        override fun nameAndSize() = f.name to f.length()
        override fun open(): InputStream = f.inputStream()
    }

    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b)

    @Test fun twoDesktopsTalk() = runBlocking {
        val a = peer("A")
        val b = peer("B")
        val suffix = { ByteArray(4).also(rng::nextBytes).joinToString("") { "%02x".format(it) } }
        val nameA = "it_a_${suffix()}"
        val nameB = "it_b_${suffix()}"
        register(a, "invite-1.txt", nameA); step("A registered")
        register(b, "invite-2.txt", nameB); step("B registered")
        a.host.start(); b.host.start()
        for (p in listOf(a, b)) waitFor("${p.name} online", 30_000, p) { p.c.syncEngine().connection.value as? ConnectionState.Online }

        // A finds B and opens a chat
        val found = waitFor("A finds @$nameB", 30_000, a) {
            val (person, r) = a.c.personFinder().find("@$nameB")
            if (r is UsernameLookup.Result.NotFound || r is UsernameLookup.Result.Offline) null
            else checkNotNull(person) { "lookup: $r" }
        }
        val bId = found.contact.userId
        val cidA = a.c.personFinder().chatWith(bId)

        // text both ways
        assertNotNull(a.c.conversations().sendText(cidA, "hello from A"))
        val atB = waitFor("B receives text", 30_000, a, b) { incoming(b, MessageKind.TEXT) { it.body == "hello from A" } }
        val cidB = atB.conversationId
        assertNotNull(b.c.conversations().sendText(cidB, "hello from B"))
        waitFor("A receives reply", 30_000, a, b) { incoming(a, MessageKind.TEXT) { it.body == "hello from B" } }

        // a photo, auto-downloaded on B (Wi-Fi policy; the desktop network counts as unmetered)
        val jpeg = File(tmp.newFolder("photo"), "pic.jpg").also { f ->
            val img = BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB)
            for (y in 0 until 480) for (x in 0 until 640) img.setRGB(x, y, (x * 255 / 640 shl 16) or (y * 255 / 480 shl 8) or rng.nextInt(64))
            check(ImageIO.write(img, "jpg", f))
        }
        assertNotNull("sendPhoto", a.c.conversations().sendPhoto(cidA, jpeg, "a photo"))
        val photo = waitFor("B gets a PHOTO message", 30_000, a, b) { incoming(b, MessageKind.PHOTO) }
        waitFor("B downloads the photo", 60_000, a, b) {
            b.c.database().attachmentDao().forMessage(photo.localId)?.takeIf { it.state == AttachmentState.DOWNLOADED }
        }

        // a 3 MB file, downloaded on request and read back through openForSave
        val bytes = ByteArray(3 * 1024 * 1024).also(rng::nextBytes)
        val file = File(tmp.newFolder("send"), "random.bin").also { it.writeBytes(bytes) }
        val (res, sentId) = a.c.fileSender().sendFile(cidA, FilePick(file), "")
        assertEquals(SendFileResult.Ok, res); assertNotNull(sentId)
        val fileMsg = waitFor("B gets a FILE message", 30_000, a, b) { incoming(b, MessageKind.FILE) }
        assertEquals(DownloadResult.Ok, waitFor("B starts the file download", 60_000, a, b) {
            b.c.fileTransfers().downloadFile(fileMsg.localId).takeIf { it == DownloadResult.Ok }
        })
        waitFor("B downloads the file", 90_000, a, b) {
            b.c.database().attachmentDao().parts(fileMsg.localId).takeIf { ps -> ps.isNotEmpty() && ps.all { it.state == AttachmentState.DOWNLOADED } }
        }
        val (share, reader) = checkNotNull(b.c.fileTransfers().openForSave(fileMsg.localId)) { "openForSave" }
        val got = reader.use { r ->
            val out = ByteArray(r.size.toInt()); val buf = ByteArray(64 * 1024); var off = 0L
            while (off < r.size) {
                val n = r.read(off, buf, minOf(buf.size.toLong(), r.size - off).toInt())
                check(n > 0) { "short read at $off of ${r.size}" }
                buf.copyInto(out, off.toInt(), 0, n); off += n
            }
            out
        }
        assertEquals("random.bin", share.name)
        assertEquals(bytes.size, got.size)
        assertArrayEquals("sha256", sha256(bytes), sha256(got))
        step("file sha256 matches")

        // a group with B
        val gcid = a.c.groups().create("IT group", family = false, members = listOf(bId))
        assertNotNull(a.c.conversations().sendText(gcid, "hello group"))
        val gm = waitFor("B receives the group message", 30_000, a, b) { incoming(b, MessageKind.TEXT) { it.body == "hello group" } }
        assertNotNull("group conversation", b.c.database().conversationDao().get(gm.conversationId)?.groupId)

        b.host.stop(); a.host.stop(); hosts.clear()
        step("both stopped")
    }
}
