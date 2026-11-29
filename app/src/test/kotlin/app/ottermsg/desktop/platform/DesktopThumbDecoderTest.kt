package app.ottermsg.desktop.platform

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopThumbDecoderTest {
    private val d = DesktopThumbDecoder

    @Test fun smallJpegDecodes() = assertTrue(d.decodes(TestImages.jpeg(64, 48)))
    @Test fun maxSideJpegDecodes() = assertTrue(d.decodes(TestImages.jpeg(256, 10)))
    @Test fun tooWideJpegRejected() = assertFalse(d.decodes(TestImages.jpeg(257, 10)))
    @Test fun pngRejected() = assertFalse(d.decodes(TestImages.encode(TestImages.image(32, 32), "png")))
    @Test fun garbageRejected() = assertFalse(d.decodes(byteArrayOf(1, 2, 3, 4, 5)))
    @Test fun emptyRejected() = assertFalse(d.decodes(ByteArray(0)))
    @Test fun tooTallJpegRejected() = assertFalse(d.decodes(TestImages.jpeg(10, 257)))
    @Test fun zeroSideJpegRejected() = assertFalse(d.decodes(TestImages.withSofHeight(TestImages.jpeg(32, 32), 0)))
}
