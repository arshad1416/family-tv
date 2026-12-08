package app.familytv.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.core.app.ApplicationProvider
import app.familytv.FamilyTvApp
import app.familytv.portal.DeviceConfig
import app.familytv.portal.Profile
import app.familytv.user.Design
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Classic's Settings with the remote only. Its two columns once sent Down from one column into the other,
 * skipping settings (the look among them), and the viewer's name was a text field that brought up the TV's
 * keyboard as soon as focus reached it, so the arrows went to the keyboard and Down got no further.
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
class ClassicSettingsFocusTest {
    @get:Rule val rule = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<FamilyTvApp>()

    @Before
    fun classic() {
        app.glassPrefs.setDesign(Design.CLASSIC)
        Tv.design = Design.CLASSIC
    }

    private fun settings(profile: Profile = Profile(parentalPin = "1234")) {
        rule.setContent {
            Column {
                // Stands in for the top bar the page sits under.
                TvButton("Top bar", {})
                SettingsScreen(MainViewModel(app), DeviceConfig(paired = true, profile = profile))
            }
        }
        rule.waitUntilAtLeastOneExists(hasText("Who's watching"), 10_000)
    }

    @After
    fun reset() {
        app.glassPrefs.setDesign(Design.CLASSIC)
        Tv.design = Design.CLASSIC
    }

    private fun focused(): SemanticsNode? = rule.onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()

    private fun SemanticsNode.text(): String = config.getOrElseNullable(SemanticsProperties.Text) { null }?.joinToString().orEmpty()

    private fun SemanticsNode.typing(): Boolean = config.contains(SemanticsProperties.EditableText)

    private fun press(key: Key) {
        rule.waitForIdle()
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        rule.mainClock.advanceTimeBy(200)
        rule.waitForIdle()
    }

    /** Presses [key] until focus stops moving, returning what it rested on at each step. */
    private fun walk(key: Key): List<String> {
        val seen = mutableListOf<String>()
        var last: SemanticsNode? = focused()
        repeat(60) {
            press(key)
            val now = focused() ?: return seen.also { seen += "<nothing>" }
            assertFalse("Resting on ${now.text()} starts typing", now.typing())
            if (now.id == last?.id) return seen
            seen += now.text()
            last = now
        }
        return seen
    }

    @Test
    fun downWalksFromTheLookToTheLastSettingAndUpComesBack() {
        settings()
        rule.onNode(hasText("Top bar")).requestFocus()
        rule.waitForIdle()
        val down = walk(Key.DirectionDown)
        // The look comes first, both of its choices.
        assertTrue(down.toString(), down.take(2).any { it.contains("Classic") })
        assertTrue(down.toString(), down.take(3).any { it.contains("Lantern") })
        // Past the viewer's name, on to what follows it.
        val name = down.indexOfFirst { it == "Name" }
        assertTrue(down.toString(), name >= 0)
        assertTrue(down.toString(), down.drop(name + 1).any { it.contains("Add") })
        // To the last setting on the page: nothing focusable lies below where Down stopped.
        val end = focused()!!
        val lowest = rule.onAllNodes(androidx.compose.ui.test.isFocusable()).fetchSemanticsNodes().maxBy { it.boundsInRoot.bottom }
        assertEquals(down.toString(), lowest.id, end.id)
        // And Up goes all the way back to the look, then the top bar.
        val up = walk(Key.DirectionUp)
        assertTrue(up.toString(), up.any { it.contains("Lantern") })
        assertEquals(up.toString(), "Top bar", up.last())
    }

    @Test
    fun theFirstSettingsAfterSwitchingToClassicLandsOnClassic() {
        app.glassPrefs.setDesign(Design.LANTERN)
        Tv.design = Design.LANTERN
        rule.setContent { HomeScreen(MainViewModel(app), DeviceConfig(paired = true, profile = Profile())) }
        rule.waitUntilAtLeastOneExists(androidx.compose.ui.test.hasText("Live TV"), 20_000)
        // Choosing Classic in Settings recomposes the app into Classic and lands on its Home.
        rule.runOnUiThread { app.glassPrefs.setDesign(Design.CLASSIC) }
        rule.waitUntilAtLeastOneExists(hasContentDescription("Settings"), 20_000)
        rule.waitForIdle()
        val gear = rule.onNode(hasContentDescription("Settings") and hasClickAction())
        gear.requestFocus()
        gear.performClick()
        rule.waitUntilAtLeastOneExists(hasText("Who's watching"), 20_000)
        rule.waitForIdle()
        press(Key.DirectionDown)
        assertTrue("Down from the gear", focused()?.text().orEmpty().contains("Sports"))
        press(Key.DirectionDown)
        assertTrue(focused()?.text().orEmpty(), focused()?.text().orEmpty().contains("Classic"))
        press(Key.DirectionDown)
        assertTrue(focused()?.text().orEmpty(), focused()?.text().orEmpty().contains("Lantern"))
    }

    @Test
    fun downFromTheNameReachesAddThenAddAsKids() {
        settings()
        rule.onNode(hasText("Name") and androidx.compose.ui.test.isFocusable()).requestFocus()
        rule.waitForIdle()
        press(Key.DirectionDown)
        assertEquals("Name then Down", "Add", focused()?.text())
        press(Key.DirectionDown)
        assertEquals("Add then Down", "Add as kids", focused()?.text())
    }

    @Test
    fun okTypesTheNameAndBackLeavesWithoutTrappingFocus() {
        settings()
        rule.onNode(hasText("Name") and androidx.compose.ui.test.isFocusable()).requestFocus()
        rule.waitForIdle()
        assertFalse(focused()!!.typing())
        press(Key.DirectionCenter)
        rule.waitUntil(5_000) { focused()?.typing() == true }
        press(Key.Back)
        rule.waitUntil(5_000) { focused()?.let { !it.typing() && it.text() == "Name" } == true }
        press(Key.DirectionDown)
        assertTrue(focused()!!.text(), focused()!!.text().contains("Add"))
    }

    @Test
    fun okOnNewGroupPutsFocusInTheNameBox() {
        settings()
        rule.onNode(hasText("New group") and isFocusable()).requestFocus()
        rule.waitForIdle()
        press(Key.DirectionCenter)
        rule.waitForIdle()
        val field = focused()
        assertEquals("New group then OK", "Name", field?.text())
        assertFalse("The name box starts typing by itself", field!!.typing())
    }

    @Test
    fun okOnNewGroupInTheRealShellLandsOnTheNameBoxWithoutJumpingToTheTop() {
        app.glassPrefs.setDesign(Design.CLASSIC)
        Tv.design = Design.CLASSIC
        rule.setContent { HomeScreen(MainViewModel(app), DeviceConfig(paired = true, profile = Profile())) }
        rule.waitUntilAtLeastOneExists(hasContentDescription("Settings"), 20_000)
        rule.waitForIdle()
        val gear = rule.onNode(hasContentDescription("Settings") and hasClickAction())
        gear.requestFocus()
        gear.performClick()
        rule.waitUntilAtLeastOneExists(hasText("New group") and isFocusable(), 20_000)
        rule.waitForIdle()
        var steps = 0
        while (focused()?.text() != "New group" && steps++ < 80) press(Key.DirectionDown)
        assertEquals("Down to New group", "New group", focused()?.text())
        // Down only moves focus here; scroll Settings to Channel groups so the test starts where the viewer is.
        rule.onNode(hasText("New group") and isFocusable()).performScrollTo()
        rule.waitForIdle()
        val classic = rule.onNode(hasText("Classic", substring = true) and hasClickAction())
        assertTrue("Settings starts at the top", classic.fetchSemanticsNode().boundsInRoot.isEmpty)
        press(Key.DirectionCenter)
        rule.waitForIdle()
        val field = focused()
        assertEquals("New group then OK", "Name", field?.text())
        assertFalse("The name box starts typing by itself", field!!.typing())
        assertFalse("Classic still has focus", classic.fetchSemanticsNode().config.getOrElseNullable(SemanticsProperties.Focused) { false } == true)
        assertTrue("Settings jumped to the top", classic.fetchSemanticsNode().boundsInRoot.isEmpty)
        press(Key.DirectionDown)
        assertEquals("Down from the name box", "Cancel", focused()?.text())
        press(Key.DirectionCenter)
        rule.waitForIdle()
        assertEquals("Cancel then focus", "New group", focused()?.text())
    }

    @Test
    fun cancelFromNewGroupReturnsToNewGroup() {
        settings()
        rule.onNode(hasText("New group") and isFocusable()).requestFocus()
        rule.waitForIdle()
        press(Key.DirectionCenter)
        rule.waitForIdle()
        press(Key.DirectionDown)
        assertEquals("Down from the name box", "Cancel", focused()?.text())
        press(Key.DirectionCenter)
        rule.waitForIdle()
        assertEquals("Cancel then focus", "New group", focused()?.text())
    }
}
