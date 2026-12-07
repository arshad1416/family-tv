package app.familytv.ui

import android.content.Context
import app.familytv.data.ChannelEntity

/**
 * The list a channel was picked from (Favourites, a group, a country's Networks first, a sport, search results), handed
 * to the player so Up and Down zap through what was on screen rather than the provider's category. It is offered just
 * before the player opens and taken once by it; a player opened any other way finds nothing and uses the category.
 */
internal object ZapList {
    private var pending: Pair<String, List<ChannelEntity>>? = null

    private fun key(sourceId: String, streamId: String) = "$sourceId/$streamId"

    /** Offers [list] for the player about to open on [picked]; a list without it, or with nothing else in it, is not kept. */
    fun offer(picked: ChannelEntity, list: List<ChannelEntity>) {
        val rows = list.distinctBy { key(it.sourceId, it.streamId) }
        val k = key(picked.sourceId, picked.streamId)
        pending = if (rows.size > 1 && rows.any { key(it.sourceId, it.streamId) == k }) k to rows else null
    }

    /** The list offered for this channel, once; null (and the offer dropped) when the player opened on another one. */
    fun take(sourceId: String, streamId: String?): List<ChannelEntity>? {
        val (k, rows) = pending ?: return null
        pending = null
        return rows.takeIf { streamId != null && k == key(sourceId, streamId) }
    }
}

/** Plays [ch] full screen, with [list] (what it was picked from) as what Up and Down zap through. */
internal fun playLiveFrom(ctx: Context, ch: ChannelEntity, list: List<ChannelEntity>) {
    ZapList.offer(ch, list)
    playLive(ctx, ch.sourceId, ch.categoryId, 0, ch.streamId)
}
