package app.familytv.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

class CatchUpTest {
    private val day = 24 * 3_600_000L
    // 2026-03-08 06:30:00 UTC: the day the US clocks went forward, 01:30 in New York before the change.
    private val at = 1_772_951_400_000L

    @Test
    fun xtreamUrlIsWrittenInTheServersTimeZone() {
        assertEquals("http://h:80/timeshift/u/p/65/2026-03-08:06-30/12.ts", CatchUp.xtream("http://h:80/", "u", "p", "12", at, 65, null))
        assertEquals("http://h:80/timeshift/u/p/65/2026-03-08:06-30/12.ts", CatchUp.xtream("http://h:80", "u", "p", "12", at, 65, "Not/AZone"))
        assertEquals("http://h/timeshift/u/p/65/2026-03-08:01-30/12.ts", CatchUp.xtream("http://h", "u", "p", "12", at, 65, "America/New_York"))
    }

    @Test
    fun theTimeZoneOffsetFollowsDaylightSaving() {
        val tz = "America/New_York"
        // An hour later the New York clock has skipped from 02:00 to 03:00: 07:30 UTC is 03:30 EDT, not 02:30.
        assertTrue(CatchUp.xtream("http://h", "u", "p", "1", at + 3_600_000, 30, tz).contains("/2026-03-08:03-30/"))
        // A week before the change it is still EST (UTC-5).
        assertTrue(CatchUp.xtream("http://h", "u", "p", "1", at - 7 * day, 30, tz).contains("/2026-03-01:01-30/"))
    }

    @Test
    fun credentialsAreEscapedAndThePhpFormCarriesTheSameTime() {
        assertTrue(CatchUp.xtream("http://h", "a b", "p/q", "1", at, 5, null).contains("/timeshift/a%20b/p%2Fq/5/"))
        assertEquals(
            "http://h/streaming/timeshift.php?username=u&password=p&stream=12&start=2026-03-08:06-30&duration=65",
            CatchUp.xtreamPhp("http://h", "u", "p", "12", at, 65, "UTC"),
        )
    }

    @Test
    fun minutesCoverTheProgrammeAndFiveMore() {
        assertEquals(65, CatchUp.minutes(0, 60 * 60_000L))
        assertEquals(66, CatchUp.minutes(0, 60 * 60_000L + 1))
        assertEquals(6, CatchUp.minutes(0, 0))
    }

    @Test
    fun onlyFinishedProgrammesWithinTheChannelsDaysAreReplayable() {
        val now = 10 * day
        assertTrue(CatchUp.eligible(3, now - 2 * day, now - 2 * day + 3_600_000, now))
        assertFalse("still airing", CatchUp.eligible(3, now - 3_600_000, now + 1, now))
        assertTrue("just ended", CatchUp.eligible(3, now - 3_600_000, now, now))
        assertFalse("too old", CatchUp.eligible(3, now - 4 * day, now - 4 * day + 1_000, now))
        assertTrue("exactly at the edge", CatchUp.eligible(3, now - 3 * day, now - 3 * day + 1_000, now))
        assertFalse("no catch-up", CatchUp.eligible(0, now - 3_600_000, now - 1_000, now))
        assertFalse("not yet", CatchUp.eligible(3, now + 1_000, now + 2_000, now))
    }

    @Test
    fun behindIsClampedToWhatTheChannelKeepsAndNeverNegative() {
        assertEquals(0L, CatchUp.clampBehind(-5, 3))
        assertEquals(3 * day, CatchUp.clampBehind(9 * day, 3))
        assertEquals(10_000L, CatchUp.clampBehind(10_000, 3))
        assertEquals(0L, CatchUp.clampBehind(10_000, 0))
        assertEquals(0L, CatchUp.maxBehind(-1))
    }

    @Test
    fun behindFollowsThePlayedPosition() {
        val now = 1_000_000L
        assertEquals(750_000L, CatchUp.behind(now, now - 800_000, 50_000))
        assertEquals(0L, CatchUp.behind(now, now, 5_000))
    }

    @Test
    fun behindReadsAsAClock() {
        assertEquals("-12:30 behind live", CatchUp.behindText(750_000))
        assertEquals("-0:10 behind live", CatchUp.behindText(10_000))
        assertEquals("-1:02:05 behind live", CatchUp.behindText(3_725_000))
        assertEquals("-0:00 behind live", CatchUp.behindText(-1))
    }

    @Test
    fun m3uAppendDefaultAndShift() {
        val start = 1_700_000_000_000L
        val stop = start + 30 * 60_000L
        val now = 1_700_009_999_000L
        val append = CatchUp.pack("append", "?utc=\${start}&lutc=\${timestamp}")
        assertEquals("http://h/live/1.ts?utc=1700000000&lutc=1700009999", CatchUp.m3u("http://h/live/1.ts", append, start, stop, now))
        val default = CatchUp.pack("default", "http://h/rec/{Y}/{m}/{d}/{H}{M}{S}.ts?dur=\${duration}&end=\${end}")
        assertEquals("http://h/rec/2023/11/14/221320.ts?dur=2100&end=1700002100", CatchUp.m3u("http://h/live/1.ts", default, start, stop, now))
        assertEquals("http://h/live/1.ts?x=1&utc=1700000000&lutc=1700009999", CatchUp.m3u("http://h/live/1.ts?x=1", CatchUp.pack("shift", ""), start, stop, now))
    }

    @Test
    fun xcPlaylistsGetTheTimeshiftUrlOfTheirLiveOne() {
        val xc = CatchUp.pack("xc", "")
        assertEquals("http://h:80/timeshift/u/p/65/2026-03-08:06-30/12.ts", CatchUp.m3u("http://h:80/live/u/p/12.ts", xc, at, at + 3_600_000, 0))
        assertEquals("http://h/sub/timeshift/u%20x/p/65/2026-03-08:06-30/12.ts", CatchUp.m3u("http://h/sub/live/u%20x/p/12", xc, at, at + 3_600_000, 0))
        assertNull("not an Xtream live url", CatchUp.m3u("http://h/stream/12.ts", xc, at, at + 3_600_000, 0))
    }

    @Test
    fun theXtreamUrlEscapesCredentialsLikeTheLiveOne() {
        val live = XtreamUrls.live("http://h", "a b", "p/q", "1")
        val replay = CatchUp.xtream("http://h", "a b", "p/q", "1", at, 5, null)
        assertEquals("a%20b/p%2Fq", live.substringAfter("/live/").substringBeforeLast("/"))
        assertEquals("a%20b/p%2Fq", replay.substringAfter("/timeshift/").substringBefore("/5/"))
    }

    @Test
    fun m3uWithoutATemplateOrOfAnUnknownTypeHasNoReplay() {
        assertNull(CatchUp.m3u("http://h/1.ts", "", 0, 1, 2))
        assertNull(CatchUp.m3u("http://h/1.ts", CatchUp.pack("append", ""), 0, 1, 2))
        assertNull(CatchUp.m3u("http://h/1.ts", CatchUp.pack("default", ""), 0, 1, 2))
        assertNull(CatchUp.m3u("http://h/1.ts", CatchUp.pack("flussonic", "x"), 0, 1, 2))
        assertEquals("", CatchUp.pack("none", "x"))
        assertEquals("", CatchUp.pack(null, "x"))
    }

    @Test
    fun theParserKeepsCatchupAttributesAndPlaylistWideDefaults() {
        val m3u = """
            #EXTM3U catchup="append" catchup-source="?utc=${'$'}{start}"
            #EXTINF:-1 tvg-id="a" catchup-days="3",One
            http://h/1.ts
            #EXTINF:-1 catchup="default" catchup-source="http://h/r/${'$'}{start}.ts",Two
            http://h/2.ts
            #EXTINF:-1 catchup="none",Three
            http://h/3.ts
        """.trimIndent()
        val out = mutableListOf<M3uEntry>()
        M3uParser.parse(StringReader(m3u)) { out += it }
        assertEquals(CatchUp.pack("append", "?utc=\${start}"), out[0].catchup)
        assertEquals(3, out[0].catchupDays)
        assertEquals("a type with no days keeps a week", CatchUp.DEFAULT_DAYS, out[1].catchupDays)
        assertEquals(0, out[2].catchupDays)
        assertEquals(CatchUp.pack("default", "http://h/r/\${start}.ts"), out[1].catchup)
        assertEquals("", out[2].catchup)
    }
}
