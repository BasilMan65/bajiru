package eu.kanade.tachiyomi.network

import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import java.net.InetSocketAddress
import java.net.Proxy

class NetworkPreferences(
    private val preferenceStore: PreferenceStore,
) {

    /* KMK --> fun verboseLogging(): Preference<Boolean> {
        return preferenceStore.getBoolean("verbose_logging", verboseLogging)
    } KMK <-- */

    fun dohProvider(): Preference<Int> {
        return preferenceStore.getInt("doh_provider", -1)
    }

    fun defaultUserAgent(): Preference<String> {
        return preferenceStore.getString(
            "default_user_agent",
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0.0.0 Mobile Safari/537.36",
        )
    }

    // KMK -->
    fun adBlockWebView(): Preference<Boolean> {
        return preferenceStore.getBoolean("webview_ad_block", true)
    }

    fun adBlockLastUpdated(): Preference<Long> {
        return preferenceStore.getLong(Preference.appStateKey("webview_ad_block_last_updated"), 0L)
    }

    fun proxyEnabled(): Preference<Boolean> {
        return preferenceStore.getBoolean("proxy_enabled", false)
    }

    fun proxyType(): Preference<String> {
        return preferenceStore.getString("proxy_type", PROXY_TYPE_HTTP)
    }

    fun proxyHost(): Preference<String> {
        return preferenceStore.getString("proxy_host", "")
    }

    /** Kept as text so it can use the settings text field; read it through [proxyOrNull]. */
    fun proxyPort(): Preference<String> {
        return preferenceStore.getString("proxy_port", "")
    }

    /** Package name of the VPN app opened from settings and WebView, or empty for Android's VPN settings. */
    fun vpnAppPackage(): Preference<String> {
        return preferenceStore.getString("vpn_app_package", "")
    }

    /**
     * The proxy set in settings, or null when it's off or incomplete.
     *
     * The address is left unresolved so building the HTTP client never does a DNS lookup on the main thread.
     */
    fun proxyOrNull(): Proxy? {
        if (!proxyEnabled().get()) return null
        val host = proxyHost().get().trim().takeIf { it.isNotEmpty() } ?: return null
        val port = proxyPort().get().trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        val type = if (proxyType().get() == PROXY_TYPE_SOCKS) Proxy.Type.SOCKS else Proxy.Type.HTTP
        return Proxy(type, InetSocketAddress.createUnresolved(host, port))
    }

    companion object {
        const val PROXY_TYPE_HTTP = "http"
        const val PROXY_TYPE_SOCKS = "socks5"
    }
    // KMK <--
}
