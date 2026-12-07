package app.familytv.user

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * "Tell me when this programme is about to start": the channel to switch to, and the programme.
 * [viewer] is the id of the viewer who set it ("" when nobody was picked).
 */
data class Reminder(
    val sourceId: String = "",
    val categoryId: String = "",
    val streamId: String = "",
    val epgId: String = "",
    val channel: String = "",
    val title: String = "",
    val start: Long = 0,
    val stop: Long = 0,
    val viewer: String = "",
) {
    /** One reminder per channel and start time. */
    val id get() = "$sourceId/$streamId/$start"
}

/** What is saved: Gson reads and writes this. */
data class ReminderList(val items: List<Reminder> = emptyList())

/** The rules for reminders, pure so they can be tested: expiry, duplicates, the cap, and when to speak up. */
object ReminderRules {
    const val MAX = 100
    /** A reminder shows this long before its programme starts. */
    const val LEAD_MS = 2 * 60_000L
    /** The background alarm is aimed a minute earlier than that, and may land anywhere in a window of [WINDOW_MS] after it. */
    const val ALARM_EARLY_MS = 60_000L
    const val WINDOW_MS = 2 * 60_000L
    /** The banner hides itself after this long. */
    const val BANNER_MS = 30_000L

    /** A reminder is over once its programme has started: [now] at or past [Reminder.start]. */
    fun expired(r: Reminder, now: Long) = r.start <= now

    /** No reminder is kept for a programme later than this (the year 2100), so a bad time in a guide can never be mistaken for the near future. */
    const val FAR_MS = 4_102_444_800_000L

    /** [items] still ahead, soonest first; one with no time, or one past [FAR_MS], is no reminder at all. */
    fun live(items: List<Reminder>, now: Long): List<Reminder> = items.filter { it.start in 1..FAR_MS && !expired(it, now) }.sortedBy { it.start }

    /** [items] with [r] added: ignored when it's a duplicate, already over, or the list is full ([MAX]). Expired ones are dropped. */
    fun add(items: List<Reminder>, r: Reminder, now: Long): List<Reminder> {
        val ahead = live(items, now)
        if (r.start !in 1..FAR_MS || expired(r, now) || ahead.any { it.id == r.id } || ahead.size >= MAX) return ahead
        return (ahead + r).sortedBy { it.start }
    }

    fun cancel(items: List<Reminder>, id: String): List<Reminder> = items.filterNot { it.id == id }

    /** The reminders that should speak up now: starting within [LEAD_MS], not yet over, and not [shown] already. */
    fun due(items: List<Reminder>, now: Long, shown: Set<String>): List<Reminder> =
        live(items, now).filter { it.start - now <= LEAD_MS && it.id !in shown }

    /** When the background alarm should go off next (a time in the future, or now + [soonMs] when one is already due), or null when none is waiting. */
    fun nextAlarm(items: List<Reminder>, now: Long, shown: Set<String>, soonMs: Long = 5_000L): Long? =
        live(items, now).filter { it.id !in shown }.minOfOrNull { maxOf(it.start - LEAD_MS - ALARM_EARLY_MS, now + soonMs) }
}

/**
 * The reminders set on this TV, kept through restarts, for everyone who watches here (each remembers which
 * viewer set it). Expired ones fall away whenever the list is read.
 */
class Reminders(private val prefs: SharedPreferences, private val clock: () -> Long = System::currentTimeMillis) {
    constructor(context: Context) : this(context.getSharedPreferences("reminders", Context.MODE_PRIVATE))

    private val gson = Gson()
    private val _changes = MutableStateFlow(0)

    /** Bumps whenever a reminder is added or cancelled. */
    val changes: StateFlow<Int> = _changes

    /** The reminders still ahead, soonest first. */
    fun all(): List<Reminder> = ReminderRules.live(read(), clock())

    fun has(sourceId: String, streamId: String, start: Long) = all().any { it.id == "$sourceId/$streamId/$start" }

    /** True when it was added (false for a duplicate, a programme already started, or a full list). */
    fun add(r: Reminder): Boolean {
        val before = all()
        val after = ReminderRules.add(before, r, clock())
        write(after)
        return after.any { it.id == r.id } && before.none { it.id == r.id }
    }

    fun cancel(id: String) = write(ReminderRules.cancel(all(), id))

    /** Sets the list to what another TV in the profile has. */
    fun replaceAll(items: List<Reminder>) = write(ReminderRules.live(items.distinctBy { it.id }.take(ReminderRules.MAX), clock()))

    /** Marks [id] as spoken up for (a banner or a notification) and says whether this is the first time. */
    @Synchronized
    fun claim(id: String): Boolean {
        val shown = shown()
        if (id in shown) return false
        prefs.edit().putString(SHOWN, gson.toJson((shown + id).toList().takeLast(MAX_SHOWN))).apply()
        return true
    }

    /** The ids already spoken up for. */
    fun shown(): Set<String> = prefs.getString(SHOWN, null)?.let { runCatching { gson.fromJson(it, Array<String>::class.java).toSet() }.getOrNull() }.orEmpty()

    private fun read(): List<Reminder> =
        prefs.getString(LIST, null)?.let { runCatching { gson.fromJson(it, ReminderList::class.java)?.items }.getOrNull() }.orEmpty()

    private fun write(items: List<Reminder>) {
        prefs.edit().putString(LIST, gson.toJson(ReminderList(items))).apply()
        _changes.value++
    }

    companion object {
        private const val LIST = "list"
        private const val SHOWN = "shown"
        private const val MAX_SHOWN = 200
    }
}
