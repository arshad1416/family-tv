package app.familytv.ui

import android.content.Context
import app.familytv.app
import app.familytv.data.ChannelEntity
import app.familytv.data.displayName
import app.familytv.iptv.CatchUp
import kotlinx.coroutines.launch

/** How many finished programmes "Earlier on this channel" lists. */
private const val EARLIER_LIMIT = 8

/** Plays [ch]'s replay of [title] from [start] to [stop]. The line has one stream, so it replaces what is playing. */
internal fun watchReplay(ctx: Context, ch: ChannelEntity, title: String, start: Long, stop: Long) =
    playReplay(ctx, ch.sourceId, ch.categoryId, ch.streamId, start, stop, title)

/**
 * The menu entries a catch-up channel adds to a guide programme: from the start of the one on
 * air, and a list of what aired earlier ([CatchUp.eligible]). Empty on channels with no catch-up.
 */
internal fun replayActions(ctx: Context, menus: ItemMenus, ch: ChannelEntity, epgId: String?, onAir: Pair<Long, Long>?, title: String): List<Pair<String, () -> Unit>> {
    if (ch.catchupDays <= 0) return emptyList()
    val actions = mutableListOf<Pair<String, () -> Unit>>()
    if (onAir != null) actions += "↺  Watch from the start" to { watchReplay(ctx, ch, title, onAir.first, onAir.second) }
    if (epgId != null) actions += "↺  Earlier on this channel" to { openEarlier(ctx, menus, ch, epgId) }
    return actions
}

private fun openEarlier(ctx: Context, menus: ItemMenus, ch: ChannelEntity, epgId: String) {
    val app = ctx.app
    app.scope.launch {
        val now = System.currentTimeMillis()
        val rows = app.db.catalog().programmeRows(epgId, now - ch.catchupDays * 24 * 3_600_000L, now)
            .filter { CatchUp.eligible(ch.catchupDays, it.start, it.stop, now) }
            .takeLast(EARLIER_LIMIT).reversed()
        menus.open = if (rows.isEmpty()) ItemMenu("Earlier on ${ch.displayName}", listOf("Nothing earlier in the guide" to {}))
        else ItemMenu("Earlier on ${ch.displayName}", rows.map { r -> "↺  ${time(r.start)}  ${r.title}" to { watchReplay(ctx, ch, r.title, r.start, r.stop) } })
    }
}
