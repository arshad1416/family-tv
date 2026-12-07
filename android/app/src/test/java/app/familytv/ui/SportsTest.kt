package app.familytv.ui

import app.familytv.data.CategoryEntity
import app.familytv.data.ChannelEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsTest {
    @Test
    fun channelNameWinsOverItsCategory() {
        assertEquals(Sport.Basketball, Sport.of("beIN Sports NBA", "AR| BEIN SPORTS ⚽"))
        assertEquals(Sport.Soccer, Sport.of("beIN Sports 1", "AR| BEIN SPORTS ⚽"))
        assertEquals(Sport.Motorsport, Sport.of("Sky Sports F1", "UK| SPORT ᴴᴰ"))
        assertEquals(Sport.Soccer, Sport.of("Sky Sports Premier League", "UK| SPORT ᴴᴰ"))
        assertEquals(Sport.More, Sport.of("TSN 1", "CA| SPORTS EN"))
    }

    @Test
    fun specificSportsBeatTheBroadOnes() {
        assertEquals(Sport.AmericanFootball, Sport.of("NFL RedZone", "US| SPORT"))
        assertEquals(Sport.AmericanFootball, Sport.of("CFL 02", "CA| CFL PPV"))
        assertEquals(Sport.Hockey, Sport.of("Leafs vs Habs", "US| NHL TEAM PPV"))
        assertEquals(Sport.HorseRacing, Sport.of("Racing TV", "UK| SPORT ᴴᴰ"))
        assertEquals(Sport.Motorsport, Sport.of("Event 3", "US| FLO RACING PPV"))
        assertEquals(Sport.Rugby, Sport.of("Wigan v Leeds", "UK| SUPER LEAGUE PLUS PPV"))
        assertEquals(Sport.Gaelic, Sport.of("Tyrone v Derry", "IE| TYRONE GAA PPV"))
        assertEquals(Sport.Basketball, Sport.of("Real Madrid v Barça", "ES| M+ BALONCESTO ᴿᴬᵂ"))
        assertEquals(Sport.Soccer, Sport.of("Real Madrid v Barça", "ES| M+ LALIGA VIP"))
        assertEquals(Sport.Golf, Sport.of("Featured group", "US| THE MASTERS PPV"))
    }

    @Test
    fun ppvListsKeepOnlyChannelsThatNameASport() {
        assertEquals(Sport.Combat, Sport.of("PPV 01: UFC 320", "US| PPV EVENT"))
        assertNull(Sport.of("PPV 05", "US| PPV EVENT"))
        assertNull(Sport.of("Stranger Things", "US| NETFLIX PPV"))
    }

    @Test
    fun picksTheSportsCategories() {
        listOf("CA| SPORTS EN", "US| NHL PPV", "UK| PPV EVENT", "AR| BEIN SPORTS ⁸ᴷ & SD ⚽", "TS| TENNIS LIVE", "ES| MOVISTAR DEPORTES VIP", "PT| DESPORTO")
            .forEach { assertTrue(it, Sport.isSportsCategory(it)) }
        listOf("CA| NEWS EN", "US| 24/7 PPV ᴿᴬᵂ ⁶⁰ᶠᵖˢ", "DE| 24/7 MAGENTA SERIE 4K", "IT| 24/7 MOVIES & SERIES", "US| KIDS ᴴᴰ/ᴿᴬᵂ ⁶⁰ᶠᵖˢ")
            .forEach { assertFalse(it, Sport.isSportsCategory(it)) }
    }

    @Test
    fun groupsFollowSportOrderThenCategoryOrder() {
        val cats = listOf(
            CategoryEntity("s", "live", "2", "CA| SPORTS EN", 0, 0),
            CategoryEntity("s", "live", "1", "US| NHL PPV", 1, 0),
        )
        fun ch(id: String, name: String, cat: String, num: Int) = ChannelEntity("s", id, name, num, null, cat, null, null, 0, 0)
        val groups = groupBySport(cats, listOf(ch("a", "NHL 01", "1", 1), ch("b", "TSN 1", "2", 5), ch("c", "Sportsnet NHL", "2", 9), ch("d", "Other", "9", 1)))
        assertEquals(listOf(Sport.Hockey, Sport.More), groups.keys.toList())
        // CA| SPORTS EN comes first in the person's order, so its hockey channel leads.
        assertEquals(listOf("Sportsnet NHL", "NHL 01"), groups[Sport.Hockey]!!.map { it.name })
        assertEquals(listOf("TSN 1"), groups[Sport.More]!!.map { it.name })
    }

    private fun oneCategory(name: String = "CA| SPORTS EN") = listOf(CategoryEntity("s", "live", "1", name, 0, 0))
    private fun ch(id: String, name: String, num: Int, cat: String = "1") = ChannelEntity("s", id, name, num, null, cat, null, null, 0, 0)

    @Test
    fun bigSportsNetworksLeadThenTheRestThenEvents() {
        val list = listOf(
            ch("a", "Other A", 1),
            ch("b", "beIN Sports 1", 2),
            ch("c", "TNT Sports", 3),
            ch("d", "FOX Sports 1", 4),
            ch("e", "NBC Sports", 5),
            ch("f", "CBS Sports Network", 6),
            ch("g", "SN 360", 7),
            ch("h", "Sportsnet One", 8),
            ch("n", "Rogers Sportsnet East", 14),
            ch("i", "TSN 3", 9),
            ch("j", "ESPN 2", 10),
            ch("k", "Other B", 11),
            ch("l", "PPV EVENT 01", 12),
            ch("m", "ESPN+ Event 12", 13),
        )
        assertEquals(
            listOf(
                "ESPN 2", "TSN 3", "Rogers Sportsnet East", "SN 360", "Sportsnet One", "CBS Sports Network", "NBC Sports",
                "FOX Sports 1", "TNT Sports", "beIN Sports 1", "Other A", "Other B", "PPV EVENT 01", "ESPN+ Event 12",
            ),
            groupBySport(oneCategory(), list)[Sport.More]!!.map { it.name },
        )
    }

    @Test
    fun eventChannelsGoLastByNameOrCategory() {
        val cats = listOf(
            CategoryEntity("s", "live", "1", "CA| SPORTS EN", 0, 0),
            CategoryEntity("s", "live", "2", "US| SPORTS PPV EVENTS", 1, 0),
        )
        val list = listOf(
            ch("a", "Other Sports 1", 1),
            ch("b", "PPV EVENT 09", 2),
            ch("c", "ESPN 2", 3),
            ch("d", "Random Sports", 2, "2"),
        )
        // ESPN leads; PPV EVENT 09 is one by name, Random Sports by its category; both keep their relative order.
        assertEquals(listOf("ESPN 2", "Other Sports 1", "PPV EVENT 09", "Random Sports"), groupBySport(cats, list)[Sport.More]!!.map { it.name })
    }

    @Test
    fun countryPrefixesAreIgnoredWhenFindingTheNetwork() {
        val list = listOf(
            ch("a", "US| ESPN 2 HD", 1),
            ch("b", "CA| TSN 3", 2),
            ch("c", "UK: beIN SPORTS 1", 3),
            ch("d", "Other", 4),
        )
        assertEquals(listOf("US| ESPN 2 HD", "CA| TSN 3", "UK: beIN SPORTS 1", "Other"), groupBySport(oneCategory(), list)[Sport.More]!!.map { it.name })
    }
}
