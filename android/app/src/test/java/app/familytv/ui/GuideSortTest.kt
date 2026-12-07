package app.familytv.ui

import app.familytv.data.ChannelEntity
import app.familytv.data.Kind
import app.familytv.user.Favourites
import app.familytv.user.GuideSort
import org.junit.Assert.assertEquals
import org.junit.Test

class GuideSortTest {
    private fun channel(num: Int, name: String, epg: String? = null) = ChannelEntity("s", "$num", name, num, null, "c", epg, null, 0, 0)

    private val channels = listOf(channel(1, "TSN 1", "tsn"), channel(2, "cbc Toronto"), channel(3, "CTV", "ctv"), channel(4, "Global"))
    private fun names(sort: GuideSort, favs: Set<String> = emptySet(), withGuide: Set<String> = emptySet()) = sortGuide(channels, sort, favs, withGuide).map { it.name }

    @Test
    fun channelNumberKeepsTheListAsItCame() {
        assertEquals(channels, sortGuide(channels, GuideSort.NUMBER, emptySet(), emptySet()))
    }

    @Test
    fun aToZIgnoresCase() {
        assertEquals(listOf("cbc Toronto", "CTV", "Global", "TSN 1"), names(GuideSort.NAME))
    }

    /** Favourites and channels with a guide move up; within each group the number order stays. */
    @Test
    fun favouritesAndGuideFirstKeepNumberOrderWithinEachGroup() {
        val favs = setOf(Favourites.key(Kind.LIVE, "s", "4"), Favourites.key(Kind.LIVE, "s", "2"))
        assertEquals(listOf("cbc Toronto", "Global", "TSN 1", "CTV"), names(GuideSort.FAVOURITES, favs = favs))
        assertEquals(listOf("TSN 1", "CTV", "cbc Toronto", "Global"), names(GuideSort.WITH_GUIDE, withGuide = setOf("tsn", "ctv")))
        // A channel with a guide id but nothing on in the hours shown sinks with the rest.
        assertEquals(listOf("CTV", "TSN 1", "cbc Toronto", "Global"), names(GuideSort.WITH_GUIDE, withGuide = setOf("ctv")))
    }
}
