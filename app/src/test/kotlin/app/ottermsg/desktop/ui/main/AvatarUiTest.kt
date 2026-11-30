package app.ottermsg.desktop.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.ottermsg.desktop.ui.theme.OtterTheme
import app.ottermsg.desktop.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** D162: a person's avatar shows the stored photo; family/news art and initials otherwise. */
@OptIn(ExperimentalTestApi::class)
class AvatarUiTest {
    private val anna = ByteArray(16) { 1 }
    private val boris = ByteArray(16) { 2 }

    private class MapPhotos : AvatarPhotos {
        val map = mutableStateMapOf<String, ImageBitmap>()
        override fun small(userId: ByteArray): ImageBitmap? = map[userId.hex()]
    }

    @Test fun photoWhenStoredInitialsOtherwiseArtUnchanged() = runComposeUiTest {
        val photos = MapPhotos().apply { map[anna.hex()] = ImageBitmap(64, 64) }
        setContent {
            OtterTheme(ThemeMode.LIGHT) {
                CompositionLocalProvider(LocalAvatarPhotos provides photos) {
                    Column {
                        Avatar("Anna", anna)
                        Avatar("Boris", boris)
                        Avatar("Family", anna, family = true)  // art wins even when the id has a photo
                        Avatar("News", anna, news = true)
                    }
                }
            }
        }
        fun count(tag: String) = onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size
        assertEquals(1, count(AVATAR_PHOTO_TAG))
        assertEquals(1, count(AVATAR_INITIALS_TAG))
        assertEquals(2, count(AVATAR_ART_TAG))

        photos.map[boris.hex()] = ImageBitmap(64, 64)    // a photo arrives: live
        waitForIdle()
        assertEquals(2, count(AVATAR_PHOTO_TAG)); assertEquals(0, count(AVATAR_INITIALS_TAG))
        photos.map.remove(anna.hex())                     // removed: initials again
        waitForIdle()
        assertEquals(1, count(AVATAR_PHOTO_TAG)); assertEquals(1, count(AVATAR_INITIALS_TAG))
    }

    @Test fun withoutPhotosInitials() = runComposeUiTest {
        setContent { OtterTheme(ThemeMode.LIGHT) { Avatar("Anna Petrova", anna) } }
        onNodeWithTag(AVATAR_INITIALS_TAG).assertExists()
        assertTrue(onAllNodes(hasTestTag(AVATAR_PHOTO_TAG)).fetchSemanticsNodes().isEmpty())
    }

    /** D160 rule 6: the initials are sized from dp, so a large font scale never grows them past the circle. */
    @Test fun initialsIgnoreTheFontScale() = runComposeUiTest {
        setContent {
            OtterTheme(ThemeMode.LIGHT) {
                Column {
                    Box(Modifier.testTag("normal")) { Avatar("WW", anna, size = 40.dp) }
                    val d = LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale = 2f)) {
                        Box(Modifier.testTag("large")) { Avatar("WW", anna, size = 40.dp) }
                    }
                }
            }
        }
        val texts = onAllNodes(hasTestTag(AVATAR_INITIALS_TAG), useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot }
        assertEquals(2, texts.size)
        assertEquals(texts[0].width, texts[1].width, 0.5f)
        assertEquals(texts[0].height, texts[1].height, 0.5f)
    }
}
