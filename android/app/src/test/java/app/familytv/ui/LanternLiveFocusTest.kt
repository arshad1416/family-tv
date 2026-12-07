package app.familytv.ui

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.core.app.ApplicationProvider
import app.familytv.FamilyTvApp
import app.familytv.data.CategoryEntity
import app.familytv.data.ChannelEntity
import app.familytv.data.Kind
import app.familytv.portal.DeviceConfig
import app.familytv.portal.Profile
import app.familytv.user.Design
import app.familytv.weather.WeatherTest
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Lantern's Live TV and Sports with the remote only. The page's focus restorer once applied to every channel row
 * (no focus group stood between it and them), so any move into the list, Down, OK or a request, was sent back to
 * the category chip last left: the list could not be reached at all.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = FamilyTvApp::class,
    qualifiers = "w960dp-h540dp-land-television",
    shadows = [GlassHomeTest.LazyWorkManager::class],
    instrumentedPackages = ["androidx.work"],
)
class LanternLiveFocusTest {
    @get:Rule val rule = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<FamilyTvApp>()

    private val channelNames = listOf("BBC News", "Sky News", "NHL Network", "TSN", "CBC News", "CTV News", "CNN", "Fox News")
    private val rail = setOf("Home", "Live TV", "Sports", "Movies", "TV Shows", "Guide", "Settings")
    private var back: OnBackPressedDispatcher? = null

    @Before
    fun catalog() = runBlocking {
        val dao = app.db.catalog()
        fun cat(id: String, name: String, sort: Int) = CategoryEntity("s", Kind.LIVE, id, name, sort, 0)
        dao.upsertCategories(listOf(cat("1", "UK| NEWS ᴴᴰ", 1), cat("2", "CA| SPORTS EN", 2), cat("3", "CA| NEWS EN", 3), cat("4", "US| NEWS", 4)))
        fun ch(id: String, name: String, cat: String, num: Int) = ChannelEntity("s", id, name, num, null, cat, null, null, 0, 0)
        dao.upsertChannels(
            listOf(
                ch("100", "BBC News", "1", 101), ch("101", "Sky News", "1", 102),
                ch("200", "NHL Network", "2", 201), ch("201", "TSN", "2", 202),
                ch("300", "CBC News", "3", 301), ch("301", "CTV News", "3", 302),
                ch("400", "CNN", "4", 401), ch("401", "Fox News", "4", 402),
            ),
        )
        // A fresh saved forecast, so the clock's weather never goes to the network.
        app.glassPrefs.saveWeather(System.currentTimeMillis(), WeatherTest.SAMPLE)
        app.glassPrefs.setDesign(Design.LANTERN)
    }

    @After
    fun classic() {
        app.glassPrefs.setDesign(Design.CLASSIC)
        Tv.design = Design.CLASSIC
    }

    /** Lantern's home moved on to the rail's [dest], waiting for [ready] on its page. */
    private fun open(dest: String, ready: String) {
        Tv.design = Design.LANTERN
        rule.setContent {
            back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            HomeScreen(MainViewModel(app), DeviceConfig(paired = true, profile = Profile()))
        }
        val m = hasText(dest) and hasClickAction()
        rule.waitUntilAtLeastOneExists(m, 20_000)
        // The rail's item, not a chip or row of the same name.
        val left = rule.onAllNodes(m).fetchSemanticsNodes().minBy { it.boundsInRoot.left }
        rule.onNode(SemanticsMatcher("rail $dest") { it.id == left.id }).performClick()
        rule.waitUntilAtLeastOneExists(hasText(ready, substring = true), 20_000)
    }

    private fun chip(name: String): SemanticsNodeInteraction = rule.onNode(hasText(name) and hasClickAction())

    private fun focusChip(name: String) {
        chip(name).requestFocus()
        rule.waitForIdle()
        chip(name).requestFocus()
        rule.waitUntilAtLeastOneExists(isFocused() and hasText(name), 10_000)
        // Resting on a chip picks it.
        settle(1_000)
    }

    private fun settle(ms: Long) {
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    private fun press(key: Key) {
        rule.waitForIdle()
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    private fun focused(): SemanticsNode? = rule.onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()

    private fun SemanticsNode.text(): String = config.getOrElseNullable(SemanticsProperties.Text) { null }?.joinToString().orEmpty()

    private fun onRow(): Boolean = focused()?.text()?.let { t -> channelNames.any { t.contains(it) } } ?: false

    /** Right along the countries until [name]; each one rested on is picked. */
    private fun toCountry(name: String) {
        repeat(4) {
            if (rule.onAllNodes(isFocused() and hasText(name)).fetchSemanticsNodes().isNotEmpty()) return
            press(Key.DirectionRight)
            settle(500)
        }
        rule.waitUntilAtLeastOneExists(isFocused() and hasText(name), 10_000)
    }

    /** Focus is on [text], and still is once the preview and every delayed move have had their time. */
    private fun stillOn(text: String) {
        rule.waitUntilAtLeastOneExists(isFocused() and hasText(text, substring = true), 10_000)
        settle(3_000)
        rule.waitUntilAtLeastOneExists(isFocused() and hasText(text, substring = true), 2_000)
    }

    @Test
    fun downFromAPickedCountryReachesItsChannels() {
        open("Live TV", "NHL Network")
        focusChip("News")
        press(Key.DirectionDown)
        rule.waitUntilAtLeastOneExists(isFocused() and hasText("Canada"), 10_000)
        toCountry("UK")
        rule.waitUntilAtLeastOneExists(hasText("BBC News", substring = true), 10_000)
        press(Key.DirectionDown)
        stillOn("BBC News")
        // On down the list, then back up to the country.
        press(Key.DirectionDown)
        stillOn("Sky News")
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        rule.waitUntilAtLeastOneExists(isFocused() and hasText("UK"), 10_000)
    }

    @Test
    fun upFromTheChannelListReturnsToThePickedCountry() {
        open("Live TV", "NHL Network")
        focusChip("News")
        press(Key.DirectionDown)
        rule.waitUntilAtLeastOneExists(isFocused() and hasText("Canada"), 10_000)
        toCountry("UK")
        rule.waitUntilAtLeastOneExists(hasText("BBC News", substring = true), 10_000)
        press(Key.DirectionDown)
        stillOn("BBC News")
        // On down the list, then back up until focus leaves it.
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        var steps = 0
        while (onRow() && steps++ < 8) {
            press(Key.DirectionUp)
            settle(200)
        }
        // It returns to the picked country, not the nearest chip: resting on that would re-pick it.
        stillOn("UK")
        rule.waitUntilAtLeastOneExists(hasText("BBC News", substring = true), 10_000)
    }

    @Test
    fun backFromTheListGoesToThePickedCountryThenTheRail() {
        open("Live TV", "NHL Network")
        focusChip("News")
        press(Key.DirectionDown)
        rule.waitUntilAtLeastOneExists(isFocused() and hasText("Canada"), 10_000)
        toCountry("UK")
        rule.waitUntilAtLeastOneExists(hasText("BBC News", substring = true), 10_000)
        press(Key.DirectionDown)
        stillOn("BBC News")
        // Back in the list steps out one level, to the picked country.
        rule.runOnUiThread { back!!.onBackPressed() }
        stillOn("UK")
        // Back on a chip keeps today's behaviour: the shell sends focus to the rail's Live TV item.
        rule.runOnUiThread { back!!.onBackPressed() }
        rule.waitUntilAtLeastOneExists(isFocused() and hasText("Live TV"), 10_000)
    }

    @Test
    fun okOnACountryMovesIntoItsChannelsAndStays() {
        open("Live TV", "NHL Network")
        focusChip("News")
        press(Key.DirectionDown)
        rule.waitUntilAtLeastOneExists(isFocused() and hasText("Canada"), 10_000)
        toCountry("UK")
        press(Key.DirectionCenter)
        settle(2_000)
        stillOn("BBC News")
    }

    @Test
    fun aChannelAskedForTakesFocusAndKeepsIt() {
        open("Live TV", "NHL Network")
        focusChip("News")
        press(Key.DirectionDown)
        toCountry("UK")
        val row = hasText("BBC News", substring = true) and hasClickAction()
        rule.waitUntilAtLeastOneExists(row, 10_000)
        rule.onNode(row).requestFocus()
        stillOn("BBC News")
    }

    @Test
    fun sportsDownFromASportReachesItsChannels() {
        open("Sports", "NHL Network")
        focusChip("All sports")
        press(Key.DirectionDown)
        rule.waitUntil(10_000) { onRow() }
        settle(3_000)
        assertTrue("focus left the Sports list: ${focused()?.text()}", onRow())
    }

    /**
     * Random remote presses on Live TV (fixed seeds, so a failure replays). After every press something has focus,
     * and every Down or OK on a country that has channels ends on one of them and stays there.
     */
    @Test
    fun fuzzLiveTvWithTheRemote() {
        open("Live TV", "NHL Network")
        focusChip("All")
        val countries = setOf("Canada", "UK", "USA")
        val keys = listOf(Key.DirectionDown, Key.DirectionDown, Key.DirectionUp, Key.DirectionLeft, Key.DirectionRight, Key.DirectionRight, Key.DirectionCenter)
        for (seed in 1..3) {
            val random = Random(seed)
            repeat(40) { step ->
                val before = focused()?.text().orEmpty()
                val onCountry = before in countries
                val key = keys[random.nextInt(keys.size)]
                // OK on a channel opens full screen, another activity: not this test's subject, so step around it.
                if (key == Key.DirectionCenter && onRow()) return@repeat press(Key.DirectionUp)
                press(key)
                settle(400)
                val now = focused()
                assertTrue("seed $seed step $step: nothing focused after $key from \"$before\"", now != null)
                // Left from the page's first column goes to the rail; step back in so the walk stays on the page.
                if (now!!.text() in rail && now.boundsInRoot.left < 100f) {
                    press(Key.DirectionRight)
                    settle(400)
                }
                if (onCountry && (key == Key.DirectionDown || key == Key.DirectionCenter)) {
                    settle(2_000)
                    assertTrue("seed $seed step $step: $key on country \"$before\" ended on \"${focused()?.text()}\", not a channel", onRow())
                }
            }
        }
    }
}
