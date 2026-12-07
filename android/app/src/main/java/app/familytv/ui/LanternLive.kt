package app.familytv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.tv.material3.Text
import app.familytv.portal.Profile

/** A category chip's text: "All countries" for the whole line, a group by its name, the rest as they are. */
internal fun genreLabel(entry: String, groupName: String?): String = when {
    entry == ALL -> "All"
    groupName != null -> groupName
    else -> entry
}

/** A country chip's text: the "All Countries" entry (Favourites and groups hold one list) reads "All countries". */
internal fun countryLabel(entry: String): String = if (entry == ALL) "All countries" else entry

/**
 * Live TV, Lantern's way: a row of category chips (All, Favourites, your groups, News, Sports, Movies, Kids...), a Country row
 * under it, then the channel list with the focused channel's picture and guide at its right. It reads what the glass Live
 * TV does ([rememberLiveBrowse]), keeps Networks first for Canada and the USA, and browses as focus rests on a chip. OK on a
 * country moves into the list, OK on a channel watches it full screen (the preview stops first).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun LanternLiveBrowser(profile: Profile) {
    val b = rememberLiveBrowse(profile) ?: return EmptyState("No channels on this line.")
    val hoverGenre = remember { mutableStateOf<String?>(null) }
    val hoverCountry = remember { mutableStateOf<String?>(null) }
    FollowFocus(hoverGenre) { if (it != b.g) b.pickGenre(it) }
    FollowFocus(hoverCountry) { if (it != b.c) b.pickCountry(it) }
    // OK on a country moves focus into its channel list, once the list has its rows.
    val toChannels = remember { PageEntry() }
    // Down from a category goes to the chosen country: by position it skipped the country row for the channel list.
    val toCountry = remember { PageEntry() }
    val intoList = rememberGoToChannels(toChannels, b.c, b.channels, b.loading)
    // Up from the countries goes to the chosen category, as Up from the list's top row goes to the chosen country, so
    // passing over another chip never picks it. Back steps up the same way: the list to its country, then the rail.
    val toGenre = LocalPageEntry.current
    var inList by remember { mutableStateOf(false) }
    BackHandler(enabled = inList) { toCountry.focus() }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.gx)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.gx)) {
            LazyRow(
                Modifier.weight(1f).focusRestorer().onFocusChanged { if (!it.hasFocus) hoverGenre.value = null },
                horizontalArrangement = Arrangement.spacedBy(12.gx), contentPadding = PaddingValues(horizontal = 6.gx, vertical = 6.gx),
            ) {
                items(b.genres, key = { it }) { x ->
                    val group = if (x.startsWith(GROUP_PREFIX)) b.setup.group(x.removePrefix(GROUP_PREFIX))?.name else null
                    LanternChip(genreLabel(x, group), x == b.g, { b.pickGenre(x) }, entryPoint(x == b.g).focusProperties { down = toCountry.orNearest }, onFocus = { hoverGenre.value = x })
                }
            }
            if (b.g == ALL && hasNetworks(b.c)) Text("Sort: Networks first", fontSize = 14.gsp, color = Glass.Dim, maxLines = 1)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.gx)) {
            LanternEyebrow("Country", color = Glass.Dim)
            LazyRow(
                Modifier.weight(1f).focusRestorer().onFocusChanged { if (!it.hasFocus) hoverCountry.value = null },
                horizontalArrangement = Arrangement.spacedBy(12.gx), contentPadding = PaddingValues(horizontal = 6.gx, vertical = 6.gx),
            ) {
                items(b.countries, key = { it }) { x ->
                    LanternChip(
                        countryLabel(x), x == b.c, { b.pickCountry(x); if ((b.counts[x] ?: 0) > 0) intoList(x) },
                        Modifier
                            // While the channels load there is no row for `down` to reach, so Down acts as OK.
                            .onPreviewKeyEvent { e ->
                                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown && toChannels.attached == 0 && (b.counts[x] ?: 0) > 0) {
                                    b.pickCountry(x); intoList(x); true
                                } else false
                            }
                            .focusProperties { down = toChannels.orNearest; up = toGenre.orNearest }.then(landing(toCountry, x == b.c)), small = true, onFocus = { hoverCountry.value = x },
                    )
                }
            }
        }
        ChannelBrowser(
            b.channels, b.favKeys, Modifier.weight(1f).fillMaxWidth().onFocusChanged { inList = it.hasFocus }, side = false, header = null, loading = b.loading,
            arrival = toChannels, upTo = toCountry, backTo = profile, inGroup = b.group,
        )
    }
}

/**
 * Lantern's Settings: the four sections as a list at the left and the open one's panels at the right. Moving focus onto a section
 * opens it once focus rests there; OK opens it at once.
 */
@Composable
internal fun LanternSettings(sections: List<Pair<String, @Composable () -> Unit>>) {
    var open by rememberSaveable { mutableIntStateOf(0) }
    val hover = remember { mutableStateOf<Int?>(null) }
    FollowFocus(hover) { open = it }
    val shown = sections[open.coerceIn(0, sections.lastIndex)]
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(24.gx)) {
        Column(Modifier.width(300.gx), verticalArrangement = Arrangement.spacedBy(8.gx)) {
            sections.forEachIndexed { i, (title, _) ->
                GlassRowItem(title, i == open, { open = i }, entryPoint(i == open), onFocus = { hover.value = i })
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.gx)) {
            Text(shown.first, fontSize = 22.gsp, fontWeight = FontWeight.Bold, fontFamily = HeadingFont, color = Glass.Text)
            shown.second()
            Spacer(Modifier.height(32.gx))
        }
    }
}
