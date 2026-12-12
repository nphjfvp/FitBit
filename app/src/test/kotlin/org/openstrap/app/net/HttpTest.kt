package org.openstrap.app.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class HttpTest {
    @Test
    fun readsTextUpToTheCap() {
        assertEquals("héllo", Http.readText("héllo".toByteArray().inputStream(), maxBytes = 16))
        val exact = ByteArray(100) { 'a'.code.toByte() }
        assertEquals(100, Http.readText(exact.inputStream(), maxBytes = 100).length)
    }

    @Test
    fun aReplyOverTheCapFailsAsAnIoError() {
        try {
            Http.readText(ByteArray(101).inputStream(), maxBytes = 100)
            fail("a reply over the cap must not be read")
        } catch (e: IOException) {
            assertTrue(e.message.orEmpty().contains("too large"))
        }
    }

    @Test
    fun theDefaultCapIsFarAboveARealReply() {
        assertEquals(4 * 1024 * 1024, Http.MAX_TEXT_BYTES)
        assertEquals(2 * 1024 * 1024, Http.readText(ByteArray(2 * 1024 * 1024) { 'x'.code.toByte() }.inputStream()).length)
    }

    @Test
    fun theBytesReadNameWhatWasTooLarge() {
        try {
            Http.readBytes(ByteArray(10).inputStream(), maxBytes = 5, what = "tile")
            fail("expected a failure")
        } catch (e: IOException) {
            assertEquals("tile too large", e.message)
        }
    }
}
