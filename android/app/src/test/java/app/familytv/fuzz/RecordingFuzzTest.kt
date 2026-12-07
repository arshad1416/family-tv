package app.familytv.fuzz

import app.familytv.recording.Recording
import app.familytv.recording.RecordingRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import java.util.TimeZone

/** Recording as pure rules (seeded): file names across daylight saving, overlaps, the 2 GB floor, clocks that jump, estimates. */
class RecordingFuzzTest {
    private val gb = 1024L * 1024 * 1024
    private val minute = 60_000L
    private val base = 1_800_000_000_000L

    private val words = listOf("News", "Ñoño", "日本語", "", " ", "a/b\\c:d*e?f", "..", "𝒜𝒜", "x".repeat(300), "\u0000\n\t", "CBC", "😀😀😀", "Café 8:30")

    @Test fun fileNamesAreSafeShortAndEndInTs() {
        val r = Random(1)
        val zones = listOf("America/Toronto", "UTC", "Pacific/Auckland", "Asia/Kolkata", "Europe/London")
        repeat(3000) {
            val title = words[r.nextInt(words.size)] + words[r.nextInt(words.size)].take(r.nextInt(80))
            val channel = words[r.nextInt(words.size)] + "x".repeat(r.nextInt(70))
            val name = RecordingRules.fileName(channel, title, base + r.nextInt(4000) * 3_600_000L, TimeZone.getTimeZone(zones[r.nextInt(zones.size)]))
            assertTrue("ends .ts: $name", name.endsWith(".ts"))
            assertTrue("length: $name", name.length <= RecordingRules.MAX_NAME + 3)
            assertTrue("no separators or controls: $name", name.none { it == '/' || it == '\\' || it == ':' || it == '\u0000' || it.isISOControl() })
            assertFalse("no dot-only stem: $name", name.startsWith("."))
            // A letter outside the basic plane is never cut in half.
            assertTrue("well-formed: $name", name.indices.none { i -> Character.isHighSurrogate(name[i]) && (i + 1 >= name.length || !Character.isLowSurrogate(name[i + 1])) })
            assertTrue("stray low surrogate: $name", name.indices.none { i -> Character.isLowSurrogate(name[i]) && (i == 0 || !Character.isHighSurrogate(name[i - 1])) })
        }
    }

    @Test fun twoProgrammesAnHourApartNeverShareAName_evenAcrossTheClocksGoingBack() {
        val zone = TimeZone.getTimeZone("America/Toronto")
        // 2026-11-01 01:30 happens twice in Toronto; names are made from the start, so they must differ only if the local time does.
        val first = RecordingRules.fileName("CBC", "News", 1_793_511_000_000L, zone)
        val second = RecordingRules.fileName("CBC", "News", 1_793_511_000_000L + 3_600_000L, zone)
        assertEquals("the hour repeats on the wall clock, so the name repeats and unique() has to separate them", first, second)
        assertEquals(second.replace(".ts", "-2.ts"), RecordingRules.unique(second, setOf(first)))
    }

    @Test fun uniqueAlwaysFindsAFreeNameAndKeepsTheExtension() {
        val r = Random(2)
        repeat(500) {
            val stem = listOf("a", "a-2", "News", "x.y", "")[r.nextInt(5)]
            val ext = listOf(".ts", "", ".mp4")[r.nextInt(3)]
            val name = stem + ext
            val taken = HashSet<String>()
            repeat(r.nextInt(30)) { n -> taken += if (n == 0) name else RecordingRules.unique(name, taken) }
            val next = RecordingRules.unique(name, taken)
            assertFalse("free: $next", next in taken)
            assertTrue("keeps the extension: $name -> $next", ext.isEmpty() || next.endsWith(ext))
            assertFalse("no stray dot: $name -> $next", ext.isEmpty() && next.endsWith("."))
        }
    }

    @Test fun theTwoGigabyteFloorIsExactAndEstimatesNeverBreakIt() {
        for ((free, ok) in listOf(0L to false, 1L to false, 2 * gb - 1 to false, 2 * gb to true, 2 * gb + 1 to true, Long.MAX_VALUE to true, -1L to false, Long.MIN_VALUE to false)) {
            assertEquals("canStart $free", ok, RecordingRules.canStart(free))
            assertEquals("mayContinue $free", ok, RecordingRules.mayContinue(free))
        }
        // "1.99 GB" free is under the floor, "2 GB" is on it.
        assertFalse(RecordingRules.canStart((1.99 * gb).toLong()))
        assertTrue(RecordingRules.canStart(2 * gb))
        val r = Random(3)
        repeat(3000) {
            val free = if (r.nextBoolean()) r.nextInt(20) * gb + r.nextInt(1000) else Math.abs(r.nextLong()) % (64 * gb)
            val est = RecordingRules.estimateBytes(r.nextInt(1_000_000_000).toLong() - 1000, r.nextInt(20_000).toLong() - 100, r.nextInt(8 * 3_600_000).toLong() - 100)
            assertTrue("estimate is never negative: $est", est >= 0)
            assertEquals("fits means room is left for the floor", free - est >= RecordingRules.MIN_FREE_BYTES, RecordingRules.fits(est, free))
            if (RecordingRules.fits(est, free)) assertTrue(RecordingRules.canStart(free))
        }
        assertEquals(0L, RecordingRules.estimateBytes(0, 10_000, 3_600_000))
        assertEquals(0L, RecordingRules.estimateBytes(5, 0, 3_600_000))
        assertFalse("a huge estimate fits nowhere", RecordingRules.fits(Long.MAX_VALUE, 10 * gb))
    }

    @Test fun sizeTextNeverThrowsOrGoesNegative() {
        val r = Random(4)
        for (bytes in listOf(0L, 1L, -1L, gb - 1, gb, Long.MAX_VALUE, Long.MIN_VALUE) + List(500) { r.nextLong() }) {
            val text = RecordingRules.sizeText(bytes)
            assertTrue(text, text.endsWith(" MB") || text.endsWith(" GB"))
            if (bytes >= 0) assertFalse(text, text.startsWith("-"))
        }
    }

    private fun recording(r: Random, id: Int): Recording {
        val start = base + (r.nextInt(600) - 300) * minute
        val state = listOf(RecordingRules.SCHEDULED, RecordingRules.RECORDING, RecordingRules.DONE, RecordingRules.FAILED)[r.nextInt(4)]
        return Recording(id = "r$id", start = start, stop = start + (r.nextInt(180) - 10) * minute, state = state)
    }

    @Test fun conflictFindsAnOverlapExactlyWhenOneExistsAndTouchingEndsDoNot() {
        val r = Random(5)
        repeat(2000) { round ->
            val list = List(r.nextInt(8)) { recording(r, it) }
            val start = base + (r.nextInt(600) - 300) * minute
            val stop = start + (r.nextInt(180) + 1) * minute
            val found = RecordingRules.conflict(list, start, stop)
            val expected = list.filter { (it.state == RecordingRules.SCHEDULED || it.state == RecordingRules.RECORDING) && start < it.stop && it.start < stop }
            if (expected.isEmpty()) assertNull("round $round", found) else assertTrue("round $round", found in expected)
            // A recording does not conflict with itself.
            found?.let { assertTrue(RecordingRules.conflict(list, start, stop, ignoreId = it.id)?.id != it.id) }
        }
        val held = Recording(id = "a", start = base, stop = base + 30 * minute, state = RecordingRules.SCHEDULED)
        assertNull("back to back is fine", RecordingRules.conflict(listOf(held), base + 30 * minute, base + 60 * minute))
        assertNull(RecordingRules.conflict(listOf(held), base - 30 * minute, base))
        assertNotNull(RecordingRules.conflict(listOf(held), base + 29 * minute, base + 60 * minute))
        assertNull("a finished recording blocks nothing", RecordingRules.conflict(listOf(held.copy(state = RecordingRules.DONE)), base, base + 30 * minute))
    }

    @Test fun timesStayInOrderWhateverTheClockDid() {
        val r = Random(6)
        repeat(3000) {
            val now = base + (r.nextLong() % (365L * 24 * 3_600_000))
            val programmeStart = now + (r.nextInt(7 * 24 * 60) - 60) * minute
            val start = RecordingRules.startFor(programmeStart, now)
            assertTrue("never begins in the past", start >= now)
            assertTrue("never later than its programme", start <= maxOf(now, programmeStart))
            val programmeStop = if (r.nextInt(4) == 0) null else now + (r.nextInt(300) - 100) * minute
            val stop = RecordingRules.nowStop(now, programmeStop)
            assertTrue("record now ends after it began", stop > now)
            assertTrue("record now is bounded by an hour or the programme", stop <= maxOf(now + RecordingRules.NOW_DEFAULT_MS, (programmeStop ?: 0) + RecordingRules.AFTER_MS))
        }
    }

    @Test fun resumeAndSavedPositionAreSaneForAnyPositionAndLength() {
        val r = Random(7)
        repeat(3000) {
            val duration = if (r.nextBoolean()) 0L else r.nextInt(4 * 3_600_000).toLong() - 1000
            val position = r.nextInt(4 * 3_600_000).toLong() - 5000
            val saved = RecordingRules.savedPosition(position, duration)
            assertTrue("saved >= 0", saved >= 0)
            RecordingRules.resumeAt(saved, duration)?.let { at ->
                assertTrue("resumes at 10 s or later", at >= 10_000)
                assertTrue("not in the last 30 s", duration <= 0 || at <= duration - 30_000)
            }
        }
        assertNull(RecordingRules.resumeAt(9_999, 3_600_000))
        assertEquals(10_000L, RecordingRules.resumeAt(10_000, 3_600_000))
        assertNull(RecordingRules.resumeAt(3_600_000 - 29_999, 3_600_000))
        assertEquals(0L, RecordingRules.savedPosition(3_600_000, 3_600_000))
    }
}
