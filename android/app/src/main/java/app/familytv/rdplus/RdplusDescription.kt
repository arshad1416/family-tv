package app.familytv.rdplus

/** Display hints from supplied metadata and explicit release tags; these are not measured media properties. */
internal data class RdplusDescription(val primary: String, val details: String, val discriminator: String, val fullFilename: String)

internal object RdplusDescriptions {
    private val resolutionToken = Regex("(?i)(?<![a-z0-9])(?:240[pi]|360[pi]|480[pi]|576[pi]|720[pi]|1080[pi]|1440[pi]|2160[pi]|4320[pi]|4k|8k)(?![a-z0-9])")
    private val releaseAnchor = Regex("(?i)(?<![a-z0-9])(?:(?:19|20)[0-9]{2}|240[pi]|360[pi]|480[pi]|576[pi]|720[pi]|1080[pi]|1440[pi]|2160[pi]|4320[pi]|4k|8k|s[0-9]{1,2}e[0-9]{1,3})(?![a-z0-9])")
    private val sourceTag = Regex("(?i)(?<![a-z0-9])(?:web[ ._-]?dl|web[ ._-]?rip|blu[ ._-]?ray|hdcam|hdts|cam|ts|hdtv|bdrip|brrip|dvdrip|remux)(?![a-z0-9])")
    private val extension = Regex("(?i)\\.(?:mkv|mp4|avi|m4v|mov|ts|m2ts|wmv|webm)$")

    fun format(row: Choice): RdplusDescription {
        val name = row.filename.replace(extension, "")
        // Require a release anchor before a source tag. Titles such as Cam and Charlotte's Web
        // and the .ts container suffix must never become claims about the source.
        val anchorEnd = releaseAnchor.find(name)?.range?.last
        val tags = if (anchorEnd == null) emptyList() else sourceTag.findAll(name).filter { it.range.first > anchorEnd }.toList()
        val sources = tags.map { match ->
            when (match.value.uppercase().replace(Regex("[ ._-]"), "")) {
                "WEBDL" -> "WEB-DL"
                "WEBRIP" -> "WEBRip"
                "BLURAY" -> "BluRay"
                "BDRIP" -> "BDRip"
                "BRRIP" -> "BRRip"
                "DVDRIP" -> "DVDRip"
                else -> match.value.uppercase()
            }
        }.distinct()
        val video = known(row.video)
        val resolution = if (row.resolution > 0) {
            val interlaced = Regex("(?i)(?<![a-z0-9])${row.resolution}i(?![a-z0-9])")
            "${row.resolution}${if (interlaced.containsMatchIn(video.orEmpty()) || interlaced.containsMatchIn(name)) "i" else "p"}"
        } else video?.let(::videoResolution)?.let { height ->
            "${height}${if (video.endsWith("i", ignoreCase = true)) "i" else "p"}"
        }
        val primary = buildList {
            if (row.episode > 0 && row.season >= 0) add("S${row.season.toString().padStart(2, '0')}/E${row.episode.toString().padStart(2, '0')}")
            resolution?.let(::add)
            addAll(sources)
        }.joinToString(" · ").ifBlank { "Release" }
        val remainingVideo = video?.let { value ->
            // Word aliases are only interpreted as complete supplied video values, never
            // removed from movie titles or non-resolution values such as DTS-HD MA.
            val exactHeight = videoResolution(value)
            if (exactHeight != null && (exactHeight == row.resolution || row.resolution <= 0)) ""
            else resolutionToken.replace(value) { match ->
                val height = videoResolution(match.value)
                if (height == row.resolution || row.resolution <= 0) "" else match.value
            }.trim(' ', '/', '|', ',', '·', '-', ';')
        }?.takeIf { it.isNotBlank() }
        val details = buildList {
            remainingVideo?.let { add("Video: $it") }
            known(row.audio)?.let { add("Audio: $it") }
            row.seeders?.takeIf { it >= 0 }?.let { add("Seeders: $it") }
        }.joinToString(" · ")
        var readable = name
        tags.asReversed().forEach { readable = readable.removeRange(it.range) }
        readable = resolutionToken.replace(readable, " ").replace(Regex("[._\\[\\]()]+"), " ").replace(Regex("\\s+"), " ").trim(' ', '-')
        val discriminator = if (readable.length <= 90) readable else readable.take(52).trimEnd() + " … " + readable.takeLast(34).trimStart()
        return RdplusDescription(primary, details, discriminator, row.filename)
    }

    private fun videoResolution(value: String): Int? = when (value.lowercase()) {
        "8k" -> 4320
        "4k", "uhd" -> 2160
        "qhd" -> 1440
        "fhd" -> 1080
        "hd" -> 720
        "sd" -> 480
        else -> value.takeIf { resolutionToken.matches(it) }?.dropLast(1)?.toIntOrNull()
    }

    private fun known(value: String): String? = value.trim().takeUnless { it.isBlank() || it.equals("unknown", ignoreCase = true) }
}
