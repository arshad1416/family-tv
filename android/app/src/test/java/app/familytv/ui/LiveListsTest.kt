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

    private fun numbered(vararg rows: Pair<Int, String>) =
        rows.map { (n, name) -> ChannelEntity("s", "$n", name, n, null, "c", null, null, 0, 0) }

    /** All Countries: by number, each Prime channel directly after the live channel it matches. */
    @Test
    fun allChannelsSortByNumberWithPrimesAfterTheirChannel() {
        val line = numbered(
            310 to "FOOD NETWORK", 243 to "CA| PRIME: FOOD NETWORK RAW", 200 to "CA| TSN 1",
            274 to "GLOBAL NEWS TORONTO", 192 to "CA| PRIME: GLOBAL NEWS TORONTO RAW",
        )
        assertEquals(
            listOf("CA| TSN 1", "GLOBAL NEWS TORONTO", "CA| PRIME: GLOBAL NEWS TORONTO RAW", "FOOD NETWORK", "CA| PRIME: FOOD NETWORK RAW"),
            numberWithPrimePairs(line).map { it.name },
        )
    }

    /** An unmatched Prime keeps its own number spot, and a Prime never pairs with another Prime. */
    @Test
    fun unmatchedPrimesKeepTheirNumberSpot() {
        val line = numbered(
            500 to "AMC", 243 to "PRIME: LIFETIME (CANADA) RAW", 100 to "PRIME: GLOBAL CALGARY RAW",
            150 to "TSN 1", 200 to "PRIME: GLOBAL CALGARY HD", 192 to "PRIME: AMC CANADA RAW",
        )
        assertEquals(
            listOf(
                "PRIME: GLOBAL CALGARY RAW", "TSN 1", "PRIME: GLOBAL CALGARY HD", "PRIME: LIFETIME (CANADA) RAW",
                "AMC", "PRIME: AMC CANADA RAW",
            ),
            numberWithPrimePairs(line).map { it.name },
        )
    }
}
