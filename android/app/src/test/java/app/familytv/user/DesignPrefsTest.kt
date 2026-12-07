package app.familytv.user

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DesignPrefsTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private fun prefs(name: String) = DesignPrefs(ctx.getSharedPreferences(name, Context.MODE_PRIVATE))

    @Test
    fun classicIsTheDefaultAndNothingWasAsked() {
        val p = prefs("d1")
        assertEquals(Design.CLASSIC, p.design.value)
        assertFalse(p.lanternAsked.value)
    }

    @Test
    fun theChoiceSurvivesARestartAndSwitchesBack() {
        prefs("d2").setDesign(Design.LANTERN)
        val again = prefs("d2")
        assertEquals(Design.LANTERN, again.design.value)
        again.setDesign(Design.CLASSIC)
        assertEquals(Design.CLASSIC, prefs("d2").design.value)
    }

    @Test
    fun notNowIsRememberedAndKeepsClassic() {
        val p = prefs("d3")
        p.declineLantern()
        assertTrue(prefs("d3").lanternAsked.value)
        assertEquals(Design.CLASSIC, prefs("d3").design.value)
    }

    @Test
    fun theOfferShowsOnceAndOnlyToClassic() {
        val p = prefs("d4")
        assertTrue(LanternOffer.due(p.lanternAsked.value, p.design.value))
        p.declineLantern()
        assertFalse(LanternOffer.due(p.lanternAsked.value, p.design.value))
        // Choosing in Settings before the card ever showed answers it too.
        val q = prefs("d5")
        q.setDesign(Design.LANTERN)
        assertFalse(LanternOffer.due(q.lanternAsked.value, q.design.value))
        assertFalse(LanternOffer.due(false, Design.LANTERN))
    }

    @Test
    fun anUnknownSavedNameFallsBackToClassic() {
        ctx.getSharedPreferences("d6", Context.MODE_PRIVATE).edit().putString("design", "NEON").commit()
        assertEquals(Design.CLASSIC, prefs("d6").design.value)
    }
}
