package app.familytv.rdplus

import app.familytv.iptv.XtInfoIds
import app.familytv.iptv.XtreamUrls
import app.familytv.portal.Source
import com.google.gson.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request

/** Missing-ID fallback only, using configured IPTV credentials, never a portal bearer or RD key. */
internal object ProviderIdentity {
    fun load(source: Source, activeServer: String?, itemId: String, series: Boolean, read: (Request, Int) -> JsonObject = RdplusHttp::get): XtInfoIds {
        try {
            if (source.type != "xtream" || source.username.isNullOrBlank() || !Regex("[1-9][0-9]{0,19}").matches(itemId)) fail()
            val server = activeServer?.trimEnd('/') ?: fail()
            if (source.serverUrls.orEmpty().none { it.trimEnd('/') == server }) fail()
            val base = server.toHttpUrlOrNull() ?: fail()
            if (!base.isHttps || base.port != 443 || base.username.isNotEmpty() || base.password.isNotEmpty() || base.query != null || base.fragment != null) fail()
            val (action, parameter) = if (series) "get_series_info" to "series_id" else "get_vod_info" to "vod_id"
            val url = XtreamUrls.api(server, source.username, source.password.orEmpty(), action, mapOf(parameter to itemId))
            val response = read(Request.Builder().url(url).get().build(), 128 * 1024)
            val info = response.get("info")?.takeIf { it.isJsonObject }?.asJsonObject ?: fail()
            fun values(names: List<String>, valid: (String) -> Boolean): String? {
                val found = names.mapNotNull { name ->
                    val value = info.get(name)?.takeUnless { it.isJsonNull } ?: return@mapNotNull null
                    if (!value.isJsonPrimitive) fail()
                    val raw = value.asString.trim()
                    if (raw.isEmpty() || raw == "0" || raw == "null") return@mapNotNull null
                    if (!valid(raw)) fail()
                    raw
                }.distinct()
                if (found.size > 1) fail()
                return found.firstOrNull()
            }
            val tmdb = values(listOf("tmdb_id", "tmdb")) { RdplusPolicy.numericId(it) != null }
            val imdb = values(listOf("imdb_id", "imdb"), RdplusPolicy::imdb)
            if (tmdb == null && imdb == null) fail()
            return XtInfoIds(tmdb, imdb, null)
        } catch (e: RdplusFailure) { throw RdplusFailure(RdplusError.IdentityUnverified) }
        catch (_: Exception) { fail() }
    }
    private fun fail(): Nothing = throw RdplusFailure(RdplusError.IdentityUnverified)
}
