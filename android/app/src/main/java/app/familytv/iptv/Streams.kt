package app.familytv.iptv

import app.familytv.data.AppDb
import app.familytv.data.ChannelEntity
import app.familytv.data.MovieEntity
import app.familytv.portal.Profile

/** Builds playable URLs from catalog rows plus the profile's credentials (kept out of the DB). */
class Streams(private val db: AppDb, private val profile: Profile) {
    private suspend fun xtream(sourceId: String): Triple<String, String, String>? {
        val s = profile.sources.firstOrNull { it.id == sourceId && it.type == "xtream" } ?: return null
        val server = ServerSwitch.server(s, db.catalog().source(sourceId)?.activeServer) ?: return null
        return Triple(server, s.username.orEmpty(), s.password.orEmpty())
    }

    suspend fun live(ch: ChannelEntity, ext: String = "ts"): String? =
        ch.url ?: xtream(ch.sourceId)?.let { (srv, u, p) -> XtreamUrls.live(srv, u, p, ch.streamId, ext) }

    /**
     * The replay of [ch] from [start] to [stop], or null when the channel keeps none or the
     * playlist gave no way to ask for one. Xtream panels are asked in their own time zone, which
     * is looked up once per source and remembered.
     */
    suspend fun replay(ch: ChannelEntity, start: Long, stop: Long, catalog: Catalog, now: Long = System.currentTimeMillis()): String? {
        if (ch.catchupDays <= 0) return null
        ch.url?.let { return CatchUp.m3u(it, ch.catchup, start, stop, now) }
        val (srv, u, p) = xtream(ch.sourceId) ?: return null
        val tz = zones[ch.sourceId] ?: runCatching {
            val s = profile.sources.first { it.id == ch.sourceId }
            catalog.activeServer(s).second.serverTimezone.orEmpty()
        }.getOrDefault("").also { zones[ch.sourceId] = it }
        return CatchUp.xtream(srv, u, p, ch.streamId, start, CatchUp.minutes(start, stop), tz)
    }

    suspend fun movie(m: MovieEntity): String? =
        m.url ?: xtream(m.sourceId)?.let { (srv, u, p) -> XtreamUrls.movie(srv, u, p, m.streamId, m.ext) }

    suspend fun episode(sourceId: String, e: XtreamParser.Episode): String? =
        xtream(sourceId)?.let { (srv, u, p) -> XtreamUrls.episode(srv, u, p, e.id, e.ext) }

    private companion object {
        /** Each Xtream source's server time zone ("" when it does not say), asked once a run. */
        val zones = java.util.concurrent.ConcurrentHashMap<String, String>()
    }
}
