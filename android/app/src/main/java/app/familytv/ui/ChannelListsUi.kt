package app.familytv.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.familytv.app
import app.familytv.data.ChannelEntity
import app.familytv.data.Kind
import app.familytv.data.displayName
import app.familytv.user.ChannelGroup
import app.familytv.user.ChannelSetup
import app.familytv.user.ListedChannel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** What the viewer picked has hidden and grouped, read again whenever either changes. */
@Composable
internal fun rememberChannelSetup(): ChannelSetup {
    val app = LocalContext.current.app
    val edits by app.channelLists.changes.collectAsState()
    val viewer by app.viewers.changes.collectAsState()
    return remember(edits, viewer) { app.channelLists.setup() }
}

/** [channels] without the ones [setup] hides. */
internal fun List<ChannelEntity>.withoutHidden(setup: ChannelSetup): List<ChannelEntity> =
    if (setup.hidden.isEmpty()) this else filterNot { setup.isHidden(it.sourceId, it.streamId) }

/** These channel lists without the hidden channels, again after each edit or change of viewer. */
internal fun Flow<List<ChannelEntity>>.withoutHidden(ctx: Context): Flow<List<ChannelEntity>> {
    val app = ctx.app
    return combine(this, app.channelLists.changes, app.viewers.changes) { list, _, _ -> list.withoutHidden(app.channelLists.setup()) }
}

internal fun ChannelEntity.listed() = ListedChannel(sourceId, streamId, displayName)

/**
 * What hold-OK on a channel offers: favourite it, and unless a kids viewer is watching, hide it,
 * add it to a group of the viewer's own or (from inside a group) take it out again.
 */
internal fun channelMenu(ctx: Context, ch: ChannelEntity, favourite: Boolean, inGroup: ChannelGroup?): ItemMenu {
    val app = ctx.app
    val lists = app.channelLists
    val listed = ch.listed()
    fun say(text: String) = app.scope.launch { toast(ctx, text) }
    return ItemMenu(
        ch.displayName,
        buildList {
            add((if (favourite) "♥  Remove from Favourites" else "♡  Add to Favourites") to { toggleFavourite(ctx, Kind.LIVE, ch.sourceId, ch.streamId, ch.name) })
            if (lists.canEdit()) {
                val groups = lists.setup().groups
                if (inGroup != null) add("Remove from ${inGroup.name}" to { lists.removeFromGroup(inGroup.id, listed); say("Removed from ${inGroup.name}") })
                groups.filter { it.id != inGroup?.id }.forEach { g ->
                    val member = g.channels.any { it.key == listed.key }
                    add((if (member) "✓  In ${g.name} (remove)" else "Add to ${g.name}") to {
                        if (member) lists.removeFromGroup(g.id, listed) else lists.addToGroup(g.id, listed)
                        say(if (member) "Removed from ${g.name}" else "Added to ${g.name}")
                    })
                }
                add("Hide this channel" to { lists.hide(listed); say("Hidden. Unhide it in Settings, under Channels and categories.") })
            }
        },
    )
}

/** The category column's entry for a group, apart from the genres' own names. */
internal const val GROUP_PREFIX = "\u0001"

internal fun groupEntry(g: ChannelGroup) = GROUP_PREFIX + g.id
