package app.familytv.ui

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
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
import app.familytv.data.SeriesEntity
import app.familytv.portal.DeviceConfig
import app.familytv.portal.Profile
import app.familytv.portal.Source
import app.familytv.user.Design
import app.familytv.weather.WeatherTest
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Lantern's rail and a show's page with the remote only. Back to Home left the ring on the page it
 * came from, Left from a page entered the rail at whatever sat beside it, and a show's Play button
 * was off-screen when the episode list arrived after the page had already asked for focus.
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
class LanternRailFocusTest {
    @get:Rule val rule = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<FamilyTvApp>()
    private val server = MockWebServer().apply { start() }
    private val profile = Profile(sources = listOf(Source("s", "xtream", "Line", listOf(server.url("/").toString()), "u", "p")))
    private val showInfo = """
        {"seasons":[{"season_number":1,"overview":"images/noposter.jpg"}],
         "episodes":{"1":[{"id":"71","episode_num":1,"title":"Good News About Hell"},{"id":"72","episode_num":2,"title":"Half Loop"}]}}
    """.trimIndent()

    @Before
    fun catalog() = runBlocking {
        val dao = app.db.catalog()
        dao.upsertCategories(
            listOf(
                CategoryEntity("s", Kind.LIVE, "1", "UK| NEWS ᴴᴰ", 1, 0),
                CategoryEntity("s", Kind.LIVE, "2", "CA| SPORTS EN", 2, 0),
                CategoryEntity("s", Kind.SERIES, "20", "EN - DRAMA", 3, 0),
            ),
        )
        fun channel(id: String, name: String, cat: String, num: Int) = ChannelEntity("s", id, name, num, null, cat, null, null, 0, 0)
        dao.upsertChannels(
            listOf(
                channel("100", "BBC News", "1", 101), channel("101", "Sky News", "1", 102),
                channel("200", "NHL Network", "2", 201), channel("201", "TSN", "2", 202),
            ),
        )
        dao.upsertSeries(listOf(SeriesEntity("s", "7", "EN - Severance", null, "20", null, "8.5", gen = 0)))
        // A fresh saved forecast, so the clock's weather never goes to the network.
        app.glassPrefs.saveWeather(System.currentTimeMillis(), WeatherTest.SAMPLE)
        app.glassPrefs.setDesign(Design.LANTERN)
    }

    @After
    fun reset() {
        server.shutdown()
        app.glassPrefs.setDesign(Design.CLASSIC)
        Tv.design = Design.CLASSIC
    }

    /** Lantern's home moved on to the rail's [dest], waiting for [ready] on its page. */
    private fun open(dest: String, ready: String, profile: Profile = Profile()) {
        Tv.design = Design.LANTERN
        rule.setContent {
            back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            HomeScreen(MainViewModel(app), DeviceConfig(paired = true, profile = profile))
        }
        val m = hasText(dest) and hasClickAction()
        rule.waitUntilAtLeastOneExists(m, 20_000)
        // The rail's item, not a chip or row of the same name.
        val left = rule.onAllNodes(m).fetchSemanticsNodes().minBy { it.boundsInRoot.left }
        rule.onNode(SemanticsMatcher("rail $dest") { it.id == left.id }).performClick()
        rule.waitUntilAtLeastOneExists(hasText(ready, substring = true), 20_000)
    }

    private var back: OnBackPressedDispatcher? = null

    private fun backPress() {
        rule.runOnUiThread { back!!.onBackPressed() }
        rule.waitForIdle()
    }

    private fun press(key: Key) {
        rule.waitForIdle()
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    private fun focused(): SemanticsNode? = rule.onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()

    private fun SemanticsNode.text(): String = config.getOrElseNullable(SemanticsProperties.Text) { null }?.joinToString().orEmpty()

    @Test
    fun backToHomePutsFocusOnTheRailsHome() {
        open("TV Shows", "Severance", profile)
        rule.onNode(hasText("Severance", substring = true) and hasClickAction()).requestFocus()
        rule.waitForIdle()
        // Page to the rail, then the rail's Home.
        backPress()
        rule.waitUntilAtLeastOneExists(isFocused() and hasText("TV Shows"), 10_000)
        backPress()
        rule.waitUntilAtLeastOneExists(isFocused() and hasText("Home"), 10_000)
    }

    @Test
    fun leftFromPageContentEntersTheRailsCurrentPage() {
        open("Live TV", "NHL Network")
        rule.onNode(hasText("All") and hasClickAction()).requestFocus()
        rule.waitForIdle()
        press(Key.DirectionLeft)
        rule.waitUntil(10_000) { focused()?.text() == "Live TV" }
    }

    @Test
    fun openingAShowFocusesPlayOnceItsEpisodesLoad() {
        server.enqueue(MockResponse().setResponseCode(200).setBody(showInfo))
        open("TV Shows", "Severance", profile)
        val card = rule.onNode(hasText("Severance", substring = true) and hasClickAction())
        card.requestFocus()
        rule.waitForIdle()
        card.performClick()
        rule.waitUntilAtLeastOneExists(hasText("Play S1 E1", substring = true), 20_000)
        rule.waitUntilAtLeastOneExists(isFocused() and hasText("Play S1 E1", substring = true), 20_000)
        // A provider's placeholder image path is not a season description.
        assertTrue(
            "the placeholder path is shown as text",
            rule.onAllNodes(hasText("noposter", substring = true)).fetchSemanticsNodes().isEmpty(),
        )
    }
}
