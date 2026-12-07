package app.familytv.ui

import app.familytv.data.CategoryEntity
import app.familytv.data.ChannelEntity
import app.familytv.data.Kind
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveListsTest {
    private fun cat(id: String, name: String) = CategoryEntity("s", Kind.LIVE, id, name, 0, 0)
    private fun channel(i: Int, epg: String? = "e$i") = ChannelEntity("s", "$i", "Channel $i", i, null, "c", epg, null, 0, 0)

    /** The country column counts channels by category, adds News' channels filed elsewhere, and drops empty countries. */
    @Test
    fun countryCountsSumTheirCategories() {
        val byCountry = mapOf(
            "Canada" to listOf(cat("1", "CA| NEWS"), cat("2", "CA| GENERAL")),
            "USA" to listOf(cat("3", "US| NEWS")),
            "UK" to listOf(cat("4", "UK| NEWS")),
        )
        val perCategory = mapOf(("s" to "1") to 5, ("s" to "2") to 40, ("s" to "3") to 12, ("other" to "4") to 9)
        assertEquals(mapOf("Canada" to 45, "USA" to 12), countryCounts(byCountry, perCategory))
        assertEquals(mapOf("Canada" to 48, "USA" to 12, "India" to 2), countryCounts(byCountry, perCategory, more = mapOf("Canada" to 3, "India" to 2)))
    }

    /** Only the rows near the top of the screen have their guide read: the block before and three from it. */
    @Test
    fun guideIdsFollowTheScroll() {
        val channels = (0 until 1000).map { channel(it, if (it % 10 == 0) null else "e${it / 2}") }
        val top = guideIdsNear(channels, 0)
        assertEquals("e0", top.first())
        assertEquals("e44", top.last())
        // 90 rows share guide ids in pairs and every tenth has none.
        assertEquals(top.distinct(), top)
        assertEquals(45, top.size)
        val mid = guideIdsNear(channels, 10)
        assertEquals("e135", mid.first())
        assertEquals("e194", mid.last())
        assertEquals(emptyList<String>(), guideIdsNear(channels, 40))
        assertEquals(emptyList<String>(), guideIdsNear(emptyList(), 0))
    }

    private fun named(vararg names: String) = names.mapIndexed { i, n -> ChannelEntity("s", "$i", n, i, null, "c", null, null, 0, 0) }

    /** Canada under All Countries: CBC, CTV and Global lead, each kept together, before Prime and the rest. */
    @Test
    fun canadaLeadsWithItsNetworksGroupedTogether() {
        val line = named(
            "CA| PRIME: Movies 1", "CA| TSN 1", "CA| CTV Toronto HD", "CA| CBC Vancouver", "CA| Global Toronto", "CA| PRIME: Series",
            "CA| CBC Toronto HD", "CA| CTV2 Barrie", "CA| Citytv Toronto", "CA| CBC News Network", "CA| Globalive Docs",
        )
        assertEquals(
            listOf(
                "CA| CBC News Network", "CA| CBC Toronto HD", "CA| CBC Vancouver", "CA| CTV Toronto HD", "CA| CTV2 Barrie", "CA| Global Toronto",
                "CA| Citytv Toronto", "CA| PRIME: Movies 1", "CA| TSN 1", "CA| PRIME: Series", "CA| Globalive Docs",
            ),
            networksFirst("Canada", line).map { it.name },
        )
    }

    /** The US networks lead; their sports and news channels stay with the cable channels. */
    @Test
    fun usaLeadsWithItsNetworksButNotTheirCableChannels() {
        val line = named("US| FOX Sports 1", "US| NBC New York", "US| Prime Video 1", "US| ABC Chicago", "US| FOX News", "US| FOX 5 New York", "US| ABC Boston", "US| The CW Detroit")
        assertEquals(
            listOf("US| ABC Boston", "US| ABC Chicago", "US| NBC New York", "US| FOX 5 New York", "US| The CW Detroit", "US| FOX Sports 1", "US| Prime Video 1", "US| FOX News"),
            networksFirst("USA", line).map { it.name },
        )
        // Other countries keep the provider's order.
        assertEquals(line, networksFirst("India", line))
        assertEquals(line, networksFirst(null, line))
    }
}
