package app.familytv.iptv

import java.io.BufferedReader
import java.io.Reader

data class M3uEntry(
    val name: String,
    val url: String,
    val group: String,
    val logo: String?,
    val tvgId: String?,
    val chno: Int?,
    val catchupDays: Int,
    /** [app.familytv.iptv.CatchUp.pack] of the entry's catchup type and source, "" for none. */
    val catchup: String = "",
)

/**
 * Line-by-line M3U reader. It never holds the whole playlist in memory, which matters on
 * 1 GB Fire TV Sticks where provider playlists can be tens of megabytes.
 */
object M3uParser {
    private val attr = Regex("""([\w-]+)="([^"]*)"""")

    fun parse(reader: Reader, onEntry: (M3uEntry) -> Unit) {
        val br = if (reader is BufferedReader) reader else BufferedReader(reader, 64 * 1024)
        var info: String? = null
        var groupFromExtGrp: String? = null
        // A playlist can set catchup and catchup-source once, on its #EXTM3U line, for every channel.
        var globals: Map<String, String> = emptyMap()
        while (true) {
            val raw = br.readLine() ?: break
            val line = raw.trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXTM3U", ignoreCase = true) -> globals = attr.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                line.startsWith("#EXTINF", ignoreCase = true) -> { info = line; groupFromExtGrp = null }
                line.startsWith("#EXTGRP:", ignoreCase = true) -> groupFromExtGrp = line.substringAfter(':').trim()
                line.startsWith("#") -> Unit
                info != null -> {
                    onEntry(toEntry(info, groupFromExtGrp, line, globals))
                    info = null
                }
            }
        }
    }

    private fun toEntry(info: String, extGrp: String?, url: String, globals: Map<String, String>): M3uEntry {
        // The display name follows the first comma that is not inside a quoted attribute.
        val cut = nameComma(info)
        val header = if (cut >= 0) info.substring(0, cut) else info
        val attrs = attr.findAll(header).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
        val name = (if (cut >= 0) info.substring(cut + 1).trim() else "").ifBlank { attrs["tvg-name"] ?: url.substringAfterLast('/') }
        val catchup = CatchUp.pack(attrs["catchup"] ?: attrs["catchup-type"] ?: globals["catchup"], attrs["catchup-source"] ?: globals["catchup-source"])
        val days = (attrs["catchup-days"] ?: attrs["tvg-rec"] ?: attrs["timeshift"] ?: globals["catchup-days"])?.toIntOrNull() ?: 0
        return M3uEntry(
            name = name,
            url = url,
            group = attrs["group-title"]?.takeIf { it.isNotBlank() } ?: extGrp ?: "Uncategorised",
            logo = attrs["tvg-logo"]?.takeIf { it.isNotBlank() },
            tvgId = attrs["tvg-id"]?.takeIf { it.isNotBlank() },
            chno = (attrs["tvg-chno"] ?: attrs["channel-number"])?.toIntOrNull(),
            // A catch-up type with no number of days is taken to keep a week.
            catchupDays = if (days == 0 && catchup.isNotEmpty()) CatchUp.DEFAULT_DAYS else days,
            catchup = catchup,
        )
    }

    private fun nameComma(info: String): Int {
        var inQuote = false
        for (i in info.indices) {
            val c = info[i]
            if (c == '"') inQuote = !inQuote
            else if (c == ',' && !inQuote) return i
        }
        return -1
    }
}
