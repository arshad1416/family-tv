package app.familytv.rdplus

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Dedicated transport: no credential-bearing redirects, cookie jar, disk cache or retries. */
internal object RdplusHttp {
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .cookieJar(CookieJar.NO_COOKIES).cache(null).retryOnConnectionFailure(false)
        .connectTimeout(1, TimeUnit.SECONDS).readTimeout(1, TimeUnit.SECONDS)
        .callTimeout(1400, TimeUnit.MILLISECONDS).build()

    fun get(request: Request, maxBytes: Int = 128 * 1024): JsonObject {
        if (!request.url.isHttps || request.url.username.isNotEmpty() || request.url.password.isNotEmpty() || request.url.fragment != null || request.url.port != 443) throw RdplusFailure(RdplusError.ProviderBlocked)
        if (Thread.currentThread().isInterrupted) throw RdplusFailure(RdplusError.Cancelled)
        try {
            client.newCall(request.newBuilder().header("Cache-Control", "no-store").build()).execute().use { response ->
                if (!response.isSuccessful || response.isRedirect) throw RdplusFailure(RdplusError.ProviderFailure)
                val body = response.body ?: throw RdplusFailure(RdplusError.InvalidResponse)
                if (body.contentLength() > maxBytes) throw RdplusFailure(RdplusError.InvalidResponse)
                val source = body.source()
                source.request(maxBytes.toLong() + 1)
                if (source.buffer.size > maxBytes) throw RdplusFailure(RdplusError.InvalidResponse)
                val root = JsonParser.parseString(source.buffer.readUtf8())
                if (!root.isJsonObject) throw RdplusFailure(RdplusError.InvalidResponse)
                return root.asJsonObject
            }
        } catch (e: RdplusFailure) { throw e }
        catch (_: Exception) { throw RdplusFailure(RdplusError.ProviderFailure) }
    }
}
