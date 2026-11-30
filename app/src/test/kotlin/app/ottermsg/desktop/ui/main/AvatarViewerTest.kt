package app.ottermsg.desktop.ui.main

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import app.ottermsg.desktop.ui.theme.OtterTheme
import app.ottermsg.desktop.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.Locale
import javax.imageio.ImageIO

/** D162: the profile photo viewer — full JPEG fitted, «Закрыть» / Esc close it, no save; the contact panel opens it. */
@OptIn(ExperimentalTestApi::class)
class AvatarViewerTest {
    private val saved = Locale.getDefault()
    @Before fun english() = Locale.setDefault(Locale.ENGLISH)
    @After fun restore() = Locale.setDefault(saved)

    private val jpeg: ByteArray = BufferedImage(640, 640, BufferedImage.TYPE_INT_RGB).let { b ->
        b.createGraphics().apply { color = Color.MAGENTA; fillRect(0, 0, 640, 640); dispose() }
        ByteArrayOutputStream().also { ImageIO.write(b, "jpg", it) }.toByteArray()
    }

    private fun ComposeUiTest.waitFor(tag: String) =
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    private fun ComposeUiTest.waitGone(tag: String) =
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty() }

    @Test fun showsThePhotoAndClosesWithEscOrTheCloseButtonWithNoSave() = runComposeUiTest {
        var open by mutableStateOf(true)
        setContent { OtterTheme(ThemeMode.LIGHT) { if (open) AvatarViewer(load = { jpeg }, onClose = { open = false }) } }
        waitFor(AVATAR_VIEWER_IMAGE_TAG)
        assertTrue(onAllNodes(hasText("Save", substring = true)).fetchSemanticsNodes().isEmpty())
        onNodeWithTag(AVATAR_VIEWER_TAG).performKeyInput { pressKey(Key.Escape) }
        waitGone(AVATAR_VIEWER_TAG)
        open = true
        waitFor(AVATAR_VIEWER_IMAGE_TAG)
        onNodeWithTag("avatar_viewer_close").performClick()
        waitGone(AVATAR_VIEWER_TAG)
    }

    @Test fun nothingToShowClosesAtOnce() = runComposeUiTest {
        var open by mutableStateOf(true)
        setContent { OtterTheme(ThemeMode.LIGHT) { if (open) AvatarViewer(load = { null }, onClose = { open = false }) } }
        waitUntil(timeoutMillis = 5_000) { !open }
    }

    @Test fun aFailedLoadClosesInsteadOfCrashing() = runComposeUiTest {
        var open by mutableStateOf(true)
        setContent { OtterTheme(ThemeMode.LIGHT) { if (open) AvatarViewer(load = { error("engine closed") }, onClose = { open = false }) } }
        waitUntil(timeoutMillis = 5_000) { !open }
    }

    @Test fun aClickOnTheContactsPhotoInThePanelOpensTheViewer() = runComposeUiTest {
        val small = ImageIO.read(jpeg.inputStream()).toComposeImageBitmap()
        val photos = object : AvatarPhotos {
            override fun small(userId: ByteArray): ImageBitmap? = small.takeIf { userId.contentEquals(ANNA) }
            override suspend fun full(userId: ByteArray): ByteArray? = jpeg.takeIf { userId.contentEquals(ANNA) }
        }
        val deps = MainDeps(FakeChatSource(MutableStateFlowOf(listOf(summary(1, "Anna", System.currentTimeMillis())))),
            FakeConversationStore(), FakePersonFinder(), FakeGroupStore(), io = Dispatchers.Unconfined)
        setContent {
            OtterTheme(ThemeMode.LIGHT) {
                CompositionLocalProvider(LocalAvatarPhotos provides photos) {
                    MainContent(deps, CoroutineScope(SupervisorJob()), onQuit = {}, focused = true)
                }
            }
        }
        waitFor("chat_row_1")
        onNodeWithTag("chat_row_1").performClick()
        waitFor("panel_toggle")
        onNodeWithTag("panel_toggle").performClick()
        waitFor("panel_avatar")
        onNodeWithTag("panel_avatar").performClick()
        waitFor(AVATAR_VIEWER_IMAGE_TAG)
        onNodeWithTag(AVATAR_VIEWER_TAG).performKeyInput { pressKey(Key.Escape) }
        waitGone(AVATAR_VIEWER_TAG)
    }
}
