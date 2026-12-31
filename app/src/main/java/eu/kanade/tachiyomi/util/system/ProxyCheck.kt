package eu.kanade.tachiyomi.util.system

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.awaitSuccess
import okhttp3.OkHttpClient
import tachiyomi.core.common.util.lang.withIOContext
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * Checks what websites see when the app connects through a proxy.
 *
 * It builds its own client from the current settings, so it works right after the settings change, before the
 * restart that the app's main client needs.
 */
object ProxyCheck {

    private const val TRACE_URL = "https://www.cloudflare.com/cdn-cgi/trace"

    /**
     * @param ip the public IP address sites see.
     * @param country the country code Cloudflare places that address in.
     */
    data class Result(val ip: String, val country: String)

    /**
     * Connects through [proxy] (or directly when it's null). Throws when the connection fails.
     */
    suspend fun run(proxy: Proxy?): Result = withIOContext {
        val client = OkHttpClient.Builder()
            .apply { if (proxy != null) this.proxy(proxy) }
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
        val trace = client.newCall(GET(TRACE_URL)).awaitSuccess().use { it.body.string() }
        // The trace is "key=value" lines, e.g. "ip=203.0.113.7" and "loc=CA"
        val fields = trace.lineSequence()
            .map { it.split('=', limit = 2) }
            .filter { it.size == 2 }
            .associate { (key, value) -> key to value }
        Result(ip = fields["ip"] ?: "?", country = fields["loc"] ?: "?")
    }
}
