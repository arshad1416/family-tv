package app.familytv.rdplus

import app.familytv.portal.DeviceConfig
import app.familytv.portal.Profile
import com.google.gson.Gson
import com.google.gson.JsonObject

/** Fake JSON reads exercise the real host authority sequence; no portal/network fixture runs. */
object AuthorityReaderCheck {
    private val gson = Gson()
    @JvmStatic fun main(args: Array<String>) {
        val good = DeviceConfig(true, profile = Profile(), plus = true)
        val key = "A".repeat(32)
        fun run(config: DeviceConfig = good, expected: String? = "p1", keyProfile: String = "p1", revision: String = "7", configured: Boolean = true, current: () -> Boolean = { true }, afterKey: () -> Unit = {}, profile: () -> String = { "p1" }, block: (KeyLease) -> Unit = {}) {
            AuthorityReader.withLease({ path -> when {
                path == "/api/device/config" -> gson.toJsonTree(config).asJsonObject
                path.startsWith("/api/device/progress?") -> JsonObject().apply { addProperty("profile", profile()) }
                path == "/api/device/realdebrid/api-key?profileId=p1" -> com.google.gson.JsonParser.parseString("""{"profileId":"$keyProfile","revision":$revision,"configured":$configured,"apiKey":"$key"}""").asJsonObject.also { afterKey() }
                else -> error("Unexpected/scopeless credential request")
            } }, current, expected, block)
        }
        var lease: KeyLease? = null
        run { it -> check(it.profileId == "p1" && it.revision == 7L); it.useKey { value -> check(value == key) }; check(!it.toString().contains(key)); lease = it }
        check(runCatching { lease!!.useKey { } }.exceptionOrNull() is RdplusFailure)
        fun denied(code: RdplusError, block: () -> Unit) { val failure = runCatching(block).exceptionOrNull(); check(failure is RdplusFailure && failure.reason == code) { "Expected $code" } }
        denied(RdplusError.NotConfigured) { run(config = good.copy(paired = false)) }
        denied(RdplusError.NotConfigured) { run(config = good.copy(profile = null)) }
        denied(RdplusError.NotConfigured) { run(config = good.copy(plus = null)) }
        denied(RdplusError.NotConfigured) { run(config = good.copy(plus = false)) }
        // Plus off: the portal is asked for its config and nothing else; the Real-Debrid key is never requested.
        val asked = mutableListOf<String>()
        denied(RdplusError.NotConfigured) {
            AuthorityReader.withLease({ path -> asked += path; gson.toJsonTree(good.copy(plus = false)).asJsonObject }, { true }, "p1") { error("Plus off must never lease a key") }
        }
        check(asked == listOf("/api/device/config")) { "Plus off asked for $asked" }
        denied(RdplusError.SessionChanged) { run(expected = "old-profile") }
        denied(RdplusError.SessionChanged) { run(keyProfile = "other") }
        denied(RdplusError.SessionChanged) { run(revision = "-1") }
        denied(RdplusError.SessionChanged) { run(revision = "1.5") }
        denied(RdplusError.SessionChanged) { run(revision = "9007199254740992") }
        denied(RdplusError.NotConfigured) { run(configured = false) }
        var current = true
        denied(RdplusError.SessionChanged) { run(current = { current }, afterKey = { current = false }) }
        var profile = "p1"
        denied(RdplusError.SessionChanged) { run(profile = { profile }, afterKey = { profile = "p2" }) }
        var readCount = 0
        denied(RdplusError.NotConfigured) {
            AuthorityReader.withLease({ path ->
                readCount++
                when {
                    path == "/api/device/config" -> gson.toJsonTree(if (readCount > 1) good.copy(plus = false) else good).asJsonObject
                    path.startsWith("/api/device/progress?") -> JsonObject().apply { addProperty("profile", "p1") }
                    else -> JsonObject().apply { addProperty("profileId", "p1"); addProperty("revision", 7); addProperty("configured", true); addProperty("apiKey", key) }
                }
            }, { true }, "p1") { error("Expired grant must never consume the key") }
        }
        println("RD+ authority checks passed (boundary scenarios)")
    }
}
