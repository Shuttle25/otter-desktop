package app.ottermsg.desktop.ui.settings

import app.ottermsg.core.data.avatar.AvatarRules
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.imageio.ImageIO

/** D162: [makeAvatar] tries 85 → 75 → 65 until the JPEG passes [AvatarRules.valid]. */
class MakeAvatarTest {
    private fun jpeg(edge: Int): ByteArray {
        val b = BufferedImage(edge, edge, BufferedImage.TYPE_INT_RGB)
        b.createGraphics().apply { color = Color.GREEN; fillRect(0, 0, edge, edge); dispose() }
        return ByteArrayOutputStream().also { ImageIO.write(b, "jpg", it) }.toByteArray()
    }

    @Test fun triesLowerQualitiesUntilItFits() {
        val asked = mutableListOf<Int>()
        val good = jpeg(640)
        val tooBig = good + ByteArray(AvatarRules.MAX_BYTES)
        val out = makeAvatar { q -> asked += q; if (q == 85) tooBig else good }
        assertArrayEquals(good, out)
        assertEquals(listOf(85, 75), asked)
    }

    @Test fun nullWhenNoQualityGivesAValidPhoto() {
        val asked = mutableListOf<Int>()
        assertNull(makeAvatar { q -> asked += q; jpeg(32) })   // below MIN_EDGE at every quality
        assertEquals(listOf(85, 75, 65), asked)
    }

    @Test fun nullOnAnException() {
        assertNull(makeAvatar { throw IOException("unreadable") })
    }
}
