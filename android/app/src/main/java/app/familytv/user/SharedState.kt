package app.familytv.user

import android.content.Context
import app.familytv.FamilyTvApp
import app.familytv.portal.PortalClient
import app.familytv.portal.PortalException
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The viewers, each viewer's favourites, hidden channels, groups and played titles, and the reminders, shared by
 * every TV in the profile through the portal (works without Trakt). Like [SharedProgress]: a TV pushes the documents
 * it changed and pulls those the others changed. The later change to a whole document wins ([SharedStateRules]); a
 * viewer removed on one TV is removed on all. Who is watching on a TV is not shared.
 */
class SharedState(private val app: FamilyTvApp, private val portal: PortalClient = app.portal) {
    private val prefs = app.getSharedPreferences("shared_state", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val lock = Mutex()
    private var pending: Job? = null
    private val metas = HashMap<String, SharedStateRules.Meta>()

    /** Starts syncing whenever one of the shared lists changes here. */
    @OptIn(FlowPreview::class)
    fun watch() {
        app.scope.launch {
            combine(app.viewers.changes, app.channelLists.changes, app.reminders.changes) { _, _, _ -> }.drop(1).collect { soon() }
        }
    }

    /** Syncs shortly, folding a burst of edits into one round. */
    fun soon(delayMs: Long = 3_000) {
        pending?.cancel()
        pending = app.scope.launch {
            delay(delayMs)
            runCatching { sync() }.onFailure { if (it is CancellationException) throw it }
        }
    }

    /** After a heartbeat: another TV changed something since this one last pulled. */
    fun onSeq(seq: Long?) {
        if (seq != null && seq > prefs.getLong(SEQ, 0)) soon(0)
    }

    suspend fun sync() = lock.withLock {
        loadMetas()
        if (pull()) push()
    }

    /** False when the portal doesn't share state yet; then nothing is pushed either. */
    private suspend fun pull(): Boolean {
        var since = prefs.getLong(SEQ, 0)
        while (true) {
            val page = try {
                portal.statePull(since)
            } catch (e: PortalException) {
                if (e.code == 404) return false else throw e
            }
            if (page.profile != prefs.getString(PROFILE, null)) {
                // A new profile (or the first sync): start over, with this TV's own lists joined to the profile's.
                prefs.edit().putString(PROFILE, page.profile).putLong(SEQ, 0).remove(METAS).apply()
                metas.clear()
                if (since != 0L) { since = 0; continue }
            }
            apply(page.entries.orEmpty())
            since = page.seq
            prefs.edit().putLong(SEQ, since).apply()
            saveMetas()
            if (!page.more) return true
        }
    }

    private fun apply(entries: List<SharedStateEntry>) {
        for (e in SharedStateRules.plan(entries, app.viewers.all().mapTo(HashSet()) { it.id })) {
            val meta = metas[e.key]
            val gone = e.deleted || e.value == null || e.value.isJsonNull
            if (!SharedStateRules.wins(meta, e.updatedAt, gone, e.value?.takeUnless { gone }?.let(SharedStateRules::hash))) continue
            if (gone) {
                write(e.key, null)
                metas[e.key] = SharedStateRules.Meta(e.updatedAt, 0, deleted = true)
                continue
            }
            if (e.key == SharedStateRules.VIEWERS && meta == null && app.viewers.all().isNotEmpty()) {
                joinViewers(e.value)
                // The profile's list as received is what was last synced, so the join goes out on the next push.
                metas[e.key] = SharedStateRules.Meta(e.updatedAt, SharedStateRules.hash(e.value))
                continue
            }
            val own = if (meta == null) snapshot()[e.key] else null
            val value = if (own != null && own != e.value) SharedStateRules.firstMerge(e.key, own, e.value) else e.value
            write(e.key, value)
            // Joined with this TV's own: the profile's copy is the one it last synced, so the join goes out next push.
            metas[e.key] = SharedStateRules.Meta(e.updatedAt, if (value === e.value) snapshot()[e.key]?.let(SharedStateRules::hash) ?: 0 else SharedStateRules.hash(e.value))
        }
    }

    /**
     * This TV's viewers meeting the profile's: same-named ones become the profile's (their favourites and played titles
     * are carried over, and the profile's channel setup is kept), the rest are added while there is room.
     */
    private fun joinViewers(remote: JsonElement) {
        val local = app.viewers.all()
        val join = SharedStateRules.joinViewers(local, remote.list(Viewer::class.java), Viewers.MAX)
        val carried = join.remap.keys.associateWith { Triple(app.viewers.favouritesOf(it), app.viewers.seenOf(it), app.channelLists.setupOf(it)) }
        write(SharedStateRules.VIEWERS, gson.toJsonTree(join.viewers))
        for ((old, new) in join.remap) {
            val (favs, seen, setup) = carried.getValue(old)
            app.viewers.setFavourites(new, favs)
            app.viewers.setSeen(new, seen)
            if (app.channelLists.setupOf(new).let { it.hidden.isEmpty() && it.groups.isEmpty() }) app.channelLists.put(new, setup)
        }
    }

    private suspend fun push() {
        val now = System.currentTimeMillis()
        val out = SharedStateRules.outgoing(snapshot(), metas, now)
        out.chunked(PUSH_MAX).forEach { chunk ->
            portal.statePush(chunk.map { SharedStateEntry(it.key, it.value, it.value == null, it.updatedAt) })
            chunk.forEach { metas[it.key] = SharedStateRules.Meta(it.updatedAt, it.value?.let(SharedStateRules::hash) ?: 0, deleted = it.value == null) }
            saveMetas()
        }
    }

    /** This TV's documents as they are now. A viewer's are left out while empty, unless they were shared before. */
    private fun snapshot(): Map<String, JsonElement> {
        val docs = LinkedHashMap<String, JsonElement>()
        fun put(key: String, value: JsonElement, empty: Boolean) { if (!empty || metas[key]?.deleted == false) docs[key] = value }
        val viewers = app.viewers.all()
        put(SharedStateRules.VIEWERS, gson.toJsonTree(viewers), viewers.isEmpty())
        for (v in viewers) {
            val favs = app.viewers.favouritesOf(v.id)
            put(SharedStateRules.favourites(v.id), gson.toJsonTree(favs), favs.isEmpty())
            val seen = app.viewers.seenOf(v.id)
            put(SharedStateRules.seen(v.id), gson.toJsonTree(seen), seen.isEmpty())
            val setup = app.channelLists.setupOf(v.id)
            put(SharedStateRules.channels(v.id), gson.toJsonTree(setup), setup.hidden.isEmpty() && setup.groups.isEmpty())
        }
        val reminders = app.reminders.all()
        put(SharedStateRules.REMINDERS, gson.toJsonTree(reminders), reminders.isEmpty())
        return docs
    }

    /** Puts a pulled document (null: deleted) into the list it belongs to. */
    private fun write(key: String, value: JsonElement?) {
        val id = SharedStateRules.viewerOf(key)
        when {
            key == SharedStateRules.VIEWERS -> {
                val gone = app.viewers.replaceAll(value.list(Viewer::class.java))
                gone.forEach { app.channelLists.put(it, null) }
            }
            key == SharedStateRules.REMINDERS -> app.reminders.replaceAll(value.list(Reminder::class.java))
            id != null && key == SharedStateRules.favourites(id) -> app.viewers.setFavourites(id, value.list(FavouriteEntity::class.java))
            id != null && key == SharedStateRules.seen(id) -> app.viewers.setSeen(id, value.list(String::class.java))
            id != null && key == SharedStateRules.channels(id) ->
                if (app.viewers.all().any { it.id == id }) app.channelLists.put(id, value?.let { runCatching { gson.fromJson(it, ChannelSetup::class.java) }.getOrNull() })
        }
    }

    private fun <T> JsonElement?.list(type: Class<T>): List<T> =
        (this as? JsonArray)?.mapNotNull { runCatching { gson.fromJson(it, type) }.getOrNull() }.orEmpty()

    private fun loadMetas() {
        metas.clear()
        prefs.getString(METAS, null)?.let { json ->
            runCatching { gson.fromJson<Map<String, SharedStateRules.Meta>>(json, object : TypeToken<Map<String, SharedStateRules.Meta>>() {}.type) }.getOrNull()?.let { metas.putAll(it) }
        }
    }

    private fun saveMetas() = prefs.edit().putString(METAS, gson.toJson(metas)).apply()

    private companion object {
        const val PROFILE = "profile"
        const val SEQ = "seq"
        const val METAS = "metas"
        /** Documents per push: inside the portal's 50. */
        const val PUSH_MAX = 25
    }
}
