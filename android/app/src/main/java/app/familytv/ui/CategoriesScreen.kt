package app.familytv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import app.familytv.app
import app.familytv.FamilyTvApp
import app.familytv.data.CatalogDao
import app.familytv.data.CategoryEntity
import app.familytv.data.ChannelEntity
import app.familytv.data.Kind
import app.familytv.data.displayName
import app.familytv.portal.Profile
import app.familytv.scores.ScoreGame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext

private val SECTIONS = listOf(Kind.LIVE to Page.Live, Kind.MOVIE to Page.Movies, Kind.SERIES to Page.Series)
private const val ADULT_CONTENT = "Adult Content"
/** The Sports tile's value for `kind`: live channels from every sports category, by sport. */
private const val SPORTS = "sports"

/**
 * Pick Live TV, Movies or Series, then one of its categories. When the profile has a parental PIN,
 * each section ends with Adult Content, holding the adult categories; it asks for the PIN until it's
 * entered once (here or in Settings, until the app restarts). Without a PIN there is no Adult
 * Content. Live TV also shows adult live categories once unlocked. Sports lists the live channels of the sports
 * categories by sport ([groupBySport]). Back steps up one level.
 */
@Composable
fun CategoriesScreen(vm: MainViewModel, profile: Profile) {
    var kind by rememberSaveable { mutableStateOf<String?>(null) }
    var catKey by rememberSaveable { mutableStateOf<String?>(null) }
    var sport by rememberSaveable { mutableStateOf<Sport?>(null) }
    // Not saveable: leaving the page closes Adult Content.
    var adult by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    val nav = rememberSeriesNav()
    val ctx = LocalContext.current
    val listKind = if (kind == SPORTS) Kind.LIVE else kind
    val all by remember(listKind) { listKind?.let { ctx.app.db.catalog().categories(it) } ?: flowOf(emptyList()) }
        .collectAsState(initial = emptyList())
    val mine by ctx.app.myCategoryOrder.order.collectAsState()
    val unlocked by ctx.app.adultUnlocked.collectAsState()
    val normal = remember(all, profile, mine) { visibleCategories(all, profile, mine[listKind].orEmpty()) }
    var sports by remember(kind, normal) { mutableStateOf<Map<Sport, List<ChannelEntity>>?>(null) }
    LaunchedEffect(kind, normal) {
        if (kind == SPORTS) sports = withContext(Dispatchers.IO) { sportsNow(ctx.app, ctx.app.db.catalog(), normal).bySport }
    }
    val adults = remember(all, profile, mine) { adultCategories(all, profile, mine[kind].orEmpty()) }
    val cat = (if (adult) adults else normal).firstOrNull { it.chipKey == catKey }
    val section = SECTIONS.firstOrNull { it.first == kind }?.second?.label ?: SPORTS_LABEL.takeIf { kind == SPORTS }
    // On TV, each step down or back up moves focus to the new level's first tile, once it's there.
    val entry = pageEntry()
    var moved by remember { mutableStateOf(false) }
    LaunchedEffect(kind, cat, adult, asking, sport) {
        if (!moved) { moved = true; return@LaunchedEffect }
        repeat(20) { delay(50); if (entry.attached > 0) return@LaunchedEffect entry.focus() }
    }

    nav.Host(vm, profile) {
        BackHandler(enabled = kind != null) {
            when {
                cat != null -> catKey = null
                sport != null -> sport = null
                asking -> asking = false
                adult -> adult = false
                else -> kind = null
            }
        }
        Column {
            val title = listOfNotNull(section, ADULT_CONTENT.takeIf { adult || asking }, cat?.displayName, sport?.label).joinToString("  ›  ")
            if (title.isNotEmpty()) Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 12.dp))
            when {
                section == null -> Tiles(
                    SECTIONS.map { (k, p) -> Tile(p.label, p.icon) { kind = k; adult = false; catKey = null } } +
                        Tile(SPORTS_LABEL, Icons.Filled.Star) { kind = SPORTS; adult = false; catKey = null; sport = null },
                )
                kind == SPORTS -> {
                    val groups = sports
                    val list = sport?.let { groups?.get(it) }
                    when {
                        groups == null -> EmptyState("Finding the sports channels…")
                        list != null -> ChannelPosters(list, "sport/${sport!!.name}")
                        groups.isEmpty() -> EmptyState("No sports channels on this line.")
                        else -> Tiles(groups.map { (s, chs) -> Tile("${s.label} · ${chs.size}") { sport = s } })
                    }
                }
                cat != null -> CategoryPosters(profile, cat, nav)
                asking -> PinPrompt(profile) { ctx.app.adultUnlocked.value = true; asking = false; adult = true }
                else -> {
                    val list = if (adult) adults else normal
                    val tiles = list.map { c -> Tile(c.displayName) { catKey = c.chipKey } } +
                        listOfNotNull(Tile(ADULT_CONTENT, Icons.Filled.Lock) {
                            if (adultOpen(profile, unlocked)) adult = true else asking = true
                        }.takeIf { !adult && adults.isNotEmpty() })
                    if (tiles.isEmpty()) EmptyState(if (adult) "No adult categories on this line." else "No categories on this line.")
                    else Tiles(tiles)
                }
            }
        }
    }
}

private const val SPORTS_LABEL = "Sports"

/**
 * The live channels of the sports categories among [categories] (already filtered and ordered), by
 * the sport each is showing now ([SportNow]): the guide's programme by the word lists, else Jev on
 * the portal, else the channel's name. Live or Replay tags come with the games.
 */
internal suspend fun sportsNow(app: FamilyTvApp, dao: CatalogDao, categories: List<CategoryEntity>, now: Long = System.currentTimeMillis()): SportGroups {
    val picked = categories.filter { Sport.isSportsCategory(it.name) }
    val channels = picked.groupBy { it.sourceId }.flatMap { (src, cats) ->
        cats.map { it.categoryId }.distinct().chunked(500).flatMap { dao.channelsIn(src, it) }
    }
    val onAir = runCatching {
        channels.mapNotNull { it.epgId }.distinct().chunked(500).flatMap { dao.onAir(it, now) }.associateBy { it.epgId }
    }.getOrDefault(emptyMap())
    // Only what the word lists can't place goes to Jev, once per title.
    val unsure = onAir.values.filter { SportNow.askable(it.title) && SportNow.byRules(it.title, it.category) == null }
    val labels = if (unsure.isEmpty()) emptyMap() else app.sportLabels.labelsFor(
        unsure.map { it.title to it.category },
        unsure.associate { SportNow.key(it.title, it.category) to it.description },
    )
    val games = HashMap<String, ScoreGame?>()
    val names = picked.associate { (it.sourceId to it.categoryId) to it.name }
    val spots = HashMap<ChannelEntity, SportSpot>()
    for (ch in channels) {
        val cat = names[ch.sourceId to ch.categoryId] ?: continue
        val p = ch.epgId?.let { onAir[it] }
        val label = p?.let { labels[SportNow.key(it.title, it.category)] }
        var spot = SportNow.place(ch.name, cat, p, label) ?: continue
        // No Live or Replay from the guide or title: today's scoreboard may know the game.
        if (p != null && spot.tag == null && spot.sport != Sport.Shows) {
            val sport = spot.sport
            val game = games.getOrPut(p.title) { runCatching { app.liveScores.gameFor(p.title, sport) }.getOrNull() }
            if (game != null) spot = SportNow.place(ch.name, cat, p, label, game) ?: spot
        }
        spots[ch] = spot
    }
    val until = onAir.values.mapNotNull { it.stop.takeIf { stop -> stop > now } }.minOrNull()
    return groupBySportNow(picked, channels) { ch, _ -> spots[ch] }.copy(until = until)
}

private class Tile(val label: String, val icon: ImageVector? = null, val onClick: () -> Unit)

@Composable
private fun Tiles(tiles: List<Tile>) {
    val phone = LocalFormFactor.current == FormFactor.Phone
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (phone) 150.dp else 220.dp),
        contentPadding = PaddingValues(start = FOCUS_ROOM, top = FOCUS_ROOM, end = FOCUS_ROOM, bottom = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(tiles, key = { i, t -> "$i/${t.label}" }) { i, t ->
            FocusBox(onClick = t.onClick, modifier = entryPoint(i == 0).fillMaxWidth().height(if (phone) 64.dp else 72.dp), contentAlignment = Alignment.CenterStart) { _ ->
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    t.icon?.let { Icon(it, contentDescription = null, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(12.dp)) }
                    Text(t.label, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
