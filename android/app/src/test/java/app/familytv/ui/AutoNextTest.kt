package app.familytv.ui

import app.familytv.iptv.EpisodeGuide
import app.familytv.iptv.XtreamParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoNextTest {
    private fun ep(s: Int, e: Int) = XtreamParser.Episode("$s-$e", s, e, "", null, null, null)
    private val show = listOf(ep(2, 1), ep(1, 2), ep(0, 1), ep(1, 1), ep(0, 2), ep(2, 3))

    private fun after(s: Int, e: Int) = EpisodeGuide.following(show, s, e)?.let { it.season to it.episode }

    @Test
    fun `the next episode is the rest of the season, then the next season`() {
        assertEquals(1 to 2, after(1, 1))
        assertEquals(2 to 1, after(1, 2))
        // A gap in the numbering is stepped over.
        assertEquals(2 to 3, after(2, 1))
    }

    @Test
    fun `nothing follows the last episode, and specials stay among specials`() {
        assertNull(after(2, 3))
        assertEquals(0 to 2, after(0, 1))
        assertNull(after(0, 2))
    }

    @Test
    fun `it asks before a fourth episode in a row`() {
        assertTrue(AutoNext.countsDown(0))
        assertTrue(AutoNext.countsDown(AutoNext.STILL_WATCHING_AFTER - 1))
        assertFalse(AutoNext.countsDown(AutoNext.STILL_WATCHING_AFTER))
    }

    @Test
    fun `the card says how to answer on a remote and leaves that to buttons on touch`() {
        assertEquals("Starts in 7 s. OK plays it now, Back cancels.", AutoNext.hint(7, touch = false))
        assertEquals("Starts in 7 s", AutoNext.hint(7, touch = true))
        assertEquals("Still watching?", AutoNext.hint(null, touch = true))
    }
}
