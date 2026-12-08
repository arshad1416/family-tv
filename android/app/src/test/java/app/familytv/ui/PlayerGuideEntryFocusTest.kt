package app.familytv.ui

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import app.familytv.FamilyTvApp
import app.familytv.data.CategoryEntity
import app.familytv.data.ChannelEntity
import app.familytv.data.Kind
import app.familytv.data.ProgrammeEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

/**
 * The guide over full-screen live TV with its programmes arriving after it opened, on the TV's size. The first focus
 * lands on a channel's "No guide information" placeholder; when the guide data arrives those cells are replaced, and
 * the focused one goes with them. Focus must stay on (or come back to) the playing channel's row: on the first
 * channel (the top row) and on a mid-list channel whose next channel has no guide data.
 *
 * The video and overlay are attached by hand (as the player does) from inside the rule's content, so the overlay's
 * ComposeView finds the rule's window recomposer and frame clock rather than the process-wide AndroidUiDispatcher
 * choreographer.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@LooperMode(LooperMode.Mode.PAUSED)
@Config(
    sdk = [34],
    application = FamilyTvApp::class,
    qualifiers = "w960dp-h540dp-land-television",
    shadows = [GlassHomeTest.LazyWorkManager::class],
    instrumentedPackages = ["androidx.work"],
)
class PlayerGuideEntryFocusTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<FamilyTvApp>()
    private val list: ListKey = "s" to "news"
    private val base = (0 until 12).map { ChannelEntity("s", "$it", "Channel ${4437 + it}", 4437 + it, null, "news", null, null, 0, 0) }
    private var channels by mutableStateOf(base)

    @Before
    fun catalog() = runBlocking {
        val dao = app.db.catalog()
        dao.upsertCategories(listOf(CategoryEntity("s", Kind.LIVE, "news", "US| NEWS", 1, 0)))
        dao.upsertChannels(base)
    }

    /**
     * Room answers on its own threads, so give it real time between frames while the rule keeps pumping
     * composition; rule.waitUntil alone only sleeps and never advances the frame clock.
     */
    private fun waitUntil(timeout: Long = 5_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeout
        while (!condition()) {
            assertTrue("condition not met within ${timeout}ms", System.currentTimeMillis() < deadline)
            Thread.sleep(25)
            rule.waitForIdle()
        }
    }

    private lateinit var overlay: ComposeView
    private val picks = mutableListOf<Int>()

    /**
     * Full-screen live TV with [playing] on, and the guide opened over it as the player's Back opens it.
     * The overlay is a ComposeView inside the rule's own content, so it shares the rule's recomposer
     * and frame clock instead of the process-wide AndroidUiDispatcher choreographer.
     */
    private fun openGuide(playing: Int) {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val open = mutableStateOf(false)
        rule.setContent {
            AndroidView(
                factory = { ctx ->
                    FrameLayout(ctx).apply {
                        addView(View(ctx), FrameLayout.LayoutParams(-1, -1)) // the video, which takes no focus on live TV
                        val composeOverlay = ComposeView(ctx).apply {
                            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                            setContent {
                                FamilyTvTheme {
                                    AnimatedVisibility(open.value, enter = fadeIn(tween(300)), exit = fadeOut(tween(300))) {
                                        LiveGuide(
                                            GuideMode.Over, profile = null, playingList = list, channels = channels, playing = playing,
                                            categoriesOpen = false, onCategoriesOpen = {}, onPick = { _, _, i -> picks += i }, onWindow = {},
                                        )
                                    }
                                }
                            }
                        }
                        this@PlayerGuideEntryFocusTest.overlay = composeOverlay
                        addView(composeOverlay, FrameLayout.LayoutParams(-1, -1))
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        rule.waitForIdle()
        // As PlayerController.openBigGuide and syncOverlayFocus do it.
        rule.runOnUiThread {
            open.value = true
            overlay.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            overlay.requestFocus()
        }
        // The guide's data and its entry focus arrive off the main thread, in real time.
        waitUntil { overlay.hasFocus() }
        rule.waitForIdle()
    }

    /**
     * The guide data lands after the guide has opened and focused its placeholders, as it does on a TV. New channel
     * objects bring their guide ids with the programmes, so rememberProgrammes reads them only now.
     */
    private fun loadProgrammes(withGuide: Set<Int>, focused: String) {
        val start = System.currentTimeMillis() / SLOT * SLOT
        runBlocking {
            app.db.catalog().insertProgrammes(
                withGuide.map { i -> ProgrammeEntity(epgId = "epg$i", start = start, stop = start + SLOT, title = "Programme $i", description = null) },
            )
        }
        channels = base.mapIndexed { i, c -> if (i in withGuide) c.copy(epgId = "epg$i") else c }
        // The new cells replace the focused placeholders off the main thread: wait for the row to take focus back.
        waitUntil { focusedTexts().contains(focused) }
    }

    private fun press(code: Int) {
        rule.runOnUiThread {
            rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        rule.waitForIdle()
    }

    private fun texts(): List<String> {
        fun walk(n: SemanticsNode): List<String> = n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } + n.children.flatMap { walk(it) }
        return walk((overlay.getChildAt(0) as RootForTest).semanticsOwner.unmergedRootSemanticsNode)
    }

    /** What the focused cell says: its programme title, or "No guide information" for a channel without guide data. */
    private fun focusedTexts(): List<String> {
        fun focused(n: SemanticsNode): List<SemanticsNode> =
            (if (n.config.getOrElse(SemanticsProperties.Focused) { false }) listOf(n) else emptyList()) + n.children.flatMap { focused(it) }
        fun own(n: SemanticsNode): List<String> = n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } + n.children.flatMap { own(it) }
        return focused((overlay.getChildAt(0) as RootForTest).semanticsOwner.unmergedRootSemanticsNode).flatMap { own(it) }
    }

    @Test
    fun theFirstChannelKeepsFocusWhenItsProgrammesLoadAndUpDownMoveAndScroll() {
        openGuide(playing = 0)
        assertTrue("the guide has the remote's keys", overlay.hasFocus())
        assertTrue("the playing row's placeholder had focus before the guide data arrived", texts().isNotEmpty())
        loadProgrammes((0 until 12).toSet(), "Programme 0")
        assertTrue("focus stays on the playing row once its programmes load: focused=${focusedTexts()} all=${texts()}", focusedTexts().contains("Programme 0"))
        repeat(9) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertTrue("Down moves one row at a time", focusedTexts().contains("Programme 9"))
        // The list scrolled to keep the focused row in sight.
        assertTrue(texts().any { it.contains("Channel 4446") })
        assertTrue(texts().none { it.contains("Channel 4437") })
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue("Up moves back one row", focusedTexts().contains("Programme 8"))
        assertTrue("moving the focus didn't change the channel that plays", picks.isEmpty())
    }

    @Test
    fun theMidListChannelKeepsFocusWhenTheNextRowHasNoGuideData() {
        openGuide(playing = 7)
        loadProgrammes((0 until 12).toSet() - 8, "Programme 7")
        assertTrue("focus stays on the playing row once its programmes load: focused=${focusedTexts()} all=${texts()}", focusedTexts().contains("Programme 7"))
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("Down reaches the next channel, which has no guide data", focusedTexts().contains("No guide information"))
        assertTrue("and the header follows that row", texts().any { it.contains("4445  Channel 4445") })
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue("Up comes back to the playing row", focusedTexts().contains("Programme 7"))
        assertEquals("nothing was tuned by moving focus", emptyList<Int>(), picks)
    }
}
