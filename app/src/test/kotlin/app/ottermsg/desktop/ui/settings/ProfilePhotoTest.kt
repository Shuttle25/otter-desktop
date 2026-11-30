package app.ottermsg.desktop.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import app.ottermsg.core.data.avatar.AvatarRules
import app.ottermsg.core.data.avatar.JpegHeader
import app.ottermsg.core.data.media.CropGeometry
import app.ottermsg.core.data.media.PhotoEdit
import app.ottermsg.desktop.ui.main.AVATAR_VIEWER_TAG
import app.ottermsg.desktop.ui.main.AppWork
import app.ottermsg.desktop.ui.main.AvatarPhotos
import app.ottermsg.desktop.ui.main.LocalAvatarPhotos
import app.ottermsg.desktop.ui.main.PHOTO_EDITOR_TAG
import app.ottermsg.desktop.ui.theme.OtterTheme
import app.ottermsg.desktop.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO

/** D162: my profile photo — the model makes a valid ≤ 640 px JPEG with the real prep; the page's choose/remove/view. */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTestApi::class)
class ProfilePhotoTest {
    @get:Rule val tmp = TemporaryFolder()
    private val saved = Locale.getDefault()
    @Before fun english() = Locale.setDefault(Locale.ENGLISH)
    @After fun restore() = Locale.setDefault(saved)

    private fun photo(w: Int, h: Int): File {
        val b = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        b.createGraphics().apply { color = Color.ORANGE; fillRect(0, 0, w, h); color = Color.BLUE; fillOval(w / 4, h / 4, w / 2, h / 2); dispose() }
        return tmp.newFile("photo.jpg").also { ImageIO.write(b, "jpg", it) }
    }

    private fun TestScope.model(deps: SettingsDeps, start: SettingsPage = SettingsPage.PROFILE): SettingsModel {
        val s: CoroutineScope = backgroundScope
        return SettingsModel(deps, s, AppWork(s), UnconfinedTestDispatcher(testScheduler), start = start)
    }

    // ---- the model ----

    @Test fun aSquareEditOfAWidePhotoGivesAValid640JpegToTheEngine() = runTest(UnconfinedTestDispatcher()) {
        val src = FakeSettingsSource()
        val m = model(settingsDeps(TestLock(), src))
        val results = mutableListOf<PhotoResult>()
        backgroundScope.launch { m.photoResults.collect { results += it } }
        val edit = PhotoEdit(crop = CropGeometry.forRatio(1f, 1000, 700))
        assertTrue(m.setPhoto(photo(1000, 700), edit))
        val jpeg = src.photosSet.single()
        assertTrue(AvatarRules.valid(jpeg))
        assertEquals(640 to 640, JpegHeader.size(jpeg))
        assertEquals(jpeg, m.photo.value)
        assertEquals(listOf(PhotoResult.Saved), results)
    }

    @Test fun anUnreadableFileOrARefusedPhotoFails() = runTest(UnconfinedTestDispatcher()) {
        val src = FakeSettingsSource()
        val m = model(settingsDeps(TestLock(), src))
        val results = mutableListOf<PhotoResult>()
        backgroundScope.launch { m.photoResults.collect { results += it } }
        val junk = tmp.newFile("junk.jpg").also { it.writeText("not a photo") }
        assertFalse(m.setPhoto(junk, PhotoEdit()))
        src.acceptPhoto = false
        assertFalse(m.setPhoto(photo(800, 800), PhotoEdit()))
        assertTrue(src.photosSet.isEmpty())
        assertEquals(listOf(PhotoResult.Failed, PhotoResult.Failed), results)
    }

    @Test fun removePhotoGoesToTheEngine() = runTest(UnconfinedTestDispatcher()) {
        val src = FakeSettingsSource().apply { photoFlow.value = byteArrayOf(1) }
        val m = model(settingsDeps(TestLock(), src))
        assertTrue(m.photo.value != null)
        m.removePhoto()
        assertEquals(1, src.removed)
        assertNull(m.photo.first())
    }

    // ---- the page ----

    private fun withPhotos(mine: ImageBitmap?) = object : AvatarPhotos {
        override fun small(userId: ByteArray): ImageBitmap? = mine?.takeIf { userId.contentEquals(MY_ID) }
    }

    @Test fun removeIsOfferedOnlyWithAPhotoAndAsksFirst() = runComposeUiTest {
        val scope = CoroutineScope(SupervisorJob())
        val src = FakeSettingsSource()
        val m = SettingsModel(settingsDeps(TestLock(), src), scope, AppWork(scope), Dispatchers.Unconfined, start = SettingsPage.PROFILE)
        setContent { OtterTheme(ThemeMode.LIGHT) { SettingsPane(m, onClose = {}) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("profile_photo_choose")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasTestTag("profile_photo_remove")).fetchSemanticsNodes().isEmpty())
        src.photoFlow.value = byteArrayOf(1, 2, 3)
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("profile_photo_remove")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("profile_photo_remove").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Remove profile photo?")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(0, src.removed)
        onNodeWithTag("profile_photo_remove_cancel").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Remove profile photo?")).fetchSemanticsNodes().isEmpty() }
        assertEquals(0, src.removed)
        onNodeWithTag("profile_photo_remove").performClick()
        onNodeWithTag("profile_photo_remove_ok").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("profile_photo_remove")).fetchSemanticsNodes().isEmpty() }
        assertEquals(1, src.removed)
        scope.cancel()
    }

    @Test fun chooseOpensTheRoundEditorAndDoneSavesMyPhoto() = runComposeUiTest {
        val scope = CoroutineScope(SupervisorJob())
        val src = FakeSettingsSource()
        val file = photo(1000, 700)
        val m = SettingsModel(settingsDeps(TestLock(), src, choosePhoto = { file }), scope, AppWork(scope), Dispatchers.Unconfined,
            start = SettingsPage.PROFILE)
        setContent { OtterTheme(ThemeMode.LIGHT) { SettingsPane(m, onClose = {}) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("profile_photo_choose")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("profile_photo_choose").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag(PHOTO_EDITOR_TAG)).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("photo_edit_done").performClick()
        waitUntil(timeoutMillis = 10_000) { src.photosSet.isNotEmpty() }
        assertEquals(640 to 640, JpegHeader.size(src.photosSet.single()))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Photo updated")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasTestTag(PHOTO_EDITOR_TAG)).fetchSemanticsNodes().isEmpty())
        scope.cancel()
    }

    @Test fun aClickOnMyPhotoOpensTheViewerAndEscClosesIt() = runComposeUiTest {
        val scope = CoroutineScope(SupervisorJob())
        val jpeg = photo(640, 640).readBytes()
        val src = FakeSettingsSource().apply { photoFlow.value = jpeg }
        val m = SettingsModel(settingsDeps(TestLock(), src), scope, AppWork(scope), Dispatchers.Unconfined, start = SettingsPage.PROFILE)
        val small = ImageIO.read(jpeg.inputStream()).toComposeImageBitmap()
        setContent {
            OtterTheme(ThemeMode.LIGHT) { CompositionLocalProvider(LocalAvatarPhotos provides withPhotos(small)) { SettingsPane(m, onClose = {}) } }
        }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag("profile_avatar")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("profile_avatar").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag(AVATAR_VIEWER_TAG)).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(AVATAR_VIEWER_TAG).performKeyInput { pressKey(Key.Escape) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag(AVATAR_VIEWER_TAG)).fetchSemanticsNodes().isEmpty() }
        scope.cancel()
    }
}
