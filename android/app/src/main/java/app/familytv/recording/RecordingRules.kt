package app.familytv.recording

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** A recording of a channel: asked for, running, or finished. Kept as JSON ([Recordings]), so it needs a proguard keep. */
data class Recording(
    val id: String = "",
    val sourceId: String = "",
    val categoryId: String = "",
    val streamId: String = "",
    val channel: String = "",
    val title: String = "",
    /** When the recording begins (a scheduled one starts a minute early, [RecordingRules.LEAD_MS]). */
    val start: Long = 0,
    /** When it ends; "Stop" can end it earlier. */
    val stop: Long = 0,
    val state: String = RecordingRules.SCHEDULED,
    /** The file name inside the recordings folder, once it has started. */
    val file: String? = null,
    val bytes: Long = 0,
    /** Why it stopped early or never ran, or the size estimate while it runs. */
    val note: String? = null,
    /** Where a viewer stopped watching it, for resuming. */
    val positionMs: Long = 0,
)

/** The decisions of recording, kept pure so they are tested without a TV: space, schedule, names, times. */
object RecordingRules {
    const val SCHEDULED = "scheduled"
    const val RECORDING = "recording"
    const val DONE = "done"
    const val FAILED = "failed"

    /** A recording never starts, and stops by itself, with less than this free. */
    const val MIN_FREE_BYTES = 2L * 1024 * 1024 * 1024
    /** A scheduled recording begins this long before its programme. */
    const val LEAD_MS = 60_000L
    /** It runs this long past the programme's stop time. */
    const val AFTER_MS = 2 * 60_000L
    /** Record now with no guide data runs this long, unless stopped. */
    const val NOW_DEFAULT_MS = 60 * 60_000L
    /** The first stretch of a recording gives its bitrate, and so its size estimate. */
    const val PROBE_MS = 10_000L
    const val MAX_NAME = 80
    const val MAX_ITEMS = 100

    fun canStart(freeBytes: Long) = freeBytes >= MIN_FREE_BYTES

    /** Recording goes on only while there is room: false at under [MIN_FREE_BYTES] free. */
    fun mayContinue(freeBytes: Long) = freeBytes >= MIN_FREE_BYTES

    /** A programme's recording stops two minutes after the programme does. */
    fun stopFor(programmeStop: Long) = programmeStop + AFTER_MS

    /** Record now: until the programme on air ends (plus [AFTER_MS]) when the guide knows it, else [NOW_DEFAULT_MS]. */
    fun nowStop(now: Long, programmeStop: Long?): Long = if (programmeStop != null && programmeStop > now) stopFor(programmeStop) else now + NOW_DEFAULT_MS

    /** When a scheduled recording of a programme starting at [programmeStart] begins. */
    fun startFor(programmeStart: Long, now: Long) = maxOf(now, programmeStart - LEAD_MS)

    /** The size the whole recording will come to, from what was written in the first [elapsedMs] of it. */
    fun estimateBytes(bytesSoFar: Long, elapsedMs: Long, totalMs: Long): Long =
        if (elapsedMs <= 0 || bytesSoFar <= 0 || totalMs <= 0) 0 else (bytesSoFar.toDouble() / elapsedMs * totalMs).toLong()

    /** It fits when the estimate leaves [MIN_FREE_BYTES] free. */
    fun fits(estimateBytes: Long, freeBytes: Long) = freeBytes - estimateBytes >= MIN_FREE_BYTES

    /** "3.2 GB", "850 MB". */
    fun sizeText(bytes: Long): String {
        val gb = bytes / (1024.0 * 1024 * 1024)
        return if (gb >= 1) String.format(Locale.ROOT, "%.1f GB", gb) else String.format(Locale.ROOT, "%d MB", (bytes / (1024 * 1024)).coerceAtLeast(0))
    }

    /** "About 3.2 GB, 18.0 GB free". */
    fun estimateText(estimateBytes: Long, freeBytes: Long) = "About ${sizeText(estimateBytes)}, ${sizeText(freeBytes)} free"

    /** The existing recording this one would overlap, or null. Two at once are refused: the line allows one stream. */
    fun conflict(existing: List<Recording>, start: Long, stop: Long, ignoreId: String? = null): Recording? =
        existing.firstOrNull { it.id != ignoreId && (it.state == SCHEDULED || it.state == RECORDING) && start < it.stop && it.start < stop }

    /** "2026-12-07_2030_The_News_CBC.ts": sortable, safe on any file system, at most [MAX_NAME] characters. */
    fun fileName(channel: String, title: String, start: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.ROOT).apply { timeZone = zone }.format(start)
        fun clean(s: String) = s.replace(Regex("[^\\p{L}\\p{N}]+"), "_").trim('_')
        val base = listOf(stamp, clean(title), clean(channel)).filter { it.isNotEmpty() }.joinToString("_")
        // Cut on a code point, not in the middle of a letter outside the basic plane (a surrogate pair).
        val cut = if (base.length > MAX_NAME) base.substring(0, if (Character.isHighSurrogate(base[MAX_NAME - 1])) MAX_NAME - 1 else MAX_NAME) else base
        return cut.trimEnd('_') + ".ts"
    }

    /** [name], or with "-2", "-3"… before the extension when it is [taken]. */
    fun unique(name: String, taken: Set<String>): String {
        if (name !in taken) return name
        val dot = name.lastIndexOf('.')
        val stem = if (dot < 0) name else name.substring(0, dot)
        val ext = if (dot < 0) "" else name.substring(dot)
        var n = 2
        while ("$stem-$n$ext" in taken) n++
        return "$stem-$n$ext"
    }

    /** Where playback picks up: null within the first 10 s, or when the viewer got to the last 30 s. */
    fun resumeAt(positionMs: Long, durationMs: Long): Long? =
        if (positionMs < 10_000 || (durationMs > 0 && positionMs > durationMs - 30_000)) null else positionMs

    /** What to remember when the viewer stops: 0 (the start) once they have watched to the end. */
    fun savedPosition(positionMs: Long, durationMs: Long): Long =
        if (durationMs > 0 && positionMs > durationMs - 30_000) 0 else positionMs.coerceAtLeast(0)

    /** A new id: unique among the list, readable in logs. */
    fun idFor(sourceId: String, streamId: String, start: Long) = "$sourceId/$streamId/$start"
}
