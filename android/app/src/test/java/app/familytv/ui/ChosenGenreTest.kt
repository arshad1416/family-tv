package app.familytv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ChosenGenreTest {
    private val group = groupEntry(app.familytv.user.ChannelGroup("g1", "Dad's news"))

    @Test
    fun aPickedEntryStaysWhileListed() {
        assertEquals(group, chosenGenre(group, listOf("All Countries", "Favourites", group)))
    }

    @Test
    fun aDeletedGroupOrAnotherViewersFallsBackToTheFirst() {
        assertEquals("All Countries", chosenGenre(group, listOf("All Countries", "Favourites")))
        assertEquals("All Countries", chosenGenre(null, listOf("All Countries", "Favourites")))
    }
}
