package app.familytv.rdplus

import java.net.URI

/** RD+ rules. Plus is a portal switch on the profile (see [PlusGate]); the app keeps no entitlement of its own. */
internal object RdplusPolicy {
    /** Family TV+ is on only for a paired TV whose profile the portal has switched Plus on for. Nothing else grants it. */
    fun entitled(paired: Boolean, plus: Boolean?) = paired && plus == true
    fun numericId(value: String?): Long? = value?.takeIf { Regex("[1-9][0-9]*").matches(it) }?.toLongOrNull()?.takeIf { it <= 9007199254740991L }
    fun imdb(value: String?) = value != null && Regex("tt[0-9]{7,10}").matches(value)
    fun downloadUrl(value: String): Boolean = runCatching {
        val u = URI(value)
        val host = u.host?.lowercase() ?: return false
        (u.rawAuthority.equals(host, ignoreCase = true) || u.rawAuthority.equals("$host:443", ignoreCase = true)) && value.toByteArray(Charsets.UTF_8).size <= 8192 && u.scheme == "https" && u.rawUserInfo == null && u.rawFragment == null && (u.port == -1 || u.port == 443) &&
            (host == "download.real-debrid.com" || host.endsWith(".download.real-debrid.com"))
    }.getOrDefault(false)
    fun sorted(rows: List<Choice>): List<Choice> {
        require(rows.size <= 40 && rows.map { it.id }.distinct().size == rows.size)
        return rows.sortedByDescending { it.resolution }
    }
}

internal data class Choice(val id: String, val filename: String, val season: Int, val episode: Int, val resolution: Int, val video: String, val audio: String, val seeders: Long?) {
    val description: RdplusDescription get() = RdplusDescriptions.format(this)
    val label: String get() = description.let { listOf(it.primary, it.details, it.discriminator).filter(String::isNotBlank).joinToString(" · ") }
}

internal enum class RdplusError(val message: String) {
    NotInstalled("Install the RD+ companion to use Torrentio [RD+]."),
    UntrustedPeer("The RD+ companion is not trusted by this build."),
    IncompatibleVersion("Update the RD+ companion to a compatible version."),
    NotConfigured("RD+ needs an active portal add-on and a configured Real-Debrid key."),
    IdentityUnverified("This title's identity could not be verified. IPTV remains available."),
    SessionChanged("The profile or viewing permissions changed. Open the title again."),
    Cancelled("RD+ was cancelled."), Busy("RD+ is busy. Try again."),
    ExpiredSelection("This release selection expired. List releases again."),
    ProviderBlocked("This release cannot be played by RD+."),
    ProviderFailure("RD+ could not complete the request. Try again or choose IPTV."),
    InvalidResponse("RD+ returned an invalid response.");
    companion object { fun from(code: String) = entries.firstOrNull { it.name == code } ?: ProviderFailure }
}
internal class RdplusFailure(val reason: RdplusError) : Exception(reason.name)
