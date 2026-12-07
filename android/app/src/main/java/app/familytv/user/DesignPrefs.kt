package app.familytv.user

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The TV's look. Classic is what every TV has had; Lantern is the warm, dark opt-in. */
enum class Design(val label: String) { CLASSIC("Classic"), LANTERN("Lantern") }

/** When the one-time "Try the new Lantern look?" card shows: once, and only to a TV still on Classic that was never asked. */
object LanternOffer {
    fun due(asked: Boolean, design: Design) = !asked && design == Design.CLASSIC
}

/**
 * Which [Design] this TV uses, and whether it was offered Lantern yet. Kept on this TV (per viewer can follow through
 * sync), so switching either way is instant and survives a restart. Shares [GlassPrefs]' file.
 */
class DesignPrefs(private val prefs: SharedPreferences) {
    private val _design = MutableStateFlow(prefs.getString(DESIGN, null)?.let { n -> Design.entries.firstOrNull { it.name == n } } ?: Design.CLASSIC)
    val design: StateFlow<Design> = _design

    fun setDesign(d: Design) {
        // Choosing a look either way answers the offer.
        prefs.edit().putString(DESIGN, d.name).putBoolean(LANTERN_ASKED, true).apply()
        _design.value = d
        _asked.value = true
    }

    private val _asked = MutableStateFlow(prefs.getBoolean(LANTERN_ASKED, false))
    /** True once the Lantern card was answered (Try it or Not now) or a look was chosen in Settings. */
    val lanternAsked: StateFlow<Boolean> = _asked

    /** "Not now": remembered, never asked again. */
    fun declineLantern() {
        prefs.edit().putBoolean(LANTERN_ASKED, true).apply()
        _asked.value = true
    }

    private companion object {
        const val DESIGN = "design"
        const val LANTERN_ASKED = "lantern_asked"
    }
}
