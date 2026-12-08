package app.familytv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.familytv.app
import app.familytv.data.CategoryEntity
import app.familytv.data.ChannelEntity
import app.familytv.data.Kind
import app.familytv.data.MovieEntity
import app.familytv.data.SeriesEntity
import app.familytv.data.searchChannels
import app.familytv.data.searchMovies
import app.familytv.data.searchSeries
import app.familytv.portal.Profile
import app.familytv.usage.rememberSearchLog
import app.familytv.user.Favourites
import kotlinx.coroutines.delay

private const val LIMIT = 50

private data class Results(
    val q: String = "",
    val channels: List<ChannelEntity> = emptyList(),
    val movies: List<MovieEntity> = emptyList(),
    val series: List<SeriesEntity> = emptyList(),
) {
    val count get() = channels.size + movies.size + series.size
}

@Composable
fun SearchScreen(vm: MainViewModel, profile: Profile) {
    val ctx = LocalContext.current
    val dao = ctx.app.db.catalog()
    val nav = rememberSeriesNav()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var query by rememberSaveable { mutableStateOf("") }
    var typing by remember { mutableStateOf(false) }
    var boxFocused by remember { mutableStateOf(false) }
    var fieldFocused by remember { mutableStateOf(false) }
    val pill = remember { FocusRequester() }
    val field = remember { FocusRequester() }
    val firstResult = remember { FocusRequester() }
    // While the pill is the page's entry point it borrows that requester (a node takes only one).
    val entry = pageEntry()
    val enter = nav.back == null
    val box = if (enter) entry.requester else pill
    var searchTick by remember { mutableIntStateOf(0) }
    var searching by remember { mutableStateOf(false) }
    var firstResultFocused by remember { mutableStateOf(false) }
    val column = rememberLazyListState()
    // The first card of the first row carries this; onFocusChanged says whether the request landed.
    val firstResultCard = Modifier.focusRequester(firstResult).onFocusChanged { firstResultFocused = it.isFocused }

    fun stopTyping() {
        keyboard?.hide()
        typing = false
        runCatching { box.requestFocus() }
    }

    LaunchedEffect(typing) {
        if (typing) {
            runCatching { field.requestFocus() }
            keyboard?.show()
        }
    }
    // A new query's rows begin at their first card, not where the last query left them.
    LaunchedEffect(query) { runCatching { column.scrollToItem(0) } }

    // Results respect hidden categories and the parental lock, like the browse pages.
    fun keys(cats: List<CategoryEntity>) = cats.map { it.sourceId to it.categoryId }.toSet()
    val live = keys(categories(profile, Kind.LIVE))
    val movies = keys(categories(profile, Kind.MOVIE))
    val series = keys(categories(profile, Kind.SERIES))
    val q = query.trim()
    val log = rememberSearchLog()
    val setup = rememberChannelSetup()
    val results by produceState(Results(), q, live, movies, series, setup) {
        delay(300) // let typing settle
        value = if (q.length < 2) Results(q) else {
            val m = dao.searchMovies(q, LIMIT * 3).filter { (it.sourceId to it.categoryId) in movies }.take(LIMIT)
            val s = dao.searchSeries(q, LIMIT * 3).filter { (it.sourceId to it.categoryId) in series }.take(LIMIT)
            Results(
                q,
                dao.searchChannels(q, LIMIT * 3).filter { (it.sourceId to it.categoryId) in live }.withoutHidden(setup).take(LIMIT),
                m, s,
            )
        }
        if (q.length >= 2) log.settled(q, value.count) else log.ended()
    }
    val progs = rememberProgrammes(results.channels)
    val onTv by rememberProgrammeHits(q, live, setup)
    val menus = LocalItemMenus.current
    val favs = rememberFavourites()
    val favKeys = rememberFavouriteKeys(favs)
    val showFavs = ShowFavourites(rememberFavouriteShowRows(favs))
    val openShowMenu = rememberShowMenu(profile)
    val shows = remember(results.series) { groupSeries(results.series) }
    val films = remember(results.movies) { groupMovies(results.movies) }
    val progress = rememberProgress()

    val r = results
    val settled = r.q == q
    val firstRow = if (!settled) null else when {
        r.channels.isNotEmpty() -> "ch"
        onTv.isNotEmpty() -> "tv"
        films.isNotEmpty() -> "mv"
        shows.isNotEmpty() -> "se"
        else -> null
    }

    // Search moves to the first result once the query's results have arrived; a second action
    // (the Fire keyboard fires Search twice) is ignored once focus has left the field.
    fun searchFromField() {
        if (!fieldFocused || searching) return
        searching = true
        firstResultFocused = false
        keyboard?.hide()
        typing = false
        runCatching { box.requestFocus() }
        searchTick++
    }
    // The rows can arrive late or recompose after the first request (programmes, the keyboard
    // hiding), so keep requesting the first result and hold it a few frames once it lands.
    LaunchedEffect(searchTick, r.q) {
        if (searchTick == 0 || !settled) return@LaunchedEffect
        var settledFrames = 0
        repeat(190) {
            if (firstResultFocused) {
                if (++settledFrames >= 6) {
                    searching = false
                    return@LaunchedEffect
                }
            } else {
                settledFrames = 0
                runCatching { column.scrollToItem(0) }
                runCatching { firstResult.requestFocus() }
            }
            withFrameNanos { }
        }
        searching = false
        if (!firstResultFocused) focusManager.moveFocus(FocusDirection.Down)
    }

    val touch = LocalFormFactor.current.touch
    nav.Host(vm, profile) {
        Column {
            PageTitle("Search")
            val shape = RoundedCornerShape(28.dp)
            Box(
                Modifier.then(if (touch) Modifier.fillMaxWidth().widthIn(max = 620.dp) else Modifier.width(620.dp))
                    .onFocusChanged { boxFocused = it.isFocused }
                    .onPreviewKeyEvent { e ->
                        when {
                            typing -> false
                            e.key != Key.DirectionCenter && e.key != Key.Enter -> false
                            e.type == KeyEventType.KeyDown -> true
                            e.type == KeyEventType.KeyUp -> { typing = true; true }
                            else -> false
                        }
                    }
                    .then(if (enter) landing(entry) else Modifier.focusRequester(pill))
                    .clickable(interactionSource = null, indication = null) { typing = true },
            ) {
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(color = Tv.Text, fontSize = 20.sp),
                    cursorBrush = SolidColor(Tv.Accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = { searchFromField() },
                        onDone = { stopTyping() },
                        onNext = { searchFromField() },
                        onPrevious = { stopTyping() },
                    ),
                    modifier = Modifier.fillMaxWidth()
                        .focusRequester(field)
                        .focusProperties { canFocus = typing }
                        .onFocusChanged { fieldFocused = it.isFocused; if (!it.isFocused) typing = false }
                        .onPreviewKeyEvent { e ->
                            val dir = when (e.key) {
                                Key.DirectionUp -> FocusDirection.Up
                                Key.DirectionLeft -> FocusDirection.Left
                                Key.DirectionRight -> FocusDirection.Right
                                else -> null
                            }
                            when {
                                e.key == Key.Back -> { if (e.type == KeyEventType.KeyUp) stopTyping(); true }
                                e.key == Key.DirectionDown -> {
                                    if (e.type == KeyEventType.KeyDown) searchFromField()
                                    true
                                }
                                dir != null -> { if (e.type == KeyEventType.KeyDown) { stopTyping(); focusManager.moveFocus(dir) }; true }
                                else -> false
                            }
                        },
                    decorationBox = { inner ->
                        Box(
                            Modifier.clip(shape).background(Tv.Panel)
                                .border(if (boxFocused || fieldFocused) 3.dp else 1.dp, if (boxFocused || fieldFocused) Tv.Accent else Tv.Line, shape)
                                .padding(horizontal = 24.dp, vertical = 14.dp),
                        ) {
                            if (query.isEmpty()) Text("Channels, what's on, movies or series", fontSize = 20.sp, color = Tv.Muted)
                            inner()
                        }
                    },
                )
            }
            Text(
                if (boxFocused && !touch) "Press OK to type, then Search or Down for results" else "",
                fontSize = 13.sp, color = Tv.Muted, modifier = Modifier.padding(start = 24.dp, top = 6.dp),
            )
            Spacer(Modifier.height(12.dp))
            if (q.length >= 2 && r.channels.isEmpty() && onTv.isEmpty() && films.isEmpty() && shows.isEmpty()) Text("No matches for \"$q\".", fontSize = 17.sp, color = Tv.Muted)
            LazyColumn(state = column, verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
                if (r.channels.isNotEmpty()) item("ch/$q") {
                    Shelf("Channels") {
                        itemsIndexed(r.channels, key = { _, c -> "${c.sourceId}/${c.streamId}" }) { i, c ->
                            ChannelCard(
                                c, c.epgId?.let { progs[it] }?.firstOrNull(),
                                modifier = if (firstRow == "ch" && i == 0) firstResultCard else Modifier,
                                favourite = Favourites.key(Kind.LIVE, c.sourceId, c.streamId) in favKeys,
                                onFavourite = { toggleFavourite(ctx, Kind.LIVE, c.sourceId, c.streamId, c.name) },
                            ) { log.picked(i); playLiveFrom(ctx, c, r.channels) }
                        }
                    }
                }
                if (onTv.isNotEmpty()) item("tv/$q") {
                    Shelf("On TV") {
                        itemsIndexed(onTv, key = { _, h -> "${h.programme.epgId}/${h.programme.start}" }) { i, h ->
                            ProgrammeCard(h, if (firstRow == "tv" && i == 0) firstResultCard else Modifier) { openProgramme(ctx, menus, h) }
                        }
                    }
                }
                if (films.isNotEmpty()) item("mv/$q") {
                    Shelf("Movies") {
                        itemsIndexed(films, key = { _, g -> g.key }) { i, g ->
                            val focus = when {
                                nav.back == g.key -> entryPoint()
                                firstRow == "mv" && i == 0 -> firstResultCard
                                else -> Modifier
                            }
                            MovieCard(g, focus, profile = profile, visible = movies, favKeys = favKeys, progress = progress)
                        }
                    }
                }
                if (shows.isNotEmpty()) item("se/$q") {
                    Shelf("Series") {
                        itemsIndexed(shows, key = { _, g -> g.key }) { i, g ->
                            val on = showFavs.has(g)
                            val focus = when {
                                nav.back == g.key -> entryPoint()
                                firstRow == "se" && i == 0 -> firstResultCard
                                else -> Modifier
                            }
                            PosterCard(
                                g.title, g.poster, focus,
                                favourite = on,
                                onFavourite = { toggleShowFavourite(ctx, g, on) }, onMenu = { openShowMenu(g, on) },
                            ) { log.picked(i); nav.open = g }
                        }
                    }
                }
            }
        }
    }
}
