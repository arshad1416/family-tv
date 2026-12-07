package app.familytv.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import app.familytv.FamilyTvApp
import app.familytv.data.ChannelEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Lantern's channel number column is fixed so names line up, and five digits ("35236") must fit in it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [34],
    application = FamilyTvApp::class,
    qualifiers = "w960dp-h540dp-land-television",
    shadows = [GlassHomeTest.LazyWorkManager::class],
    instrumentedPackages = ["androidx.work"],
)
class LanternChannelRowTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun aFiveDigitChannelNumberFitsItsColumn() {
        val c = ChannelEntity("s", "1", "News", 35236, null, "1", null, null, 0, 0)
        rule.setContent {
            Box(Modifier.width(700.dp)) {
                LanternChannelRow(c, emptyList(), 0, true, false, Modifier, {}, {}, onClick = {})
            }
        }
        val results = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText("35236", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val layout = results.single()
        assertFalse("The channel number is clipped", layout.didOverflowWidth)
        assertTrue(
            "The number column (${layout.size.width}) is narrower than the text (${layout.multiParagraph.width})",
            layout.size.width >= layout.multiParagraph.width,
        )
    }
}
