package app.familytv.ui

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test

class GuideDayTest {
    private val toronto = TimeZone.getTimeZone("America/Toronto")

    private fun at(year: Int, month: Int, day: Int, hour: Int): Long =
        Calendar.getInstance(toronto).apply { clear(); set(year, month - 1, day, hour, 0) }.timeInMillis

    private fun label(start: Long, now: Long) = guideDay(start, now, toronto, Locale.ENGLISH)

    @Test
    fun aPageOnTheSameDayIsToday() {
        assertEquals("Today", label(at(2026, 12, 7, 23), at(2026, 12, 7, 11)))
    }

    @Test
    fun aPagePastMidnightIsTomorrowAlsoAcrossNewYear() {
        assertEquals("Tomorrow", label(at(2026, 12, 8, 0), at(2026, 12, 7, 23)))
        assertEquals("Tomorrow", label(at(2027, 1, 1, 5), at(2026, 12, 31, 23)))
    }

    @Test
    fun twoDaysOnIsTheWeekday() {
        // 9 December 2026 is a Wednesday.
        assertEquals("Wednesday", label(at(2026, 12, 9, 5), at(2026, 12, 7, 23)))
    }

    @Test
    fun theLastPageStaysInsideTheGuideTheAppKeeps() {
        assertEquals(app.familytv.iptv.Catalog.GUIDE_HOURS.toInt(), GUIDE_PAGES * HOURS)
    }
}
