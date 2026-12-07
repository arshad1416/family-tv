package app.familytv.rdplus

import app.familytv.portal.DeviceConfig
import java.security.MessageDigest

/** Transient call scope only. Never a data class, preference, session field, UI state or log value. */
internal class KeyLease(val profileId: String, val revision: Long, val config: DeviceConfig, key: String) : AutoCloseable {
    private var value: String? = key
    fun <T> useKey(block: (String) -> T): T = block(value ?: throw RdplusFailure(RdplusError.SessionChanged))
    fun fingerprint(): String = useKey { key -> MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) } }
    override fun close() { value = null }
}

/** Opaque pairing proof only. The bearer token never leaves PortalClient, even inside this handle. */
internal class RdplusPairing(private val device: String, private val generation: Long, private val proof: String) {
    fun matches(currentDevice: String?, currentGeneration: Long, currentProof: String) = device == currentDevice && generation == currentGeneration && proof == currentProof
}
