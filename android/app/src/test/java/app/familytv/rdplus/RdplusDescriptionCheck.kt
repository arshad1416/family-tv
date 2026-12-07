package app.familytv.rdplus

/** Synthetic release descriptions only. Executed by RdplusPolicyCheck and the local JVM runner. */
object RdplusDescriptionCheck {
    private fun release(filename: String = "Synthetic.Movie.2025.1080p.mkv", season: Int = 0, episode: Int = 0, resolution: Int = 1080, video: String = "1080p", audio: String = "Unknown", seeders: Long? = null) =
        Choice("synthetic", filename, season, episode, resolution, video, audio, seeders)

    @JvmStatic fun main(args: Array<String>) {
        var count = 0
        val failures = mutableListOf<String>()
        fun case(name: String, block: () -> Unit) {
            count++
            runCatching(block).exceptionOrNull()?.let { failures += "$name: ${it.message}" }
        }
        case("movie omits placeholder episode") { check(!release().label.contains("S00/E00")) }
        case("ordinary episode remains") { check(release(season = 2, episode = 4).label.contains("S02/E04")) }
        case("season zero special remains") { check(release(season = 0, episode = 3).label.contains("S00/E03")) }
        case("no episode does not invent one") { check(!release(season = 2, episode = 0).label.contains("S02/E00")) }
        case("resolution shown once") { check(Regex("1080p", RegexOption.IGNORE_CASE).findAll(release().label).count() == 1) }
        case("4K aliases deduplicate") { check(!release(filename = "Synthetic.2025.4K.mkv", resolution = 2160, video = "4K").label.contains("Video:")) }
        case("interlaced stays distinct") { check(release(filename = "Synthetic.2025.1080i.mkv", video = "1080i").label.contains("1080i")) }
        case("unknown metadata is omitted") { check(!release().label.contains("Unknown", true) && !release().label.contains("Seeders:")) }
        case("blank metadata is omitted") { check(!release(video = " ", audio = " ").label.contains("Video:") && !release(audio = " ").label.contains("Audio:")) }
        case("zero seeders retained") { check(release(seeders = 0).label.contains("Seeders: 0")) }
        case("known audio retained") { check(release(audio = "AAC 5.1").label.contains("Audio: AAC 5.1")) }
        case("non-resolution video retained") { check(release(video = "HEVC").label.contains("Video: HEVC")) }
        case("long raw filename leaves default label") {
            val name = "Synthetic.Movie.2025.1080p.WEB-DL.very.long.release.discriminator.and.more.details.x265-GROUP.mkv"
            check(!release(filename = name).label.contains(name))
        }
        case("explicit source tags stay visible") {
            listOf("CAM", "HDCAM", "TS", "HDTS", "WEB-DL", "BluRay", "REMUX", "WEBRip").forEach { tag ->
                check(release(filename = "Synthetic.2025.1080p.$tag.mkv").description.primary == "1080p · $tag") { tag }
            }
        }
        case("qualified sources combine without hiding camera warning") {
            check(release(filename = "Synthetic.2025.1080p.CAM.WEB-DL.mkv").description.primary == "1080p · CAM · WEB-DL")
        }
        case("film names and ts container are not source claims") {
            listOf("Cam.2025.1080p.mkv", "Cameron.2025.1080p.mkv", "Camera.2025.1080p.mkv", "Charlottes.Web.2025.1080p.mkv", "Synthetic.2025.1080p.ts", "Cam.mkv").forEach {
                check(release(filename = it).description.primary == "1080p") { it }
            }
        }
        case("bare web is not a source claim") { check(release(filename = "Synthetic.2025.1080p.WEB.mkv").description.primary == "1080p") }
        case("source before resolution follows year anchor") { check(release(filename = "Synthetic.2025.HDCAM.1080p.mkv").description.primary == "1080p · HDCAM") }
        case("unqualified title source word is not inferred") { check(release(filename = "Synthetic.CAM.mkv").description.primary == "1080p") }
        case("4K presentation uses canonical resolution once") {
            val d = release(filename = "Synthetic.2025.4K.WEB-DL.mkv", resolution = 2160, video = "2160p").description
            check(d.primary == "2160p · WEB-DL" && d.details.isEmpty() && !d.discriminator.contains("4K"))
        }
        case("interlaced metadata does not become progressive") {
            val d = release(filename = "Synthetic.2025.1080i.mkv", video = "1080p").description
            check(d.primary == "1080i" && d.details.isEmpty())
        }
        case("negative seeder sentinel omitted") { check(release(seeders = -1).description.details.isEmpty()) }
        case("no metadata is invented") {
            val d = release(filename = "Synthetic.Movie.mkv", resolution = 0, video = "", audio = "", seeders = null).description
            check(d.primary == "Release" && d.details.isEmpty())
        }
        case("same resolution releases keep source distinctions") {
            val cam = release(filename = "Synthetic.2025.1080p.CAM.mkv").description
            val web = release(filename = "Synthetic.2025.1080p.WEB-DL.mkv").description
            check(cam.primary != web.primary)
        }
        case("codec group and language remain in readable discriminator") {
            val d = release(filename = "Synthetic.2025.1080p.WEB-DL.FRENCH.x265-GROUP.mkv").description
            check(d.discriminator.contains("FRENCH") && d.discriminator.contains("x265-GROUP") && d.details.isEmpty())
        }
        case("long filename bounded and retained exactly") {
            val filename = "Synthetic." + "Long.Title.".repeat(30) + "2025.1080p.WEB-DL.x265-GROUP.mkv"
            val row = release(filename = filename)
            check(row.description.discriminator.length <= 90 && row.description.fullFilename == filename && row.filename == filename)
        }
        case("description formatting leaves selection identity intact") {
            val row = release(filename = "Synthetic.2025.1080p.CAM.mkv")
            val before = row.copy()
            row.description
            check(row == before && row.id == "synthetic")
        }
        listOf("4320p" to 4320, "8K" to 4320, "2160p" to 2160, "4K" to 2160, "UHD" to 2160, "1440p" to 1440, "QHD" to 1440, "1080p" to 1080, "FHD" to 1080, "1080i" to 1080, "720p" to 720, "HD" to 720, "576p" to 576, "480p" to 480, "SD" to 480, "360p" to 360, "240p" to 240).forEach { (hint, height) ->
            case("producer resolution $hint is not repeated as video") {
                val d = release(filename = "Synthetic.Movie.2025.mkv", resolution = height, video = hint).description
                check(d.primary == "${height}${if (hint == "1080i") "i" else "p"}" && d.details.isEmpty()) { "${d.primary} / ${d.details}" }
            }
        }
        case("resolution aliases do not erase title words") {
            val d = release(filename = "Synthetic.HD.SD.FHD.UHD.QHD.2025.720p.mkv", resolution = 720, video = "HD").description
            check(d.discriminator == "Synthetic HD SD FHD UHD QHD 2025")
        }
        case("HD inside a non-resolution video value is preserved") {
            check(release(video = "DTS-HD MA").description.details == "Video: DTS-HD MA")
        }
        check(failures.isEmpty()) { failures.joinToString("\n") }
        println("RD+ description checks passed ($count cases)")
    }
}
