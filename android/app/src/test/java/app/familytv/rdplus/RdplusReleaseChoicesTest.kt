package app.familytv.rdplus

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import app.familytv.ui.FamilyTvTheme
import app.familytv.ui.FormFactor
import app.familytv.ui.LocalFormFactor
import app.familytv.ui.Tv
import app.familytv.ui.TvButton
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w320dp-h640dp-port-mdpi")
class RdplusReleaseChoicesTest {
    @get:Rule val rule = createEmptyComposeRule()
    private var host: ActivityController<ComponentActivity>? = null
    private lateinit var inputModeManager: InputModeManager
    private val selected = mutableListOf<Choice>()
    private val row = Choice("synthetic-choice", "Synthetic.Movie.2025.1080p.WEB-DL.FRENCH.x265-EXAMPLE.mkv", 0, 0, 1080, "1080p", "AAC 5.1", 0)

    @After fun closeHost() { rule.runOnUiThread { host?.pause()?.stop()?.destroy() } }

    // A plain Application and direct composable: no controller, MainActivity, portal or player.
    private fun show(form: FormFactor = FormFactor.Phone, fontScale: Float = 1f) {
        rule.runOnUiThread {
            RuntimeEnvironment.setFontScale(fontScale)
            val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
            host = activity
            activity.get().setContent {
                inputModeManager = LocalInputModeManager.current
                FamilyTvTheme {
                    CompositionLocalProvider(LocalFormFactor provides form) {
                        Column(Modifier.fillMaxWidth().heightIn(max = 400.dp).padding(16.dp)) {
                            RdplusReleaseChoices(listOf(row)) { selected += it }
                            TvButton("Synthetic cancel", {})
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun releaseNode() = rule.onNode(hasText(row.description.primary) and hasClickAction())

    private fun assertReadable(text: String) {
        val results = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val layout = results.single()
        assertFalse("Text fits its width", layout.didOverflowWidth)
        assertFalse("Text fits its height", layout.didOverflowHeight)
        for (line in 1 until layout.lineCount) {
            val previous = layout.getBoundingBox(layout.getLineStart(line - 1))
            val current = layout.getBoundingBox(layout.getLineStart(line))
            assertTrue("Wrapped lines leave enough vertical room", previous.bottom <= current.top + 0.5f)
        }
    }

    private fun assertTextColor(text: String, color: Color) {
        val results = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        assertEquals("Secondary text follows row focus for contrast", color, results.single().layoutInput.style.color)
    }

    @Test fun phoneRowKeepsPrimaryAndDetailsReadableAtLargeFont() {
        show(fontScale = 2f)
        assertReadable(row.description.primary)
        assertReadable(row.description.details)
        releaseNode().assertIsDisplayed()
        rule.onNodeWithText("Synthetic cancel").assertIsDisplayed()
        assertTrue(releaseNode().fetchSemanticsNode().boundsInRoot.height >= 48f)
        rule.onNodeWithText(row.filename).assertDoesNotExist()
    }

    @Test fun ordinaryClickSelectsTheOriginalChoice() {
        show()
        releaseNode().performClick()
        assertEquals(1, selected.size)
        assertSame(row, selected.single())
    }

    @Test fun filenameActionAndCloseNeverSelectARelease() {
        show()
        releaseNode().performSemanticsAction(SemanticsActions.OnLongClick) { it() }
        rule.onNodeWithText("Full filename").assertIsDisplayed()
        rule.onNodeWithText(row.filename).assertIsDisplayed()
        assertTrue(selected.isEmpty())
        rule.onNodeWithText("Close").performClick()
        rule.onNodeWithText("Full filename").assertDoesNotExist()
        assertTrue(selected.isEmpty())
        releaseNode().performClick()
        assertSame(row, selected.single())
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-mdpi")
    @OptIn(ExperimentalTestApi::class)
    fun tvMenuShowsFullFilenameWithoutSelecting() {
        show(form = FormFactor.Tv)
        assertReadable(row.description.primary)
        assertReadable(row.description.details)
        rule.runOnIdle {
            assertTrue("The real Android input manager accepts TV keyboard mode", inputModeManager.requestInputMode(InputMode.Keyboard))
        }
        rule.waitForIdle()
        rule.runOnIdle { assertEquals("TV focus runs in keyboard input mode", InputMode.Keyboard, inputModeManager.inputMode) }
        releaseNode().performSemanticsAction(SemanticsActions.RequestFocus) { request ->
            assertTrue("The release row accepts keyboard focus", request())
        }
        rule.waitForIdle()
        releaseNode().assertIsFocused()
        assertTextColor(row.description.details, Tv.Text)
        assertTextColor(row.description.discriminator, Tv.Text)
        releaseNode().performKeyInput { pressKey(Key.Menu) }
        rule.onNodeWithText(row.filename).assertIsDisplayed()
        assertTrue(selected.isEmpty())
        rule.onNodeWithText("Close").performClick()
        assertTrue(selected.isEmpty())
    }
}
