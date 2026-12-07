package app.familytv.fuzz

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.familytv.data.AppDb
import app.familytv.data.ChannelEntity
import app.familytv.data.ProgrammeEntity
import app.familytv.data.ProgrammeSearch
import app.familytv.data.SearchText
import app.familytv.data.searchChannels
import app.familytv.data.searchProgrammes
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Random

/** Hostile and random search text (seeded): matching and ranking never throw, ranking is stable, and SQL only ever sees bound values. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SearchFuzzTest {
    private val now = 1_800_000_000_000L
    private val hour = 3_600_000L
    private val hostile = listOf(
        "", " ", "%", "_", "%%%", "___", "100%", "a_b", "'", "''", "\"", "\\", "'; DROP TABLE programmes; --", "\" OR 1=1 --", "a%b_c", "\u0000", "😀", "\uD83D",
        "الأخبار", "‮evil", "café", "café", "İstanbul", "ǅ", "ß", "Ⅷ", "ｆｕｌｌ", "tab\tnew\nline", "&", "&amp;", "&&&", "and", "AND and And",
        "the", "a", "up", "x".repeat(5000), "word ".repeat(2000), "% ".repeat(3000), "é".repeat(1000),
    )

    private fun randomText(r: Random): String {
        val pool = "abcdefghijklmnopqrstuvwxyz0123456789 %_'\"&-.:!?éüñıİ😀اא\t\n\\"
        return buildString { repeat(r.nextInt(40)) { append(pool[r.nextInt(pool.length)]) } }
    }

    private fun prog(epg: String, title: String, startH: Long, sub: String? = null) =
        ProgrammeEntity(epgId = epg, start = now + startH * hour, stop = now + (startH + 1) * hour, title = title, description = null, subTitle = sub)

    @Test fun matchingNeverThrowsOnAnyText() {
        val r = Random(7)
        val texts = hostile + (1..400).map { randomText(r) }
        for (name in texts) for (q in listOf(name, "%", "x y", name.take(3))) {
            SearchText.words(q)
            SearchText.rank(SearchText.index(name), q)
            SearchText.matches(name, q)
            ProgrammeSearch.query(q, now, now + hour)
        }
    }

    @Test fun theSqlHasOnePlaceholderPerBoundValue() {
        val r = Random(11)
        for (q in hostile + (1..300).map { randomText(r) }) {
            val query = ProgrammeSearch.query(q, now, now + hour) ?: continue
            assertEquals("'$q'", query.sql.count { it == '?' }, query.argCount)
        }
    }

    @Test fun wordsAreStableWhenWrittenOutAndReadAgain() {
        val r = Random(13)
        for (q in hostile + (1..400).map { randomText(r) }) {
            val words = SearchText.words(q)
            assertEquals("'$q'", words, SearchText.words(words.joinToString(" ")))
            assertTrue(words.none { it.isEmpty() })
        }
    }

    @Test fun aTitleAlwaysMatchesItsOwnWordsAndTheirStarts() {
        val r = Random(17)
        val vocab = listOf("hockey", "night", "canada", "pokémon", "spider-man", "law & order", "the news", "café", "u2", "42", "star wars")
        repeat(300) {
            val title = (1..1 + r.nextInt(4)).joinToString(" ") { vocab[r.nextInt(vocab.size)] }
            val words = SearchText.words(title)
            if (words.isEmpty()) return@repeat
            val index = SearchText.index(title)
            assertNotNull("'$title' misses itself", SearchText.rank(index, title))
            val q = words.take(1 + r.nextInt(words.size)).joinToString(" ") { it.take(1 + r.nextInt(it.length)) }
            assertNotNull("'$title' misses '$q'", SearchText.rank(index, q))
        }
    }

    @Test fun rankingKeepsTheSameRowsAndOrdersThemByTierThenStart() {
        val r = Random(19)
        val titles = listOf("Hockey", "Hockey Night in Canada", "Night Hockey", "Hockey: Recap", "Cooking", "Pokémon", "Up", "Up in the Air", "Uppity", "100% Wolf", "A_B")
        repeat(100) {
            val rows = (1..30).map { prog("e${r.nextInt(3)}", titles[r.nextInt(titles.size)], r.nextInt(48).toLong(), if (r.nextInt(4) == 0) titles[r.nextInt(titles.size)] else null) }
            val q = listOf("hockey", "up", "pokemon", "100", "a_b", "%")[r.nextInt(6)]
            val ranked = ProgrammeSearch.rank(rows, q)
            assertEquals(ranked, ProgrammeSearch.rank(rows, q))
            assertTrue(ranked.all { it in rows })
            assertEquals(rows.filter { SearchText.rank(SearchText.index(it.title), q) != null || it.subTitle?.let { s -> SearchText.rank(SearchText.index(s), q) } != null }.toSet(), ranked.toSet())
            // The shuffled input ranks the same rows with the same starts in the same order: only exact ties may swap.
            val shuffled = ProgrammeSearch.rank(rows.shuffled(Random(it.toLong())), q)
            assertEquals(ranked.toSet(), shuffled.toSet())
            assertEquals(ranked.map { p -> p.start }, shuffled.map { p -> p.start })
        }
    }

    private lateinit var db: AppDb

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Application>(), AppDb::class.java).allowMainThreadQueries().build()
    }

    @After fun close() = db.close()

    @Test fun hostileQueriesRunAgainstARealGuideWithoutErrorsAndWildcardsMatchNothingExtra() = runBlocking {
        val dao = db.catalog()
        dao.upsertChannels(listOf(ChannelEntity("s", "1", "100% News_Now", 1, null, "c", "e1", null, 0, 0), ChannelEntity("s", "2", "Teletoon", 2, null, "c", "e2", null, 0, 0)))
        dao.insertProgrammes(listOf(prog("e1", "100% Wolf", 1), prog("e1", "O'Brien's \"Show\"", 2), prog("e2", "Plain Show", 3), prog("e2", "Pokémon", 4)))
        val visible = setOf("s" to "c")
        for (q in hostile.filter { it.length < 200 }) {
            dao.searchProgrammes(q, now, visible) { false }
            dao.searchChannels(q, 20)
        }
        // A typed % or _ is not a wildcard: "%" finds nothing, "100" finds the 100% title only.
        assertTrue(dao.searchProgrammes("%", now, visible) { false }.isEmpty())
        assertEquals(listOf("100% Wolf"), dao.searchProgrammes("100", now, visible) { false }.map { it.programme.title })
        assertEquals(listOf("O'Brien's \"Show\""), dao.searchProgrammes("brien", now, visible) { false }.map { it.programme.title })
        assertNull(ProgrammeSearch.query("%%", now, now + hour))
    }
}
