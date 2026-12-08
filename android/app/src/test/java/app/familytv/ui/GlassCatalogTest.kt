package app.familytv.ui

import app.familytv.data.ChannelEntity
import app.familytv.data.SearchText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassCatalogTest {
    private fun provider(name: String) = Provider.entries.filter { it.matches(name) }

    @Test
    fun providersMatchTheirCategories() {
        assertEquals(listOf(Provider.Netflix), provider("NETFLIX MOVIES"))
        assertEquals(listOf(Provider.Paramount), provider("PARAMOUNT PICTURES"))
        assertEquals(listOf(Provider.Paramount), provider("PARAMOUNT+ SERIES"))
        assertEquals(listOf(Provider.Prime), provider("AMAZON PRIME MOVIES"))
        assertEquals(listOf(Provider.AppleTv), provider("APPLE+ SERIES"))
        assertEquals(listOf(Provider.Sky), provider("SKY CINEMA"))
        assertEquals(listOf(Provider.Nickelodeon), provider("NICK JR"))
        assertEquals(emptyList<Provider>(), provider("EN - ACTION"))
        // A language's own provider list stays with the language.
        assertEquals(emptyList<Provider>(), provider("FR - NETFLIX FILMS"))
        // Whole words only: "SKYFALL" is a film, not Sky.
        assertEquals(emptyList<Provider>(), provider("SKYFALL COLLECTION"))
    }

    @Test
    fun languageGroupsReadTheNameStart() {
        assertTrue(LanguageGroup.English.matches("EN - ACTION"))
        assertTrue(LanguageGroup.English.matches("ENGLISH SERIES"))
        assertTrue(LanguageGroup.Hindi.matches("IN - BOLLYWOOD"))
        assertTrue(LanguageGroup.Hindi.matches("INDIA MOVIES"))
        assertTrue(LanguageGroup.French.matches("FR - FILMS"))
        assertTrue(LanguageGroup.Bengali.matches("BN - NATOK"))
        assertTrue(LanguageGroup.Bengali.matches("BD - MOVIES"))
        assertTrue(LanguageGroup.Bengali.matches("BANGLADESH DRAMA"))
        assertTrue(LanguageGroup.Japanese.matches("JP - ANIME"))
        assertFalse(LanguageGroup.English.matches("NETFLIX ENGLISH"))
        assertFalse(LanguageGroup.Hindi.matches("INDEPENDENT FILMS"))
        // Only these five, in this order: the rest stay under "Show all categories".
        assertEquals(listOf("English", "French", "Bengali", "Hindi", "Japanese"), LanguageGroup.entries.map { it.label })
    }

    @Test
    fun liveGenres() {
        assertEquals(LiveGenre.News, LiveGenre.of("UK| NEWS ᴴᴰ"))
        assertEquals(LiveGenre.Sports, LiveGenre.of("UK| SPORT ᴴᴰ"))
        assertEquals(LiveGenre.Religious, LiveGenre.of("AR| QURAN 4K"))
        assertEquals(LiveGenre.Kids, LiveGenre.of("CA| KIDS"))
        assertEquals(LiveGenre.Entertainment, LiveGenre.of("CA| CANADA HD"))
        assertEquals(LiveGenre.Entertainment, LiveGenre.of("UK| GENERAL ᴴᴰ"))
        assertEquals(LiveGenre.Relax, LiveGenre.of("4K| RELAX ᵁᴴᴰ ³⁸⁴⁰ᴾ ☼"))
        assertEquals(LiveGenre.Relax, LiveGenre.of("RX| RELAX 4K ☼"))
        // A 24/7 loop list with no genre word is entertainment; a bare quality list still says nothing.
        assertEquals(LiveGenre.Entertainment, LiveGenre.of("4K| 24/7 ᵁᴴᴰ ³⁸⁴⁰ᴾ"))
        assertEquals(LiveGenre.Entertainment, LiveGenre.of("EXYU| BALKAN SKY 24/7 ᴿᴬᵂ"))
        assertEquals(LiveGenre.Other, LiveGenre.of("4K| ᵁᴴᴰ ³⁸⁴⁰ᴾ"))
        assertEquals(LiveGenre.Sports, LiveGenre.of("TS| TENNIS LIVE"))
        assertEquals(LiveGenre.Music, LiveGenre.of("MC| RADIO LIVE"))
        assertEquals(LiveGenre.Adult, LiveGenre.of("FOR ADULTS", adult = true))
    }

    @Test
    fun liveCountries() {
        assertEquals("Canada", liveCountry("CA| NEWS EN"))
        assertEquals("UK", liveCountry("UK| SPORT ᴴᴰ"))
        assertEquals("Ukraine", liveCountry("UK| UKRAINE"))
        assertEquals("China", liveCountry("CH| CHINA"))
        assertEquals("Switzerland", liveCountry("CH| SWISS"))
        assertEquals("Pakistan", liveCountry("ASIA| PAKISTAN"))
        assertEquals("India", liveCountry("ASIA| HINDI"))
        assertEquals("Bangladesh", liveCountry("ASIA| BENGALI"))
        assertEquals("Bangladesh", liveCountry("ASIA| 24/7 BANGAL/BANGAL"))
        assertEquals("Balkans", liveCountry("EXYU| 24/7 ᴿᴬᵂ"))
        assertNull(liveCountry("HR| HORSE RACING"))
        assertNull(liveCountry("4K| RELAX"))
        assertEquals("Bangladesh", liveCountry("BD| BANGLA"))
        // An unknown code keeps its own row; quality, sports and language prefixes don't.
        assertEquals("XY", liveCountry("XY| LOCAL"))
        assertNull(liveCountry("VIP| EVENTS"))
        assertNull(liveCountry("NBA| LEAGUE PASS"))
        assertNull(liveCountry("EN| NEWS"))
        assertNull(liveCountry("RX| RELAX 4K"))
        assertNull(liveCountry("TS| TENNIS LIVE"))
        assertNull(liveCountry("WT| WORLD CRICKET"))
        assertNull(liveCountry("MC| RADIO LIVE"))
    }

    @Test
    fun leadingCountriesComeFirstThenByCount() {
        val order = orderCountries(mapOf("Germany" to 40, OTHER_COUNTRY to 90, "UK" to 10, "Canada" to 5, "Arabic" to 70))
        assertEquals(listOf("Canada", "UK", "Arabic", "Germany", OTHER_COUNTRY), order)
    }

    @Test
    fun countriesLeadWithTheHouseholdsThenAToZ() {
        val counts = listOf("Germany", "Philippines", "Japan", "Arabic", "Pakistan", "India", "Bangladesh", "UK", "USA", "Canada", "Iran", OTHER_COUNTRY)
            .withIndex().associate { (i, c) -> c to 100 - i }
        assertEquals(
            listOf("Canada", "USA", "UK", "Bangladesh", "India", "Japan", "Pakistan", "Philippines", "Arabic", "Germany", "Iran", OTHER_COUNTRY),
            orderCountries(counts),
        )
    }

    @Test
    fun searchMatchesWordStarts() {
        assertTrue(SearchText.matches("Star Wars: A New Hope", "star wa"))
        assertTrue(SearchText.matches("Pokémon: The Movie", "pokemon"))
        assertFalse(SearchText.matches("Mustard", "star"))
        assertTrue(SearchText.matches("Anything", " "))
    }

    @Test
    fun newsChannelsAreKnownByTheirOwnName() {
        listOf("CA| CBC NEWS NETWORK HD", "CP24", "CP 24 Toronto", "CPAC", "BNN Bloomberg", "CA| CTV NEWS CHANNEL", "RDI").forEach { assertTrue(it, isNewsChannel(it)) }
        listOf("HGTV", "CTV Comedy", "Global Toronto", "CBC Toronto HD", "Newfoundland Life").forEach { assertFalse(it, isNewsChannel(it)) }
    }

    private fun ch(num: Int, name: String) = ChannelEntity("s", "$num", name, num, null, "c", null, null, 0, 0)

    @Test
    fun allChannelsSortByNumberThenName() {
        val line = listOf(ch(310, "FOOD NETWORK"), ch(274, "GLOBAL CALGARY"), ch(274, "CITY TV CALGARY"), ch(192, "TSN 1"))
        assertEquals(
            listOf("TSN 1", "CITY TV CALGARY", "GLOBAL CALGARY", "FOOD NETWORK"),
            numberWithPrimePairs(line).map { it.name },
        )
    }

    /** Each real Prime channel lands directly after its live channel, even from far down the numbering. */
    @Test
    fun primesFollowTheirLiveChannels() {
        val line = listOf(
            ch(192, "PRIME: GLOBAL CALGARY RAW"), ch(193, "PRIME: CITYTV CALGARY RAW"),
            ch(194, "PRIME: CITYTV MONTREAL RAW"), ch(196, "PRIME: FOOD NETWORK RAW"),
            ch(197, "PRIME: DISCOVERY CHANNEL RAW"), ch(198, "PRIME: AMC CANADA RAW"),
            ch(200, "PRIME: GLOBAL NEWS TORONTO RAW"),
            ch(274, "GLOBAL CALGARY"), ch(275, "CITY TV CALGARY"), ch(276, "CITYTV MONTREAL"),
            ch(277, "CITY TV MONTREAL"), ch(310, "FOOD NETWORK"), ch(311, "DISCOVERY CANADA"),
            ch(312, "AMC"), ch(616, "GLOBAL NEWS TORONTO"), ch(620, "GLOBAL TORONTO"),
        )
        assertEquals(
            listOf(
                "GLOBAL CALGARY", "PRIME: GLOBAL CALGARY RAW",
                "CITY TV CALGARY", "PRIME: CITYTV CALGARY RAW",
                "CITYTV MONTREAL", "PRIME: CITYTV MONTREAL RAW",
                "CITY TV MONTREAL",
                "FOOD NETWORK", "PRIME: FOOD NETWORK RAW",
                "DISCOVERY CANADA", "PRIME: DISCOVERY CHANNEL RAW",
                "AMC", "PRIME: AMC CANADA RAW",
                "GLOBAL NEWS TORONTO", "PRIME: GLOBAL NEWS TORONTO RAW",
                "GLOBAL TORONTO",
            ),
            numberWithPrimePairs(line).map { it.name },
        )
    }

    /** A Prime with no live match keeps its own number spot; several Prime matches keep their number order. */
    @Test
    fun unmatchedPrimesKeepTheirSpotAndManyMatchesKeepNumberOrder() {
        val line = listOf(
            ch(100, "PRIME: OMNI TELEVISION RAW"), ch(150, "TSN 1"),
            ch(200, "PRIME: CITYTV MONTREAL RAW"), ch(201, "PRIME: CITY TV MONTREAL RAW"),
            ch(243, "PRIME: LIFETIME (CANADA) RAW"), ch(400, "CITYTV MONTREAL"),
        )
        assertEquals(
            listOf(
                "PRIME: OMNI TELEVISION RAW", "TSN 1", "PRIME: LIFETIME (CANADA) RAW",
                "CITYTV MONTREAL", "PRIME: CITYTV MONTREAL RAW", "PRIME: CITY TV MONTREAL RAW",
            ),
            numberWithPrimePairs(line).map { it.name },
        )
    }

    @Test
    fun primePairingIgnoresCountryPrefixes() {
        val line = listOf(
            ch(100, "CA| PRIME: GLOBAL CALGARY RAW"), ch(150, "US| GLOBAL CALGARY"),
            ch(200, "CA| PRIME: GLOBAL CALGARY HD"),
        )
        assertEquals(
            listOf("US| GLOBAL CALGARY", "CA| PRIME: GLOBAL CALGARY RAW", "CA| PRIME: GLOBAL CALGARY HD"),
            numberWithPrimePairs(line).map { it.name },
        )
    }
}
