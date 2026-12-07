package app.familytv.ui

import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LanternLayoutsTest {
    private val toronto = TimeZone.getTimeZone("America/Toronto")

    private fun at(hour: Int): Long = ZonedDateTime.of(2026, 12, 7, hour, 30, 0, 0, ZoneId.of("America/Toronto")).toInstant().toEpochMilli()

    @Test
    fun theGreetingFollowsTheHourAndNamesTheViewer() {
        assertEquals("Good morning, Arshad", greeting(at(8), "Arshad", toronto))
        assertEquals("Good afternoon, Arshad", greeting(at(14), "Arshad", toronto))
        assertEquals("Good evening, Arshad", greeting(at(19), "Arshad", toronto))
        assertEquals("Good evening", greeting(at(2), null, toronto))
        assertEquals("Good morning", greeting(at(5), "  ", toronto))
    }

    @Test
    fun theGreetingChangesAtNoonAndFivePm() {
        assertEquals("Good morning", greeting(at(11), null, toronto))
        assertEquals("Good afternoon", greeting(at(12), null, toronto))
        assertEquals("Good afternoon", greeting(at(16), null, toronto))
        assertEquals("Good evening", greeting(at(17), null, toronto))
    }

    @Test
    fun categoryAndCountryChipsReadAsTheBoardsDo() {
        assertEquals("All", genreLabel(ALL, null))
        assertEquals("Favourites", genreLabel(FAVOURITES, null))
        assertEquals("News", genreLabel("News", null))
        assertEquals("Hockey nights", genreLabel("${GROUP_PREFIX}7", "Hockey nights"))
        assertEquals("All countries", countryLabel(ALL))
        assertEquals("Canada", countryLabel("Canada"))
    }

    @Test
    fun onlyCanadaAndTheUsaSortNetworksFirst() {
        assertTrue(hasNetworks("Canada"))
        assertTrue(hasNetworks("USA"))
        assertFalse(hasNetworks("India"))
        assertFalse(hasNetworks(null))
    }
}
