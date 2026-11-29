package app.ottermsg.desktop

import app.ottermsg.core.crypto.BlobCipher
import app.ottermsg.core.data.media.IncomingAttachments
import app.ottermsg.core.data.media.MediaFiles
import app.ottermsg.core.data.media.MimeTypes
import app.ottermsg.core.data.platform.JvmAppDirs
import app.ottermsg.core.database.JvmDatabases
import app.ottermsg.core.database.entity.MessageEntity
import app.ottermsg.core.database.model.AttachmentState
import app.ottermsg.core.database.model.MessageKind
import app.ottermsg.core.database.model.MessageStatus
import app.ottermsg.core.database.tx
import app.ottermsg.proto.v1.Attachment
import app.ottermsg.proto.v1.FileShare
import com.google.protobuf.ByteString
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** D151: the desktop build links the otter-android engine (composite build) and runs it on desktop JVM. */
class EngineLinkTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun engineStoresIncomingFileParts() = runBlocking {
        val db = JvmDatabases.inMemory()
        try {
            val files = MediaFiles(JvmAppDirs(tmp.root))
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
        } finally { db.close() }
    }
}
