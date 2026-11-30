package app.ottermsg.desktop.ui.main

import app.ottermsg.core.database.entity.AvatarEntity
import app.ottermsg.desktop.platform.TestImages
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** D162: the decoded-photo cache behind LocalAvatarPhotos (the phone's AvatarPhotoCacheTest). */
@OptIn(ExperimentalCoroutinesApi::class)
class AvatarPhotosTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val scope = CoroutineScope(dispatcher)
    private val rows = MutableStateFlow<List<AvatarEntity>>(emptyList())
    private val photos = DesktopAvatarPhotos(rows, scope, dispatcher, dispatcher)

    private val anna = ByteArray(16) { 1 }
    private val boris = ByteArray(16) { 2 }

    @After fun tearDown() = scope.cancel()

    @Test fun decodesAtMost256AndDropsRemoved() {
        rows.value = listOf(AvatarEntity(anna, 1, TestImages.jpeg(640, 480), 1), AvatarEntity(boris, 1, TestImages.jpeg(128, 128), 1))
        val a = photos.small(anna)!!
        assertEquals(256, a.width); assertEquals(192, a.height)
        assertEquals(128, photos.small(boris)!!.width)                 // never upscaled
        rows.value = listOf(AvatarEntity(boris, 1, TestImages.jpeg(128, 128), 1))     // Anna removed
        assertNull(photos.small(anna))
        assertNotNull(photos.small(boris))
    }

    @Test fun decodesOncePerVersion() {
        rows.value = listOf(AvatarEntity(anna, 1, TestImages.jpeg(200, 200), 1))
        val first = photos.small(anna)
        rows.value = listOf(AvatarEntity(anna, 1, TestImages.jpeg(200, 200), 2), AvatarEntity(boris, 1, TestImages.jpeg(100, 100), 2))
        assertSame(first, photos.small(anna))                          // same version: kept
        rows.value = listOf(AvatarEntity(anna, 2, TestImages.jpeg(300, 300), 3))
        assertNotSame(first, photos.small(anna))                       // new version: decoded again
        assertEquals(256, photos.small(anna)!!.width)
    }

    @Test fun undecodableIsLeftOut() {
        rows.value = listOf(AvatarEntity(anna, 1, byteArrayOf(-1, -40, -1, 0, 1, 2, 3), 1), AvatarEntity(boris, 1, null, 1))
        assertNull(photos.small(anna))
        assertNull(photos.small(boris))
        assertNull(DesktopAvatarPhotos.decode(byteArrayOf(1, 2, 3)))
    }

    @Test fun closeStopsFollowing() {
        photos.close()
        rows.value = listOf(AvatarEntity(anna, 1, TestImages.jpeg(64, 64), 1))
        assertNull(photos.small(anna))
    }
}
