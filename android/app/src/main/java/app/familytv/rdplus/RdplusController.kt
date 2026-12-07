package app.familytv.rdplus

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.familytv.addon.rdplus.OwnSigner
import app.familytv.iptv.EpisodeGuide
import app.familytv.app
import app.familytv.data.Kind
import app.familytv.data.MovieEntity
import app.familytv.data.SeriesEntity
import app.familytv.iptv.ServerSwitch
import app.familytv.iptv.XtInfoIds
import app.familytv.iptv.Streams
import app.familytv.iptv.XtreamParser
import app.familytv.portal.Profile
import app.familytv.resolver.api.ResolverClient
import app.familytv.trakt.PlayItem
import app.familytv.ui.adultCategories
import app.familytv.ui.adultOpen
import app.familytv.ui.play
import app.familytv.ui.visibleCategories
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class Target(val profile: Profile, val item: PlayItem, val kind: String, val category: String, val catalogGeneration: Long, val tmdb: String?, val iptv: suspend () -> PreparedIptv?)
internal class PreparedIptv(val url: String, val title: String, val item: PlayItem)
internal sealed interface ChooserState {
    data object Source : ChooserState
    data object Loading : ChooserState
    data class Releases(val rows: List<Choice>) : ChooserState
    data class Error(val reason: RdplusError) : ChooserState
}
internal data class Grant(val profileId: String, val revision: Long, val keyFingerprint: String)

/** All UI mutations run on Main. Guard workers only read immutable snapshots and atomic generation. */
internal class RdplusController(private val context: Context, private val scope: CoroutineScope) : AutoCloseable {
    private val app = context.app
    private val epoch = ResolverBoundary<ResolverClient>()
    @Volatile private var pairing: RdplusPairing? = null
    @Volatile private var expectedProfile: String? = null
    @Volatile private var disposed = false
    private var target: Target? = null
    private var viewerId: String? = null
    private var viewerKids: Boolean? = null
    private var adultUnlocked = false
    @Volatile private var client: ResolverClient? = null
    private var job: Job? = null
    private var profileJob: Job? = null
    private var session: String? = null
    private var requestId: String? = null
    private var identity: JsonObject? = null
    private var grant: Grant? = null
    var state by mutableStateOf<ChooserState?>(null)
        private set

    fun movie(profile: Profile, movie: MovieEntity, fromStart: Boolean) {
        val item = PlayItem.movie(movie.sourceId, movie.streamId, movie.name).copy(fromStart = fromStart)
        open(Target(profile, item, Kind.MOVIE, movie.categoryId, movie.gen, movie.tmdb) {
            Streams(app.db, profile).movie(movie)?.let { PreparedIptv(it, movie.name, item) }
        })
    }
    fun episode(profile: Profile, series: SeriesEntity, episode: XtreamParser.Episode) {
        val item = PlayItem.episode(series.sourceId, series.seriesId, series.name, episode.season, episode.episode)
        open(Target(profile, item, Kind.SERIES, series.categoryId, series.gen, series.tmdb) {
            Streams(app.db, profile).episode(series.sourceId, episode)?.let { PreparedIptv(it, "S${episode.season} E${episode.episode} ${EpisodeGuide.title(episode)}", item) }
        })
    }
    private fun open(value: Target) {
        if (disposed) return
        cancel()
        target = value
        viewerId = app.viewers.current()?.id
        viewerKids = app.viewers.current()?.kids
        adultUnlocked = app.adultUnlocked.value
        pairing = runCatching { app.portal.rdplusPairing() }.getOrNull()
        expectedProfile = null
        val generation = epoch.get()
        val p = pairing
        profileJob = scope.launch {
            try {
                val profile = p?.let { app.portal.rdplusProfileIdentity(it) }
                if (!disposed && epoch.get() == generation && pairing === p) expectedProfile = profile
            } catch (_: Exception) { /* A later explicit RD+ attempt can retry this metadata read. */ }
        }
        state = ChooserState.Source
    }
    fun iptv() {
        if (disposed || state == ChooserState.Loading) return
        val t = target ?: return
        val generation = epoch.get()
        // Admit one action synchronously, before a stale UI click can replace its job.
        job?.cancel()
        state = ChooserState.Loading
        job = scope.launch {
            try {
                if (!locallyAllowed(t, generation)) throw RdplusFailure(RdplusError.SessionChanged)
                val prepared = t.iptv() ?: throw RdplusFailure(RdplusError.ProviderFailure)
                // Streams may suspend on catalog/source lookup. Revalidate after that work,
                // immediately before consuming its URL, even if preparation ignored cancellation.
                if (!locallyAllowed(t, generation)) throw RdplusFailure(RdplusError.SessionChanged)
                currentCoroutineContext().ensureActive()
                if (disposed || epoch.get() != generation) return@launch
                play(context, prepared.url, prepared.title, prepared.item)
                cancel()
            } catch (e: CancellationException) { throw e }
            catch (e: RdplusFailure) { if (epoch.get() == generation) fail(e.reason) }
            catch (_: Exception) { if (epoch.get() == generation) fail(RdplusError.ProviderFailure) }
        }
    }
    private suspend fun locallyAllowed(t: Target, generation: Long): Boolean {
        if (disposed || epoch.get() != generation || app.viewers.current()?.id != viewerId || app.viewers.current()?.kids != viewerKids || app.adultUnlocked.value != adultUnlocked) return false
        if (t.profile.kidsOnly != (app.viewers.current()?.kids == true)) return false
        val categories = app.db.catalog().categories(t.kind).first()
        val visible = visibleCategories(categories, t.profile) + if (adultOpen(t.profile, app.adultUnlocked.value)) adultCategories(categories, t.profile) else emptyList()
        if (visible.none { it.sourceId == t.item.sourceId && it.categoryId == t.category }) return false
        val current = if (t.kind == Kind.MOVIE) app.db.catalog().movie(t.item.sourceId, t.item.itemId)?.let { it.categoryId == t.category && it.gen == t.catalogGeneration && it.tmdb == t.tmdb }
            else app.db.catalog().seriesItem(t.item.sourceId, t.item.itemId)?.let { it.categoryId == t.category && it.gen == t.catalogGeneration && it.tmdb == t.tmdb }
        return current == true && epoch.get() == generation && app.viewers.current()?.id == viewerId && app.viewers.current()?.kids == viewerKids && app.adultUnlocked.value == adultUnlocked
    }
    private suspend fun <T> fresh(t: Target, generation: Long, expected: Grant? = null, block: (KeyLease) -> T): T {
        if (!locallyAllowed(t, generation)) throw RdplusFailure(RdplusError.SessionChanged)
        val p = pairing ?: throw RdplusFailure(RdplusError.NotConfigured)
        val profileId = expectedProfile ?: throw RdplusFailure(RdplusError.SessionChanged)
        return app.portal.withRdplusLease(p, profileId) { lease ->
            if (disposed || epoch.get() != generation || lease.config.profile != t.profile.copy(kidsOnly = false) || !app.portal.rdplusStillPaired(p) || app.viewers.current()?.id != viewerId || app.viewers.current()?.kids != viewerKids || app.adultUnlocked.value != adultUnlocked) throw RdplusFailure(RdplusError.SessionChanged)
            if (expected != null && (expected.profileId != lease.profileId || expected.revision != lease.revision || expected.keyFingerprint != lease.fingerprint())) throw RdplusFailure(RdplusError.SessionChanged)
            if (!runBlocking { locallyAllowed(t, generation) }) throw RdplusFailure(RdplusError.SessionChanged)
            block(lease)
        }
    }
    private fun requireLive(c: ResolverClient, generation: Long) {
        if (disposed || !epoch.accepts(c, generation) { it.isConnected }) throw RdplusFailure(RdplusError.SessionChanged)
    }
    /** A late SDK listener and an already-entered result coroutine share this ownership boundary. */
    private fun disconnected(c: ResolverClient, generation: Long) {
        if (!epoch.disconnect(c, generation)) return
        job?.cancel(); job = null
        releaseClient()
        identity = null; grant = null
        state = ChooserState.Error(RdplusError.SessionChanged)
    }
    private suspend fun connect(generation: Long): ResolverClient {

        // The resolver service is this app's own, so the one signer it trusts is this app's (none: no binding).
        val c = ResolverClient(context, context.packageName, "app.familytv.addon.rdplus.RdPlusService", OwnSigner.pins(context))
        if (!epoch.attach(c, generation)) { c.close(); throw RdplusFailure(RdplusError.Cancelled) }
        client = c
        c.setDisconnectListener { disconnected(c, generation) }
        suspendCancellableCoroutine<Unit> { continuation ->
            continuation.invokeOnCancellation { c.close() }
            c.connect(object : ResolverClient.ConnectCallback {
                override fun onReady() { if (continuation.isActive) continuation.resume(Unit) }
                override fun onFailure(code: String) { if (continuation.isActive) continuation.resumeWithException(RdplusFailure(RdplusError.from(code))) }
            })
        }
        requireLive(c, generation)
        return c
    }
    private fun request(t: Target, generation: Long, g: Grant, canonical: JsonObject): JsonObject = JsonObject().apply {
        addProperty("profileId", g.profileId); addProperty("revision", g.revision); addProperty("generation", generation)
        add("identity", canonical.deepCopy().apply { addProperty("season", t.item.season); addProperty("episode", t.item.episode) })
    }
    private fun guard(t: Target, generation: Long, expected: Grant, c: ResolverClient) = ResolverClient.RequestGuard {
        try {
            requireLive(c, generation)
            runBlocking { fresh(t, generation, expected) { requireLive(c, generation); true } }
        } catch (_: Exception) { false }

    }
    fun list() {
        val t = target ?: return
        if (state == ChooserState.Loading) return
        if ((state as? ChooserState.Error)?.reason == RdplusError.SessionChanged) open(t)
        val generation = epoch.get()
        state = ChooserState.Loading
        job = scope.launch {
            try {
                profileJob?.join()
                if (expectedProfile == null) {
                    val p = pairing ?: throw RdplusFailure(RdplusError.NotConfigured)
                    val profile = app.portal.rdplusProfileIdentity(p)
                    if (disposed || epoch.get() != generation || pairing !== p) throw RdplusFailure(RdplusError.SessionChanged)
                    expectedProfile = profile
                }
                val initial = fresh(t, generation) { Grant(it.profileId, it.revision, it.fingerprint()) }
                // A known catalog TMDB ID hydrates directly; no generic Catalog HTTP request occurs.
                val ids = if (t.tmdb != null) XtInfoIds(null, null, null) else {
                    val source = t.profile.sources.firstOrNull { it.id == t.item.sourceId && it.type == "xtream" } ?: throw RdplusFailure(RdplusError.IdentityUnverified)
                    val active = app.db.catalog().source(t.item.sourceId)?.activeServer
                    val server = ServerSwitch.server(source, active)
                    fresh(t, generation, initial) { ProviderIdentity.load(source, server, t.item.itemId, t.kind == Kind.SERIES) }
                }
                val canonical = fresh(t, generation, initial) { CanonicalIdentity.load(t.tmdb, ids, t.kind == Kind.SERIES, it.config.tmdbApiKey) }
                identity = canonical
                grant = initial
                val c = connect(generation)
                val id = UUID.randomUUID().toString()
                requestId = id
                val json = request(t, generation, initial, canonical).toString()
                fresh(t, generation, initial) { lease -> requireLive(c, generation); lease.useKey { key -> c.list(id, json, key, guard(t, generation, initial, c), callback(t, generation, initial, c, listing = true)) } }
            } catch (e: CancellationException) { throw e }
            catch (e: RdplusFailure) { if (epoch.get() == generation) fail(e.reason) }
            catch (_: Exception) { if (epoch.get() == generation) fail(RdplusError.ProviderFailure) }
        }
    }
    fun resolve(choice: Choice) {
        val t = target ?: return
        val rows = (state as? ChooserState.Releases)?.rows ?: return
        if (rows.none { it.id == choice.id }) return
        val c = client ?: return
        val g = grant ?: return
        val canonical = identity ?: return
        val currentSession = session ?: return
        val generation = epoch.get()
        state = ChooserState.Loading
        job = scope.launch {
            try {
                val id = UUID.randomUUID().toString()
                requestId = id
                val json = request(t, generation, g, canonical).apply { addProperty("sessionId", currentSession); addProperty("selectionId", choice.id) }.toString()
                fresh(t, generation, g) { lease -> requireLive(c, generation); lease.useKey { key -> c.resolve(id, json, key, guard(t, generation, g, c), callback(t, generation, g, c, listing = false)) } }
            } catch (e: CancellationException) { throw e }
            catch (e: RdplusFailure) { if (epoch.get() == generation) fail(e.reason) }
            catch (_: Exception) { if (epoch.get() == generation) fail(RdplusError.ProviderFailure) }
        }
    }
    private fun callback(t: Target, generation: Long, expected: Grant, c: ResolverClient, listing: Boolean) = object : ResolverClient.Callback {
        override fun success(requestId: String, json: String) {
            if (disposed || epoch.get() != generation || this@RdplusController.requestId != requestId) return
            if (!epoch.accepts(c, generation) { it.isConnected }) { disconnected(c, generation); return }
            job = scope.launch {
                try {
                    requireLive(c, generation)
                    val root = JsonParser.parseString(json).asJsonObject
                    if (listing) {
                        val sessionId = root.get("sessionId").asString
                        val rows = root.getAsJsonArray("choices").map { element ->
                            val row = element.asJsonObject
                            Choice(row.get("id").asString, row.get("filename").asString, row.get("season").asInt, row.get("episode").asInt, row.get("resolution").asInt, row.get("video").asString, row.get("audio").asString, row.get("seeders")?.takeUnless { it.isJsonNull }?.asLong)
                        }
                        fresh(t, generation, expected) { requireLive(c, generation); true }
                        if (!locallyAllowed(t, generation)) throw RdplusFailure(RdplusError.SessionChanged)
                        requireLive(c, generation)
                        session = sessionId
                        state = ChooserState.Releases(RdplusPolicy.sorted(rows))
                    } else {
                        val url = root.get("url").asString
                        if (!RdplusPolicy.downloadUrl(url)) throw RdplusFailure(RdplusError.ProviderBlocked)
                        // The result callback is a new native/consume boundary: refresh key+grant again.
                        fresh(t, generation, expected) { requireLive(c, generation); true }
                        if (!locallyAllowed(t, generation) || pairing?.let { app.portal.rdplusStillPaired(it) } != true) throw RdplusFailure(RdplusError.SessionChanged)
                        requireLive(c, generation)
                        play(context, url, t.item.name, t.item)
                        cancel()
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: RdplusFailure) { if (epoch.get() == generation) fail(e.reason) }
                catch (_: Exception) { if (epoch.get() == generation) fail(RdplusError.InvalidResponse) }
            }
        }
        override fun failure(requestId: String, code: String) {
            if (!disposed && epoch.get() == generation && this@RdplusController.requestId == requestId) fail(RdplusError.from(code))
        }
    }
    private fun releaseClient() {
        val c = client
        client = null
        if (c != null) epoch.detach(c)
        val s = session
        session = null
        val id = requestId
        requestId = null
        if (s != null) c?.closeSession(s) else if (id != null) c?.cancel(id) else c?.close()
    }
    private fun fail(reason: RdplusError) { epoch.incrementAndGet(); job?.cancel(); job = null; releaseClient(); identity = null; grant = null; state = ChooserState.Error(reason) }
    fun cancel() {
        epoch.incrementAndGet()
        job?.cancel(); job = null
        profileJob?.cancel(); profileJob = null; expectedProfile = null; pairing = null
        releaseClient(); identity = null; grant = null; target = null; state = null
    }
    override fun close() { disposed = true; cancel() }
}
