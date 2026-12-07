package app.familytv.rdplus

import app.familytv.portal.DeviceConfig
import com.google.gson.Gson
import com.google.gson.JsonObject

/** Host authority sequence, isolated for JVM checks. The caller supplies bounded authenticated reads. */
internal object AuthorityReader {
    fun <T> withLease(read: (String) -> JsonObject, current: () -> Boolean, expectedProfile: String?, block: (KeyLease) -> T): T {
        fun changed(): Nothing = throw RdplusFailure(RdplusError.SessionChanged)
        fun checkCurrent() { if (!current()) changed() }
        fun get(path: String): JsonObject { checkCurrent(); return read(path).also { checkCurrent() } }
        fun config(): DeviceConfig {
            val c = try { Gson().fromJson(get("/api/device/config"), DeviceConfig::class.java) } catch (e: RdplusFailure) { throw e } catch (_: Exception) { throw RdplusFailure(RdplusError.InvalidResponse) }
            if (c?.profile == null || !RdplusPolicy.entitled(c.paired, c.plus)) throw RdplusFailure(RdplusError.NotConfigured)
            return c
        }
        fun profile(): String = get("/api/device/progress?since=9007199254740991").get("profile")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
            ?.takeIf { Regex("[A-Za-z0-9_.:-]{1,128}").matches(it) } ?: changed()
        val before = config()
        val profileId = profile()
        if (expectedProfile != null && expectedProfile != profileId) changed()
        val key = get("/api/device/realdebrid/api-key?profileId=$profileId")
        val returnedProfile = key.get("profileId")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
        val revision = key.get("revision")?.toString()?.takeIf { Regex("[0-9]+").matches(it) }?.toLongOrNull()?.takeIf { it <= 9007199254740991L } ?: changed()
        if (returnedProfile != profileId) changed()
        if (key.get("configured")?.toString() != "true") throw RdplusFailure(RdplusError.NotConfigured)
        val apiKey = key.get("apiKey")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString?.takeIf { Regex("[A-Za-z0-9]{16,512}").matches(it) }
            ?: throw RdplusFailure(RdplusError.NotConfigured)
        if (profile() != profileId) changed()
        val after = config()
        if (before.profile != after.profile) changed()
        checkCurrent()
        val lease = KeyLease(profileId, revision, after, apiKey)
        try { return block(lease) } finally { lease.close() }
    }
}
