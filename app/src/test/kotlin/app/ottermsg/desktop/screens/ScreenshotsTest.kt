package app.ottermsg.desktop.screens

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import app.ottermsg.core.data.media.FileKind
import app.ottermsg.core.data.media.FileState
import app.ottermsg.core.data.media.FileUi
import app.ottermsg.core.database.entity.AttachmentEntity
import app.ottermsg.core.database.model.MessageKind
import app.ottermsg.core.database.model.MessageStatus
import app.ottermsg.desktop.ui.lock.LockGate
import app.ottermsg.desktop.ui.lock.LockModel
import app.ottermsg.desktop.ui.main.ANNA
import app.ottermsg.desktop.ui.main.AVATAR_PHOTO_TAG
import app.ottermsg.desktop.ui.main.AvatarPhotos
import app.ottermsg.desktop.ui.main.LocalAvatarPhotos
import app.ottermsg.desktop.ui.main.ConversationMedia
import app.ottermsg.desktop.ui.main.FakeChatSource
import app.ottermsg.desktop.ui.main.FakeConversationStore
import app.ottermsg.desktop.ui.main.FakeGroupStore
import app.ottermsg.desktop.ui.main.FakePersonFinder
import app.ottermsg.desktop.ui.main.MainContent
import app.ottermsg.desktop.ui.main.MainDeps
import app.ottermsg.desktop.ui.main.PhotoEditor
import app.ottermsg.core.data.media.PhotoEdit
import app.ottermsg.desktop.ui.main.FakePins
import app.ottermsg.desktop.ui.main.pinLineMsg
import app.ottermsg.desktop.ui.main.pinRow
import app.ottermsg.desktop.ui.main.message
import app.ottermsg.desktop.ui.main.summary
import app.ottermsg.desktop.ui.onboarding.FakeRegistrar
import app.ottermsg.desktop.ui.onboarding.FakeRestorer
import app.ottermsg.desktop.ui.onboarding.OnboardingModel
import app.ottermsg.desktop.ui.onboarding.OnboardingRoute
import app.ottermsg.desktop.ui.onboarding.TEST_LINK
import app.ottermsg.desktop.ui.panel.FakeShared
import app.ottermsg.desktop.ui.panel.fileItem
import app.ottermsg.desktop.ui.panel.linkItem
import app.ottermsg.desktop.ui.panel.photoItem
import app.ottermsg.desktop.ui.settings.FakeSettingsSource
import app.ottermsg.desktop.ui.settings.MY_ID
import app.ottermsg.desktop.ui.settings.TestLock
import app.ottermsg.desktop.ui.settings.settingsDeps
import app.ottermsg.desktop.ui.theme.OtterTheme
import app.ottermsg.desktop.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.awt.BasicStroke
import java.awt.Color
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import java.util.TimeZone
import javax.imageio.ImageIO
import kotlin.math.abs

/**
 * Screenshots of the main screens over fakes, light and dark, at 1100×720.
 * `-Dotter.recordScreenshots=true` writes the baselines to app/src/test/screenshots; otherwise each render is compared
 * with its baseline (fewer than 0.5% of the pixels may differ). Locale en, time zone UTC, messages at fixed times of today.
 */
@OptIn(ExperimentalTestApi::class)
class ScreenshotsTest {
    private val savedLocale = Locale.getDefault()
    private val savedZone = TimeZone.getDefault()
    private val scope = CoroutineScope(SupervisorJob())

    @Before fun fixed() { Locale.setDefault(Locale.ENGLISH); TimeZone.setDefault(TimeZone.getTimeZone("UTC")) }
    @After fun restore() { Locale.setDefault(savedLocale); TimeZone.setDefault(savedZone); scope.cancel() }

    @Test fun welcome() = shoot("welcome") {
        val model = OnboardingModel(FakeRegistrar(), FakeRestorer())
        content { OnboardingRoute(model) }
        waitFor("otter_illustration")
    }

    @Test fun profileStep() = shoot("profile-step") {
        val model = OnboardingModel(FakeRegistrar(), FakeRestorer())
        content { OnboardingRoute(model) }
        onNodeWithText("Join with an invite").performClick()
        onNodeWithTag("invite_link").performTextInput(TEST_LINK)
        onNodeWithText("Continue").performClick()
        waitFor("username")
        onNodeWithTag("display_name").performTextInput("Anna")
        onNodeWithTag("username").performTextInput("anna")
    }

    @Test fun mainWindow() = shoot("main") {
        content { MainContent(chatDeps(), scope, onQuit = {}, focused = true) }
        openChat()
        waitFor("file_tile_11")
    }

    @Test fun rightPanel() = shoot("panel") {
        content { MainContent(chatDeps(), scope, onQuit = {}, focused = true) }
        openChat()
        onNodeWithTag("panel_toggle").performClick()
        waitFor("panel")
    }

    @Test fun sharedMedia() = shoot("shared-media") {
        content { MainContent(chatDeps(), scope, onQuit = {}, focused = true) }
        openChat()
        onNodeWithTag("panel_toggle").performClick()
        waitFor("count_photos")
        onNodeWithTag("count_photos").performClick()
        waitFor("tab_photos")
    }

    /** D161: the pin strip under the header and a pin line in the chat. */
    @Test fun pinStrip() = shoot("pin-strip") {
        content { MainContent(chatDeps(pinned = true), scope, onQuit = {}, focused = true) }
        openChat()
        waitFor("pin_strip")
        waitFor("bubble_15")
    }

    /** D159: the photo editor over the window, 1:1 chosen. */
    @Test fun photoEditor() = shoot("photo-editor", wholeScene = true) {
        content { PhotoEditor(picture(14), fullWidth = 4000, fullHeight = 3000, initial = PhotoEdit(), onCancel = {}, onDone = {}) }
        waitFor("photo_editor_frame")
        onNodeWithText("1:1").performClick()
    }

    /** D162: a contact's profile photo in the chat list (Anna); the others keep their initials or art. */
    @Test fun chatListPhoto() = shoot("chat-list-photo") {
        val photos = object : AvatarPhotos {
            override fun small(userId: ByteArray): ImageBitmap? = if (userId.contentEquals(ByteArray(16) { 1 })) picture(3) else null
        }
        content { CompositionLocalProvider(LocalAvatarPhotos provides photos) { MainContent(chatDeps(), scope, onQuit = {}, focused = true) } }
        waitFor("chat_row_1")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag(AVATAR_PHOTO_TAG), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun settingsRoot() = shoot("settings") {
        val deps = MainDeps(FakeChatSource(MutableStateFlow(chats())), FakeConversationStore(), FakePersonFinder(), FakeGroupStore(),
            io = Dispatchers.Unconfined, settings = settingsDeps(TestLock()))
        content { MainContent(deps, scope, onQuit = {}, focused = true) }
        waitFor("open_settings")
        onNodeWithTag("open_settings").performClick()
        waitFor("settings_root")
    }

    /** D162: my photo on the settings profile page, with «Choose photo» / «Remove photo». */
    @Test fun settingsProfilePhoto() = shoot("settings-profile-photo") {
        val src = FakeSettingsSource().apply { photoFlow.value = byteArrayOf(1) }
        val photos = object : AvatarPhotos {
            override fun small(userId: ByteArray): ImageBitmap? = if (userId.contentEquals(MY_ID)) picture(3) else null
        }
        val deps = MainDeps(FakeChatSource(MutableStateFlow(chats())), FakeConversationStore(), FakePersonFinder(), FakeGroupStore(),
            io = Dispatchers.Unconfined, settings = settingsDeps(TestLock(), src))
        content { CompositionLocalProvider(LocalAvatarPhotos provides photos) { MainContent(deps, scope, onQuit = {}, focused = true) } }
        waitFor("open_settings")
        onNodeWithTag("open_settings").performClick()
        waitFor("settings_profile")
        onNodeWithTag("settings_profile").performClick()
        waitFor("profile_photo_remove")
    }

    @Test fun messageMenu() = shoot("message-menu", wholeScene = true) {
        content { MainContent(chatDeps(), scope, onQuit = {}, focused = true) }
        openChat()
        waitFor("file_tile_11")
        onNodeWithTag("bubble_11").performMouseInput { rightClick(Offset(40f, 20f)) }
        waitFor("menu_save")
    }

    @Test fun textMenu() = shoot("text-menu", wholeScene = true) {
        content { MainContent(chatDeps(), scope, onQuit = {}, focused = true) }
        openChat()
        onNodeWithTag("composer").performTextInput("See you at the lake")
        onNodeWithTag("composer").performMouseInput { rightClick(Offset(60f, 10f)) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Select All")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun lockScreen() = shoot("lock") {
        val t = TestLock(now = System.currentTimeMillis())
        runBlocking { t.lock.enable("2468".toCharArray(), biometric = false) }
        val atStart = TestLock(now = t.now).also { it.store.hash = t.store.hash } // a start with the lock on: locked
        val lock = LockModel(atStart.lock, scope, io = Dispatchers.Unconfined)
        content { LockGate(lock, focused = true, onQuit = {}) { androidx.compose.material3.Text("secret") } }
        waitFor("lock_screen")
    }

    // --- the scene ---

    private val today: Long = LocalDate.now(ZoneOffset.UTC).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private fun at(h: Int, m: Int) = today + (h * 60L + m) * 60_000L

    private fun chats() = listOf(
        summary(1, "Anna", at(9, 41), body = "Here is the plan for Saturday", unread = 2),
        summary(2, "Boris", at(8, 15), body = "See you", outgoing = true, status = MessageStatus.READ),
        summary(3, "Family", at(7, 2), body = "", kind = MessageKind.PHOTO, muted = true, unread = 5, type = 1, peer = null),
        summary(4, "Vera", at(0, 30), body = "Thanks!"),
    )

    private fun chatDeps(pinned: Boolean = false): MainDeps {
        val store = FakeConversationStore()
        val pinLine = if (pinned) listOf(pinLineMsg(16, target = 14, pinned = true, outgoing = true).copy(sentMs = at(9, 42))) else emptyList()
        store.messages.value = listOf(
            message(10, false, "Good morning! Here is the plan for Saturday", at(9, 30)),
            message(11, false, "", at(9, 31), kind = MessageKind.FILE),
            message(12, true, "Thanks, looks great", at(9, 35), status = MessageStatus.READ),
            message(13, false, "", at(9, 36), kind = MessageKind.SYSTEM_KEY_CHANGED),
            message(14, false, "The lake from last time", at(9, 40), kind = MessageKind.PHOTO),
            message(15, true, "Wow! Let's go there again", at(9, 41), status = MessageStatus.DELIVERED),
        ) + pinLine
        val shared = FakeShared()
        shared.photos.value = listOf(photoItem(14, at(9, 40)), photoItem(20, at(8, 0)), photoItem(21, at(7, 0)))
        shared.files.value = listOf(fileItem(11, at(9, 31)))
        shared.links.value = listOf(linkItem(22, at(6, 0), "https://example.org/lake", "map https://example.org/lake"))
        val media = SceneMedia()
        media.fileRows.value = mapOf(11L to FileUi("Saturday plan.pdf", 184_320, FileKind.OTHER, false, FileState.READY, 0f, false, false, null))
        media.photoRows.value = listOf(14L, 20L, 21L).associateWith { attachment(it) }
        return MainDeps(FakeChatSource(MutableStateFlow(chats())), store, FakePersonFinder(), FakeGroupStore(), io = Dispatchers.Unconfined,
            media = media, shared = shared, pins = FakePins(if (pinned) listOf(pinRow(14, true), pinRow(10, false)) else emptyList()))
    }

    private fun attachment(id: Long) = AttachmentEntity(messageLocalId = id, blobKey = ByteArray(16), key = ByteArray(32), digest = ByteArray(32),
        size = 1000, mime = "image/jpeg", width = 400, height = 300, thumb = null, file = null, state = 5 /* DOWNLOADED */)

    private class SceneMedia : ConversationMedia {
        val photoRows = MutableStateFlow<Map<Long, AttachmentEntity>>(emptyMap())
        val fileRows = MutableStateFlow<Map<Long, FileUi>>(emptyMap())
        override fun photos(conversationId: Long) = photoRows
        override fun files(conversationId: Long) = fileRows
        override suspend fun photo(localId: Long, maxPx: Int): ImageBitmap? = if (localId in photoRows.value) picture(localId) else null
        override suspend fun thumb(localId: Long, bytes: ByteArray?): ImageBitmap? = if (localId in photoRows.value) picture(localId) else null
    }

    // --- running and comparing ---

    private fun DesktopComposeUiTest.waitFor(tag: String) =
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    private fun DesktopComposeUiTest.openChat() {
        waitFor("chat_row_1")
        onNodeWithTag("chat_row_1").performClick()
        waitFor("composer")
    }

    private var dark = false
    private fun DesktopComposeUiTest.content(body: @Composable () -> Unit) =
        setContent {
            OtterTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                // as AppRoot: the window's surface sets the content colour
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { body() }
            }
        }

    /** [wholeScene]: the window with its popups (menus); otherwise the root's own layer only. */
    private fun shoot(name: String, wholeScene: Boolean = false, scene: DesktopComposeUiTest.() -> Unit) {
        val failures = mutableListOf<String>()
        for (d in listOf(false, true)) {
            dark = d
            val file = File(BASELINES, "$name-${if (d) "dark" else "light"}.png")
            runDesktopComposeUiTest(WIDTH, HEIGHT) {
                scene()
                waitForIdle()
                mainClock.advanceTimeBy(1_000) // ripples and fades settle
                waitForIdle()
                val shot = (if (wholeScene) captureToImage() else onRoot().captureToImage()).toAwtImage()
                if (RECORD) {
                    file.parentFile.mkdirs(); ImageIO.write(shot, "png", file)
                } else {
                    if (!file.isFile) { failures += "${file.name}: no baseline (run with -Dotter.recordScreenshots=true)"; return@runDesktopComposeUiTest }
                    val ratio = diffRatio(ImageIO.read(file), shot)
                    if (ratio >= MAX_DIFF) {
                        val out = File("build/screenshots/${file.name}").apply { parentFile.mkdirs() }
                        ImageIO.write(shot, "png", out)
                        failures += "${file.name}: ${"%.3f".format(ratio * 100)}% of pixels differ (actual: ${out.absolutePath})"
                    }
                }
            }
        }
        if (failures.isNotEmpty()) fail(failures.joinToString("\n"))
    }

    companion object {
        const val WIDTH = 1100
        const val HEIGHT = 720
        const val MAX_DIFF = 0.005
        /** A channel this far apart counts as a different pixel (anti-aliasing noise below it). */
        const val CHANNEL_TOLERANCE = 24
        val RECORD = System.getProperty("otter.recordScreenshots") == "true"
        /** Gradle runs tests in the module directory. */
        val BASELINES = File("src/test/screenshots")

        fun diffRatio(a: BufferedImage, b: BufferedImage): Double {
            if (a.width != b.width || a.height != b.height) return 1.0
            var differ = 0L
            for (y in 0 until a.height) for (x in 0 until a.width) {
                val p = a.getRGB(x, y); val q = b.getRGB(x, y)
                if (p != q && (0..24 step 8).any { s -> abs((p ushr s and 0xff) - (q ushr s and 0xff)) > CHANNEL_TOLERANCE }) differ++
            }
            return differ.toDouble() / (a.width.toLong() * a.height)
        }

        /** A deterministic «photo»: sky, lake and a sun, tinted per message. */
        fun picture(id: Long): ImageBitmap {
            val img = BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB)
            val g = img.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            val hue = (id % 7) / 7f
            g.paint = GradientPaint(0f, 0f, Color.getHSBColor(0.55f + hue / 10, 0.45f, 0.95f), 0f, 180f, Color.getHSBColor(0.12f, 0.35f, 1f))
            g.fillRect(0, 0, 400, 180)
            g.color = Color(255, 214, 102); g.fillOval(270, 40, 70, 70)
            g.paint = GradientPaint(0f, 180f, Color(46, 110, 142), 0f, 300f, Color(20, 52, 74))
            g.fillRect(0, 180, 400, 120)
            g.color = Color(58, 92, 60); g.fillPolygon(intArrayOf(0, 90, 170, 260, 400, 400, 0), intArrayOf(180, 110, 160, 120, 180, 182, 182), 7)
            g.color = Color(255, 255, 255, 90); g.stroke = BasicStroke(3f)
            for (i in 0..3) g.drawLine(60 + i * 70, 220 + i * 15, 120 + i * 70, 220 + i * 15)
            g.dispose()
            return img.toComposeImageBitmap()
        }
    }
}
