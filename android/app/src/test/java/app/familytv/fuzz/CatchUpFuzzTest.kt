package app.familytv.fuzz

import app.familytv.iptv.CatchUp
import app.familytv.iptv.XtreamUrls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import java.net.URLDecoder
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Random

/** Replay times and URLs (seeded): time zones with half-hour offsets and daylight saving, hostile credentials, every template token, bad guide times. */
class CatchUpFuzzTest {
    private val zones = listOf(
        "UTC", "America/Toronto", "America/St_Johns", "Asia/Kolkata", "Asia/Kathmandu", "Australia/Lord_Howe", "Australia/Adelaide", "Pacific/Chatham",
        "Pacific/Apia", "Pacific/Kiritimati", "Europe/London", "Africa/Casablanca", "UTC+05:30", "+05:45", "Z", "GMT-3",
    )
    private val badZones = listOf(null, "", " ", "Mars/Base", "../../etc", "UTC+99", "America/Toronto\u0000", "\uD83D\uDE00", "x".repeat(500))
    private val stampFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd:HH-mm")
    private val stampShape = Regex("""\d{4,}-\d\d-\d\d:\d\d-\d\d""")

    private fun randomStart(r: Random) = when (r.nextInt(6)) {
        0 -> 0L
        1 -> -r.nextInt(1_000_000_000).toLong() * 1000
        2 -> Long.MAX_VALUE - r.nextInt(1000)
        3 -> Long.MIN_VALUE + r.nextInt(1000)
        else -> 1_000_000_000_000L + (r.nextDouble() * 3_000_000_000_000.0).toLong()
    }

    @Test fun theStampIsReadableInItsOwnZoneAndWithinAnHourOfTheStart() {
        val r = Random(3)
        repeat(1500) {
            val start = randomStart(r)
            if (start !in -62_000_000_000_000L..253_402_300_799_000L) return@repeat
            val tz = zones[r.nextInt(zones.size)]
            val stamp = CatchUp.stamp(start, tz)
            assertTrue("'$stamp' for $start in $tz", stampShape.matches(stamp))
            val back = LocalDateTime.parse(stamp, stampFormat).atZone(ZoneId.of(tz)).toInstant().toEpochMilli()
            // Down to the minute, and when daylight saving repeats an hour the earlier reading may be taken.
            assertTrue("$start in $tz read back as $back", Math.abs(back - start) < 3_600_000L + 60_000L)
        }
    }

    @Test fun aZoneThatIsNotOneMeansUtc() {
        val start = 1_800_000_000_000L
        val utc = CatchUp.stamp(start, "UTC")
        badZones.forEach { assertEquals("zone '$it'", utc, CatchUp.stamp(start, it)) }
    }

    @Test fun theStampNeverThrowsAtTheEdgesOfTime() {
        for (tz in zones + badZones) for (start in listOf(Long.MIN_VALUE, Long.MIN_VALUE + 1, -1L, 0L, 1L, Long.MAX_VALUE - 1, Long.MAX_VALUE)) CatchUp.stamp(start, tz)
    }

    @Test fun daylightSavingMovesTheStampByTheGapAndNothingElse() {
        // Minute by minute across the last changes of clocks: the stamp advances one minute, or, across a change, the minute that passed plus or minus the gap (30 or 60).
        for (tz in listOf("America/Toronto", "Australia/Lord_Howe", "Europe/London", "Asia/Kathmandu")) {
            // Only the clock changes (a gap of 30 or 60 minutes); old zone-offset corrections, such as local mean time, are not one.
            for (change in ZoneId.of(tz).rules.transitions.filter { Math.abs(it.duration.toMinutes()) in listOf(30L, 60L) }.takeLast(4)) {
                val at = change.instant.toEpochMilli()
                var previous: LocalDateTime? = null
                for (m in -180..180) {
                    val stamp = CatchUp.stamp(at + m * 60_000L, tz)
                    assertTrue(stampShape.matches(stamp))
                    val now = LocalDateTime.parse(stamp, stampFormat)
                    previous?.let { p ->
                        val step = java.time.Duration.between(p, now).toMinutes()
                        assertTrue("$tz at $m: stamp moved $step minutes", step == 1L || step == 31L || step == 61L || step == -29L || step == -59L)
                    }
                    previous = now
                }
            }
        }
    }

    @Test fun minutesAndDurationsStayInRangeWhateverTheGuideSays() {
        val r = Random(5)
        repeat(1000) {
            val start = randomStart(r)
            val stop = if (r.nextInt(3) == 0) randomStart(r) else start + r.nextInt(400_000_000) - 50_000_000
            val minutes = CatchUp.minutes(start, stop)
            assertTrue("minutes $minutes for $start..$stop", minutes in 5..(2 * 24 * 60 + 6))
            val url = CatchUp.m3u("http://h/live/u/p/1.ts", CatchUp.pack("default", "http://h/r?s=\${start}&d=\${duration}&e=\${end}"), start, stop, 1_800_000_000_000L)!!
            val duration = Regex("d=(-?\\d+)").find(url)!!.groupValues[1].toLong()
            assertTrue("duration $duration for $start..$stop", duration in 0..(2 * 24 * 3600 + 300))
        }
    }

    private val tokens = listOf("\${start}", "{utc}", "\${end}", "\${timestamp}", "{lutc}", "\${duration}", "{duration}", "\${offset}", "{offset}", "{Y}", "{m}", "{d}", "{H}", "{M}", "{S}")

    @Test fun everyTokenIsFilledAndNoneIsLeftBehind() {
        val start = 1_800_000_000_000L
        val stop = start + 3_600_000
        tokens.forEach { token ->
            val url = CatchUp.m3u("http://h/live/1.ts", CatchUp.pack("default", "http://h/rec?x=$token"), start, stop, start + 7_200_000)!!
            assertFalse("$token left in $url", url.contains(token) || url.contains("{") || url.contains("$"))
        }
        val all = CatchUp.m3u("http://h/live/1.ts", CatchUp.pack("default", tokens.joinToString("|")), start, stop, start + 7_200_000)!!
        assertEquals(tokens.size, all.split("|").size)
        assertTrue(all.split("|").none { it.isEmpty() })
    }

    @Test fun randomTemplatesAndAttributesNeverThrow() {
        val r = Random(9)
        val junk = listOf("", "http://", "\u0000", "%", "%%%s", "\$", "\${", "{}", "{{Y}}", "\\", "\uD83D\uDE00", "\n", "{Y", "Y}", "?", "&", "#", " ", "default", "append", "shift", "xc", "none", "\t", "\${start", "start}")
        repeat(2000) {
            val template = buildString { repeat(r.nextInt(8)) { append(if (r.nextBoolean()) tokens[r.nextInt(tokens.size)] else junk[r.nextInt(junk.size)]) } }
            val type = listOf("default", "append", "shift", "xc", "flussonic", "", "DEFAULT", " append ", "none", null)[r.nextInt(10)]
            val packed = CatchUp.pack(type, template)
            val url = junk[r.nextInt(junk.size)] + listOf("http://h/live/u/p/9.ts", "http://h/live/u/p/9", "http://h/x?y=1", "")[r.nextInt(4)]
            CatchUp.m3u(url, packed, randomStart(r), randomStart(r), randomStart(r))
            CatchUp.m3u(url, if (r.nextBoolean()) packed else template + "\t" + type, 0, 1, 2)
        }
    }

    @Test fun anEmptyOrUnknownCatchUpHasNoUrl() {
        assertNull(CatchUp.m3u("http://h/live/u/p/1.ts", "", 0, 1, 2))
        assertNull(CatchUp.m3u("http://h/live/u/p/1.ts", CatchUp.pack("none", "x"), 0, 1, 2))
        assertNull(CatchUp.m3u("http://h/live/u/p/1.ts", CatchUp.pack("flussonic", "x"), 0, 1, 2))
        assertNull(CatchUp.m3u("http://h/live/u/p/1.ts", CatchUp.pack("default", ""), 0, 1, 2))
        assertNull(CatchUp.m3u("http://h/other/u/p/1.ts", CatchUp.pack("xc", ""), 0, 1, 2))
    }

    private val credentials = listOf("user", "p@ss", "a b", "a+b", "a/b", "a?b=c&d", "a#b", "100%", "%2F", "é\u00FC", "\uD83D\uDE00", "'\"", "a:b", "x".repeat(300), "\\", ";", "=", "{Y}", "\${start}")

    private fun segments(url: String) = URI(url).rawPath.split("/").map { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }

    @Test fun credentialsWithSpecialCharactersStayOneSegmentEachInXtreamUrls() {
        val r = Random(21)
        repeat(400) {
            val user = credentials[r.nextInt(credentials.size)]
            val pass = credentials[r.nextInt(credentials.size)]
            val start = 1_800_000_000_000L + r.nextInt(100_000_000)
            val url = CatchUp.xtream("http://h:8080/", user, pass, "42", start, 65, listOf("UTC", "Asia/Kolkata", null)[r.nextInt(3)])
            val parts = segments(url)
            assertEquals("$url", listOf("", "timeshift", user, pass), parts.take(4))
            assertEquals("65", parts[4])
            assertEquals("42.ts", parts.last())
            val php = CatchUp.xtreamPhp("http://h:8080", user, pass, "42", start, 65, "UTC")
            val query = URI(php).rawQuery.split("&").associate { it.substringBefore("=") to URLDecoder.decode(it.substringAfter("=").replace("+", "%2B"), "UTF-8") }
            assertEquals(user, query["username"])
            assertEquals(pass, query["password"])
            assertEquals("42", query["stream"])
        }
    }

    @Test fun anXtreamMadePlaylistKeepsItsCredentialsAsWrittenAndFindsTheStreamId() {
        val url = "http://h:8080/live/us%20er/p%40ss/777.m3u8"
        val out = CatchUp.m3u(url, CatchUp.pack("xc", ""), 1_800_000_000_000L, 1_800_003_600_000L, 1_800_100_000_000L)!!
        assertTrue(out, out.startsWith("http://h:8080/timeshift/us%20er/p%40ss/65/") && out.endsWith("/777.ts"))
        assertEquals(XtreamUrls.enc("a b"), "a%20b")
    }

    @Test fun eligibilityHoldsAtTheEdgesAndWithOddDays() {
        val now = 1_800_000_000_000L
        val day = 86_400_000L
        assertTrue(CatchUp.eligible(7, now - 7 * day, now - 6 * day, now))
        assertFalse(CatchUp.eligible(7, now - 7 * day - 1, now - 6 * day, now))
        assertFalse(CatchUp.eligible(0, now - 1, now, now))
        assertFalse(CatchUp.eligible(-3, now - 1, now, now))
        assertFalse(CatchUp.eligible(7, now - 1, now + 1, now))
        assertEquals(0L, CatchUp.maxBehind(-5))
        assertTrue(CatchUp.maxBehind(Int.MAX_VALUE) > 0)
        assertEquals(0L, CatchUp.clampBehind(-1, 7))
        assertEquals(CatchUp.maxBehind(7), CatchUp.clampBehind(Long.MAX_VALUE, 7))
        assertEquals("-0:00 behind live", CatchUp.behindText(Long.MIN_VALUE))
        assertTrue(CatchUp.behindText(Long.MAX_VALUE).startsWith("-"))
    }
}
