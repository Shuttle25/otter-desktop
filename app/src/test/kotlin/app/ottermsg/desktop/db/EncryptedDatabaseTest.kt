package app.ottermsg.desktop.db

import app.ottermsg.core.crypto.BlobCipher
import app.ottermsg.core.data.media.IncomingAttachments
import app.ottermsg.core.data.media.MediaFiles
import app.ottermsg.core.data.media.MimeTypes
import app.ottermsg.core.data.platform.JvmAppDirs
import app.ottermsg.core.database.OtterDatabase
import app.ottermsg.core.database.entity.MessageEntity
import app.ottermsg.core.database.entity.SettingEntity
import app.ottermsg.core.database.model.AttachmentState
import app.ottermsg.core.database.model.MessageKind
import app.ottermsg.core.database.model.MessageStatus
import app.ottermsg.core.database.tx
import app.ottermsg.proto.v1.Attachment
import app.ottermsg.proto.v1.FileShare
import com.google.protobuf.ByteString
import androidx.sqlite.SQLITE_DATA_BLOB
import androidx.sqlite.SQLITE_DATA_FLOAT
import androidx.sqlite.SQLITE_DATA_INTEGER
import androidx.sqlite.SQLITE_DATA_NULL
import androidx.sqlite.SQLITE_DATA_TEXT
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** D154: the engine's Room database on an encrypted file (SQLite3MultipleCiphers, SQLCipher v4 scheme, raw key). */
class EncryptedDatabaseTest {
    @get:Rule val tmp = TemporaryFolder()

    private val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
    private val file by lazy { File(tmp.root, "otter.db") }

    private fun <R> withDb(k: ByteArray = key, block: suspend (OtterDatabase) -> R): R = runBlocking {
        val db = DesktopDatabase.open(file, k)
        try { block(db) } finally { db.close() }
    }

    private suspend fun put(db: OtterDatabase, k: String, v: String) = db.settingsDao().put(SettingEntity(k, v.encodeToByteArray()))
    private fun sha256(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes())

    @Test fun writesReadsObservesAndRollsBack() = withDb { db ->
        val dao = db.settingsDao()
        dao.put(SettingEntity("k", "v".encodeToByteArray()))
        assertEquals("v", dao.get("k")?.decodeToString())
        assertEquals("v", dao.observe("k").first()?.decodeToString())
        try {
            db.tx { dao.put(SettingEntity("x", "1".encodeToByteArray())); error("boom") }
            fail("tx must rethrow")
        } catch (e: IllegalStateException) { assertEquals("boom", e.message) }
        assertNull(dao.get("x"))
        assertEquals("v", dao.get("k")?.decodeToString())
    }

    @Test fun reopensWithSameKey() {
        withDb { put(it, "k", "kept") }
        withDb { assertEquals("kept", it.settingsDao().get("k")?.decodeToString()) }
    }

    @Test fun wrongKeyFails() {
        withDb { put(it, "k", "v") }
        val before = sha256(file)
        val other = ByteArray(32).also { SecureRandom().nextBytes(it) }
        try {
            DesktopDatabase.open(file, other).close()
            fail("a wrong key must not open the database")
        } catch (_: WrongDatabaseKey) {}
        assertArrayEquals(before, sha256(file))
        withDb { assertEquals("v", it.settingsDao().get("k")?.decodeToString()) }
    }

    private fun assertNoPlaintext(files: List<File>) {
        for (f in files) {
            val text = String(f.readBytes(), Charsets.ISO_8859_1)
            assertFalse("${f.name} holds the plaintext marker", text.contains("otter-plain-marker"))
            assertFalse("${f.name} holds the plaintext schema", text.contains("CREATE TABLE"))
        }
    }
    private fun dbFiles() = file.parentFile.listFiles()!!.filter { it.name.startsWith(file.name) }

    @Test fun noPlaintextOnDisk() {
        withDb { db ->
            put(db, "marker", "otter-plain-marker")
            // while open, the write sits in the WAL (checkpointed and deleted on close): it must be encrypted too
            val wal = File(file.path + "-wal")
            assertTrue("Room runs the file database in WAL mode", wal.exists() && wal.length() > 0)
            assertNoPlaintext(dbFiles())
        }
        assertTrue(dbFiles().isNotEmpty())
        assertNoPlaintext(dbFiles())
        assertFalse(String(file.readBytes().copyOf(16), Charsets.ISO_8859_1).startsWith("SQLite format 3"))
    }

    @Test fun autoRollbackInsideTxLeavesDbUsable() = withDb { db ->
        val dao = db.settingsDao()
        dao.put(SettingEntity("k", "v".encodeToByteArray()))
        // a stale inTransaction() makes Room's recycle fail and the writer is never returned: later writes hang
        withTimeout(5_000) {
            // INSERT OR ROLLBACK on a duplicate key makes SQLite itself end the transaction Room opened
            try {
                db.useWriterConnection { c ->
                    c.immediateTransaction {
                        usePrepared("INSERT INTO settings VALUES ('a', x'01')") { it.step() }
                        usePrepared("INSERT OR ROLLBACK INTO settings VALUES ('k', x'02')") { it.step() }
                    }
                }
                fail("the conflicting insert must throw")
            } catch (_: androidx.sqlite.SQLiteException) {}
            dao.put(SettingEntity("after", "ok".encodeToByteArray()))
            assertEquals("ok", dao.get("after")?.decodeToString())
            db.tx { dao.put(SettingEntity("tx", "ok".encodeToByteArray())) }
            assertNull(dao.get("a"))
            assertEquals("v", dao.get("k")?.decodeToString())
            assertEquals("ok", dao.get("tx")?.decodeToString())
        }
    }

    @Test fun engineSmokeOnEncryptedFile() = withDb { db ->
        val files = MediaFiles(JvmAppDirs(tmp.newFolder("dirs")))
        val localId = db.messageDao().insert(MessageEntity(messageId = ByteArray(16) { 7 }, conversationId = 1,
            senderId = ByteArray(16) { 1 }, outgoing = false, sentMs = 1, receivedMs = 1, body = "",
            status = MessageStatus.DELIVERED, kind = MessageKind.FILE))
        val part = Attachment.newBuilder()
            .setBlobKey(ByteString.copyFrom(ByteArray(32) { 1 })).setKey(ByteString.copyFrom(ByteArray(32) { 2 }))
            .setDigest(ByteString.copyFrom(ByteArray(32) { 3 })).setSize(BlobCipher.ciphertextSize(3)).build()
        val share = FileShare.newBuilder().setName("a.pdf").setSize(3).addParts(part).build()
        db.tx { IncomingAttachments.insertParts(db, files, localId, share, MimeTypes { "application/pdf" }) }
        val parts = db.attachmentDao().parts(localId)
        assertEquals(1, parts.size)
        assertEquals(AttachmentState.REMOTE, parts[0].state)
        assertEquals("application/pdf", parts[0].mime)
    }

    @Test fun parallelReadersAndWriters() = withDb { db ->
        val dao = db.settingsDao()
        coroutineScope { (1..20).map { i ->
            async(Dispatchers.IO) {
                repeat(5) { r ->
                    dao.put(SettingEntity("k$i", "v$i-$r".encodeToByteArray()))
                    assertEquals("v$i-$r", dao.get("k$i")?.decodeToString())
                }
            }
        }.awaitAll() }
        for (i in 1..20) assertEquals("v$i-4", dao.get("k$i")?.decodeToString())
    }

    @Test fun driverTracksTransactionsAndColumns() {
        val props = org.sqlite.mc.SQLiteMCSqlCipherConfig.getV4Defaults().withRawUnsaltedKey(key).build().toProperties()
        JdbcSQLiteDriver(props).open(file.path).use { c ->
            fun exec(sql: String) = c.prepare(sql).use { it.step() }
            exec("CREATE TABLE t(i INTEGER, r REAL, s TEXT, b BLOB, n)")
            for (sql in listOf("INSERT INTO t(i) VALUES (0)", "BEGIN DEFERRED TRANSACTION", "END TRANSACTION")) c.prepare(sql).use {
                assertEquals(0, it.getColumnCount()); assertEquals(emptyList<String>(), it.getColumnNames())
                assertFalse(it.step())
                assertEquals(0, it.getColumnCount()); assertEquals(emptyList<String>(), it.getColumnNames())
                it.reset(); assertEquals(0, it.getColumnCount())
            }
            exec("DELETE FROM t")
            assertFalse(c.inTransaction())
            exec("BEGIN IMMEDIATE TRANSACTION"); assertTrue(c.inTransaction())
            exec("SAVEPOINT 'a'"); exec("RELEASE SAVEPOINT 'a'"); assertTrue(c.inTransaction())
            exec("SAVEPOINT 'b'"); exec("ROLLBACK TRANSACTION TO SAVEPOINT 'b'"); exec("RELEASE SAVEPOINT 'b'"); assertTrue(c.inTransaction())
            c.prepare("INSERT INTO t VALUES (?, ?, ?, ?, ?)").use {
                it.bindLong(1, 7); it.bindDouble(2, 1.5); it.bindText(3, "x"); it.bindBlob(4, byteArrayOf(1, 2)); it.bindNull(5)
                assertFalse(it.step())
            }
            exec("END TRANSACTION"); assertFalse(c.inTransaction())
            exec("BEGIN IMMEDIATE TRANSACTION"); exec("ROLLBACK TRANSACTION"); assertFalse(c.inTransaction())
            c.prepare("SELECT i, r, s, b, n FROM t").use { st ->
                assertEquals(listOf("i", "r", "s", "b", "n"), st.getColumnNames()) // before the first step
                assertTrue(st.step())
                assertEquals(listOf(SQLITE_DATA_INTEGER, SQLITE_DATA_FLOAT, SQLITE_DATA_TEXT, SQLITE_DATA_BLOB, SQLITE_DATA_NULL), (0..4).map(st::getColumnType))
                assertEquals(7L, st.getLong(0)); assertEquals(1.5, st.getDouble(1), 0.0); assertEquals("x", st.getText(2))
                assertArrayEquals(byteArrayOf(1, 2), st.getBlob(3)); assertTrue(st.isNull(4)); assertFalse(st.isNull(0))
                assertFalse(st.step())
                st.reset(); assertEquals(listOf("i", "r", "s", "b", "n"), st.getColumnNames()) // after the result set closed
                assertTrue(st.step()); assertFalse(st.step()) // reset re-executes
                assertEquals(5, st.getColumnCount())
            }
        }
    }
}
