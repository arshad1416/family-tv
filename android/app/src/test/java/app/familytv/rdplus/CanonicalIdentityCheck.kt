package app.familytv.rdplus

import app.familytv.iptv.XtInfoIds
import okhttp3.Request

object CanonicalIdentityCheck {
    @JvmStatic fun main(args: Array<String>) {
        fun identityDenied(row: String?, ids: XtInfoIds, key: String?) {
            val failure = runCatching { CanonicalIdentity.load(row, ids, false, key) }.exceptionOrNull()
            check(failure is RdplusFailure && failure.reason == RdplusError.IdentityUnverified)
        }
        // Each case rejects before transport; no real endpoint/portal fixture is invoked.
        identityDenied("123", XtInfoIds("123", null, null), null)
        identityDenied("123", XtInfoIds("124", null, null), "test")
        identityDenied("0", XtInfoIds(null, null, null), "test")
        identityDenied(null, XtInfoIds("-1", null, null), "test")
        identityDenied(null, XtInfoIds(null, "not-an-imdb-id", null), "test")
        identityDenied(null, XtInfoIds(null, null, 2026), "test")
        listOf("http://127.0.0.1/config", "https://user:password@portal.example/config", "https://portal.example:444/config", "https://portal.example/config#fragment").forEach { url ->
            val failure = runCatching { RdplusHttp.get(Request.Builder().url(url).build()) }.exceptionOrNull()
            check(failure is RdplusFailure && failure.reason == RdplusError.ProviderBlocked)
        }
        println("RD+ canonical identity/transport checks passed (10 deny-before-network scenarios)")
    }
}
