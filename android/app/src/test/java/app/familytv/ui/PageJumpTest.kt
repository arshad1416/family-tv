package app.familytv.ui

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageJumpTest {
    @Test
    fun aJumpMovesAPageAndStopsAtEitherEnd() {
        assertEquals(13, pageJump(6, 300, 7))
        assertEquals(299, pageJump(296, 300, 7))
        assertEquals(0, pageJump(4, 300, -7))
    }

    @Test
    fun thereIsNowhereToGoAtAnEndInAnEmptyListOrWithNoRowFocused() {
        assertNull(pageJump(299, 300, 7))
        assertNull(pageJump(0, 300, -7))
        assertNull(pageJump(0, 0, 7))
        assertNull(pageJump(-1, 300, 7))
        assertNull(pageJump(300, 300, -7))
    }

    @Test
    fun everyJumpLandsInsideTheList() {
        val random = java.util.Random(20261207)
        repeat(2_000) {
            val size = random.nextInt(400)
            val at = random.nextInt(420) - 10
            val by = random.nextInt(41) - 20
            val to = pageJump(at, size, by) ?: return@repeat
            assertTrue("at=$at size=$size by=$by to=$to", to in 0 until size && to != at)
        }
    }

    @Test
    fun channelPageAndWindKeysPageAndOthersDoNot() {
        assertEquals(-1, pageKey(KeyEvent.KEYCODE_CHANNEL_UP))
        assertEquals(-1, pageKey(KeyEvent.KEYCODE_PAGE_UP))
        assertEquals(-1, pageKey(KeyEvent.KEYCODE_MEDIA_REWIND))
        assertEquals(1, pageKey(KeyEvent.KEYCODE_CHANNEL_DOWN))
        assertEquals(1, pageKey(KeyEvent.KEYCODE_PAGE_DOWN))
        assertEquals(1, pageKey(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD))
        assertNull(pageKey(KeyEvent.KEYCODE_DPAD_DOWN))
        assertNull(pageKey(KeyEvent.KEYCODE_DPAD_CENTER))
    }
}
