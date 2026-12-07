package app.familytv.fuzz

import app.familytv.user.Reminder
import app.familytv.user.ReminderRules
import app.familytv.iptv.CatchUp
import app.familytv.data.ProgrammeSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.Random

/** Reminders as pure rules (seeded): clocks that jump either way, times in the past or far ahead, overlaps, and the day names across daylight saving. */
class ReminderFuzzTest {
    private val hour = 3_600_000L
    private val base = 1_800_000_000_000L

    private fun reminder(r: Random, now: Long): Reminder {
        val start = when (r.nextInt(10)) {
            0 -> 0L
            1 -> -1L - r.nextInt(1000)
            2 -> Long.MAX_VALUE - r.nextInt(100)
            3 -> ReminderRules.FAR_MS + r.nextInt(1000)
            4 -> now - r.nextInt(5 * hour.toInt())
            else -> now + r.nextInt(48 * hour.toInt()) - 3 * hour / 2
        }
        return Reminder("s${r.nextInt(3)}", "c", "${r.nextInt(6)}", "e", "Channel", "Show ${r.nextInt(5)}", start, start.coerceAtMost(Long.MAX_VALUE - hour) + hour, if (r.nextBoolean()) "" else "v${r.nextInt(3)}")
    }

    private fun checkList(items: List<Reminder>, now: Long, why: String) {
        assertTrue("$why: too many", items.size <= ReminderRules.MAX)
        assertEquals("$why: repeats", items.size, items.map { it.id }.toSet().size)
        assertTrue("$why: not ahead", items.all { it.start > now && it.start in 1..ReminderRules.FAR_MS })
        assertEquals("$why: not in order", items.sortedBy { it.start }, items)
    }

    @Test fun addingNeverBreaksTheListWhateverTheTimes() {
        for (seed in 1L..200L) {
            val r = Random(seed)
            var now = base
            var items = emptyList<Reminder>()
            repeat(250) { i ->
                // The clock moves on, stands still or jumps back by up to a day.
                now += when (r.nextInt(4)) { 0 -> -r.nextInt(24 * hour.toInt()).toLong(); 1 -> 0; else -> r.nextInt(2 * hour.toInt()).toLong() }
                items = if (r.nextInt(8) == 0 && items.isNotEmpty()) ReminderRules.cancel(items, items[r.nextInt(items.size)].id) else ReminderRules.add(items, reminder(r, now), now)
                checkList(ReminderRules.live(items, now), now, "seed $seed step $i")
                checkList(ReminderRules.add(items, reminder(r, now), now), now, "seed $seed step $i add")
            }
        }
    }

    @Test fun dueAndNextAlarmAgreeWithTheRulesAtAnyClock() {
        for (seed in 1L..200L) {
            val r = Random(seed)
            val now = base + r.nextInt(10 * hour.toInt()) - 5 * hour
            val items = (1..40).map { reminder(r, now) }
            val shown = items.filter { r.nextInt(3) == 0 }.map { it.id }.toSet()
            val live = ReminderRules.live(items, now)
            val due = ReminderRules.due(items, now, shown)
            assertTrue("seed $seed: due is not live and unshown", due.all { it in live && it.id !in shown })
            assertTrue("seed $seed: due too early", due.all { it.start - now <= ReminderRules.LEAD_MS })
            assertEquals("seed $seed: due missed one", live.filter { it.id !in shown && it.start - now <= ReminderRules.LEAD_MS }, due)
            val next = ReminderRules.nextAlarm(items, now, shown)
            val waiting = live.filter { it.id !in shown }
            if (waiting.isEmpty()) assertNull("seed $seed", next) else assertTrue("seed $seed: alarm $next not after $now", next!! >= now + 5_000L)
        }
    }

    @Test fun aTimeNobodyCouldMeanIsNeverDueAndNeverSetsAnAlarm() {
        val now = base
        val far = Reminder("s", "c", "1", "e", "Ch", "Never", Long.MAX_VALUE, Long.MAX_VALUE, "")
        val zero = far.copy(start = 0, stop = 1)
        listOf(far, zero, far.copy(start = ReminderRules.FAR_MS + 1)).forEach { r ->
            assertTrue(ReminderRules.due(listOf(r), now, emptySet()).isEmpty())
            assertNull(ReminderRules.nextAlarm(listOf(r), now, emptySet()))
            assertTrue(ReminderRules.add(emptyList(), r, now).isEmpty())
        }
        // With a clock gone wrong the far reminder still isn't "due".
        assertTrue(ReminderRules.due(listOf(far), -1L, emptySet()).isEmpty())
    }

    @Test fun aReminderGoesOffOnceAtTheEdgesOfItsLeadTime() {
        val start = base + 10 * hour
        val r = Reminder("s", "c", "1", "e", "Ch", "Match", start, start + hour, "")
        assertTrue(ReminderRules.due(listOf(r), start - ReminderRules.LEAD_MS - 1, emptySet()).isEmpty())
        assertEquals(1, ReminderRules.due(listOf(r), start - ReminderRules.LEAD_MS, emptySet()).size)
        assertEquals(1, ReminderRules.due(listOf(r), start - 1, emptySet()).size)
        assertTrue(ReminderRules.due(listOf(r), start, emptySet()).isEmpty())
        assertTrue(ReminderRules.due(listOf(r), start - 1, setOf(r.id)).isEmpty())
    }

    @Test fun dayWordsStepTodayThenTomorrowThenTheWeekdayAcrossClockChanges() {
        val zones = listOf("America/Toronto", "Australia/Lord_Howe", "Pacific/Apia", "Pacific/Kiritimati", "Asia/Kathmandu", "Europe/London")
        for (tz in zones) {
            val zone = ZoneId.of(tz)
            for (change in zone.rules.transitions.takeLast(3)) {
                val at = change.instant.toEpochMilli()
                for (nowOffset in listOf(-30 * hour, -12 * hour, -hour, 0, hour, 12 * hour)) {
                    val now = at + nowOffset
                    var stage = 0
                    var start = now
                    while (start <= now + 72 * hour) {
                        val word = ProgrammeSearch.dayWord(start, now, zone)
                        val here = when (word) { "Today" -> 0; "Tomorrow" -> 1; else -> 2 }
                        assertTrue("$tz now=${Instant.ofEpochMilli(now)} start=${Instant.ofEpochMilli(start)}: '$word' after stage $stage", here >= stage)
                        stage = here
                        start += 10 * 60_000L
                    }
                    assertEquals("Today", ProgrammeSearch.dayWord(now, now, zone))
                }
            }
        }
    }

    @Test fun replayWindowsHoldAcrossAClockThatJumpsBack() {
        val now = base
        val start = now - 3 * hour
        assertTrue(CatchUp.eligible(7, start, start + hour, now))
        // The clock jumps back to before the programme ended: it can't be replayed yet, and nothing throws.
        assertFalse(CatchUp.eligible(7, start, start + hour, start + 30 * 60_000L))
        assertEquals(0L, CatchUp.behind(start, now, 0))
    }
}
