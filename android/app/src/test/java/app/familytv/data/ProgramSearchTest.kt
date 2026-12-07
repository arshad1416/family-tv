package app.familytv.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val HOUR = 3_600_000L
private val NOW = 1_800_000_000_000L

private fun prog(epg: String, title: String, startH: Long, sub: String? = null, hours: Long = 1) =
    ProgrammeEntity(epgId = epg, start = NOW + startH * HOUR, stop = NOW + (startH + hours) * HOUR, title = title, description = null, subTitle = sub)

/** What's on search: ranking and channel mapping as pure rules, then the whole thing through a real (in-memory) guide. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ProgramSearchTest {
    private lateinit var db: AppDb
    private val dao get() = db.catalog()

    private fun channel(id: String, name: String, num: Int, epg: String?, cat: String = "c") = ChannelEntity("s", id, name, num, null, cat, epg, null, 0, 0)

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Application>(), AppDb::class.java).allowMainThreadQueries().build()
    }

    @After
    fun close() = db.close()

    @Test
    fun titleMatchesComeBeforeEpisodeTitlesThenTheSoonestStart() {
        val rows = listOf(
            prog("a", "Hockey Night in Canada", 5),
            prog("a", "Sportsnet Central", 1, sub = "Hockey recap"),
            prog("b", "Hockey Night in Canada", 2),
            prog("a", "Hockey", 9),
            prog("a", "Cooking Show", 0),
        )
        val ranked = ProgramSearch.rank(rows, "hockey")
        // The exact title first, then titles that start with it by start time, then the episode-title match.
        assertEquals(listOf("Hockey", "Hockey Night in Canada", "Hockey Night in Canada", "Sportsnet Central"), ranked.map { it.title })
        assertEquals(listOf(9L, 2L, 5L, 1L), ranked.map { (it.start - NOW) / HOUR })
    }

    @Test
    fun matchingIgnoresCaseAccentsAndKeepsJoinedSpellings() {
        val rows = listOf(prog("a", "Pokémon: Indigo League", 1), prog("a", "Spider-Man", 2), prog("a", "Law & Order", 3), prog("a", "Pokerface", 4))
        assertEquals(listOf("Pokémon: Indigo League"), ProgramSearch.rank(rows, "POKEMON").map { it.title })
        assertEquals(listOf("Spider-Man"), ProgramSearch.rank(rows, "spiderman").map { it.title })
        assertEquals(listOf("Law & Order"), ProgramSearch.rank(rows, "law and order").map { it.title })
        // Every word must start a word: "law" alone is fine, "aw" is not.
        assertTrue(ProgramSearch.rank(rows, "aw").isEmpty())
    }

    @Test
    fun aQueryWithNoWordsSearchesNothing() {
        assertNull(ProgramSearch.query("  -- ", NOW, NOW + HOUR))
    }

    @Test
    fun aProgrammeShownOnNoVisibleChannelIsDroppedAndAnAiringIsListedOncePerGuideId() {
        val a = channel("1", "CBC", 1, "a")
        val hd = channel("2", "CBC HD", 2, "a")
        val ranked = listOf(prog("a", "News", 1), prog("a", "News", 1), prog("zz", "News", 1), prog("a", "News", 2))
        val hits = ProgramSearch.attach(ranked, mapOf("a" to listOf(a, hd)))
        assertEquals(listOf(1L, 2L), hits.map { (it.programme.start - NOW) / HOUR })
        assertEquals(listOf(a, a), hits.map { it.channel })
        assertEquals(1, ProgramSearch.attach(ranked, mapOf("a" to listOf(a)), limit = 1).size)
    }

    @Test
    fun theDayIsTodayTomorrowOrTheWeekday() {
        val zone = ZoneId.of("America/Toronto")
        val now = java.time.ZonedDateTime.of(2026, 12, 7, 20, 0, 0, 0, zone).toInstant().toEpochMilli()
        fun at(day: Int, hour: Int) = java.time.ZonedDateTime.of(2026, 12, day, hour, 30, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals("Today", ProgramSearch.dayWord(at(7, 23), now, zone))
        assertEquals("Tomorrow", ProgramSearch.dayWord(at(8, 1), now, zone))
        // Late tonight past midnight is tomorrow by the viewer's clock, not 24 hours on.
        assertEquals("Tomorrow", ProgramSearch.dayWord(at(8, 23), now, zone))
        // 11 December 2026 is a Friday.
        assertEquals(java.time.DayOfWeek.FRIDAY, java.time.LocalDate.of(2026, 12, 11).dayOfWeek)
        assertTrue(ProgramSearch.dayWord(at(11, 9), now, zone).let { it !in listOf("Today", "Tomorrow") })
    }

    @Test
    fun searchFindsLiveAndLaterAiringsOnVisibleUnhiddenChannelsOnly() = runBlocking {
        dao.upsertChannels(
            listOf(
                channel("1", "CBC", 1, "cbc"), channel("2", "TSN", 2, "tsn"), channel("3", "Adult", 3, "adult", cat = "xxx"), channel("4", "Sportsnet", 4, "sn"),
            ),
        )
        dao.insertProgrammes(
            listOf(
                prog("cbc", "Hockey Night in Canada", -1, hours = 3), // on now
                prog("tsn", "Hockey Today", 30), // a day and a half ahead: inside the week
                prog("adult", "Hockey After Dark", 2),
                prog("sn", "Hockey Central", 3),
                prog("cbc", "Hockey Night in Canada", 24 * 9), // past the 7 days
                prog("cbc", "Old Hockey", -5), // ended
            ),
        )
        val hits = dao.searchProgrammes("hockey", NOW, setOf("s" to "c")) { it.streamId == "4" }
        assertEquals(listOf("Hockey Night in Canada", "Hockey Today"), hits.map { it.programme.title })
        assertTrue(hits[0].live(NOW))
        assertTrue(!hits[1].live(NOW))
        assertEquals("CBC", hits[0].channel.name)
    }

    @Test
    fun searchFindsAccentedTitlesWithAPlainQuery() = runBlocking {
        dao.upsertChannels(listOf(channel("1", "Teletoon", 1, "tt")))
        dao.insertProgrammes(listOf(prog("tt", "Pokémon", 1), prog("tt", "Spider-Man", 2), prog("tt", "Pickles", 3)))
        val visible = setOf("s" to "c")
        assertEquals(listOf("Pokémon"), dao.searchProgrammes("pokemon", NOW, visible) { false }.map { it.programme.title })
        assertEquals(listOf("Spider-Man"), dao.searchProgrammes("spiderman", NOW, visible) { false }.map { it.programme.title })
    }
}
