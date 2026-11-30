package app.ottermsg.desktop.ui.main

import app.ottermsg.core.data.media.DownloadResult
import app.ottermsg.core.data.media.FileKind
import app.ottermsg.core.data.media.FileState
import app.ottermsg.core.data.media.FileUi
import app.ottermsg.core.data.media.PhotoEdit
import app.ottermsg.core.data.media.PickedFile
import app.ottermsg.core.data.media.SendFileResult
import app.ottermsg.core.database.entity.AttachmentEntity
import app.ottermsg.core.database.entity.LiveLocationEntity
import app.ottermsg.core.database.model.AttachmentState
import app.ottermsg.core.database.model.MessageKind
import app.ottermsg.desktop.res.Res
import app.ottermsg.desktop.res.*
import app.ottermsg.proto.v1.Location
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.File
import java.time.ZoneOffset

class FakeMedia(private val tmp: File) : ConversationMedia {
    var fileResult: Pair<SendFileResult, Long?> = SendFileResult.Ok to 200L
    val originalResults = ArrayDeque<Pair<SendFileResult, Long?>>()
    val files = mutableListOf<Pair<String, String>>()
    val originals = mutableListOf<Triple<File, String, Boolean>>()
    /** D159: the edit each sendOriginalPhoto got. */
    val originalEdits = mutableListOf<PhotoEdit?>()
    var download = DownloadResult.Ok
    var opens = true
    var saved: File? = null
    val photosFlow = MutableStateFlow<Map<Long, AttachmentEntity>>(emptyMap())
    val filesFlow = MutableStateFlow<Map<Long, FileUi>>(emptyMap())

    override fun photos(conversationId: Long): Flow<Map<Long, AttachmentEntity>> = photosFlow
    override fun files(conversationId: Long): Flow<Map<Long, FileUi>> = filesFlow
    override suspend fun sendFile(conversationId: Long, file: PickedFile, caption: String): Pair<SendFileResult, Long?> {
        files += file.nameAndSize().first to caption; return fileResult
    }
    /** When set, sends wait for it (a send still running). */
    var gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    override suspend fun sendOriginalPhoto(conversationId: Long, file: File, caption: String, asIs: Boolean, edit: PhotoEdit?): Pair<SendFileResult, Long?> {
        gate?.await()
        originals += Triple(file, caption, asIs); originalEdits += edit; return originalResults.removeFirstOrNull() ?: (SendFileResult.Ok to 201L)
    }
    override suspend fun downloadFile(localId: Long) = download
    override suspend fun openFile(localId: Long) = opens
    override suspend fun saveFile(localId: Long) = saved
    override fun newTempFile(suffix: String): File = File.createTempFile("otter", suffix, tmp)
}

@OptIn(ExperimentalCoroutinesApi::class)
class AttachFlowTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun TestScope.model(store: FakeConversationStore, media: FakeMedia, clock: () -> Long = { 0L }) =
        ConversationModel(1, store, backgroundScope, io = StandardTestDispatcher(testScheduler), zone = ZoneOffset.UTC, language = { "en" },
            media = media, clock = clock)

    private fun TestScope.events(m: ConversationModel) = mutableListOf<FileEvent>().also { l -> backgroundScope.launch { m.fileEvents.collect { l += it } } }

    @Test fun fileSentClosesTheSheetAndClearsTheComposer() = runTest {
        val store = FakeConversationStore(); val media = FakeMedia(tmp.root)
        val m = model(store, media); runCurrent()
        val sent = mutableListOf<Long>().also { l -> backgroundScope.launch { m.sent.collect { l += it } } }
        val f = tmp.newFile("report.pdf").apply { writeText("x") }
        m.onText("see this"); m.pickFile(f.toPath())
        m.sendFile("see this"); m.sendFile("twice"); runCurrent()
        assertEquals(listOf("report.pdf" to "see this"), media.files)
        assertNull(m.pendingFile.value)
        assertEquals("", m.text.value)
        assertEquals(listOf(200L), sent)
        assertFalse(m.attachSending.value)
    }

    @Test fun fileRefusalsBecomeThePhonesMessages() = runTest {
        val store = FakeConversationStore(); val media = FakeMedia(tmp.root)
        val m = model(store, media); runCurrent()
        val ev = events(m); runCurrent()
        val f = tmp.newFile("big.iso")
        val expected = mapOf(SendFileResult.TooLarge to FileEvent.TooLarge, SendFileResult.NoSpace to FileEvent.NoSpace,
            SendFileResult.Unreadable to FileEvent.Unreadable, SendFileResult.Empty to FileEvent.Unreadable,
            SendFileResult.NotAllowed to FileEvent.NotMember)
        m.onText("keep")
        for ((r, e) in expected) {
            media.fileResult = r to null
            m.pickFile(f.toPath()); m.sendFile("keep"); runCurrent()
            assertEquals(e, ev.last())
            assertNull(m.pendingFile.value) // a refusal won't change on a second try
        }
        assertEquals("keep", m.text.value)
        assertEquals(expected.size, ev.size)
    }

    @Test fun compressedPhoto() = runTest {
        val store = FakeConversationStore(); val media = FakeMedia(tmp.root)
        val m = model(store, media); runCurrent()
        val ev = events(m)
        val p = tmp.newFile("cat.jpg").apply { writeText("jpeg") }
        m.pickPhoto(p)
        store.photoId = null
        m.sendPhoto("cap"); runCurrent()
        assertEquals(FileEvent.PhotoUnreadable, ev.single())
        assertEquals(p, m.pendingPhoto.value?.file) // the sheet stays
        store.photoId = 300
        m.sendPhoto("cap"); runCurrent()
        assertEquals(listOf("cap", "cap"), store.photos.map { it.second })
        assertTrue(store.photos.none { it.first == p }) // the engine gets (and deletes) Otter's copy
        assertTrue(store.photos.none { it.first.exists() }) // the failed attempt's copy is gone too
        assertNull(m.pendingPhoto.value)
        assertTrue(media.originals.isEmpty())
        assertTrue(p.exists()) // the user's own file is never deleted
    }

    @Test fun originalNeedsChoiceThenAsIsOrCompress() = runTest {
        val store = FakeConversationStore(); val media = FakeMedia(tmp.root)
        val m = model(store, media); runCurrent()
        val p = tmp.newFile("raw.heic")
        m.pickPhoto(p); assertFalse(m.photoOriginal.value)
        m.setPhotoOriginal(true)
        media.originalResults += SendFileResult.NeedsChoice to null
        m.sendPhoto("hi"); runCurrent()
        assertEquals("hi", m.stripChoice.value)
        assertEquals(p, m.pendingPhoto.value?.file)
        m.sendAsIs(); runCurrent()
        assertEquals(listOf(Triple(p, "hi", false), Triple(p, "hi", true)), media.originals)
        assertNull(m.stripChoice.value); assertNull(m.pendingPhoto.value)

        m.pickPhoto(p); m.setPhotoOriginal(true)
        media.originalResults += SendFileResult.NeedsChoice to null
        m.sendPhoto("two"); runCurrent()
        m.compressInstead(); runCurrent()
        assertEquals(listOf("two"), store.photos.map { it.second })
        assertTrue(p.exists())
        assertNull(m.pendingPhoto.value)

        m.pickPhoto(p); m.setPhotoOriginal(true)
        media.originalResults += SendFileResult.TooLarge to null
        val ev = events(m); runCurrent()
        m.sendPhoto("three"); runCurrent()
        assertEquals(listOf<FileEvent>(FileEvent.TooLarge), ev)
    }

    @Test fun everyNewPhotoStartsCompressed() = runTest {
        val m = model(FakeConversationStore(), FakeMedia(tmp.root)); runCurrent()
        m.pickPhoto(tmp.newFile("a.png")); m.setPhotoOriginal(true)
        m.pickPhoto(tmp.newFile("b.png"))
        assertFalse(m.photoOriginal.value)
        m.cancelPhoto()
        assertNull(m.pendingPhoto.value)
    }

    @Test fun dropsGoToTheRightSheet() = runTest {
        val m = model(FakeConversationStore(), FakeMedia(tmp.root)); runCurrent()
        m.onDropped(listOf(tmp.newFolder("dir")))
        assertNull(m.pendingPhoto.value); assertNull(m.pendingFile.value)
        val img = tmp.newFile("Shot.PNG")
        m.onDropped(listOf(img, tmp.newFile("other.txt")))
        assertEquals(img, m.pendingPhoto.value?.file)
        m.cancelPhoto()
        val doc = tmp.newFile("doc.pdf")
        m.onDropped(listOf(doc))
        assertEquals(doc.toPath(), m.pendingFile.value)
    }

    @Test fun pastedImageIsATempPngDeletedWhenDropped() = runTest {
        val media = FakeMedia(tmp.root)
        val m = model(FakeConversationStore(), media); runCurrent()
        m.pasteImage(BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB)); runCurrent()
        val p = m.pendingPhoto.value!!
        assertTrue(p.temp && p.file.length() > 0)
        assertEquals("png", javax.imageio.ImageIO.getImageReaders(javax.imageio.ImageIO.createImageInputStream(p.file)).next().formatName.lowercase())
        m.cancelPhoto(); runCurrent()
        assertFalse(p.file.exists())
    }

    @Test fun pastedImageDeletedOnceSent() = runTest {
        val media = FakeMedia(tmp.root)
        val m = model(FakeConversationStore(), media); runCurrent()
        m.pasteImage(BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB)); runCurrent()
        val p = m.pendingPhoto.value!!.file
        m.setPhotoOriginal(true); m.sendPhoto(""); runCurrent()
        assertEquals(p, media.originals.single().first)
        assertFalse(p.exists())
    }

    @Test fun failingCopyOfAPickedPhotoLeavesNoTempFile() = runTest {
        val store = FakeConversationStore(); val media = FakeMedia(tmp.root)
        val m = model(store, media); runCurrent()
        val ev = events(m); runCurrent()
        val p = tmp.newFile("gone.jpg")
        m.pickPhoto(p)
        p.delete() // removed after picking: the copy fails
        m.sendPhoto(""); runCurrent()
        assertEquals(listOf<FileEvent>(FileEvent.PhotoUnreadable), ev)
        assertTrue(store.photos.isEmpty())
        assertTrue(tmp.root.listFiles()!!.none { it.name.startsWith("otter") })
    }

    @Test fun closingTheChatDropsAPastedImage() = runTest {
        val m = model(FakeConversationStore(), FakeMedia(tmp.root)); runCurrent()
        m.pasteImage(BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB)); runCurrent()
        val f = m.pendingPhoto.value!!.file
        m.close(); runCurrent()
        assertFalse(f.exists())
    }

    @Test fun closingWhileAPastedImageIsSendingKeepsItUntilTheSendEnds() = runTest {
        val media = FakeMedia(tmp.root)
        val m = model(FakeConversationStore(), media); runCurrent()
        m.pasteImage(BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB)); runCurrent()
        val f = m.pendingPhoto.value!!.file
        media.gate = kotlinx.coroutines.CompletableDeferred()
        m.setPhotoOriginal(true); m.sendPhoto(""); runCurrent()
        m.close(); runCurrent() // switched chats mid-send
        assertTrue("the send still reads it", f.exists())
        media.gate!!.complete(Unit); runCurrent()
        assertEquals(f, media.originals.single().first)
        assertFalse("gone once the send ended", f.exists())
    }

    @Test fun closingAfterAFailedSendStillDropsThePastedImage() = runTest {
        val media = FakeMedia(tmp.root)
        val m = model(FakeConversationStore(), media); runCurrent()
        m.pasteImage(BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB)); runCurrent()
        val f = m.pendingPhoto.value!!.file
        media.originalResults += SendFileResult.TooLarge to null
        m.setPhotoOriginal(true); m.sendPhoto(""); runCurrent()
        assertTrue(f.exists()) // the sheet stays open with it
        m.close(); runCurrent()
        assertFalse(f.exists())
    }

    @Test fun downloadOpenAndSaveResults() = runTest {
        val media = FakeMedia(tmp.root)
        val m = model(FakeConversationStore(), media); runCurrent()
        val ev = events(m); runCurrent()
        media.download = DownloadResult.NoSpace; m.downloadFile(5); runCurrent()
        media.download = DownloadResult.Ok; m.downloadFile(5); runCurrent()
        media.opens = false; m.openFile(5); runCurrent()
        media.opens = true; m.openFile(5); runCurrent()
        m.saveFile(5); runCurrent()
        media.saved = File(tmp.root, "a (1).pdf"); m.saveFile(5); runCurrent()
        assertEquals(listOf(FileEvent.NoSpace, FileEvent.NoApp, FileEvent.SaveFailed, FileEvent.Saved("a (1).pdf")), ev)
    }

    private fun attachment(localId: Long, state: Int, done: Int = 0) = AttachmentEntity(messageLocalId = localId, blobKey = ByteArray(16),
        key = ByteArray(32), digest = ByteArray(32), size = 4L * 256 * 1024, mime = "image/jpeg", width = 800, height = 600,
        thumb = byteArrayOf(1, 2), file = null, state = state, doneChunks = done)

    @Test fun photosFilesAndPlacesReachTheBubbles() = runTest {
        val store = FakeConversationStore(); val media = FakeMedia(tmp.root)
        val loc = Location.newBuilder().setLatE7(557_558_000).setLonE7(376_173_000).setAccuracyM(12).build().toByteArray()
        val liveLoc = Location.newBuilder().setLatE7(1).setLonE7(2).setLivePeriodS(3600).build().toByteArray()
        store.messages.value = listOf(
            message(1, false, "cap", 1_000, kind = MessageKind.PHOTO),
            message(2, false, "", 2_000, kind = MessageKind.FILE),
            message(3, false, "", 3_000, kind = MessageKind.LOCATION, systemData = loc),
            message(4, false, "", 4_000, kind = MessageKind.LOCATION, systemData = liveLoc),
            message(5, false, "", 5_000, kind = MessageKind.LOCATION, systemData = byteArrayOf(9, 9, 9)))
        media.photosFlow.value = mapOf(1L to attachment(1, AttachmentState.QUEUED, done = 1))
        val file = FileUi("a.pdf", 10, FileKind.PDF, false, FileState.REMOTE, 0f, false, false, null)
        media.filesFlow.value = mapOf(2L to file)
        val now = 10 * 60_000L
        store.live.value = listOf(LiveLocationEntity(ByteArray(16) { 4 }, 1, ANNA, false, 555_000_000, 370_000_000, 30, fixMs = 0,
            liveUntilMs = now + 25 * 60_000, updatedMs = now - 3 * 60_000))
        val m = model(store, media, clock = { now }); runCurrent()
        val msgs = m.ui.value.items.filterIsInstance<ConversationItem.Bubble>().associate { it.message.localId to it.message }
        assertEquals(PhotoUi(800, 600, PhotoState.Downloading, 0.25f, byteArrayOf(1, 2)), msgs[1]!!.photoUi)
        assertEquals(file, msgs[2]!!.file)
        assertEquals(LocationUi(557_558_000, 376_173_000, 12), msgs[3]!!.loc)
        assertEquals("55.75580, 37.61730", coordinates(msgs[3]!!.loc!!))
        assertEquals(LocationUi(555_000_000, 370_000_000, 30, LiveUi(updatedAgoMin = 3, leftMin = 25)), msgs[4]!!.loc)
        assertFalse(msgs[5]!!.loc!!.known)

        // a live share is re-read every 30 s; it ends when its time is up
        store.live.value = listOf(store.live.value.single().copy(stopped = true))
        runCurrent()
        assertTrue(m.ui.value.items.filterIsInstance<ConversationItem.Bubble>().first { it.message.localId == 4L }.message.loc!!.live!!.ended)
    }

    @Test fun liveLineTicks() = runTest {
        val store = FakeConversationStore()
        var now = 0L
        val liveLoc = Location.newBuilder().setLatE7(1).setLonE7(2).setLivePeriodS(900).build().toByteArray()
        store.messages.value = listOf(message(4, false, "", 0, kind = MessageKind.LOCATION, systemData = liveLoc))
        store.live.value = listOf(LiveLocationEntity(ByteArray(16) { 4 }, 1, ANNA, false, 1, 2, 0, fixMs = 0, liveUntilMs = 60_000, updatedMs = 0))
        val m = model(store, FakeMedia(tmp.root), clock = { now }); runCurrent()
        fun live() = m.ui.value.items.filterIsInstance<ConversationItem.Bubble>().single().message.loc!!.live!!
        assertEquals(1, live().leftMin)
        now = 61_000; advanceTimeBy(ConversationModel.LIVE_TICK_MS + 1); runCurrent()
        assertTrue(live().ended)
    }

    @Test fun fileStateLines() {
        fun f(state: FileState, outgoing: Boolean = false, progress: Float = 0f, quota: Boolean = false, name: String = "report.pdf") =
            FileUi(name, 2_516_582, FileKind.PDF, false, state, progress, outgoing, false, null, quota = quota)
        assertEquals(TextLine(Res.string.file_size_type, listOf("2,4 МБ", "PDF")), fileStateLine(f(FileState.REMOTE)))
        assertEquals(TextLine(null, listOf("2,4 МБ")), fileStateLine(f(FileState.READY, name = "README")))
        assertEquals(TextLine(Res.string.file_downloading, listOf("1,2", "2,4 МБ")), fileStateLine(f(FileState.MOVING, progress = 0.5f)))
        assertEquals(TextLine(Res.string.file_uploading, listOf("1,2", "2,4 МБ")), fileStateLine(f(FileState.MOVING, outgoing = true, progress = 0.5f)))
        assertEquals(TextLine(Res.string.file_failed), fileStateLine(f(FileState.FAILED)))
        assertEquals(TextLine(Res.string.file_send_failed), fileStateLine(f(FileState.FAILED, outgoing = true)))
        assertEquals(TextLine(Res.string.file_quota), fileStateLine(f(FileState.FAILED, outgoing = true, quota = true)))
        assertEquals(TextLine(Res.string.file_gone), fileStateLine(f(FileState.GONE)))
        assertEquals(TextLine(Res.string.file_not_in_backup), fileStateLine(f(FileState.NOT_IN_BACKUP)))
        assertNull(fileStateLine(f(FileState.INVALID)))
        assertEquals(listOf(FileAction.Download, FileAction.Cancel, FileAction.Open, FileAction.Retry, FileAction.None, FileAction.None, FileAction.None),
            listOf(FileState.REMOTE, FileState.MOVING, FileState.READY, FileState.FAILED, FileState.GONE, FileState.NOT_IN_BACKUP, FileState.INVALID)
                .map { fileAction(f(it)) })
        assertEquals(FileAction.None, fileAction(null))
    }
}
