package app.familytv.user

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject

/** One document the portal keeps for the profile ([SharedState]): [value] is null for a deletion. */
data class SharedStateEntry(val key: String, val value: JsonElement? = null, val deleted: Boolean = false, val updatedAt: Long = 0)

/** One page of documents other TVs in [profile] changed after a seq. */
data class SharedStatePage(val profile: String? = null, val entries: List<SharedStateEntry>? = null, val seq: Long = 0, val more: Boolean = false)

/**
 * What the profile's TVs share besides watched marks: the viewers, each viewer's favourites, hidden channels and
 * groups, and what they have seen, and the reminders. Each is one document under a key, and the later change to a
 * whole document wins. These are the decisions of that, kept pure so they are tested without a TV or a portal.
 */
object SharedStateRules {
    const val VIEWERS = "viewers"
    const val REMINDERS = "reminders"
    /** The portal takes 64 KB a document; a bit less here leaves room for the envelope. A bigger one stays on this TV. */
    const val VALUE_MAX = 60_000

    fun favourites(viewerId: String) = "v/$viewerId/favourites"
    fun channels(viewerId: String) = "v/$viewerId/channels"
    fun seen(viewerId: String) = "v/$viewerId/seen"

    private val viewerKey = Regex("^v/([A-Za-z0-9_-]{1,40})/(favourites|channels|seen)$")

    /** The viewer a `v/<id>/...` key belongs to, null for the shared keys and anything else. */
    fun viewerOf(key: String): String? = viewerKey.find(key)?.groupValues?.get(1)

    /** What this TV last saw of a key: when it changed, a hash of its content, and whether it was a deletion. */
    data class Meta(val updatedAt: Long = 0, val hash: Int = 0, val deleted: Boolean = false)

    /** A change to send: [value] null means the key was deleted here. */
    data class Out(val key: String, val value: JsonElement?, val updatedAt: Long)

    fun hash(value: JsonElement): Int = value.toString().hashCode()

    /**
     * A pulled change replaces this TV's copy only when it is later. At the same time, a pull that can say what it holds
     * ([remoteHash], null for a deletion) wins when it differs from this TV's copy: the portal keeps the first of two
     * changes at one instant, so the other TV has to take it or the two stay apart.
     */
    fun wins(meta: Meta?, remoteUpdatedAt: Long, remoteDeleted: Boolean = false, remoteHash: Int? = null): Boolean =
        meta == null || remoteUpdatedAt > meta.updatedAt ||
            (remoteUpdatedAt == meta.updatedAt && (remoteDeleted != meta.deleted || (!remoteDeleted && remoteHash != null && remoteHash != meta.hash)))

    /**
     * What to push: each local document that is new or changed since it was last synced (stamped [now]), and a deletion
     * for each key synced before that no longer exists here (a viewer removed, with their three documents). A document
     * over [VALUE_MAX] is left out.
     */
    fun outgoing(local: Map<String, JsonElement>, meta: Map<String, Meta>, now: Long): List<Out> {
        val changed = local.filter { (k, v) -> v.toString().length <= VALUE_MAX && meta[k].let { it == null || it.deleted || it.hash != hash(v) } }
            .map { (k, v) -> Out(k, v, now) }
        val removed = meta.filter { (k, m) -> !m.deleted && k !in local }.map { (k, _) -> Out(k, null, now) }
        return changed + removed
    }

    /** The ids in a viewers document. */
    fun viewerIds(value: JsonElement?): Set<String> =
        (value as? JsonArray)?.mapNotNull { (it as? JsonObject)?.get("id")?.takeIf { id -> id.isJsonPrimitive }?.asString }?.toSet().orEmpty()

    /**
     * The pulled entries in the order to apply them: the viewers document first, since the others hang off it, then
     * one entry a key (the last), leaving out documents of a viewer who isn't in the viewers that will be there.
     */
    fun plan(pulled: List<SharedStateEntry>, localViewerIds: Set<String>): List<SharedStateEntry> {
        val latest = LinkedHashMap<String, SharedStateEntry>()
        pulled.forEach { latest[it.key] = it }
        val viewers = latest[VIEWERS]
        val ids = if (viewers != null) (if (viewers.deleted) emptySet() else viewerIds(viewers.value)) else localViewerIds
        val rest = latest.values.filter { it.key != VIEWERS && (viewerOf(it.key)?.let { id -> id in ids } ?: true) }
        return listOfNotNull(viewers) + rest
    }

    /**
     * A TV meeting a key for the first time with something of its own to lose: lists are joined (the portal's
     * first, then what only this TV has) instead of one replacing the other. Everything else takes the portal's.
     */
    fun firstMerge(key: String, local: JsonElement, remote: JsonElement): JsonElement {
        if (local !is JsonArray || remote !is JsonArray) return remote
        val identity: (JsonElement) -> String = { e -> identityOf(key, e) }
        val seen = remote.mapTo(HashSet(), identity)
        val joined = JsonArray()
        remote.forEach { joined.add(it) }
        local.filter { identity(it) !in seen }.forEach { joined.add(it) }
        return joined
    }

    /** The viewers after a first join, and which of this TV's ids became the profile's (same name and kids flag). */
    data class ViewerJoin(val viewers: List<Viewer>, val remap: Map<String, String>)

    /**
     * This TV's [local] viewers meeting the profile's [remote] ones for the first time. A local viewer with the same
     * trimmed, case-insensitive name and kids flag as a profile viewer is that viewer (the profile's id wins, so [remap]
     * says where their lists go); the others are added while there is room under [max].
     */
    fun joinViewers(local: List<Viewer>, remote: List<Viewer>, max: Int): ViewerJoin {
        fun same(a: Viewer, b: Viewer) = a.kids == b.kids && a.name.trim().equals(b.name.trim(), ignoreCase = true)
        val result = remote.distinctBy { it.id }.take(max).toMutableList()
        val remap = HashMap<String, String>()
        for (l in local) {
            if (result.any { it.id == l.id }) continue
            val match = result.firstOrNull { same(it, l) }
            when {
                match != null -> remap[l.id] = match.id
                result.size < max -> result += l
            }
        }
        return ViewerJoin(result, remap)
    }

    private fun identityOf(key: String, e: JsonElement): String {
        if (e !is JsonObject) return e.toString()
        fun s(name: String) = e.get(name)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        return when {
            key == VIEWERS -> s("id")
            key == REMINDERS -> "${s("sourceId")}/${s("streamId")}/${s("start")}"
            else -> "${s("kind")}/${s("sourceId")}/${s("itemId")}"
        }
    }
}
