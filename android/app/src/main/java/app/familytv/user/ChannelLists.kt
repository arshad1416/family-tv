package app.familytv.user

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A live channel as hidden or grouped: its line, its stream, and its name for showing it in Settings once the list is gone. */
data class ListedChannel(val sourceId: String = "", val streamId: String = "", val name: String = "") {
    val key get() = "$sourceId/$streamId"
}

/** A named set of channels ("Dad's news"), in the order they were added. */
data class ChannelGroup(val id: String = "", val name: String = "", val channels: List<ListedChannel> = emptyList())

/** What one viewer hid and grouped: [hidden] channels leave every list, [groups] come after Favourites in creation order. */
data class ChannelSetup(val hidden: List<ListedChannel> = emptyList(), val groups: List<ChannelGroup> = emptyList()) {
    /** [ListedChannel.key] of every hidden channel, built once per setup (and never saved: Gson skips transient fields). */
    @delegate:Transient
    val hiddenKeys: Set<String> by lazy(LazyThreadSafetyMode.NONE) { hidden.mapTo(HashSet()) { it.key } }

    fun isHidden(sourceId: String, streamId: String) = "$sourceId/$streamId" in hiddenKeys

    fun group(id: String) = groups.firstOrNull { it.id == id }
}

/** The edits to a [ChannelSetup], pure so they can be tested; each returns the setup unchanged when the edit isn't allowed. */
object ChannelSetupRules {
    const val MAX_GROUPS = 20
    const val MAX_CHANNELS = 300
    const val MAX_NAME = 24
    private const val MAX_HIDDEN = 2000

    /** [name] trimmed and cut to [MAX_NAME] letters, never in the middle of an emoji or other character made of two chars. */
    fun cleanName(name: String): String {
        val clean = name.trim()
        if (clean.length <= MAX_NAME) return clean
        val cut = if (Character.isHighSurrogate(clean[MAX_NAME - 1]) && Character.isLowSurrogate(clean[MAX_NAME])) MAX_NAME - 1 else MAX_NAME
        return clean.take(cut).trimEnd()
    }

    /** [channels] without the ones [setup] hides, except the one whose [ListedChannel.key] is [keep]. */
    fun <T> visible(setup: ChannelSetup, channels: List<T>, source: (T) -> String, stream: (T) -> String, keep: String? = null): List<T> =
        if (setup.hidden.isEmpty()) channels
        else channels.filterNot { "${source(it)}/${stream(it)}".let { k -> k != keep && k in setup.hiddenKeys } }

    fun hide(setup: ChannelSetup, ch: ListedChannel): ChannelSetup =
        if (setup.isHidden(ch.sourceId, ch.streamId) || setup.hidden.size >= MAX_HIDDEN) setup else setup.copy(hidden = setup.hidden + ch)

    fun unhide(setup: ChannelSetup, ch: ListedChannel): ChannelSetup = setup.copy(hidden = setup.hidden.filterNot { it.key == ch.key })

    /** A new empty group, unless the name is blank, taken (ignoring case) or there are already [MAX_GROUPS]. */
    fun createGroup(setup: ChannelSetup, name: String, id: String = UUID.randomUUID().toString()): ChannelSetup {
        val clean = cleanName(name)
        if (clean.isEmpty() || setup.groups.size >= MAX_GROUPS || setup.groups.any { it.name.equals(clean, ignoreCase = true) }) return setup
        return setup.copy(groups = setup.groups + ChannelGroup(id, clean))
    }

    fun renameGroup(setup: ChannelSetup, id: String, name: String): ChannelSetup {
        val clean = cleanName(name)
        if (clean.isEmpty() || setup.groups.any { it.id != id && it.name.equals(clean, ignoreCase = true) }) return setup
        return setup.copy(groups = setup.groups.map { if (it.id == id) it.copy(name = clean) else it })
    }

    fun deleteGroup(setup: ChannelSetup, id: String): ChannelSetup = setup.copy(groups = setup.groups.filterNot { it.id == id })

    /** Adds [ch] to the end of group [id]; a channel already in it, or a full group ([MAX_CHANNELS]), changes nothing. */
    fun addToGroup(setup: ChannelSetup, id: String, ch: ListedChannel): ChannelSetup = setup.copy(
        groups = setup.groups.map { g -> if (g.id != id || g.channels.size >= MAX_CHANNELS || g.channels.any { it.key == ch.key }) g else g.copy(channels = g.channels + ch) },
    )

    fun removeFromGroup(setup: ChannelSetup, id: String, ch: ListedChannel): ChannelSetup = setup.copy(
        groups = setup.groups.map { g -> if (g.id == id) g.copy(channels = g.channels.filterNot { it.key == ch.key }) else g },
    )

    /**
     * [have] plus what [incoming] adds, for a setup brought from another app: its hidden channels, and its groups (into the
     * group of the same id or name when there is one) with their channels, all within the same limits as editing by hand.
     */
    fun merge(have: ChannelSetup, incoming: ChannelSetup): ChannelSetup {
        fun ListedChannel.clean() = takeIf { sourceId.isNotBlank() && streamId.isNotBlank() }?.copy(name = name.take(100))
        var setup = have
        incoming.hidden.mapNotNull { it.clean() }.forEach { setup = hide(setup, it) }
        for (g in incoming.groups) {
            val name = cleanName(g.name)
            val target = setup.groups.firstOrNull { it.id == g.id } ?: setup.groups.firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?: createGroup(setup, name, g.id.ifBlank { UUID.randomUUID().toString() }).also { setup = it }.groups.firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?: continue
            g.channels.mapNotNull { it.clean() }.forEach { setup = addToGroup(setup, target.id, it) }
        }
        return setup
    }
}

/**
 * Channels a viewer hid and the named groups they made, kept on this TV for each viewer (the TV's own
 * when nobody is picked). A kids viewer sees what a parent set up for them but can't change it
 * ([canEdit]); editing a kids viewer's lists from a parent's view comes later. Hidden channels leave
 * Live TV, Favourites, search, Sports, the guide and Up/Down zapping.
 */
class ChannelLists(
    private val prefs: SharedPreferences,
    private val viewers: Viewers,
) {
    constructor(context: Context, viewers: Viewers) : this(context.getSharedPreferences("channel_lists", Context.MODE_PRIVATE), viewers)

    private val gson = Gson()
    private val _changes = MutableStateFlow(0)

    /** Bumps on every edit. The viewer picked also changes what [setup] returns, so watch [Viewers.changes] too. */
    val changes: StateFlow<Int> = _changes

    /** A kids viewer can't hide, unhide or group channels. */
    fun canEdit() = viewers.current()?.kids != true

    /** What the viewer picked on this TV has set up. */
    fun setup(): ChannelSetup = read(key())

    fun hide(ch: ListedChannel) = edit { ChannelSetupRules.hide(it, ch) }
    fun unhide(ch: ListedChannel) = edit { ChannelSetupRules.unhide(it, ch) }
    fun createGroup(name: String) = edit { ChannelSetupRules.createGroup(it, name) }
    fun renameGroup(id: String, name: String) = edit { ChannelSetupRules.renameGroup(it, id, name) }
    fun deleteGroup(id: String) = edit { ChannelSetupRules.deleteGroup(it, id) }
    fun addToGroup(id: String, ch: ListedChannel) = edit { ChannelSetupRules.addToGroup(it, id, ch) }
    fun removeFromGroup(id: String, ch: ListedChannel) = edit { ChannelSetupRules.removeFromGroup(it, id, ch) }

    /** [channels] without the hidden ones, for code that reads lists off the main thread. */
    fun <T> visible(channels: List<T>, source: (T) -> String, stream: (T) -> String, keep: String? = null): List<T> =
        ChannelSetupRules.visible(setup(), channels, source, stream, keep)

    /** Adds what another app set up for [viewerId] (null: the TV's own, when nobody is picked); a viewer's own choices stay. */
    fun merge(viewerId: String?, incoming: ChannelSetup) {
        val k = SETUP + (viewerId ?: "tv")
        val now = read(k)
        val next = ChannelSetupRules.merge(now, incoming)
        if (next == now) return
        prefs.edit().putString(k, gson.toJson(next)).apply()
        _changes.value++
    }

    /** A viewer's setup, for sharing it with the profile's other TVs. */
    fun setupOf(viewerId: String): ChannelSetup = read(SETUP + viewerId)

    /** Sets a viewer's setup to what another TV has, or to none for a viewer who was removed there. Not subject to [canEdit]. */
    fun put(viewerId: String, setup: ChannelSetup?) {
        val k = SETUP + viewerId
        if (setup == null) prefs.edit().remove(k).apply() else prefs.edit().putString(k, gson.toJson(setup)).apply()
        _changes.value++
    }

    private fun edit(change: (ChannelSetup) -> ChannelSetup) {
        if (!canEdit()) return
        val k = key()
        val now = read(k)
        val next = change(now)
        if (next == now) return
        prefs.edit().putString(k, gson.toJson(next)).apply()
        _changes.value++
    }

    private fun read(key: String): ChannelSetup =
        prefs.getString(key, null)?.let { runCatching { gson.fromJson(it, ChannelSetup::class.java) }.getOrNull() } ?: ChannelSetup()

    private fun key() = SETUP + (viewers.current()?.id ?: "tv")

    private companion object { const val SETUP = "setup/" }
}
