package app.familytv.user

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val MIN = 60_000L
private const val NOW = 1_800_000_000_000L

private fun reminder(stream: String, startMin: Long, title: String = "News") =
    Reminder("s", "c", stream, "epg$stream", "CBC", title, NOW + startMin * MIN, NOW + (startMin + 30) * MIN)

class ReminderRulesTest {
    @Test
    fun aReminderIsOverOnceItsProgrammeStarts() {
        val soon = reminder("1", 5)
        assertFalse(ReminderRules.expired(soon, NOW))
        assertTrue(ReminderRules.expired(soon, soon.start))
        assertEquals(listOf(soon), ReminderRules.live(listOf(reminder("2", -3), soon), NOW))
    }

    @Test
    fun addingKeepsOrderIgnoresDuplicatesAndStartedProgrammesAndDropsExpiredOnes() {
        val a = reminder("1", 30)
        val b = reminder("2", 10)
        var list = ReminderRules.add(ReminderRules.add(emptyList(), a, NOW), b, NOW)
        assertEquals(listOf(b, a), list)
        assertEquals(listOf(b, a), ReminderRules.add(list, a.copy(title = "Other"), NOW))
        assertEquals(listOf(b, a), ReminderRules.add(list, reminder("3", 0), NOW))
        // A later read after b has started drops it.
        list = ReminderRules.add(list, reminder("4", 60), NOW + 15 * MIN)
        assertEquals(listOf(a, reminder("4", 60)), list)
        assertEquals(listOf(b), ReminderRules.cancel(listOf(a, b), a.id))
    }

    @Test
    fun theListStopsAtOneHundred() {
        var list = emptyList<Reminder>()
        repeat(120) { list = ReminderRules.add(list, reminder("$it", 10L + it), NOW) }
        assertEquals(ReminderRules.MAX, list.size)
        assertFalse(list.any { it.streamId == "100" })
    }

    @Test
    fun aReminderSpeaksUpTwoMinutesAheadOnceOnly() {
        val r = reminder("1", 10)
        assertTrue(ReminderRules.due(listOf(r), NOW, emptySet()).isEmpty())
        assertTrue(ReminderRules.due(listOf(r), r.start - 3 * MIN, emptySet()).isEmpty())
        assertEquals(listOf(r), ReminderRules.due(listOf(r), r.start - 2 * MIN, emptySet()))
        assertEquals(listOf(r), ReminderRules.due(listOf(r), r.start - 1, emptySet()))
        assertTrue(ReminderRules.due(listOf(r), r.start - 2 * MIN, setOf(r.id)).isEmpty())
        assertTrue(ReminderRules.due(listOf(r), r.start, emptySet()).isEmpty())
    }

    @Test
    fun theAlarmIsAimedBeforeTheBannerAndNeverInThePast() {
        val later = reminder("1", 60)
        val sooner = reminder("2", 20)
        // Three minutes ahead of the start: the banner's two minutes and a minute to spare for the inexact window.
        assertEquals(sooner.start - 3 * MIN, ReminderRules.nextAlarm(listOf(later, sooner), NOW, emptySet()))
        // Already inside those minutes: soon, not in the past.
        assertEquals(NOW + 5_000, ReminderRules.nextAlarm(listOf(reminder("3", 2)), NOW, emptySet()))
        // One that has spoken up is skipped; none left means no alarm.
        assertEquals(later.start - 3 * MIN, ReminderRules.nextAlarm(listOf(later, sooner), NOW, setOf(sooner.id)))
        assertNull(ReminderRules.nextAlarm(listOf(sooner), NOW, setOf(sooner.id)))
        assertNull(ReminderRules.nextAlarm(emptyList(), NOW, emptySet()))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RemindersTest {
    private val prefs = ApplicationProvider.getApplicationContext<Application>().getSharedPreferences("reminders_test", Context.MODE_PRIVATE)
    private var now = NOW

    @Test
    fun remindersAreKeptThroughRestartsAndDropOutOnceStarted() {
        val store = Reminders(prefs) { now }
        assertTrue(store.add(reminder("1", 10).copy(viewer = "dad")))
        assertFalse(store.add(reminder("1", 10)))
        assertTrue(store.add(reminder("2", 5)))
        assertTrue(store.has("s", "1", NOW + 10 * MIN))
        assertEquals(listOf("2", "1"), Reminders(prefs) { now }.all().map { it.streamId })
        assertEquals("dad", Reminders(prefs) { now }.all().last().viewer)
        now = NOW + 6 * MIN
        assertEquals(listOf("1"), store.all().map { it.streamId })
        store.cancel(reminder("1", 10).id)
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun aReminderIsSpokenUpForOnlyOnceByTheBannerOrTheNotification() {
        val store = Reminders(prefs) { now }
        val r = reminder("1", 10)
        assertTrue(store.claim(r.id))
        assertFalse(store.claim(r.id))
        assertFalse(Reminders(prefs) { now }.claim(r.id))
        assertEquals(setOf(r.id), store.shown())
    }
}
