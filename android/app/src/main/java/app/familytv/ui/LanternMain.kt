package app.familytv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import app.familytv.app
import app.familytv.data.CategoryEntity
import app.familytv.data.ChannelEntity
import app.familytv.data.Kind
import app.familytv.data.NowNext
import app.familytv.portal.Profile
import app.familytv.user.ChannelSetup
import app.familytv.weather.WeatherParse
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** At most this many channels in Home's ON NOW row, and in its Sports row. */
private const val ON_NOW_MAX = 8
private const val SPORTS_MAX = 12
private const val HALF_HOUR_MS = 30 * 60_000L
private const val RESORT_MS = 15 * 60_000L

/** The width of a poster on Lantern's boards. */
internal val LanternPoster: Dp @Composable get() = if (LocalBigTiles.current) 170.gx else 140.gx

/**
 * Lantern's Home board: a greeting with the date, an ON NOW row of still channel tiles (the channels you play most recently and
 * your favourites; the focused one previews, the line allows one stream), then Continue watching, Movies, TV Shows and Sports rows.
 * It reads the same shelves and favourites the glass home does; a film or show opens its page in place and Back returns to its poster.
 */
@Composable
internal fun LanternMain(vm: MainViewModel, profile: Profile, who: String?) {
    val nav = rememberSeriesNav()
    nav.Host(vm, profile) { LanternBoard(profile, who, nav) }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun LanternBoard(profile: Profile, who: String?, nav: SeriesNav) {
    val ctx = LocalContext.current
    val movieCats = categories(profile, Kind.MOVIE)
    val seriesCats = categories(profile, Kind.SERIES)
    val liveCats = categories(profile, Kind.LIVE, liveTv = true)
    val marks = rememberVodMarks(profile)
    val favs = rememberFavourites()
    val seen = rememberSeen()
    val movies = rememberVodShelves(Kind.MOVIE, movieCats, marks, favs, seen)
    val shows = rememberVodShelves(Kind.SERIES, seriesCats, marks, favs, seen)
    val setup = rememberChannelSetup()
    val recent = rememberRecentChannels(profile, liveCats)
    val favChannels = rememberFavouriteChannels(favs, liveCats).let { all -> remember(all, setup) { all.withoutHidden(setup) } }
    val onNow = remember(recent, favChannels) { (recent + favChannels).distinctBy { "${it.sourceId}/${it.streamId}" }.take(ON_NOW_MAX) }
    val sports = rememberLiveSports(profile, setup)
    val progs = rememberNowOn(remember(onNow, sports) { onNow + sports })
    val minute = rememberMinute()

    // Continue watching holds films, then shows; the rows after it are what's new.
    val continuing = remember(movies, shows) {
        movies.shelves[CONTINUE_WATCHING].orEmpty().map { it to movies } + shows.shelves[CONTINUE_WATCHING].orEmpty().map { it to shows }
    }
    val newFilms = movies.shelves["Recently added"] ?: movies.shelves["Top rated"]
    val newShows = shows.shelves["New episodes"] ?: shows.shelves["Top rated"]
    val rows = buildList<Triple<String, String?, List<Pair<VodItem, VodShelves>>>> {
        if (continuing.isNotEmpty()) add(Triple(CONTINUE_WATCHING, null, continuing))
        if (!newFilms.isNullOrEmpty()) add(Triple("Movies", if (movies.shelves["Recently added"] != null) "recently added" else "top rated", newFilms.map { it to movies }))
        if (!newShows.isNullOrEmpty()) add(Triple("TV Shows", if (shows.shelves["New episodes"] != null) "new episodes" else "top rated", newShows.map { it to shows }))
    }

    // Where focus lands: the poster whose page just closed, else the card last focused, else the first row's first card.
    val lastCard = rememberSaveable { mutableStateOf<String?>(null) }
    val back = nav.back
    val target = (back?.let { g -> rows.firstNotNullOfOrNull { (t, _, l) -> l.firstOrNull { it.first.group == g }?.let { "$t/${it.first.key}" } } } ?: lastCard.value)
        ?: onNow.firstOrNull()?.let { "now/${it.sourceId}/${it.streamId}" }
        ?: rows.firstOrNull()?.let { (t, _, l) -> "$t/${l.first().first.key}" }
        ?: sports.firstOrNull()?.let { "sport/${it.sourceId}/${it.streamId}" }

    val video = rememberLivePreview()
    var tileFocus by remember { mutableStateOf<ChannelEntity?>(null) }
    var inNow by remember { mutableStateOf(false) }
    PreviewFollows(video, tileFocus.takeIf { inNow })

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.gx), contentPadding = PaddingValues(bottom = 24.dp)) {
        item("greeting") { Greeting(who) }
        item("now") {
            Column(verticalArrangement = Arrangement.spacedBy(8.gx)) {
                LanternHeading("On now for you", Modifier.padding(start = FOCUS_ROOM), note = "still pictures, press OK to tune in")
                if (onNow.isEmpty()) {
                    Text("Channels you watch and your favourites show here.", fontSize = 15.gsp, color = Glass.Dim, modifier = Modifier.padding(start = FOCUS_ROOM, top = 4.gx))
                } else {
                    val row = rememberLazyListState()
                    LazyRow(
                        Modifier.focusRestorer().onFocusChanged { inNow = it.hasFocus }, state = row,
                        horizontalArrangement = Arrangement.spacedBy(16.gx), contentPadding = PaddingValues(start = FOCUS_ROOM, end = 40.dp, top = FOCUS_ROOM, bottom = FOCUS_ROOM),
                    ) {
                        items(onNow, key = { "${it.sourceId}/${it.streamId}" }) { c ->
                            val k = "now/${c.sourceId}/${c.streamId}"
                            LanternChannelTile(
                                c, c.epgId?.let { progs[it] }.orEmpty(), minute, live = false,
                                modifier = entryPoint(target == k),
                                video = video, playing = tileFocus == c,
                                onFocus = { tileFocus = c; lastCard.value = k },
                            ) {
                                // The line's one connection goes to full screen.
                                video.stop()
                                playLive(ctx, c.sourceId, c.categoryId, 0, c.streamId)
                            }
                        }
                    }
                }
            }
        }
        rows.forEach { (title, note, cards) ->
            item(title) {
                Column(verticalArrangement = Arrangement.spacedBy(4.gx)) {
                    LanternHeading(title, Modifier.padding(start = FOCUS_ROOM), note = note)
                    val row = rememberLazyListState()
                    LazyRow(
                        Modifier.focusRestorer(), state = row, horizontalArrangement = Arrangement.spacedBy(16.gx),
                        contentPadding = PaddingValues(start = FOCUS_ROOM, end = 40.dp, top = FOCUS_ROOM, bottom = FOCUS_ROOM),
                    ) {
                        items(cards, key = { it.first.key }) { (x, shelves) ->
                            val k = "$title/${x.key}"
                            VodCard(
                                x, marks, entryPoint(target == k).onFocusChanged { if (it.hasFocus) lastCard.value = k }, LanternPoster,
                                shelves.barOf(x, title), continuing = title == CONTINUE_WATCHING, caption = shelves.leftOf(x, title),
                            )
                        }
                    }
                }
            }
        }
        if (sports.isNotEmpty()) item("sports") {
            Column(verticalArrangement = Arrangement.spacedBy(8.gx)) {
                LanternHeading("Sports", Modifier.padding(start = FOCUS_ROOM), note = "live now")
                LazyRow(
                    Modifier.focusRestorer(), horizontalArrangement = Arrangement.spacedBy(16.gx),
                    contentPadding = PaddingValues(start = FOCUS_ROOM, end = 40.dp, top = FOCUS_ROOM, bottom = FOCUS_ROOM),
                ) {
                    items(sports, key = { "${it.sourceId}/${it.streamId}" }) { c ->
                        val k = "sport/${c.sourceId}/${c.streamId}"
                        LanternChannelTile(
                            c, c.epgId?.let { progs[it] }.orEmpty(), minute, live = true,
                            modifier = entryPoint(target == k), onFocus = { lastCard.value = k },
                        ) { playLive(ctx, c.sourceId, c.categoryId, 0, c.streamId) }
                    }
                }
            }
        }
    }
}

/** "Good evening, Arshad" on the left, the date, time and temperature on the right. */
@Composable
private fun Greeting(who: String?) {
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(15_000); value = System.currentTimeMillis() } }
    val forecast = LocalGlassShell.current?.weather?.forecast
    Row(Modifier.fillMaxWidth().padding(horizontal = FOCUS_ROOM), verticalAlignment = Alignment.CenterVertically) {
        Text(greeting(now, who), fontSize = 17.gsp, fontWeight = FontWeight.SemiBold, color = Glass.Dim, maxLines = 1)
        Spacer(Modifier.weight(1f))
        val date = remember(now / 60_000) { SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(now)) }
        Text(listOfNotNull(date, time(now), forecast?.let { WeatherParse.short(it) }).joinToString("  ·  "), fontSize = 17.gsp, fontWeight = FontWeight.SemiBold, color = Glass.Text, maxLines = 1)
    }
}

/** "Good morning", "Good afternoon" or "Good evening" for [now], with the viewer's name when there is one. */
internal fun greeting(now: Long, who: String?, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
    val hour = Calendar.getInstance(zone).apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)
    val part = when { hour < 5 -> "Good evening"; hour < 12 -> "Good morning"; hour < 17 -> "Good afternoon"; else -> "Good evening" }
    return if (who.isNullOrBlank()) part else "$part, $who"
}

/** What each of [channels] is showing now and next ([NowNext] by guide id), read again every half hour. */
@Composable
internal fun rememberNowOn(channels: List<ChannelEntity>): Map<String, List<NowNext>> {
    val dao = LocalContext.current.app.db.catalog()
    val slot = rememberMinute() / HALF_HOUR_MS
    val ids = remember(channels) { channels.mapNotNull { it.epgId }.distinct() }
    var state by remember { mutableStateOf(emptyMap<String, List<NowNext>>()) }
    LaunchedEffect(ids, slot) {
        if (ids.isEmpty()) return@LaunchedEffect
        val from = System.currentTimeMillis()
        state = withContext(Dispatchers.IO) { ids.chunked(400).flatMap { dao.programmes(it, from, from + 3 * 3_600_000L) }.groupBy { it.epgId } }
    }
    return state
}

/** The sports channels with a game on now ([AirTag.Live]), from the same sort the Sports page uses; read again every quarter hour. */
@Composable
internal fun rememberLiveSports(profile: Profile, setup: ChannelSetup): List<ChannelEntity> {
    val app = LocalContext.current.app
    val dao = app.db.catalog()
    val cats: List<CategoryEntity> = categories(profile, Kind.LIVE)
    var sorted by remember { mutableStateOf<SportGroups?>(null) }
    LaunchedEffect(cats) {
        while (true) {
            sorted = withContext(Dispatchers.IO) { sportsNow(app, dao, cats) }
            delay(RESORT_MS)
        }
    }
    val groups = sorted ?: return emptyList()
    return remember(groups, setup) {
        groups.bySport.values.flatten().distinctBy { "${it.sourceId}/${it.streamId}" }
            .filter { groups.tags["${it.sourceId}/${it.streamId}"] == AirTag.Live }.withoutHidden(setup).take(SPORTS_MAX)
    }
}
