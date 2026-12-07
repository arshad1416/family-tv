package app.familytv.rdplus

import app.familytv.iptv.XtInfoIds
import com.google.gson.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/** Exact ID lookup only: a provider's display title is never a search query or canonical identity. */
internal object CanonicalIdentity {
    fun load(rowTmdb: String?, ids: XtInfoIds, series: Boolean, tmdbKey: String?): JsonObject {
        val key = tmdbKey?.takeIf { it.isNotBlank() } ?: fail()
        val row = RdplusPolicy.numericId(rowTmdb)
        val info = RdplusPolicy.numericId(ids.tmdb)
        if (rowTmdb != null && row == null || ids.tmdb != null && info == null || row != null && info != null && row != info) fail()
        val imdb = ids.imdb?.takeIf(RdplusPolicy::imdb)
        fun get(path: String, append: Boolean = false): JsonObject {
            val url = "https://api.themoviedb.org/3/$path".toHttpUrl().newBuilder()
            if (append) url.addQueryParameter("append_to_response", "external_ids")
            val request = Request.Builder()
            if (key.length == 32 && key.all { it.isLetterOrDigit() }) url.addQueryParameter("api_key", key) else request.header("Authorization", "Bearer $key")
            return RdplusHttp.get(request.url(url.build()).get().build())
        }
        val kind = if (series) "tv" else "movie"
        val id = row ?: info ?: run {
            if (imdb == null) fail()
            val found = get("find/$imdb?external_source=imdb_id")
            val hits = found.getAsJsonArray(if (series) "tv_results" else "movie_results") ?: fail()
            if (hits.size() != 1) fail()
            RdplusPolicy.numericId(hits[0].asJsonObject.get("id")?.toString()) ?: fail()
        }
        val detail = get("$kind/$id", append = series)
        if (RdplusPolicy.numericId(detail.get("id")?.toString()) != id) fail()
        fun text(root: JsonObject, name: String) = root.get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
        val canonicalImdb = (if (series) detail.getAsJsonObject("external_ids")?.let { text(it, "imdb_id") } else text(detail, "imdb_id"))?.takeIf(RdplusPolicy::imdb) ?: fail()
        if (imdb != null && imdb != canonicalImdb) fail()
        val name = text(detail, if (series) "name" else "title")?.takeIf { it.isNotBlank() && it.toByteArray().size <= 512 && it.none(Char::isISOControl) } ?: fail()
        val date = text(detail, if (series) "first_air_date" else "release_date") ?: fail()
        val year = date.take(4).takeIf { Regex("[0-9]{4}").matches(it) }?.toIntOrNull()?.takeIf { it in 1800..2200 } ?: fail()
        return JsonObject().apply {
            add("title", JsonObject().apply {
                addProperty("id", id); addProperty("show", series); addProperty("name", name); addProperty("year", year)
                addProperty("poster", text(detail, "poster_path")?.takeIf { it.startsWith("/") }?.let { "https://image.tmdb.org/t/p/w500$it" }.orEmpty())
            })
            addProperty("imdb", canonicalImdb)
        }
    }
    private fun fail(): Nothing = throw RdplusFailure(RdplusError.IdentityUnverified)
}
