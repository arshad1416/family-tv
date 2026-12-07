package app.familytv.ui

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
    fun leadingCountriesComeFirstThenAlphabetically() {
        val order = orderCountries(
            mapOf(
                OTHER_COUNTRY to 90, "Iran" to 1, "Germany" to 40, "Japan" to 2, "Bangladesh" to 3,
                "USA" to 4, "Canada" to 5, "Philippines" to 6, "UK" to 10, "India" to 7,
                "Pakistan" to 8, "Arabic" to 70,
            ),
        )
        assertEquals(
            listOf(
                "Canada", "USA", "UK", "Bangladesh", "India", "Japan", "Pakistan", "Philippines",
                "Arabic", "Germany", "Iran", OTHER_COUNTRY,
            ),
            order,
        )
    }

    @Test
    fun otherCountriesSortCaseInsensitively() {
        assertEquals(listOf("albania", "Brazil"), orderCountries(mapOf("albania" to 1, "Brazil" to 2)))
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
}
