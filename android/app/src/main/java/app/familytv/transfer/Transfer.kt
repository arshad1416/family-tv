package app.familytv.transfer

import app.familytv.FamilyTvApp
import app.familytv.data.Kind
import app.familytv.iptv.ServerSwitch
import app.familytv.portal.Profile
import app.familytv.user.ChannelSetup
import app.familytv.user.FavouriteEntity
import app.familytv.user.GlassPrefs
import app.familytv.user.Pending
import app.familytv.user.ProgressEntity
import app.familytv.user.ProgressKey
import app.familytv.user.Reminder
import app.familytv.user.SaverSource
import app.familytv.user.Viewer
import app.familytv.user.Viewers
import com.google.gson.Gson
import com.google.gson.JsonElement
import java.util.UUID

/**
 * The one-button move from the Rust app (Arshad, Oct 28): the Rust app on a paired TV gets a one-time code from
 * the portal and opens this app with it in [EXTRA]. Not yet paired, this app claims the code, takes over that TV's
 * device row (same name, profile and lock; the Rust app's token stops working) and goes straight to the home with
 * the Rust app's favourites, viewers, screensaver and server choices ([Local]). Already paired (the common case:
 * both apps set up on the TV), it hands the code to the portal with its own token instead: the Rust app's row goes,
 * and its favourites and viewers are merged in without touching this app's own. Codes and tokens are never logged.
 */
object Transfer {
    const val EXTRA = "app.familytv.TRANSFER_CODE"
    private val CODE = Regex("^[a-f0-9]{32}$")
    @Volatile private var code: String? = null
    /** Settings that came with the code, kept until the profile is known. */
    @Volatile var claimed: Claimed? = null

    /** [local] from the Rust app; [paired] when this app was already set up, so only favourites and viewers merge in. */
    class Claimed(val local: Local, val paired: Boolean)

    /** A code from the intent that opened the app; false when there is none or it isn't one. */
    @Synchronized fun offer(raw: String?): Boolean {
        code = raw?.trim()?.lowercase()?.takeIf(CODE::matches) ?: return false
        return true
    }

    /** The code waiting to be claimed, once. */
    @Synchronized fun take(): String? = code.also { code = null }

    /** The Rust app's settings as it sent them, or null when they don't read as [Local]. */
    fun parse(json: JsonElement?): Local? = json?.takeIf { it.isJsonObject }?.let { runCatching { Gson().fromJson(it, Local::class.java) }.getOrNull() }

    /**
     * Brings the Rust app's settings onto this TV for [profile], adding only what this TV doesn't have yet. A TV that
     * was already [Claimed.paired] keeps its own screensaver and servers.
     */
    suspend fun apply(app: FamilyTvApp, claimed: Claimed, profile: Profile) {
        val local = claimed.local
        val dao = app.userDb.user()
        val fresh = local.favourites.orEmpty().mapNotNull { it.entity() }.filter { dao.favourite(it.kind, it.sourceId, it.itemId) == null }
        if (fresh.isNotEmpty()) dao.upsertFavourites(fresh)
        val viewerIds = app.viewers.restore(
            local.viewers.orEmpty().mapNotNull { v ->
                val name = v.name?.trim()?.take(Viewers.MAX_NAME)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                Viewer(v.id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(), name, v.kids) to v.favourites.orEmpty().mapNotNull { it.entity() }
            },
            local.currentViewer,
        )
        applyProgress(app, local.progress.orEmpty())
        local.channelLists.orEmpty().forEach { (viewer, setup) ->
            val into = if (viewer == TV_SETUP) null else viewerIds[viewer] ?: return@forEach
            app.channelLists.merge(into, setup)
        }
        local.reminders.orEmpty().filter { it.sourceId.isNotBlank() && it.streamId.isNotBlank() && it.start > 0 }
            .forEach { r -> app.reminders.add(r.copy(viewer = if (r.viewer.isEmpty()) "" else viewerIds[r.viewer].orEmpty(), title = r.title.take(200), channel = r.channel.take(100))) }
        if (claimed.paired) return
        local.screensaver?.let { s ->
            s.minutes?.takeIf { it in GlassPrefs.SAVER_CHOICES }?.let(app.glassPrefs::setSaverMinutes)
            SaverSource.entries.firstOrNull { it != SaverSource.PHOTOS && it.name.equals(s.source, ignoreCase = true) }?.let(app.glassPrefs::setSaverSource)
        }
        local.servers?.let { ServerSwitch.restore(profile, it) }
    }

    /** Resume points and watched marks that [incoming] has newer than this TV's own, newest first, [MAX_PROGRESS] at most. */
    private suspend fun applyProgress(app: FamilyTvApp, incoming: List<Progress>) {
        if (incoming.isEmpty()) return
        val dao = app.userDb.user()
        val rows = incoming.mapNotNull { it.entity() }.sortedByDescending { it.updatedAt }.take(MAX_PROGRESS)
        val have = rows.chunked(500).flatMap { dao.progressFor(it.map(ProgressEntity::key)) }.associateBy { it.key }
        val fresh = rows.filter { r -> (have[r.key]?.updatedAt ?: -1) < r.updatedAt }
        if (fresh.isNotEmpty()) dao.upsertProgressRows(fresh)
    }

    /** What the Rust app hands over (parity checklist, "Spec: One-button move from Rust"). Every field is optional. */
    data class Local(
        val v: Int = 0,
        val favourites: List<Favourite>? = null,
        val viewers: List<RustViewer>? = null,
        val currentViewer: String? = null,
        val screensaver: Screensaver? = null,
        /** Per source id, the place in its server list of the server the TV switched to. */
        val servers: Map<String, Int>? = null,
        /** From Family TV+: where each movie and episode stopped, and what was watched. */
        val progress: List<Progress>? = null,
        /** From Family TV+: each viewer's hidden channels and groups, by their id here ([TV_SETUP] for the TV's own). */
        val channelLists: Map<String, ChannelSetup>? = null,
        /** From Family TV+: programme reminders still ahead. */
        val reminders: List<Reminder>? = null,
    )

    data class Progress(
        val kind: String? = null, val sourceId: String? = null, val itemId: String? = null,
        val season: Int = 0, val episode: Int = 0, val positionMs: Long = 0, val durationMs: Long = 0,
        val percent: Float = 0f, val watched: Boolean = false, val updatedAt: Long = 0, val pendingHistory: Boolean = false,
    ) {
        fun entity(): ProgressEntity? {
            val source = sourceId?.takeIf { it.isNotBlank() } ?: return null
            val item = itemId?.takeIf { it.isNotBlank() } ?: return null
            val k = kind ?: return null
            val key = when (k) {
                ProgressKey.MOVIE -> ProgressKey.movie(source, item)
                ProgressKey.EPISODE -> ProgressKey.episode(source, item, season.coerceAtLeast(0), episode.coerceAtLeast(0))
                else -> return null
            }
            return ProgressEntity(
                key, k, source, item, season.coerceAtLeast(0), episode.coerceAtLeast(0), positionMs.coerceAtLeast(0), durationMs.coerceAtLeast(0),
                percent.takeIf { it in 0f..100f } ?: 0f, watched, updatedAt.coerceAtLeast(0), pendingHistory,
            )
        }
    }

    data class Favourite(val kind: String? = null, val sourceId: String? = null, val itemId: String? = null, val name: String? = null, val addedAt: Long? = null) {
        fun entity(): FavouriteEntity? {
            val k = kind?.takeIf { it in KINDS } ?: return null
            val source = sourceId?.takeIf { it.isNotBlank() } ?: return null
            val item = itemId?.takeIf { it.isNotBlank() } ?: return null
            // As a favourite added here: movies and shows go to Trakt when it's connected.
            return FavouriteEntity(k, source, item, name.orEmpty().take(200), addedAt ?: System.currentTimeMillis(), pending = if (k == Kind.LIVE) null else Pending.ADD)
        }
    }

    data class RustViewer(val id: String? = null, val name: String? = null, val kids: Boolean = false, val favourites: List<Favourite>? = null)

    data class Screensaver(val minutes: Int? = null, val source: String? = null)

    /** The key of the TV's own channel lists in [Local.channelLists], for when nobody was picked. */
    const val TV_SETUP = "tv"
    private const val MAX_PROGRESS = 2000
    private val KINDS = setOf(Kind.LIVE, Kind.MOVIE, Kind.SERIES)
}
