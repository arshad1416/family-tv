package app.familytv.iptv

import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Catch-up (replay) and timeshift: which programmes can be replayed, the URLs that replay them,
 * and how far behind live a replay is. Pure, so it is tested without a device.
 */
object CatchUp {
    private const val MIN_MS = 60_000L
    private const val DAY_MS = 24 * 3_600_000L

    /** Extra time asked for past a programme's end, so a late finish is not cut off. */
    const val PADDING_MS = 5 * MIN_MS
    /** The step of Rewind and Fast-forward. */
    const val STEP_MS = 10_000L
    /** Pause for longer than this and Resume reopens the stream behind live; a blink does not. */
    const val RESUME_REOPEN_MS = 3_000L
    /** Days a playlist channel gets when it names a catch-up type but not how many days. */
    const val DEFAULT_DAYS = 7

    /** Without catch-up the player keeps this much already-played video to rewind into. */
    const val BACK_BUFFER_MS = 5 * MIN_MS

    /** Separates an M3U channel's catch-up type from its source template in [app.familytv.data.ChannelEntity.catchup]. */
    const val SPLIT = '\t'

    /** A finished programme the channel can still replay: it ended, and began within [days] days. */
    fun eligible(days: Int, start: Long, stop: Long, now: Long): Boolean =
        days > 0 && stop <= now && start >= now - days * DAY_MS

    /** No programme is longer than this; a guide that says otherwise (or a stop before its start) is wrong, and is held to it. */
    const val MAX_PROGRAMME_MS = 2 * DAY_MS

    /** The minutes to ask the server for: the programme and [PADDING_MS], rounded up. */
    fun minutes(start: Long, stop: Long): Int = ((length(start, stop) + PADDING_MS + MIN_MS - 1) / MIN_MS).toInt()

    /** How long the programme runs, between nothing and [MAX_PROGRAMME_MS]. */
    private fun length(start: Long, stop: Long): Long = (stop - start).coerceIn(0L, MAX_PROGRAMME_MS)

    /** How far behind live a replay may go, in milliseconds. */
    fun maxBehind(days: Int): Long = days.coerceAtLeast(0) * DAY_MS

    /** [behind] kept between nothing and what the channel keeps. */
    fun clampBehind(behind: Long, days: Int): Long = behind.coerceIn(0L, maxBehind(days))

    /** Milliseconds behind live of a replay whose first frame was aired at [contentStart], now at [positionMs]. */
    fun behind(now: Long, contentStart: Long, positionMs: Long): Long = (now - (contentStart + positionMs)).coerceAtLeast(0L)

    /** "-12:30 behind live" (or "-1:02:05" past an hour). */
    fun behindText(behind: Long): String {
        val s = (behind / 1000).coerceAtLeast(0)
        val h = s / 3600
        val m = s % 3600 / 60
        val sec = s % 60
        val clock = if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, sec) else String.format(Locale.ROOT, "%d:%02d", m, sec)
        return "-$clock behind live"
    }

    private val xtreamStamp = DateTimeFormatter.ofPattern("yyyy-MM-dd:HH-mm", Locale.ROOT)

    private fun zone(id: String?): ZoneId = runCatching { ZoneId.of(id?.trim().orEmpty()) }.getOrDefault(ZoneOffset.UTC)

    /** [start] written the way Xtream panels read it, in the server's own time zone ([timezone], UTC when the panel does not say). */
    fun stamp(start: Long, timezone: String?): String = xtreamStamp.format(Instant.ofEpochMilli(start).atZone(zone(timezone)))

    /** An Xtream panel's replay URL, built by [XtreamUrls.timeshift] like live ones. */
    fun xtream(server: String, user: String, pass: String, streamId: String, start: Long, minutes: Int, timezone: String?): String =
        XtreamUrls.timeshift(server, user, pass, streamId, minutes, stamp(start, timezone))

    /** The older `streaming/timeshift.php` form, for panels that only answer that one. */
    fun xtreamPhp(server: String, user: String, pass: String, streamId: String, start: Long, minutes: Int, timezone: String?): String =
        XtreamUrls.timeshiftPhp(server, user, pass, streamId, minutes, stamp(start, timezone))

    /** `http://host/live/user/pass/123(.ts)`: a playlist made from an Xtream panel. Credentials stay as the playlist wrote them. */
    private val xcLive = Regex("""^(.+?)/live/([^/]+)/([^/]+)/(\d+)(?:\.\w+)?$""")

    /** An M3U channel's `catchup` attribute and `catchup-source` template, stored as one string ("" for none). */
    fun pack(type: String?, source: String?): String {
        val t = type?.trim()?.lowercase().orEmpty()
        if (t.isEmpty() || t == "none") return ""
        return t + SPLIT + source?.trim().orEmpty()
    }

    /**
     * An M3U channel's replay URL, or null when its playlist gave no way to build one. [catchup] is
     * [pack]ed. `default` uses the template as the whole URL; `append` adds it to the channel's;
     * `shift` (`?utc=`) needs no template; `xc` needs the channel URL to be an Xtream live one.
     */
    fun m3u(channelUrl: String, catchup: String, start: Long, stop: Long, now: Long): String? {
        if (catchup.isEmpty()) return null
        val type = catchup.substringBefore(SPLIT)
        val template = catchup.substringAfter(SPLIT, "")
        val startS = start / 1000
        val durationS = (length(start, stop) + PADDING_MS) / 1000
        val nowS = now / 1000
        val filled = fill(template, startS, durationS, nowS)
        return when (type) {
            "default" -> filled.takeIf { template.isNotEmpty() }
            "append" -> if (template.isEmpty()) null else channelUrl + filled
            // An Xtream-made playlist: the panel's own timeshift URL, from the live one. Its clock is the panel's, which the playlist does not give: UTC.
            "xc" -> xcLive.matchEntire(channelUrl)?.destructured?.let { (server, user, pass, id) ->
                "$server/timeshift/$user/$pass/${minutes(start, stop)}/${stamp(start, null)}/$id.ts"
            }
            "shift" -> channelUrl + (if ('?' in channelUrl) "&" else "?") + "utc=$startS&lutc=$nowS"
            else -> null
        }
    }

    private fun fill(template: String, startS: Long, durationS: Long, nowS: Long): String {
        val at = Instant.ofEpochSecond(startS).atZone(ZoneOffset.UTC)
        fun two(n: Int) = n.toString().padStart(2, '0')
        return template
            .replace("\${start}", startS.toString()).replace("{utc}", startS.toString())
            .replace("\${end}", (startS + durationS).toString())
            .replace("\${timestamp}", nowS.toString()).replace("{lutc}", nowS.toString())
            .replace("\${duration}", durationS.toString()).replace("{duration}", durationS.toString())
            .replace("\${offset}", (nowS - startS).toString()).replace("{offset}", (nowS - startS).toString())
            .replace("{Y}", at.year.toString()).replace("{m}", two(at.monthValue)).replace("{d}", two(at.dayOfMonth))
            .replace("{H}", two(at.hour)).replace("{M}", two(at.minute)).replace("{S}", two(at.second))
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
