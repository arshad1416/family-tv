package app.familytv.ui

import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import app.familytv.FamilyTvApp
import app.familytv.data.CategoryEntity
import app.familytv.data.ChannelEntity
import app.familytv.data.Kind
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

/**
 * The guide over full-screen live TV, opened the way the player opens it: the overlay's ComposeView is switched from
 * blocking focus to taking it, and asked for focus, before the guide is composed; no other view in the window holds
 * focus (live TV keeps none). The guide's categories load a moment after it opens. It once rebuilt its channel list
 * when they did, while that list held focus, which left no view focused: Up and Down then reached the player, which
 * ignores them while the guide is open, so the guide sat still on its first rows.
 */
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
    private val app get() = ApplicationProvider.getApplicationContext<FamilyTvApp>()
    private val list: ListKey = "s" to "news"
    private val channels = (0 until 12).map { ChannelEntity("s", "$it", "Channel ${4437 + it}", 4437 + it, null, "news", null, null, 0, 0) }

    @Before
    fun catalog() = runBlocking {
        val dao = app.db.catalog()
        dao.upsertCategories(listOf(CategoryEntity("s", Kind.LIVE, "news", "US| NEWS", 1, 0)))
        dao.upsertChannels(channels)
    }

    private fun idle(ms: Long) = repeat((ms / 16).toInt().coerceAtLeast(1)) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }

    /** Room answers on its own threads, so the main looper needs real time between its turns for a query's result to land. */
    private fun idleReal(ms: Long) = repeat((ms / 25).toInt().coerceAtLeast(1)) { Thread.sleep(25); idle(32) }

    /** Idles the looper in real time until [condition] holds, as a viewer's remote would wait, with a timeout. */
    private fun waitUntil(timeout: Long = 5_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeout
        while (!condition()) {
            assertTrue("condition not met within ${timeout}ms", System.currentTimeMillis() < deadline)
            idleReal(32)
        }
    }

    private lateinit var activity: ComponentActivity
    private lateinit var overlay: ComposeView
    private val picks = mutableListOf<Int>()

    /** Full-screen live TV with [playing] on, and the guide opened over it as the player's Back opens it. */
    private fun openGuide(playing: Int) {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        var open by mutableStateOf(false)
        val root = FrameLayout(activity)
        root.addView(View(activity), FrameLayout.LayoutParams(-1, -1)) // the video, which takes no focus on live TV
        overlay = ComposeView(activity).apply {
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            setContent {
                FamilyTvTheme {
                    AnimatedVisibility(open, enter = fadeIn(tween(300)), exit = fadeOut(tween(300))) {
                        LiveGuide(
                            GuideMode.Over, profile = null, playingList = list, channels = channels, playing = playing,
                            categoriesOpen = false, onCategoriesOpen = {}, onPick = { _, _, i -> picks += i }, onWindow = {},
                        )
                    }
                }
            }
        }
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        activity.setContentView(root)
        idle(300)
        // As PlayerController.openBigGuide and syncOverlayFocus do it.
        open = true
        overlay.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        overlay.requestFocus()
        // The guide's data and its entry focus arrive off the main thread, in real time.
        waitUntil { overlay.hasFocus() }
        idleReal(300)
    }

    private fun press(code: Int) {
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        idle(300)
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
