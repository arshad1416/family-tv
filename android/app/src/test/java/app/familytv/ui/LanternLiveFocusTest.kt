package app.familytv.ui

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import app.familytv.data.ChannelEntity
import app.familytv.user.Design
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Lantern's Live TV in miniature, built from the real chips and channel rows: the rail, the category and country chip rows
 * and the channel list beside its preview. The kitchen TV never moved D-pad focus onto a channel row.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w960dp-h540dp-land-television")
class LanternLiveFocusTest {
    @get:Rule val rule = createComposeRule()

    private val channels = (1..20).map { ChannelEntity("s", "$it", "Channel $it", it, null, "c", null, null, 0, 0) }

    @Before fun lantern() { Tv.design = Design.LANTERN }
    @After fun classic() { Tv.design = Design.CLASSIC }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun page() = rule.setContent {
        val toChannels = androidx.compose.runtime.remember { PageEntry() }
        val toCountry = androidx.compose.runtime.remember { PageEntry() }
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.size(80.dp, 500.dp).focusGroup()) { repeat(4) { FocusBox({}, Modifier.size(48.dp).testTag("rail$it")) {} } }
            Box(Modifier.fillMaxSize().restoresFocus(PageEntry())) {
                Column(Modifier.fillMaxSize()) {
                    LazyRow(Modifier.fillMaxWidth().focusRestorer()) {
                        items(listOf("All", "News", "Sports")) { x ->
                            LanternChip(x, x == "All", {}, entryPoint(x == "All").focusProperties { down = toCountry.orNearest }.testTag("genre$x"))
                        }
                    }
                    LazyRow(Modifier.fillMaxWidth().focusRestorer()) {
                        items(listOf("Canada", "USA", "UK")) { x ->
                            LanternChip(x, x == "Canada", {}, Modifier.focusProperties { down = toChannels.orNearest }.then(landing(toCountry, x == "Canada")).testTag("country$x"), small = true)
                        }
                    }
                    Row(Modifier.fillMaxWidth().fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            Box(Modifier.arriveFade(channels)) {
                                LazyColumn(state = rememberLazyListState(), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = BUBBLE_ROOM) {
                                    itemsIndexed(channels, key = { _, c -> c.streamId }) { i, c ->
                                        LanternChannelRow(c, emptyList(), 0L, true, false, landing(toChannels, i == 0).testTag("row$i"), {}, {}) {}
                                    }
                                }
                            }
                        }
                        Column(Modifier.width(300.dp).fillMaxHeight()) {}
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalTestApi::class)
    private fun press(key: Key) { rule.onRoot().performKeyInput { pressKey(key) }; rule.waitForIdle() }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun downFromACountryReachesTheChannels() {
        page()
        rule.onNodeWithTag("countryCanada").requestFocus()
        press(Key.DirectionDown)
        rule.onNode(isFocused()).assert(hasTestTag("row0"))
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun downFromACategoryReachesTheCountries() {
        page()
        rule.onNodeWithTag("genreAll").requestFocus()
        press(Key.DirectionDown)
        rule.onNode(isFocused()).assert(hasTestTag("countryCanada"))
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun downWithinTheListMovesRowToRow() {
        page()
        rule.onNodeWithTag("row0").requestFocus()
        press(Key.DirectionDown)
        rule.onNode(isFocused()).assert(hasTestTag("row1"))
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun rightFromTheRailCanReachTheList() {
        page()
        rule.onNodeWithTag("countryCanada").requestFocus()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        rule.onNode(isFocused()).assert(hasTestTag("row1"))
    }
}
