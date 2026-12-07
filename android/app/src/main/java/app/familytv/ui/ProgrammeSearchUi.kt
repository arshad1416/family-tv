package app.familytv.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.familytv.app
import app.familytv.data.ProgrammeSearch
import app.familytv.data.ProgrammeHit
import app.familytv.data.displayName
import app.familytv.data.searchProgrammes
import app.familytv.user.ChannelSetup
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * What's on TV that matches [q] (programme titles, now to a week ahead), on channels in [visible]
 * categories that [setup] doesn't hide. Read once typing settles; empty for under two letters.
 */
@Composable
internal fun rememberProgrammeHits(q: String, visible: Set<Pair<String, String>>, setup: ChannelSetup): State<List<ProgrammeHit>> {
    val dao = LocalContext.current.app.db.catalog()
    return produceState(emptyList<ProgrammeHit>(), q, visible, setup) {
        value = if (q.length < 2) emptyList() else {
            delay(300) // let typing settle
            withContext(Dispatchers.IO) { runCatching { dao.searchProgrammes(q, System.currentTimeMillis(), visible) { setup.isHidden(it.sourceId, it.streamId) } }.getOrDefault(emptyList()) }
        }
    }
}

/**
 * OK on a programme: a live one plays on its channel; a later one asks first, to go to the channel
 * or to be reminded of it (or to cancel the reminder).
 */
internal fun openProgramme(ctx: Context, menus: ItemMenus, hit: ProgrammeHit) {
    val ch = hit.channel
    val watch = { playLive(ctx, ch.sourceId, ch.categoryId, 0, ch.streamId) }
    if (hit.live(System.currentTimeMillis())) return watch()
    val p = hit.programme
    menus.open = ItemMenu(p.title, listOf("Go to channel" to watch, reminderAction(ctx, ch, p.epgId, p.title, p.start, p.stop)) + recordActions(ctx, ch, p.title, p.start, p.stop))
}

/** "Today 8:00 PM", "Tomorrow 9:30 PM" or "Fri 7:00 PM" for [start]. */
internal fun whenText(start: Long, now: Long): String =
    "${ProgrammeSearch.dayWord(start, now)} ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(start))}"

/** The second line of a result: its channel, and when it airs (or "Live now"). */
internal fun hitLine(hit: ProgrammeHit, now: Long): String =
    hit.channel.displayName + " · " + if (hit.live(now)) "Live now" else whenText(hit.programme.start, now)

/** A programme result on the classic Search page, sized like [ChannelCard]. */
@Composable
internal fun ProgrammeCard(hit: ProgrammeHit, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val now = System.currentTimeMillis()
    val live = hit.live(now)
    FocusBox(onClick = onClick, modifier = modifier.width(280.dp).height(112.dp), scale = 1.04f) { focused ->
        Row(Modifier.fillMaxSize().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Logo(hit.channel.logo, 64)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(hitLine(hit, now), fontSize = 13.sp, color = if (focused) Tv.Text else Tv.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(hit.programme.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (live) Text("LIVE NOW", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(top = 4.dp).clip(RoundedCornerShape(6.dp)).background(LiveRed).padding(horizontal = 6.dp, vertical = 2.dp))
            }
        }
    }
}

/** The red of a "Live now" badge. */
/** The LIVE badge's red; Lantern's is its warmer coral. */
internal val LiveRed: Color get() = if (Tv.lantern) Color(0xFFFF6B5E) else Color(0xFFD93025)
