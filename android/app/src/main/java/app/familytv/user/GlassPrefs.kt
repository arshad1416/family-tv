package app.familytv.user

import android.content.Context
import app.familytv.FamilyTvApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The TV's Appearance switch, in the order Select steps through it. */
enum class Appearance(val label: String) { LIGHT("Light"), AUTO("Auto"), DARK("Dark") }

/** A place for the weather: Open-Meteo is sent only its coordinates. */
data class WeatherPlace(val name: String, val country: String, val lat: Double, val lon: Double)

/** One world clock: the city shown, its country and its time zone. */
data class WorldClock(val city: String, val country: String, val zone: String)

/** Where the screensaver's pictures come from, in the order Settings lists them. */
enum class SaverSource(val label: String) {
    LIBRARY("Your library art"),
    PHOTOS("Google Photos"),
    TITLES("Movie and show art"),
    SEASONS("Seasonal scenes"),
    SPACE("Space and Earth"),
    CLOCK("Clock only"),
}

/** How the TV guide orders a category's channels, in the order its Sort button steps through. */
enum class GuideSort(val label: String) {
    NUMBER("Channel number"),
    NAME("A to Z"),
    FAVOURITES("Favourites first"),
    WITH_GUIDE("With guide first"),
}

/**
 * The TV home's own choices: Appearance, the weather's city, the world clocks (off until
 * chosen, at most [MAX_CLOCKS]) and the screensaver's start and pictures. Kept on this TV, through sign-outs, like Stream quality.
 */
class GlassPrefs(app: FamilyTvApp) {
    private val prefs = app.getSharedPreferences("glass", Context.MODE_PRIVATE)

    private val designPrefs = DesignPrefs(prefs)
    /** Classic (the default) or Lantern; changes apply at once. */
    val design: StateFlow<Design> get() = designPrefs.design
    val lanternAsked: StateFlow<Boolean> get() = designPrefs.lanternAsked
    fun setDesign(d: Design) = designPrefs.setDesign(d)
    fun declineLantern() = designPrefs.declineLantern()

    private val _appearance = MutableStateFlow(prefs.getString(APPEARANCE, null)?.let { n -> Appearance.entries.firstOrNull { it.name == n } } ?: Appearance.AUTO)
    val appearance: StateFlow<Appearance> = _appearance

    fun setAppearance(a: Appearance) {
        prefs.edit().putString(APPEARANCE, a.name).apply()
        _appearance.value = a
    }

    private val _place = MutableStateFlow(readPlace())
    val place: StateFlow<WeatherPlace> = _place

    private fun readPlace(): WeatherPlace {
        val parts = prefs.getString(PLACE, null)?.split(SEP)
        val lat = parts?.getOrNull(2)?.toDoubleOrNull()
        val lon = parts?.getOrNull(3)?.toDoubleOrNull()
        return if (parts == null || lat == null || lon == null) TORONTO else WeatherPlace(parts[0], parts[1], lat, lon)
    }

    fun setPlace(p: WeatherPlace) {
        prefs.edit().putString(PLACE, listOf(p.name, p.country, p.lat, p.lon).joinToString(SEP)).remove(WEATHER).apply()
        _place.value = p
    }

    // Whether "Show weather for where you are?" has been answered; a TV that already chose a city has.
    private val _placeAsked = MutableStateFlow(prefs.getBoolean(PLACE_ASKED, prefs.contains(PLACE)))
    val placeAsked: StateFlow<Boolean> = _placeAsked

    fun setPlaceAsked() {
        prefs.edit().putBoolean(PLACE_ASKED, true).apply()
        _placeAsked.value = true
    }

    private val _clocksOn = MutableStateFlow(prefs.getBoolean(CLOCKS_ON, false))
    val clocksOn: StateFlow<Boolean> = _clocksOn

    fun setClocksOn(on: Boolean) {
        prefs.edit().putBoolean(CLOCKS_ON, on).apply()
        _clocksOn.value = on
    }

    private val _clocks = MutableStateFlow(readClocks())
    val clocks: StateFlow<List<WorldClock>> = _clocks

    private fun readClocks(): List<WorldClock> = prefs.getString(CLOCKS, null)?.split(ROW)?.mapNotNull { row ->
        row.split(SEP).takeIf { it.size == 3 }?.let { WorldClock(it[0], it[1], it[2]) }
    } ?: DEFAULT_CLOCKS

    fun setClocks(list: List<WorldClock>) {
        val kept = list.take(MAX_CLOCKS)
        prefs.edit().putString(CLOCKS, kept.joinToString(ROW) { listOf(it.city, it.country, it.zone).joinToString(SEP) }).apply()
        _clocks.value = kept
    }

    private val _saverMinutes = MutableStateFlow(prefs.getInt(SAVER_MINUTES, 5).takeIf { it in SAVER_CHOICES } ?: 5)
    /** Minutes without a key before the screensaver starts on the home; 0 is off. */
    val saverMinutes: StateFlow<Int> = _saverMinutes

    fun setSaverMinutes(minutes: Int) {
        prefs.edit().putInt(SAVER_MINUTES, minutes).apply()
        _saverMinutes.value = minutes
    }

    private val _saverSource = MutableStateFlow(prefs.getString(SAVER_SOURCE, null)?.let { n -> SaverSource.entries.firstOrNull { it.name == n } } ?: SaverSource.LIBRARY)
    val saverSource: StateFlow<SaverSource> = _saverSource

    fun setSaverSource(s: SaverSource) {
        prefs.edit().putString(SAVER_SOURCE, s.name).apply()
        _saverSource.value = s
    }

    private val _autoNext = MutableStateFlow(prefs.getBoolean(AUTO_NEXT, true))
    /** Whether an episode's end leads into the next one by itself (after the player's countdown). */
    val autoNext: StateFlow<Boolean> = _autoNext

    fun setAutoNext(on: Boolean) {
        prefs.edit().putBoolean(AUTO_NEXT, on).apply()
        _autoNext.value = on
    }

    private val _livePreviews = MutableStateFlow(prefs.getBoolean(LIVE_PREVIEWS, true))
    /** Whether the focused channel plays in the preview box while browsing. Off keeps the line's one stream for whatever is watching. Kept on this TV. */
    val livePreviews: StateFlow<Boolean> = _livePreviews

    fun setLivePreviews(on: Boolean) {
        prefs.edit().putBoolean(LIVE_PREVIEWS, on).apply()
        _livePreviews.value = on
    }

    private val _guideSort = MutableStateFlow(prefs.getString(GUIDE_SORT, null)?.let { n -> GuideSort.entries.firstOrNull { it.name == n } } ?: GuideSort.NUMBER)
    /** The TV guide's channel order, as last picked on this TV. */
    val guideSort: StateFlow<GuideSort> = _guideSort

    fun setGuideSort(s: GuideSort) {
        prefs.edit().putString(GUIDE_SORT, s.name).apply()
        _guideSort.value = s
    }

    /** The last Open-Meteo answer for [place] and when it came, so the panel opens at once and asks at most every 30 minutes. */
    fun cachedWeather(): Pair<Long, String>? {
        val body = prefs.getString(WEATHER, null) ?: return null
        return prefs.getLong(WEATHER_AT, 0) to body
    }

    fun saveWeather(at: Long, body: String) {
        prefs.edit().putString(WEATHER, body).putLong(WEATHER_AT, at).apply()
    }

    companion object {
        const val MAX_CLOCKS = 4
        /** The screensaver's start-after choices, in minutes; 0 is off. */
        val SAVER_CHOICES = listOf(0, 5, 10, 15)
        val TORONTO = WeatherPlace("Toronto", "Canada", 43.65, -79.38)
        /** Ticked when the chooser first opens: the family's own countries, as in the mockup. */
        val DEFAULT_CLOCKS = listOf(
            WorldClock("Toronto", "Canada", "America/Toronto"),
            WorldClock("Karachi", "Pakistan", "Asia/Karachi"),
            WorldClock("Dubai", "United Arab Emirates", "Asia/Dubai"),
            WorldClock("London", "United Kingdom", "Europe/London"),
        )
        private const val APPEARANCE = "appearance"
        private const val PLACE = "weather_place"
        private const val PLACE_ASKED = "weather_place_asked"
        private const val CLOCKS_ON = "clocks_on"
        private const val CLOCKS = "clocks"
        private const val WEATHER = "weather_body"
        private const val WEATHER_AT = "weather_at"
        private const val SAVER_MINUTES = "saver_minutes"
        private const val SAVER_SOURCE = "saver_source"
        private const val GUIDE_SORT = "guide_sort"
        private const val AUTO_NEXT = "auto_next"
        private const val LIVE_PREVIEWS = "live_previews"
        private const val SEP = "\u001f"
        private const val ROW = "\u001e"
    }
}
