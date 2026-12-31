package eu.kanade.tachiyomi.util.system

import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.Executor

/**
 * Points every WebView in the app at the same proxy as the HTTP client.
 *
 * They have to match: Cloudflare ties its clearance cookie to the IP address that solved the challenge, so a
 * challenge solved in a WebView that skips the proxy wouldn't work for requests that go through it.
 */
object WebViewProxy {

    private val directExecutor = Executor { it.run() }

    /**
     * Routes WebViews through [proxy], or back to the system setting when it's null.
     */
    fun apply(proxy: Proxy?) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            if (proxy != null) {
                logcat(LogPriority.WARN) { "This WebView can't use a proxy (PROXY_OVERRIDE unsupported)" }
            }
            return
        }
        val controller = ProxyController.getInstance()
        val address = proxy?.address() as? InetSocketAddress
        if (proxy == null || address == null) {
            controller.clearProxyOverride(directExecutor) {}
            return
        }

        val schemes = if (proxy.type() == Proxy.Type.SOCKS) listOf("socks5", "socks") else listOf("http")
        for (scheme in schemes) {
            try {
                val config = ProxyConfig.Builder()
                    .addProxyRule("$scheme://${address.hostString}:${address.port}")
                    .build()
                controller.setProxyOverride(config, directExecutor) {}
                return
            } catch (e: IllegalArgumentException) {
                logcat(LogPriority.WARN, e) { "WebView rejected the $scheme proxy rule" }
            }
        }
    }
}
