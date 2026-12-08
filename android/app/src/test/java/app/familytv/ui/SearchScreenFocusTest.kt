package app.familytv.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.core.app.ApplicationProvider
import app.familytv.FamilyTvApp
import app.familytv.data.CategoryEntity
import app.familytv.data.ChannelEntity
import app.familytv.data.Kind
import app.familytv.data.MovieEntity
import app.familytv.data.ProgrammeEntity
import app.familytv.data.searchMovies
import app.familytv.portal.Profile
import app.familytv.user.Design
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The Lantern Search page with the remote only. The field was the page's entry point, so focus alone
 * opened the keyboard; Search moved focus to whatever card sat under the pill, and a new query kept
 * the rows where the last one left them.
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
class SearchScreenFocusTest {
    @get:Rule val rule = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<FamilyTvApp>()
    private val entry = PageEntry()

    @Before
    fun catalog() = runBlocking {
        val dao = app.db.catalog()
        dao.upsertCategories(listOf(CategoryEntity("s", Kind.MOVIE, "10", "EN - ACTION", 1, 0)))
        fun movie(id: String, name: String) = MovieEntity("s", id, name, null, "10", "8.1", "mp4", null, 1, 0, titleKey = name.lowercase())
        val stars = listOf("Star Wars", "Star Trek", "Star Lord", "Star Gate", "Star Dust", "Star Fish", "Star Fox", "Star Man")
        val thes = listOf("The Irishman", "The Matrix", "The Godfather", "The Thing", "The Fly", "The Bat", "The Cat", "The Dog")
        dao.upsertMovies(stars.mapIndexed { i, n -> movie("1$i", n) } + thes.mapIndexed { i, n -> movie("2$i", n) })
        Tv.design = Design.CLASSIC
    }

    @After
    fun reset() {
        app.glassPrefs.setDesign(Design.CLASSIC)
        Tv.design = Design.CLASSIC
    }

    private fun open() {
        rule.setContent {
            CompositionLocalProvider(LocalPageEntry provides entry) {
                SearchScreen(MainViewModel(app), Profile())
            }
        }
        rule.waitUntilAtLeastOneExists(hasText("Channels, what's on, movies or series"), 20_000)
    }

    private fun pill(): SemanticsNodeInteraction =
        rule.onAllNodes(hasClickAction() and hasAnyDescendant(hasSetTextAction()), useUnmergedTree = true).onFirst()

    private fun typing(): Boolean = rule.onAllNodes(isFocused() and hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()

    private fun type(query: String) {
        rule.waitUntilAtLeastOneExists(hasSetTextAction() and isFocused(), 10_000)
        rule.onNode(hasSetTextAction()).performTextInput(query)
        rule.waitForIdle()
    }

    private fun search() {
        rule.onNode(hasSetTextAction()).performImeAction()
        rule.waitForIdle()
    }

    /** The leftmost card of the row whose title contains [word]. */
    private fun leftmost(word: String): SemanticsNode {
        val m = hasClickAction() and hasAnyDescendant(hasText(word, substring = true))
        rule.waitUntil(20_000) { rule.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        return rule.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes().minBy { it.boundsInRoot.left }
    }

    private fun focused(): SemanticsNode? = rule.onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()

    private fun waitOn(card: SemanticsNode) = rule.waitUntil(10_000) {
        val f = focused() ?: return@waitUntil false
        abs(f.boundsInRoot.left - card.boundsInRoot.left) < 2f && abs(f.boundsInRoot.top - card.boundsInRoot.top) < 2f
    }

    @Test
    fun focusingTheBoxLeavesTheKeyboardClosed() {
        open()
        // The page's entry point is the pill, so coming in from the rail lands there, not in the field.
        rule.runOnUiThread { entry.requester.requestFocus() }
        rule.waitForIdle()
        assertTrue("the entry point focused nothing", rule.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty())
        assertFalse("focus went into the text field", typing())
        // OK opens it, then Back leaves focus on the box, not the rail's last item.
        rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitUntil(5_000) { typing() }
        rule.onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Back) }
        rule.waitUntil(5_000) { !typing() }
        rule.onNode(isFocused()).assertIsFocused()
    }

    @Test
    fun searchLandsOnTheFirstCardOfTheFirstRow() {
        open()
        pill().requestFocus()
        rule.waitForIdle()
        rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        type("star")
        search()
        waitOn(leftmost("Star"))
    }

    @Test
    fun aNewQueryStartsTheRowAtItsFirstCard() {
        open()
        pill().requestFocus()
        rule.waitForIdle()
        rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        type("star")
        search()
        waitOn(leftmost("Star"))
        // Scroll along the row, then type a new query without pressing Search.
        repeat(4) {
            rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) }
            rule.waitForIdle()
        }
        pill().requestFocus()
        rule.waitForIdle()
        rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitUntilAtLeastOneExists(hasSetTextAction() and isFocused(), 10_000)
        rule.onNode(hasSetTextAction()).performTextClearance()
        rule.onNode(hasSetTextAction()).performTextInput("the")
        // The row begins again at its first card, not where "star" left it.
        val expected = groupMovies(runBlocking { app.db.catalog().searchMovies("the", 150) }).first().title
        rule.waitUntil(20_000) { rule.onAllNodes(hasText(expected)).fetchSemanticsNodes().isNotEmpty() }
        val starts = rule.onAllNodes(hasText(expected)).fetchSemanticsNodes().map { it.boundsInRoot.left }
        assertTrue("the row kept its old scroll: $starts", starts.any { it >= 0f })
    }

    /**
     * Search again while the results column sits scrolled down: the first row is not composed, so a
     * one-shot request that only checks it didn't throw gives up and lands on a lower row.
     */
    @Test
    fun aSearchWithTheRowsScrolledAwayStillLandsOnTheFirstRow() {
        runBlocking {
            val dao = app.db.catalog()
            dao.upsertCategories(listOf(CategoryEntity("s", Kind.LIVE, "1", "UK| NEWS", 1, 0)))
            dao.upsertChannels((0 until 12).map { ChannelEntity("s", "n$it", "News Network $it", 100 + it, null, "1", "epg$it", null, 0, 0) })
            val now = System.currentTimeMillis()
            dao.insertProgrammes((0 until 12).map { ProgrammeEntity(epgId = "epg$it", start = now - 60_000, stop = now + 3_600_000, title = "News Hour $it", description = null) })
            dao.upsertMovies((0 until 8).map { MovieEntity("s", "m$it", "News Film $it", null, "10", "7.0", "mp4", null, 1, 0, titleKey = "news film $it") })
        }
        open()
        pill().requestFocus()
        rule.waitForIdle()
        rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        type("news")
        search()
        waitOn(leftmost("News Network"))

        // Walk down into the lower rows: the column scrolls and the Channels row leaves composition.
        repeat(3) {
            rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
            rule.waitForIdle()
        }
        val lower = focused()
        assertTrue("the results did not scroll", lower != null && lower.boundsInRoot.top > 250f)

        // Search the same query again from the box: the first row must be brought back and focused.
        pill().requestFocus()
        rule.waitForIdle()
        rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitUntilAtLeastOneExists(hasSetTextAction() and isFocused(), 10_000)
        rule.onNode(hasSetTextAction()).performImeAction()
        waitOn(leftmost("News Network"))
        val first = leftmost("News Network")
        assertTrue("the Channels row is off screen at ${first.boundsInRoot.top}", first.boundsInRoot.top in 0f..250f)
    }
}
