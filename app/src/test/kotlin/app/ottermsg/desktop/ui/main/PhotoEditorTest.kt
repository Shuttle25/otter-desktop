package app.ottermsg.desktop.ui.main

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import app.ottermsg.core.data.media.NRect
import app.ottermsg.core.data.media.PhotoEdit
import app.ottermsg.desktop.ui.theme.OtterTheme
import app.ottermsg.desktop.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.util.Locale
import javax.imageio.ImageIO

/** D159: the photo editor, and «Изменить» in the photo sheet. */
@OptIn(ExperimentalTestApi::class)
class PhotoEditorTest {
    @get:Rule val tmp = TemporaryFolder()
    private val saved = Locale.getDefault()
    @Before fun english() = Locale.setDefault(Locale.ENGLISH)
    @After fun restore() = Locale.setDefault(saved)

    private fun quadrants(w: Int = 400, h: Int = 300) = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).apply {
        for (y in 0 until h) for (x in 0 until w)
            setRGB(x, y, if (y < h / 2) (if (x < w / 2) 0xE02020 else 0x20C020) else (if (x < w / 2) 0x2020E0 else 0xE0E020))
    }
    private val preview: ImageBitmap = quadrants().toComposeImageBitmap()

    private class Result { var done: PhotoEdit? = null; var cancels = 0 }

    private fun DesktopComposeUiTest.editor(fixedRatio: Float? = null, round: Boolean = false): Result {
        val r = Result()
        setContent { OtterTheme(ThemeMode.LIGHT) {
            PhotoEditor(preview, fullWidth = 4000, fullHeight = 3000, initial = PhotoEdit(), onCancel = { r.cancels++ },
                onDone = { r.done = it }, fixedRatio = fixedRatio, round = round)
        } }
        waitFor(PHOTO_EDITOR_FRAME_TAG)
        return r
    }

    private fun DesktopComposeUiTest.waitFor(tag: String) =
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    private fun DesktopComposeUiTest.frame(): Rect = onNodeWithTag(PHOTO_EDITOR_FRAME_TAG).getBoundsInRoot().let {
        Rect(it.left.value, it.top.value, it.right.value, it.bottom.value)
    }

    /** Drags with the mouse from [from] (root coordinates, in dp = px at density 1) by [by]. */
    private fun DesktopComposeUiTest.drag(from: Offset, by: Offset) {
        val c = onNodeWithTag(PHOTO_EDITOR_CANVAS_TAG).getBoundsInRoot()
        onNodeWithTag(PHOTO_EDITOR_CANVAS_TAG).performMouseInput {
            val start = Offset(from.x - c.left.toPx(), from.y - c.top.toPx())
            moveTo(start); press(); moveTo(start + by / 2f); moveTo(start + by); release()
        }
    }

    private fun DesktopComposeUiTest.done() { onNodeWithTag("photo_edit_done").performClick() }

    @Test fun draggingTheBottomRightHandleShrinksTheFrame() = runDesktopComposeUiTest(1100, 720) {
        val r = editor()
        val f = frame()
        drag(f.bottomRight - Offset(3f, 3f), Offset(-120f, -80f))
        assertTrue(frame().width < f.width - 100f)
        done()
        val c = r.done!!.crop
        assertEquals(0f, c.left, 0.001f); assertEquals(0f, c.top, 0.001f)
        assertTrue(c.right < 0.9f && c.bottom < 0.9f)
    }

    @Test fun draggingInsideMovesTheFrame() = runDesktopComposeUiTest(1100, 720) {
        val r = editor()
        onNodeWithText("1:1").performClick()
        val f = frame()
        drag(f.center, Offset(500f, 0f)) // as far right as the photo allows
        done()
        assertEquals(1f, r.done!!.crop.right, 0.001f)
        assertEquals(0.75f, r.done!!.crop.width, 0.001f)
    }

    @Test fun squareChipMakesTheFrameSquare() = runDesktopComposeUiTest(1100, 720) {
        val r = editor()
        onNodeWithText("1:1").performClick()
        onNodeWithText("1:1").assertIsSelected()
        val f = frame()
        assertEquals(f.width, f.height, 1f)
        done()
        val c = r.done!!.crop
        assertEquals(1f, c.width * 4000 / (c.height * 3000), 0.01f)
    }

    @Test fun rotateTurnsTheFrame() = runDesktopComposeUiTest(1100, 720) {
        val r = editor()
        val before = frame()
        assertTrue(before.width > before.height)
        onNodeWithText("4:3").performClick()
        onNodeWithTag("photo_edit_rotate").performClick()
        val after = frame()
        assertTrue(after.height > after.width)
        onNodeWithText("3:4").assertIsSelected()
        done()
        assertEquals(1, r.done!!.rotation)
    }

    /** The colour drawn at the frame's quarter points (top-left, top-right, bottom-left, bottom-right). */
    private fun DesktopComposeUiTest.quarterColours(): List<Int> {
        val shot = onNodeWithTag(PHOTO_EDITOR_CANVAS_TAG).captureToImage().toAwtImage()
        val c = onNodeWithTag(PHOTO_EDITOR_CANVAS_TAG).getBoundsInRoot()
        val f = frame().translate(-c.left.value, -c.top.value)
        return listOf(0.25f to 0.25f, 0.75f to 0.25f, 0.25f to 0.75f, 0.75f to 0.75f).map { (x, y) ->
            shot.getRGB((f.left + f.width * x).toInt(), (f.top + f.height * y).toInt()) and 0xFFFFFF
        }
    }

    private fun near(a: Int, b: Int) = (0..2).all { kotlin.math.abs((a shr (it * 8) and 0xFF) - (b shr (it * 8) and 0xFF)) < 48 }

    private fun assertQuarters(got: List<Int>, vararg want: Int) = got.zip(want.toList()).forEachIndexed { i, (g, w) ->
        assertTrue("quarter $i: want ${Integer.toHexString(w)} got ${Integer.toHexString(g)}", near(g, w))
    }

    @Test fun turnsAndTheMirrorAreDrawnOnThePicture() = runDesktopComposeUiTest(1100, 720) {
        editor()
        val red = 0xE02020; val green = 0x20C020; val blue = 0x2020E0; val yellow = 0xE0E020
        assertQuarters(quarterColours(), red, green, blue, yellow)
        onNodeWithTag("photo_edit_rotate").performClick() // counter-clockwise, as EditedImages.turned
        waitForIdle()
        assertQuarters(quarterColours(), green, yellow, red, blue)
        onNodeWithTag("photo_edit_flip").performClick()
        waitForIdle()
        assertQuarters(quarterColours(), yellow, green, blue, red)
    }

    @Test fun resetIsOffUntilSomethingChanges() = runDesktopComposeUiTest(1100, 720) {
        val r = editor()
        onNodeWithTag("photo_edit_reset").assertIsNotEnabled()
        onNodeWithTag("photo_edit_flip").performClick()
        onNodeWithTag("photo_edit_reset").assertIsEnabled()
        onNodeWithTag("photo_edit_reset").performClick()
        onNodeWithTag("photo_edit_reset").assertIsNotEnabled()
        done()
        assertEquals(PhotoEdit(), r.done)
    }

    @Test fun escCancelsAndEnterIsDone() = runDesktopComposeUiTest(1100, 720) {
        val r = editor()
        onNodeWithTag(PHOTO_EDITOR_TAG).performKeyInput { pressKey(Key.Escape) }
        assertEquals(1, r.cancels)
        assertNull(r.done)
    }

    @Test fun enterReturnsTheEdit() = runDesktopComposeUiTest(1100, 720) {
        val r = editor()
        onNodeWithTag("photo_edit_rotate").performClick()
        onNodeWithTag(PHOTO_EDITOR_TAG).performKeyInput { pressKey(Key.Enter) }
        assertEquals(1, r.done!!.rotation)
        assertEquals(0, r.cancels)
    }

    @Test fun wheelZoomsTheView() = runDesktopComposeUiTest(1100, 720) {
        editor()
        val f = frame()
        val c = onNodeWithTag(PHOTO_EDITOR_CANVAS_TAG).getBoundsInRoot()
        onNodeWithTag(PHOTO_EDITOR_CANVAS_TAG).performMouseInput {
            moveTo(Offset(f.center.x - c.left.toPx(), f.center.y - c.top.toPx())); scroll(-3f)
        }
        assertTrue(frame().width > f.width * 1.2f)
    }

    /** D162: the profile photo mode — locked 1:1, round, no ratio chips; «Reset» = the largest centred square. */
    @Test fun roundSquareMode() = runDesktopComposeUiTest(1100, 720) {
        val r = editor(fixedRatio = 1f, round = true)
        onNodeWithText("1:1").assertDoesNotExist()
        onNodeWithText("Free").assertDoesNotExist()
        onNodeWithTag("photo_edit_reset").assertIsNotEnabled()
        val f = frame()
        assertEquals(f.width, f.height, 1f)
        done()
        assertEquals(PhotoEdit(crop = NRect(0.125f, 0f, 0.875f, 1f)), r.done)
        drag(f.topLeft + Offset(3f, 3f), Offset(60f, 20f))
        onNodeWithTag("photo_edit_rotate").performClick()
        done()
        val e = r.done!!
        assertEquals(1, e.rotation)
        assertEquals(1f, e.crop.width * 3000 / (e.crop.height * 4000), 0.01f) // still square after the turn
        assertTrue(e.crop.height < 0.74f)
    }

    // ---- the photo sheet ----

    private fun jpeg() = tmp.newFile("q.jpg").also { ImageIO.write(quadrants(), "jpeg", it) }

    @Test fun sheetShowsEditedAndOpensTheEditor() = runDesktopComposeUiTest(1100, 720) {
        var edit: PhotoEdit? by mutableStateOf(PhotoEdit(crop = NRect(0.5f, 0f, 1f, 1f)))
        val p = PendingPhoto(jpeg())
        setContent { OtterTheme(ThemeMode.LIGHT) {
            PhotoSheet(p, "", original = false, sending = false, onOriginal = {}, onSend = {}, onCancel = {}, edit = edit, onEdit = { edit = it })
        } }
        waitFor("photo_edit")
        onNodeWithText("Edited").assertExists()
        onNodeWithTag("photo_edit").performClick()
        waitFor(PHOTO_EDITOR_TAG)
        onNodeWithTag("photo_edit_reset").performClick()
        done()
        waitFor("photo_sheet")
        assertNull(edit) // identity → no edit
        onNodeWithText("Edited").assertDoesNotExist()
    }

    /** Pick → «Изменить» → 1:1 → «Готово» → «Отправить»: the store gets a square edit; the next photo starts unedited. */
    @Test fun squareCropIsSentWithThePhoto() = runDesktopComposeUiTest(1100, 720) {
        val store = FakeConversationStore(); val media = FakeMedia(tmp.root)
        val model = ConversationModel(1, store, CoroutineScope(SupervisorJob()), io = Dispatchers.Unconfined, media = media)
        setContent { OtterTheme(ThemeMode.LIGHT) { Conversation(model, onBack = null, panelOpen = false, onTogglePanel = {}) } }
        model.pickPhoto(jpeg())
        waitFor("photo_edit")
        onNodeWithTag("photo_edit").performClick()
        waitFor(PHOTO_EDITOR_TAG)
        onNodeWithText("1:1").performClick()
        done()
        waitFor("photo_sheet")
        onNodeWithText("Edited").assertExists()
        onNodeWithTag("sheet_send").performClick()
        waitUntil(timeoutMillis = 5_000) { store.photoEdits.isNotEmpty() }
        val c = store.photoEdits.single()!!.crop
        assertEquals(1f, c.width * 400 / (c.height * 300), 0.01f)
        waitUntil(timeoutMillis = 5_000) { model.pendingPhoto.value == null }
        assertNull(model.photoEdit.value)
        model.close()
    }
}
