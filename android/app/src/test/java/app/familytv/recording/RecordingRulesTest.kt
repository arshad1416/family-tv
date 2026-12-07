package app.familytv.recording

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

private const val GB = 1024L * 1024 * 1024
private const val MIN = 60_000L
private const val NOW = 1_800_000_000_000L

private fun rec(id: String, startMin: Long, stopMin: Long, state: String = RecordingRules.SCHEDULED) =
    Recording(id = id, title = id, start = NOW + startMin * MIN, stop = NOW + stopMin * MIN, state = state)

class RecordingRulesTest {
    @Test
    fun needsTwoGigabytesFree() {
        assertFalse(RecordingRules.canStart(2 * GB - 1))
        assertTrue(RecordingRules.canStart(2 * GB))
        assertFalse(RecordingRules.mayContinue(GB))
        assertTrue(RecordingRules.mayContinue(5 * GB))
    }

    @Test
    fun aProgrammeRecordingRunsTwoMinutesPastItsStop() {
        assertEquals(NOW + 32 * MIN, RecordingRules.stopFor(NOW + 30 * MIN))
        assertEquals(NOW + 32 * MIN, RecordingRules.nowStop(NOW, NOW + 30 * MIN))
    }

    @Test
    fun recordNowWithoutGuideDataRunsAnHour() {
        assertEquals(NOW + 60 * MIN, RecordingRules.nowStop(NOW, null))
        // A guide stop that has already passed is no guide data.
        assertEquals(NOW + 60 * MIN, RecordingRules.nowStop(NOW, NOW - MIN))
    }

    @Test
    fun aScheduledRecordingStartsAMinuteEarlyButNeverInThePast() {
        assertEquals(NOW + 59 * MIN, RecordingRules.startFor(NOW + 60 * MIN, NOW))
        assertEquals(NOW, RecordingRules.startFor(NOW + 30_000, NOW))
    }

    @Test
    fun theEstimateComesFromTheFirstStretch() {
        // 12 MB in 10 s over a 30 minute recording.
        val est = RecordingRules.estimateBytes(12_000_000, 10_000, 30 * MIN)
        assertEquals(2_160_000_000L, est)
        assertEquals(0, RecordingRules.estimateBytes(0, 10_000, MIN))
        assertEquals(0, RecordingRules.estimateBytes(100, 0, MIN))
    }

    @Test
    fun theEstimateMustLeaveTwoGigabytesFree() {
        assertTrue(RecordingRules.fits(3 * GB, 6 * GB))
        assertFalse(RecordingRules.fits(5 * GB, 6 * GB))
        assertTrue(RecordingRules.fits(4 * GB, 6 * GB))
    }

    @Test
    fun sizesRead() {
        assertEquals("850 MB", RecordingRules.sizeText(850L * 1024 * 1024))
        assertEquals("3.2 GB", RecordingRules.sizeText((3.2 * GB).toLong()))
        assertEquals("About 3.2 GB, 18.0 GB free", RecordingRules.estimateText((3.2 * GB).toLong(), 18 * GB))
    }

    @Test
    fun twoRecordingsMayNotOverlap() {
        val items = listOf(rec("a", 10, 40), rec("done", 50, 80, RecordingRules.DONE))
        assertNotNull(RecordingRules.conflict(items, NOW + 30 * MIN, NOW + 60 * MIN))
        assertNotNull(RecordingRules.conflict(items, NOW, NOW + 11 * MIN))
        assertNotNull(RecordingRules.conflict(items, NOW + 20 * MIN, NOW + 25 * MIN))
        // Touching ends are fine, and finished or failed recordings no longer hold the line.
        assertNull(RecordingRules.conflict(items, NOW + 40 * MIN, NOW + 70 * MIN))
        assertNull(RecordingRules.conflict(items, NOW, NOW + 10 * MIN))
        assertNull(RecordingRules.conflict(items, NOW + 60 * MIN, NOW + 70 * MIN))
        assertNull(RecordingRules.conflict(items, NOW + 20 * MIN, NOW + 30 * MIN, ignoreId = "a"))
    }

    @Test
    fun fileNamesAreSortableAndSafe() {
        val utc = TimeZone.getTimeZone("UTC")
        val name = RecordingRules.fileName("CBC: Toronto/HD", "The News at 6!", 1_800_000_000_000L, utc)
        assertEquals("2027-01-15_0800_The_News_at_6_CBC_Toronto_HD.ts", name)
        assertFalse(name.contains('/'))
        assertEquals("2027-01-15_0800.ts", RecordingRules.fileName("", "", 1_800_000_000_000L, utc))
        assertTrue(RecordingRules.fileName("c", "x".repeat(300), NOW, utc).length <= RecordingRules.MAX_NAME + 3)
        // Accents and other scripts survive.
        assertTrue(RecordingRules.fileName("Radio-Canada", "Téléjournal", NOW, utc).contains("Téléjournal"))
    }

    @Test
    fun aTakenNameGetsANumber() {
        assertEquals("a.ts", RecordingRules.unique("a.ts", emptySet()))
        assertEquals("a-2.ts", RecordingRules.unique("a.ts", setOf("a.ts")))
        assertEquals("a-3.ts", RecordingRules.unique("a.ts", setOf("a.ts", "a-2.ts")))
    }

    @Test
    fun resumeSkipsTheStartAndTheEnd() {
        assertNull(RecordingRules.resumeAt(5_000, 3_600_000))
        assertEquals(600_000L, RecordingRules.resumeAt(600_000, 3_600_000))
        assertNull(RecordingRules.resumeAt(3_590_000, 3_600_000))
        assertEquals(600_000L, RecordingRules.resumeAt(600_000, 0))
        assertEquals(0L, RecordingRules.savedPosition(3_590_000, 3_600_000))
        assertEquals(1_000L, RecordingRules.savedPosition(1_000, 3_600_000))
    }

    @Test
    fun idsAreStablePerChannelAndStart() {
        assertEquals("s/1/5", RecordingRules.idFor("s", "1", 5))
    }
}
