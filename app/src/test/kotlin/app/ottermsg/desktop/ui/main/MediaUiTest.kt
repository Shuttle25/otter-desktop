package app.ottermsg.desktop.ui.main

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import app.ottermsg.core.data.media.DownloadResult
import app.ottermsg.core.data.media.FileKind
import app.ottermsg.core.data.media.FileState
import app.ottermsg.core.data.media.FileUi
import app.ottermsg.core.database.entity.AttachmentEntity
import app.ottermsg.core.database.model.AttachmentState
import app.ottermsg.core.database.model.MessageKind
import app.ottermsg.desktop.ui.theme.OtterTheme
import app.ottermsg.desktop.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Locale

@OptIn(ExperimentalTestApi::class)
class MediaUiTest {
    @get:Rule val tmp = TemporaryFolder()
    private val saved = Locale.getDefault()
    @Before fun english() = Locale.setDefault(Locale.ENGLISH)
    @After fun restore() = Locale.setDefault(saved)

    private class Recorder(tmp: java.io.File) : ConversationMedia by FakeMedia(tmp) {
        val calls = mutableListOf<String>()
        val photos = kotlinx.coroutines.flow.MutableStateFlow<Map<Long, AttachmentEntity>>(emptyMap())
        val files = kotlinx.coroutines.flow.MutableStateFlow<Map<Long, FileUi>>(emptyMap())
        override fun photos(conversationId: Long) = photos
        override fun files(conversationId: Long) = files
        override suspend fun downloadPhoto(localId: Long) { calls += "photo $localId" }
        override suspend fun downloadFile(localId: Long): DownloadResult { calls += "file $localId"; return DownloadResult.Ok }
        override suspend fun openFile(localId: Long): Boolean { calls += "open $localId"; return true }
    }

    private fun file(name: String, state: FileState) = FileUi(name, 2048, FileKind.OTHER, false, state, 0f, false, false, null)

    @Test fun riskyFileAsksNamingTheSenderAndPhotoDownloads() = runComposeUiTest {
        val store = FakeConversationStore()
        store.messages.value = listOf(
            message(1, false, "", 1_000, kind = MessageKind.FILE),
            message(2, false, "", 2_000, kind = MessageKind.FILE),
            message(3, false, "look", 3_000, kind = MessageKind.PHOTO))
        val media = Recorder(tmp.root)
        media.files.value = mapOf(1L to file("install.sh", FileState.READY), 2L to file("notes.txt", FileState.REMOTE))
        media.photos.value = mapOf(3L to AttachmentEntity(messageLocalId = 3, blobKey = ByteArray(16), key = ByteArray(32), digest = ByteArray(32),
            size = 1000, mime = "image/jpeg", width = 400, height = 300, thumb = null, file = null, state = AttachmentState.REMOTE))
        val model = ConversationModel(1, store, CoroutineScope(SupervisorJob()), io = Dispatchers.Unconfined, media = media)
        setContent { OtterTheme(ThemeMode.LIGHT) { Conversation(model, onBack = null, panelOpen = false, onTogglePanel = {}) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("file_tile_1")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("install.sh").assertIsDisplayed()
        onNodeWithText("2 КБ · SH").assertIsDisplayed()
        onNodeWithTag("file_tile_1").performClick()
        onNodeWithText("Open an app file?").assertIsDisplayed()
        onNodeWithText("This file can install an app or change your computer. Open it only if you trust the sender — Anna. " +
            "Otter updates come only through «Otter News».").assertIsDisplayed()
        onNodeWithTag("risky_open").performClick()
        waitUntil(timeoutMillis = 5_000) { media.calls.contains("open 1") }
        onNodeWithTag("file_download_2").performClick()
        onNodeWithTag("photo_download_3").performClick()
        waitUntil(timeoutMillis = 5_000) { media.calls.size == 3 }
        assertEquals(listOf("open 1", "file 2", "photo 3"), media.calls)
        onNodeWithTag("attach").assertIsDisplayed()
        model.close()
    }
}
