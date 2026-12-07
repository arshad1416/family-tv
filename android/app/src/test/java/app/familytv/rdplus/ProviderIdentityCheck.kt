package app.familytv.rdplus

import app.familytv.portal.Source
import com.google.gson.JsonParser

object ProviderIdentityCheck {
    @JvmStatic fun main(args: Array<String>) {
        val source = Source("s", "xtream", "Configured", listOf("https://provider.example"), "user", "password")
        var reads = 0
        val ids = ProviderIdentity.load(source, "https://provider.example", "123", false) { request, maxBytes ->
            reads++
            check(request.url.isHttps && request.url.host == "provider.example" && maxBytes == 128 * 1024)
            check(request.url.queryParameter("action") == "get_vod_info")
            check(request.url.queryParameter("vod_id") == "123")
            check(request.header("Authorization") == null)
            JsonParser.parseString("""{"info":{"tmdb_id":"456","imdb_id":"tt1234567"}}""").asJsonObject
        }
        check(reads == 1 && ids.tmdb == "456" && ids.imdb == "tt1234567")
        fun denied(block: () -> Unit) {
            val failure = runCatching(block).exceptionOrNull()
            check(failure is RdplusFailure && failure.reason == RdplusError.IdentityUnverified)
        }
        denied { ProviderIdentity.load(source.copy(serverUrls = listOf("http://provider.example")), "http://provider.example", "123", false) { _, _ -> error("HTTP must not be read") } }
        denied { ProviderIdentity.load(source, "https://other.example", "123", false) { _, _ -> error("Unconfigured server must not be read") } }
        denied { ProviderIdentity.load(source.copy(username = null), "https://provider.example", "123", false) { _, _ -> error("Missing credentials must not be read") } }
        denied { ProviderIdentity.load(source, "https://provider.example", "../title", false) { _, _ -> error("Invalid item must not be read") } }
        listOf("""{"info":{"tmdb_id":"456","tmdb":"789"}}""", """{"info":{"tmdb_id":"0"}}""", """{"info":{"imdb_id":"tt1234567","imdb":"tt7654321"}}""", """{"info":{"tmdb_id":"456.5"}}""", """{"info":[]}""").forEach { body ->
            denied { ProviderIdentity.load(source, "https://provider.example", "123", true) { _, _ -> JsonParser.parseString(body).asJsonObject } }
        }
        println("RD+ bounded provider identity checks passed")
    }
}
