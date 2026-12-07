package app.familytv.rdplus

/** Dependency-free checks runnable with the existing local Kotlin compiler. */
object RdplusPolicyCheck {
    @JvmStatic fun main(args: Array<String>) {
        check(RdplusPolicy.entitled(true, true)) { "a paired TV on a Plus profile must be accepted" }
        check(!RdplusPolicy.entitled(false, true)) { "unpaired is never Plus" }
        check(!RdplusPolicy.entitled(true, false))
        check(!RdplusPolicy.entitled(true, null)) { "a portal that says nothing about Plus means off" }
        check(RdplusPolicy.numericId("123") == 123L)
        check(RdplusPolicy.numericId("9007199254740991") == 9007199254740991L)
        listOf("0", "-1", "1.0", "123/anything", "", "9223372036854775808", "9007199254740992").forEach { check(RdplusPolicy.numericId(it) == null) }
        check(RdplusPolicy.imdb("tt1234567"))
        check(!RdplusPolicy.imdb("tt1234567?other"))
        check(RdplusPolicy.downloadUrl("https://abc.download.real-debrid.com/file"))
        check(RdplusPolicy.downloadUrl("https://download.real-debrid.com/file"))
        listOf("http://abc.download.real-debrid.com/file", "https://real-debrid.com.evil/file", "https://evil.example/file", "https://u@abc.download.real-debrid.com/file", "https://abc.download.real-debrid.com:444/file", "https://abc.download.real-debrid.com:/file", "https://abc.download.real-debrid.com:0443/file", "https://abc.download.real-debrid.com:+443/file", "https://abc.download.real-debrid.com/file#x").forEach { check(!RdplusPolicy.downloadUrl(it)) }
        val rows = listOf(Choice("a", "first", 1, 2, 1080, "H264", "AAC", null), Choice("b", "second", 1, 2, 2160, "H265", "DD", 0), Choice("c", "third", 1, 2, 1080, "", "", 2), Choice("d", "unknown", 0, 0, 0, "", "", null))
        check(RdplusPolicy.sorted(rows).map { it.id } == listOf("b", "a", "c", "d"))
        check(!rows[0].label.contains("Seeders:"))
        check(rows[1].label.contains("Seeders: 0"))
        check(rows[0].label.contains("S01/E02"))
        check(runCatching { RdplusPolicy.sorted(List(41) { rows[0] }) }.isFailure)
        RdplusDescriptionCheck.main(emptyArray())
        println("RD+ host policy checks passed")
    }
}
