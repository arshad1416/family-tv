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
import androidx.compose.runtime.mutableStateOf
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
 * The guide over full-screen live TV, opened the way the player opens it: the overlay's ComposeView is switched from
 * blocking focus to taking it, and asked for focus, before the guide is composed; no other view in the window holds
 * focus (live TV keeps none). The guide's categories load a moment after it opens. It once rebuilt its channel list
 * when they did, while that list held focus, which left no view focused: Up and Down then reached the player, which
 * ignores them while the guide is open, so the guide sat still on its first rows.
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
class PlayerGuideScrollTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<FamilyTvApp>()
    private val list: ListKey = "s" to "news"
    private val channels = (0 until 12).map { ChannelEntity("s", "$it", "Channel ${4437 + it}", 4437 + it, null, "news", null, null, 0, 0) }

    @Before
    fun catalog() = runBlocking {
        val dao = app.db.catalog()
        dao.upsertCategories(listOf(CategoryEntity("s", Kind.LIVE, "news", "US| NEWS", 1, 0)))
        dao.upsertChannels(channels)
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
                        this@PlayerGuideScrollTest.overlay = composeOverlay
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

    /** OK on the guide's focused row picks it; nothing is picked (or played) before that. */
    private fun okPicks(): Int {
        assertTrue("nothing plays before OK", picks.isEmpty())
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(1, picks.size)
        return picks.single()
    }

    @Test
    fun downAndUpMoveThroughTheChannelsWhenTheFirstIsPlaying() {
        openGuide(playing = 0)
        assertTrue("the guide has the remote's keys", overlay.hasFocus())
        repeat(9) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        // The list scrolled to keep the focused row in sight.
        assertTrue(texts().any { it.contains("Channel 4446") })
        assertTrue(texts().none { it.contains("Channel 4437") })
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(8, okPicks())
    }

    @Test
    fun opensOnThePlayingChannel() {
        openGuide(playing = 2)
        assertTrue("the guide has the remote's keys", overlay.hasFocus())
        assertEquals(2, okPicks())
    }

    @Test
    fun opensOnThePlayingChannelFurtherDown() {
        openGuide(playing = 6)
        assertTrue("the guide has the remote's keys", overlay.hasFocus())
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(7, okPicks())
    }
}
