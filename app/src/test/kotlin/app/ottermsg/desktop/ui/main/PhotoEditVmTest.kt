package app.ottermsg.desktop.ui.main

import app.ottermsg.core.data.media.NRect
import app.ottermsg.core.data.media.PhotoEdit
import app.ottermsg.core.data.media.SendFileResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.ZoneOffset

/** D159: the editor's result in the conversation model and on both photo send paths. */
@OptIn(ExperimentalCoroutinesApi::class)
class PhotoEditVmTest {
    @get:Rule val tmp = TemporaryFolder()

    private val square = PhotoEdit(crop = NRect(0.125f, 0f, 0.875f, 1f))

    private fun TestScope.model(store: FakeConversationStore, media: FakeMedia) =
        ConversationModel(1, store, backgroundScope, io = StandardTestDispatcher(testScheduler), zone = ZoneOffset.UTC, language = { "en" },
            media = media)

    private fun TestScope.events(m: ConversationModel) = mutableListOf<FileEvent>().also { l -> backgroundScope.launch { m.fileEvents.collect { l += it } } }

    @Test fun identityIsNoEdit() = runTest {
        val m = model(FakeConversationStore(), FakeMedia(tmp.root)); runCurrent()
        m.pickPhoto(tmp.newFile("a.jpg"))
        m.setPhotoEdit(square); assertEquals(square, m.photoEdit.value)
        m.setPhotoEdit(PhotoEdit()); assertNull(m.photoEdit.value)
        m.setPhotoEdit(square); m.setPhotoEdit(null); assertNull(m.photoEdit.value)
    }

    @Test fun compressedSendGetsTheEditThenItIsCleared() = runTest {
        val store = FakeConversationStore(); val media = FakeMedia(tmp.root)
        val m = model(store, media); runCurrent()
        m.pickPhoto(tmp.newFile("cat.jpg").apply { writeText("jpeg") })
        m.setPhotoEdit(square)
        m.sendPhoto("cap"); runCurrent()
        assertEquals(listOf<PhotoEdit?>(square), store.photoEdits)
        assertNull(m.pendingPhoto.value)
        assertNull(m.photoEdit.value)
    }

    @Test fun originalSendGetsTheEditWithoutTheStripQuestion() = runTest {
        val store = FakeConversationStore(); val media = FakeMedia(tmp.root)
        val m = model(store, media); runCurrent()
        m.pickPhoto(tmp.newFile("raw.heic"))
        m.setPhotoOriginal(true); m.setPhotoEdit(square)
        m.sendPhoto("hi"); runCurrent()
        assertEquals(listOf<PhotoEdit?>(square), media.originalEdits)
        assertEquals(listOf(false), media.originals.map { it.third })
        assertNull(m.stripChoice.value)
        assertNull(m.pendingPhoto.value); assertNull(m.photoEdit.value)
        assertTrue(store.photos.isEmpty())
    }

    @Test fun anEditThatCantBeRenderedSaysSoAndKeepsTheSheet() = runTest {
        val store = FakeConversationStore(); val media = FakeMedia(tmp.root)
        val m = model(store, media); runCurrent()
        val ev = events(m); runCurrent()
        val p = tmp.newFile("cat.jpg").apply { writeText("jpeg") }
        m.pickPhoto(p); m.setPhotoEdit(square)
        store.photoId = null
        m.sendPhoto(""); runCurrent()
        m.setPhotoOriginal(true)
        media.originalResults += SendFileResult.Unreadable to null
        m.sendPhoto(""); runCurrent()
        assertEquals(listOf<FileEvent>(FileEvent.EditFailed, FileEvent.EditFailed), ev)
        assertEquals(p, m.pendingPhoto.value?.file)
        assertEquals(square, m.photoEdit.value)
        // without an edit an unreadable original stays «Не удалось прочитать файл»
        m.setPhotoEdit(null)
        media.originalResults += SendFileResult.Unreadable to null
        m.sendPhoto(""); runCurrent()
        assertEquals(FileEvent.Unreadable, ev.last())
    }

    @Test fun cancelAndANewPickDropTheEdit() = runTest {
        val m = model(FakeConversationStore(), FakeMedia(tmp.root)); runCurrent()
        m.pickPhoto(tmp.newFile("a.jpg")); m.setPhotoEdit(square)
        m.cancelPhoto()
        assertNull(m.photoEdit.value)
        m.pickPhoto(tmp.newFile("b.jpg")); m.setPhotoEdit(square)
        m.pickPhoto(tmp.newFile("c.jpg"))
        assertNull(m.photoEdit.value)
    }
}
