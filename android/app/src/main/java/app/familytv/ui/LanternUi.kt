package app.familytv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.familytv.app
import app.familytv.data.ChannelEntity
import app.familytv.data.NowNext
import app.familytv.data.displayName
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

/** Lantern's amber: the focus ring, the chosen chip's edge and the guide's now-line. */
internal val LanternAmber = Color(0xFFFFB547)
/** Text on an amber fill (a picked chip): the dark of the page, so it reads on the bright amber. */
internal val LanternOnAmber = Color(0xFF1A1612)

/** The dark chip behind a badge's text, so it reads over any picture. */
private val BadgeFill = Color(0xFF1A1206)

/** A Lantern row's heading (Bricolage) with an optional quiet note after it. */
@Composable
internal fun LanternHeading(text: String, modifier: Modifier = Modifier, note: String? = null) {
    Row(modifier, verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.gx)) {
        Text(text, fontSize = 20.gsp, fontWeight = FontWeight.Bold, fontFamily = HeadingFont, color = Glass.Text, maxLines = 1)
        if (note != null) Text("· $note", fontSize = 16.gsp, color = Glass.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A small caps label ("COUNTRY", "NEW ON YOUR LINE"). */
@Composable
internal fun LanternEyebrow(text: String, modifier: Modifier = Modifier, color: Color = LanternAmber) {
    Text(text.uppercase(), modifier, fontSize = 16.gsp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp, color = color, maxLines = 1)
}

/**
 * A rounded chip. Focused: the amber edge alone. Picked: the whole chip filled amber with dark text, and a cream edge
 * while focused, so focus still shows on it. The focus
 * ring and raised fill [FocusBox] would add are off, so the edge and the fill are the only signals.
 */
@Composable
internal fun LanternChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    small: Boolean = false,
    onFocus: () -> Unit = {},
) {
    val shape = RoundedCornerShape(50)
    FocusBox(
        onClick = onClick, onFocus = onFocus, shape = shape, scale = 1.04f, color = if (selected) LanternAmber else Glass.Fill,
        outline = true, ring = false, modifier = modifier, contentAlignment = Alignment.Center,
    ) { focused ->
        Box(Modifier.border(2.dp, if (selected && focused) Glass.Text else if (selected || focused) LanternAmber else Glass.Line, shape), contentAlignment = Alignment.Center) {
            Text(
                text, Modifier.padding(horizontal = (if (small) 16 else 18).gx, vertical = (if (small) 6 else 8).gx),
                fontSize = (if (small) 14 else 15).gsp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
                color = if (selected) LanternOnAmber else if (focused) Glass.Text else Glass.Dim,
            )
        }
    }
}

/** "LIVE" (coral, with a dot) or "ON NOW" over a picture. */
@Composable
internal fun LanternBadge(text: String, live: Boolean, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(6.gx)
    Row(
        modifier.clip(shape).background(BadgeFill).border(1.dp, if (live) Glass.Live else Glass.Line, shape).padding(horizontal = 8.gx, vertical = 3.gx),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.gx),
    ) {
        if (live) Box(Modifier.size(7.gx).background(Glass.Live, CircleShape))
        Text(text, fontSize = 16.gsp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, color = if (live) Glass.Live else Glass.Text, maxLines = 1)
    }
}

/**
 * A channel as a still picture (its programme's, else its logo) with a badge and how far through the programme it is; under it
 * what is on and the channel. When [playing] and [video] has a stream, the picture is replaced by it (one stream, as the line allows).
 */
@Composable
internal fun LanternChannelTile(
    c: ChannelEntity,
    progs: List<NowNext>,
    minute: Long,
    live: Boolean,
    modifier: Modifier,
    video: LivePreview? = null,
    playing: Boolean = false,
    onFocus: () -> Unit = {},
    onClick: () -> Unit,
) {
    val ctx = LocalContext.current
    val now = progs.firstOrNull { it.start <= minute && it.stop > minute }
    // The picture is read only once the tile has been on screen a moment, as the guide's is.
    var picture by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(now) {
        picture = null
        val p = now ?: return@LaunchedEffect
        delay(250)
        picture = ctx.app.db.catalog().programme(p.epgId, p.start)?.icon
    }
    Column(Modifier.width(250.gx), verticalArrangement = Arrangement.spacedBy(8.gx)) {
        FocusBox(
            onClick = onClick, onFocus = onFocus, outline = true, scale = 1.05f, color = Glass.Raised, shape = RoundedCornerShape(12.gx),
            modifier = modifier.size(250.gx, 140.gx),
        ) {
            val art = picture
            when {
                art != null -> AsyncImage(art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                c.logo != null -> AsyncImage(c.logo, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.align(Alignment.Center).size(125.gx, 70.gx))
            }
            if (playing && video != null && video.active) PreviewVideo(video, Modifier.fillMaxSize().background(Color.Black))
            LanternBadge(if (live) "LIVE" else "ON NOW", live, Modifier.align(Alignment.TopStart).padding(10.gx))
            if (now != null) ProgressLine(progress(now.start, now.stop, minute), Modifier.align(Alignment.BottomCenter).padding(horizontal = 10.gx, vertical = 10.gx), height = 4.gx, track = Glass.Line, fill = LanternAmber)
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.gx)) {
            Text(now?.title ?: c.displayName, fontSize = 16.gsp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Glass.Text)
            if (now != null) Text(c.displayName, fontSize = 16.gsp, color = Glass.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * One channel in Lantern's list: number, logo, name (with LIVE when a game is on), what's on with its times and how far through
 * it is, and what's next. The focused row takes the amber ring.
 */
@Composable
internal fun LanternChannelRow(
    c: ChannelEntity,
    progs: List<NowNext>,
    minute: Long,
    numbers: Boolean,
    favourite: Boolean,
    modifier: Modifier,
    onFocus: () -> Unit,
    onMenu: () -> Unit,
    tag: AirTag? = null,
    onClick: () -> Unit,
) {
    val now = progs.firstOrNull { it.start <= minute && it.stop > minute }
    val next = if (now != null) progs.firstOrNull { it.start >= now.stop } else progs.firstOrNull { it.start > minute }
    FocusBox(
        onClick = onClick, onLongClick = onMenu, onFocus = onFocus, scale = 1.01f, color = Glass.Fill, shape = RoundedCornerShape(14.gx),
        modifier = modifier.fillMaxWidth().height(86.gx), contentAlignment = Alignment.CenterStart,
    ) { focused ->
        Row(Modifier.padding(horizontal = 18.gx), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.gx)) {
            if (numbers) Text("${c.num}", fontSize = 15.gsp, fontWeight = FontWeight.SemiBold, color = Glass.Dim, maxLines = 1, softWrap = false, modifier = Modifier.width(54.gx))
            Box(Modifier.size(52.gx, 36.gx).clip(RoundedCornerShape(8.gx)).background(Color(0xFF12100E)).border(1.dp, Glass.Line, RoundedCornerShape(8.gx)), contentAlignment = Alignment.Center) {
                if (c.logo != null) AsyncImage(c.logo, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(3.gx))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.gx)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.gx)) {
                    Text(c.displayName, fontSize = 17.gsp, fontWeight = FontWeight.Bold, color = Glass.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (tag == AirTag.Live) LanternBadge("LIVE", true)
                    else if (tag != null) LanternBadge(tag.label.uppercase(), false)
                    else if (EventStatus.of(now?.title) == EventStatus.Upcoming) LanternBadge("LATER", false)
                }
                if (now != null) {
                    Text("${now.title} · ${time(now.start)} – ${time(now.stop)}", fontSize = 16.gsp, color = if (focused) Glass.Soft else Glass.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    ProgressLine(progress(now.start, now.stop, minute), height = 4.gx, track = Glass.Line, fill = LanternAmber)
                }
            }
            if (next != null) Text("Next: ${next.title}", fontSize = 16.gsp, color = Glass.Dim, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = Modifier.width(190.gx))
            if (favourite) MarkBadge(favourite = true, size = 18.dp)
        }
    }
}
