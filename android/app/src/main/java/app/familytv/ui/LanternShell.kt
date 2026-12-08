package app.familytv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text
import app.familytv.app
import app.familytv.data.Kind
import app.familytv.portal.DeviceConfig
import app.familytv.portal.Profile
import app.familytv.usage.TrackScreen
import app.familytv.usage.Usage
import kotlinx.coroutines.delay

/** Lantern's left rail, top to bottom, and the page each one opens (Movies, TV Shows, Live TV and Sports reuse their glass tab's search and usage; Search searches them all). */
internal enum class LanternDest(val label: String, val tab: GlassTab?, val usage: Usage.Screen, private val path: String) {
    Home("Home", GlassTab.Home, Usage.Screen.HOME, "M3 11l9-7 9 7v9h-6v-6H9v6H3z"),
    /** Everything at once: channels, what's on, films and shows ([SearchScreen]). The other pages' own boxes search just that page. */
    Search("Search", null, Usage.Screen.SEARCH, "M11 4a7 7 0 1 0 0 14a7 7 0 0 0 0-14zM16 16l5 5"),
    Live("Live TV", GlassTab.Live, Usage.Screen.LIVE, "M3 6h18v12H3zM8 21h8M10 10l5 2-5 2z"),
    Sports("Sports", GlassTab.Sports, Usage.Screen.SPORTS, "M12 3l2.6 5.6 6.1.7-4.5 4.2 1.2 6L12 16.5l-5.4 3 1.2-6L3.3 9.3l6.1-.7z"),
    Movies("Movies", GlassTab.Movies, Usage.Screen.MOVIES, "M4 4h16v16H4zM4 9h16M4 15h16M9 4v16M15 4v16"),
    Series("TV Shows", GlassTab.Series, Usage.Screen.SERIES, "M12 3l9 5-9 5-9-5zM3 13l9 5 9-5M3 17l9 5 9-5"),
    Guide("Guide", null, Usage.Screen.GUIDE, "M3 5h18M3 12h18M3 19h18M8 5v14"),
    Settings("Settings", null, Usage.Screen.SETTINGS, "M4 7h10M18 7h2M4 17h2M10 17h10M14 4v6M6 14v6"),
    ;

    /** The rail's line icon (the board's own, drawn as strokes). */
    val icon: ImageVector by lazy { lanternIcon(name, path) }
}

internal fun lanternIcon(name: String, path: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(
            PathParser().parsePathString(path).toNodes(), stroke = SolidColor(Color.White), strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        )
        .build()

private val TowerIcon: ImageVector by lazy { lanternIcon("Tower", "M9 3h6M8 7h8l2 11H6zM10 21h4M12 11v3") }

/**
 * The Lantern look's home (design == LANTERN; Classic keeps [GlassHome]): a left rail of Home, Search, Live TV, Sports, Movies,
 * TV Shows, Guide and Settings over each one's page. OK on a rail item opens its page and moves into it, Right goes into the open page, Back from a page to the
 * rail, Back on another item to Home, and Back on Home asks before leaving. Each page keeps its place while another is open.
 * It uses the same shell as the glass home, so every page that reads the shell (search, the dark pages, the bar) works unchanged.
 */
@Composable
internal fun LanternHome(vm: MainViewModel, config: DeviceConfig) {
    val app = LocalContext.current.app
    val base = config.profile ?: Profile()
    val viewerTick by app.viewers.changes.collectAsState()
    val viewer = remember(viewerTick) { app.viewers.current() }
    val hasViewers = remember(viewerTick) { app.viewers.all().isNotEmpty() }
    val profile = remember(base, viewerTick) { app.viewers.apply(base) }
    var picking by remember { mutableStateOf(false) }
    var dest by rememberSaveable { mutableStateOf(LanternDest.Home) }
    val queries = GlassTab.entries.associateWith { rememberSaveable(key = "lantern/query/${it.name}") { mutableStateOf("") } }
    val railFocus = remember { LanternDest.entries.associateWith { FocusRequester() } }
    val pageFocus = remember { FocusRequester() }
    val entry = remember { PageEntry() }
    val glow = remember { mutableStateOf(LanternAmber) }
    val barHidden = remember { mutableStateOf(false) }
    val darkPages = remember { mutableIntStateOf(0) }
    val saverState = remember { mutableStateOf(false) }
    var saver by saverState
    val weather = rememberGlassWeather()
    val shell = remember { GlassShell(queries, glow, barHidden, darkPages, mutableStateOf(null), saverState, weather = weather) }
    val prefs = app.glassPrefs
    var railFocused by remember { mutableStateOf(false) }
    var railAt by remember { mutableStateOf<LanternDest?>(null) }
    var anyFocused by remember { mutableStateOf(false) }
    var exitAsk by remember { mutableStateOf(false) }
    val focusRail = { runCatching { railFocus.getValue(dest).requestFocus() } }
    // OK on a rail item opens its page and moves into it, once the page is there to take focus.
    var entering by remember { mutableIntStateOf(0) }
    LaunchedEffect(entering) {
        if (entering == 0) return@LaunchedEffect
        // A page still reading its rows has nothing to focus yet: ask until focus has left the rail.
        repeat(20) { delay(50); runCatching { pageFocus.requestFocus() }; if (!railFocused) return@LaunchedEffect }
    }
    // Back to Home also moves the ring there, once the page under has changed.
    var backHome by remember { mutableIntStateOf(0) }
    LaunchedEffect(backHome) {
        if (backHome == 0) return@LaunchedEffect
        repeat(20) {
            if (railAt == LanternDest.Home) return@LaunchedEffect
            runCatching { railFocus.getValue(LanternDest.Home).requestFocus() }
            delay(20)
        }
    }

    // Back from a page goes to the rail; on the rail it goes to Home, and on Home it asks before leaving.
    BackHandler(enabled = anyFocused && !railFocused && !barHidden.value) { Usage.log(Usage.Action.BACK); focusRail() }
    val search = dest.tab?.let { queries.getValue(it) }
    BackHandler(enabled = railFocused && search != null && search.value.isNotEmpty()) { search?.value = "" }
    BackHandler(enabled = (railFocused || !anyFocused) && !barHidden.value && dest != LanternDest.Home && search?.value.isNullOrEmpty()) { dest = LanternDest.Home; backHome++ }
    BackHandler(enabled = (railFocused || !anyFocused) && !barHidden.value && dest == LanternDest.Home) { exitAsk = true }
    LaunchedEffect(Unit) { delay(50); focusRail() }

    // The screensaver, as on the glass home: after Settings' minutes without a key, unless a preview is playing.
    val idle = remember { IdleCount() }
    val view = LocalView.current
    DisposableEffect(view) { onDispose { view.keepScreenOn = false } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val watch = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) idle.backInFront() }
        lifecycle.addObserver(watch)
        onDispose { lifecycle.removeObserver(watch) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            val after = prefs.saverMinutes.value * 60_000L
            view.keepScreenOn = after > 0 && idle.ms < after + SAVER_HOLD_MS
            delay(IDLE_STEP_MS)
            if (idle.step(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED), after) && !saver && !LivePreview.anyActive) saver = true
        }
    }

    val still = rememberReducedMotion()
    val pages = rememberSaveableStateHolder()
    val palette = GlassPalette.Lantern
    CompositionLocalProvider(
        LocalGlass provides true,
        LocalReducedMotion provides still,
        LocalGlassScale provides rememberGlassScale(),
        LocalBigTiles provides profile.kidsOnly,
        LocalGlassShell provides shell,
        LocalPageEntry provides entry,
        LocalGlassPalette provides palette,
        LocalContentColor provides palette.text,
    ) {
        GlassBackground(glow.value) {
            Box(
                Modifier.fillMaxSize().onPreviewKeyEvent { e ->
                    idle.ms = 0
                    when {
                        saver && e.type == KeyEventType.KeyDown -> { saver = false; idle.waking = true; true }
                        idle.waking -> { if (e.type == KeyEventType.KeyUp) idle.waking = false; true }
                        else -> false
                    }
                },
            ) {
                // Inside the TV's overscan safe zone (48 dp across, 27 dp at the top and bottom).
                Row(
                    Modifier.fillMaxSize().padding(start = 48.dp, end = 48.dp, top = 27.dp, bottom = 18.dp).onFocusChanged { anyFocused = it.hasFocus },
                    horizontalArrangement = Arrangement.spacedBy(24.gx),
                ) {
                    // A film's or show's page, with its own header, takes the whole screen.
                    if (!barHidden.value) {
                        LanternRail(
                            dest, railFocus, pageFocus, { dest = it; entering++ }, viewer?.name, { picking = true }.takeIf { hasViewers },
                            onFocus = { railAt = it },
                            modifier = Modifier.onFocusChanged { railFocused = it.hasFocus },
                        )
                    }
                    // The restorer needs its own focus group. Without one its "enter" applied to every focusable below
                    // that had no group of its own, the Live TV channel rows among them: any move into the list (Down,
                    // OK on a country, a request) was turned back to the category chip last left (LanternLiveFocusTest).
                    Box(Modifier.weight(1f).fillMaxHeight().focusRequester(pageFocus).restoresFocus(entry).focusGroup()) {
                        pages.SaveableStateProvider(dest.name) {
                            TrackScreen(dest.usage)
                            LanternPage(dest, vm, config, profile, viewer?.name)
                        }
                    }
                }
                if (exitAsk) {
                    val activity = LocalContext.current.findActivity()
                    ExitPrompt(onStay = { exitAsk = false; focusRail() }, onLeave = { activity?.finish() })
                }
                if (picking) ViewerPicker(base, viewer, onDone = { picking = false; focusRail() })
                if (saver) Screensaver(profile, weather)
            }
        }
    }
}

/** One destination's page, under its title with the clock and (for Live TV, Sports, Movies and TV Shows) the search box. */
@Composable
private fun LanternPage(dest: LanternDest, vm: MainViewModel, config: DeviceConfig, profile: Profile, who: String?) {
    val shell = LocalGlassShell.current
    val tab = dest.tab
    val query = tab?.let { shell?.queries?.get(it) }
    val titled = dest != LanternDest.Home && !(shell?.barHidden?.value ?: false)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.gx)) {
        if (titled) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.gx)) {
                Text(dest.label, fontSize = 34.gsp, fontWeight = FontWeight.Bold, fontFamily = HeadingFont, color = Glass.Text, maxLines = 1)
                Spacer(Modifier.weight(1f))
                GlassClock()
                if (query != null && tab != null) GlassSearchBox(query.value, { query.value = it }, tab.searchHint, result = if (query.value.trim().length >= 2) pageEntry() else null)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (tab != null) GlassGlow(tab.glow)
            when (dest) {
                LanternDest.Home -> LanternMain(vm, profile, who)
                LanternDest.Search -> SearchScreen(vm, profile)
                LanternDest.Live -> LiveTab(vm, profile)
                LanternDest.Sports -> SportsTab(profile)
                LanternDest.Movies -> VodTab(vm, profile, Kind.MOVIE)
                LanternDest.Series -> VodTab(vm, profile, Kind.SERIES)
                LanternDest.Guide -> GuideScreen(vm, profile)
                LanternDest.Settings -> SettingsScreen(vm, config)
            }
        }
    }
}

/**
 * The left rail: the lantern mark, then an icon and label for each destination (the chosen one filled amber), and at the foot who is
 * watching when this TV has viewers. Right goes into the page; focus alone doesn't change the page, OK does (and moves into it).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun LanternRail(
    selected: LanternDest,
    focus: Map<LanternDest, FocusRequester>,
    toPage: FocusRequester,
    onPick: (LanternDest) -> Unit,
    who: String?,
    onWho: (() -> Unit)?,
    onFocus: (LanternDest) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(26.gx)
    Column(
        modifier.width(108.gx).fillMaxHeight().background(Glass.Fill, shape).border(1.dp, Glass.Line, shape)
            .focusProperties { enter = { focus.getValue(selected) } }.focusGroup().padding(vertical = 18.gx),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.gx),
    ) {
        Box(Modifier.size(40.gx).background(LanternAmber, RoundedCornerShape(12.gx)), contentAlignment = Alignment.Center) {
            Icon(TowerIcon, contentDescription = "Family TV", tint = Color(0xFF1A1206), modifier = Modifier.size(22.gx))
        }
        Spacer(Modifier.height(10.gx))
        LanternDest.entries.forEach { d ->
            val on = d == selected
            FocusBox(
                onClick = { onPick(d) }, scale = 1.05f, shape = RoundedCornerShape(16.gx), color = if (on) Glass.Selected else Color.Transparent,
                modifier = Modifier.size(92.gx, 62.gx).focusRequester(focus.getValue(d)).focusProperties { right = toPage }
                    .onFocusChanged { if (it.isFocused) onFocus(d) },
                contentAlignment = Alignment.Center,
            ) { focused ->
                val ink = when { on -> Glass.OnSelected; focused -> Glass.Text; else -> Glass.Dim }
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.gx)) {
                    Icon(d.icon, contentDescription = null, tint = ink, modifier = Modifier.size(24.gx))
                    Text(d.label, fontSize = 14.gsp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, textAlign = TextAlign.Center, color = ink)
                }
            }
        }
        Spacer(Modifier.weight(1f))
        if (onWho != null) {
            FocusBox(
                onClick = onWho, shape = CircleShape, scale = 1.06f, color = Glass.Raised,
                modifier = Modifier.size(44.gx).border(2.dp, Glass.Line, CircleShape).focusProperties { right = toPage },
                contentAlignment = Alignment.Center,
            ) {
                val initial = who?.firstOrNull()?.uppercaseChar()
                if (initial != null) Text("$initial", fontSize = 16.gsp, fontWeight = FontWeight.Bold, color = Glass.Text)
                else Icon(Icons.Filled.Person, contentDescription = "Who's watching?", tint = Glass.Text, modifier = Modifier.size(22.gx))
            }
        }
    }
}
