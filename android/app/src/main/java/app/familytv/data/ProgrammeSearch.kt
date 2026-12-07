package app.familytv.data

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A guide programme that matched a search, and the channel the viewer can watch it on. */
data class ProgrammeHit(val programme: ProgrammeEntity, val channel: ChannelEntity) {
    fun live(now: Long) = programme.start <= now && programme.stop > now
}

/**
 * Searching what's on TV: the guide's programmes from now to a week ahead whose title (or episode
 * title) has every word typed starting a word, with [SearchText]'s matching (case, accents, "&" and
 * "and", joined spellings). SQL only narrows the programmes cheaply ([query], a loose superset);
 * [rank] then applies the exact rule and the order: title matches before episode-title matches,
 * better matches first ([SearchText.rank]), then the soonest start.
 */
object ProgramSearch {
    const val DAYS = 7
    const val LIMIT = 50
    /** How many loosely matching programmes SQL hands to [rank]: a guide holds many airings of one show. */
    private const val CANDIDATES = 800
    private const val ACCENTED = "aeiou"

    /** [word] as a LIKE pattern that also matches its accented spellings: each vowel stands for any one character. */
    internal fun pattern(word: String) = "%" + word.map { if (it in ACCENTED) '_' else it }.joinToString("") + "%"

    /** The programmes airing between [from] and [until] that loosely match [q], soonest first; null when [q] has no words. */
    internal fun query(q: String, from: Long, until: Long): SupportSQLiteQuery? {
        // "and" stands for "&" in a title, which SQL can't match, so [rank] alone decides on it.
        val words = SearchText.words(q).take(8).filter { it != "and" }.ifEmpty { if (SearchText.words(q).isEmpty()) return null else emptyList() }
        val title = "REPLACE(REPLACE(REPLACE(title, '-', ''), '''', ''), '.', '')"
        val where = words.joinToString("") { " AND ($title LIKE ? OR COALESCE(subTitle, '') LIKE ?)" }
        val args = buildList<Any> {
            add(from); add(until)
            words.forEach { val p = pattern(it); add(p); add(p) }
            add(CANDIDATES)
        }
        return SimpleSQLiteQuery("SELECT * FROM programmes WHERE stop > ? AND start < ?$where ORDER BY start LIMIT ?", args.toTypedArray())
    }

    /** [rows] that really match [q], best first: title before episode title, then match rank, then soonest start. */
    fun rank(rows: List<ProgrammeEntity>, q: String): List<ProgrammeEntity> =
        rows.mapNotNull { p ->
            val byTitle = SearchText.rank(SearchText.index(p.title), q)
            when {
                byTitle != null -> Ranked(p, 0, byTitle)
                else -> p.subTitle?.takeIf { it.isNotBlank() }?.let { SearchText.rank(SearchText.index(it), q) }?.let { Ranked(p, 1, it) }
            }
        }.sortedWith(compareBy({ it.source }, { it.tier }, { it.programme.start })).map { it.programme }

    private class Ranked(val programme: ProgrammeEntity, val source: Int, val tier: Int)

    /**
     * Pairs ranked programmes with the first channel of [channelsByEpg] that shows each (programmes
     * of a guide no visible channel shows are dropped), at most [limit], one airing of a show per channel.
     */
    fun attach(ranked: List<ProgrammeEntity>, channelsByEpg: Map<String, List<ChannelEntity>>, limit: Int = LIMIT): List<ProgrammeHit> {
        val seen = HashSet<String>()
        val hits = ArrayList<ProgrammeHit>()
        for (p in ranked) {
            val ch = channelsByEpg[p.epgId]?.firstOrNull() ?: continue
            if (!seen.add("${p.epgId}\u0000${p.start}")) continue
            hits += ProgrammeHit(p, ch)
            if (hits.size >= limit) break
        }
        return hits
    }

    /** "Today", "Tomorrow" or the weekday ("Fri") of [start], as the viewer's clock counts days. */
    fun dayWord(start: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val day = Instant.ofEpochMilli(start).atZone(zone).toLocalDate()
        val today: LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return when (day) {
            today -> "Today"
            today.plusDays(1) -> "Tomorrow"
            else -> day.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault())
        }
    }
}

/**
 * What's on that matches [q] (up to [ProgramSearch.LIMIT]), on channels in [visible] categories (by
 * source and category id) that [hidden] doesn't hide. The caller's list of visible categories is what keeps
 * a kids viewer, the parental lock and adult categories out.
 */
suspend fun CatalogDao.searchProgrammes(q: String, now: Long, visible: Set<Pair<String, String>>, hidden: (ChannelEntity) -> Boolean): List<ProgrammeHit> {
    val query = ProgramSearch.query(q, now, now + ProgramSearch.DAYS * 86_400_000L) ?: return emptyList()
    // A little more than the limit survives the channel filter ("on a channel I can't see" is common).
    val ranked = ProgramSearch.rank(rawProgrammes(query), q).take(ProgramSearch.LIMIT * 6)
    val byEpg = ranked.map { it.epgId }.distinct().chunked(500).flatMap { channelsByEpg(it) }
        .filter { (it.sourceId to it.categoryId) in visible && !hidden(it) }
        .groupBy { it.epgId.orEmpty() }
    return ProgramSearch.attach(ranked, byEpg)
}
