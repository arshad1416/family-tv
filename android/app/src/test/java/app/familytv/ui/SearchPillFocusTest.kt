package app.familytv.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.core.app.ApplicationProvider
import app.familytv.FamilyTvApp
import app.familytv.data.CategoryEntity
import app.familytv.data.ChannelEntity
import app.familytv.data.Kind
import app.familytv.data.ProgrammeEntity
import app.familytv.portal.DeviceConfig
import app.familytv.portal.Profile
import app.familytv.user.Design
import app.familytv.weather.WeatherTest
import kotlin.math.abs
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
 * The search pills above Live TV and Sports. Search moved focus to whatever sat under the
 * right-aligned pill (the On TV panel) instead of the first channel, and the channel results were
 * squeezed to a sliver between the preview and that panel.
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
class SearchPillFocusTest {
    @get:Rule val rule = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<FamilyTvApp>()

    @Before
    fun catalog() = runBlocking {
        val dao = app.db.catalog()
        dao.upsertCategories(listOf(CategoryEntity("s", Kind.LIVE, "1", "UK| NEWS ᴴᴰ", 1, 0)))
        fun ch(id: String, name: String, num: Int, epg: String) =
            ChannelEntity("s", id, name, num, null, "1", epg, null, 0, 0)
        dao.upsertChannels(
            listOf(
                ch("100", "BBC News", 101, "bbc.uk"),
                ch("101", "Sky News", 102, "sky.uk"),
                ch("102", "CBC News", 103, "cbc.ca"),
                ch("103", "CTV News", 104, "ctv.ca"),
                ch("104", "CNN News", 105, "cnn.us"),
            ),
        )
        val now = System.currentTimeMillis()
        fun show(title: String) = ProgrammeEntity(epgId = "bbc.uk", start = now - 600_000, stop = now + 600_000, title = title, description = null)
        dao.insertProgrammes(listOf(show("News at Nine")))
        app.glassPrefs.saveWeather(System.currentTimeMillis(), WeatherTest.SAMPLE)
        app.glassPrefs.setDesign(Design.LANTERN)
    }

    @After
    fun classic() {
        app.glassPrefs.setDesign(Design.CLASSIC)
        Tv.design = Design.CLASSIC
    }

    private fun openLive() {
        Tv.design = Design.LANTERN
        rule.setContent { HomeScreen(MainViewModel(app), DeviceConfig(paired = true, profile = Profile())) }
        val m = hasText("Live TV") and hasClickAction()
        rule.waitUntilAtLeastOneExists(m, 20_000)
        val left = rule.onAllNodes(m).fetchSemanticsNodes().minBy { it.boundsInRoot.left }
        rule.onNode(SemanticsMatcher("rail Live TV") { it.id == left.id }).performClick()
        rule.waitUntilAtLeastOneExists(hasText("BBC News", substring = true), 20_000)
    }

    /** The result rows: clickable, with "News" in them. The leftmost column is the channel results. */
    private fun resultRows(): List<SemanticsNode> =
        rule.onAllNodes(hasText("News", substring = true) and hasClickAction()).fetchSemanticsNodes()
            .sortedWith(compareBy({ it.boundsInRoot.left }, { it.boundsInRoot.top }))

    private fun focused(): SemanticsNode? = rule.onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()

    private fun text(node: SemanticsNode): String =
        node.config.getOrElseNullable(SemanticsProperties.Text) { null }?.joinToString().orEmpty()

    @Test
    fun searchLandsOnTheFirstChannelAndItsRowIsReadable() {
        openLive()
        val pill = rule.onAllNodes(hasClickAction() and hasAnyDescendant(hasText("Search channels")), useUnmergedTree = true)[0]
        pill.requestFocus()
        rule.waitForIdle()
        rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitUntilAtLeastOneExists(hasSetTextAction() and isFocused(), 10_000)
        rule.onNode(hasSetTextAction()).performTextInput("news")
        // Wait for both panels: before the fix, Search landed on the On TV one instead of a channel.
        rule.waitUntilAtLeastOneExists(hasText("ON TV"), 20_000)
        rule.waitUntil(20_000) { resultRows().isNotEmpty() }
        rule.onNode(hasSetTextAction()).performImeAction()

        // The first channel result takes focus, not a programme on the right.
        rule.waitUntil(20_000) {
            val rows = resultRows()
            val first = rows.firstOrNull() ?: return@waitUntil false
            val f = focused() ?: return@waitUntil false
            abs(f.boundsInRoot.left - first.boundsInRoot.left) < 2f && abs(f.boundsInRoot.top - first.boundsInRoot.top) < 2f
        }
        val rows = resultRows()
        val first = rows.first()
        assertTrue("the focused row is not a channel: ${text(focused()!!)}", text(first).contains("News"))
        assertTrue("the channel row is only ${first.boundsInRoot.width} px wide", first.boundsInRoot.width >= 300f)
    }
}
