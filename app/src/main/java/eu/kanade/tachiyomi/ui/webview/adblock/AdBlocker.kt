package eu.kanade.tachiyomi.ui.webview.adblock

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.NetworkPreferences
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import logcat.LogPriority
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.injectLazy
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Host-based ad blocker for the in-app WebView.
 *
 * A request is blocked when its host, or any parent domain of it, is on the blocklist: an "ads.com" entry blocks
 * "cdn.ads.com" too. The list starts from a small built-in file (assets/adblock/hosts.txt) and can be extended
 * with the StevenBlack unified hosts list (about 76k domains), downloaded from settings.
 *
 * Only the WebView the user browses in uses this. The hidden WebView that solves Cloudflare challenges for
 * sources does not, so blocking can never break source loading.
 */
class AdBlocker(private val context: Context) {

    private val networkHelper: NetworkHelper by injectLazy()
    private val networkPreferences: NetworkPreferences by injectLazy()

    private val loadMutex = Mutex()

    @Volatile
    private var blockedHosts: Set<String> = emptySet()

    @Volatile
    private var isLoaded = false

    val blockedHostCount: Int
        get() = blockedHosts.size

    private val downloadedList: File
        get() = File(context.filesDir, DOWNLOADED_LIST)

    val hasDownloadedList: Boolean
        get() = downloadedList.exists()

    /**
     * Reads the blocklist once. Call it before the WebView starts loading; until it's done nothing is blocked.
     */
    suspend fun load() = withIOContext {
        loadMutex.withLock {
            if (isLoaded) return@withLock
            blockedHosts = readBuiltInList() + readDownloadedList()
            isLoaded = true
        }
    }

    /**
     * Whether a request to [uri] should be blocked. It only reads an in-memory set, so it's safe to call from the
     * WebView's network threads.
     */
    fun isBlocked(uri: Uri): Boolean = isBlockedHost(uri.host)

    fun isBlockedHost(host: String?): Boolean {
        val hosts = blockedHosts
        if (host.isNullOrEmpty() || hosts.isEmpty()) return false
        var candidate = host.lowercase()
        while (true) {
            if (candidate in hosts) return true
            val dot = candidate.indexOf('.')
            // Stop before a bare top-level domain like "com"
            if (dot == -1 || candidate.indexOf('.', dot + 1) == -1) return false
            candidate = candidate.substring(dot + 1)
        }
    }

    /**
     * Downloads the full hosts list, saves it for next time and starts using it.
     *
     * @return the number of blocked domains now in use.
     */
    suspend fun updateFromNetwork(): Int = withIOContext {
        val body = networkHelper.client.newCall(GET(HOSTS_URL)).awaitSuccess().use { it.body.string() }
        val downloaded = parseHosts(body.lineSequence())
        // A captive portal or error page parses to almost nothing; keep the old list in that case
        check(downloaded.size >= MIN_DOWNLOADED_HOSTS) { "the list looks incomplete (${downloaded.size} domains)" }

        val file = downloadedList
        file.parentFile?.mkdirs()
        val tmpFile = File(file.parentFile, "${file.name}.tmp")
        tmpFile.writeText(body)
        if (!tmpFile.renameTo(file)) error("couldn't save the list")

        loadMutex.withLock {
            blockedHosts = readBuiltInList() + downloaded
            isLoaded = true
        }
        networkPreferences.adBlockLastUpdated().set(System.currentTimeMillis())
        blockedHosts.size
    }

    private fun readBuiltInList(): Set<String> {
        return try {
            context.assets.open(BUILT_IN_LIST).bufferedReader().useLines { parseHosts(it) }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Couldn't read the built-in ad blocklist" }
            emptySet()
        }
    }

    private fun readDownloadedList(): Set<String> {
        val file = downloadedList
        if (!file.exists()) return emptySet()
        return try {
            file.useLines { parseHosts(it) }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Couldn't read the downloaded ad blocklist" }
            emptySet()
        }
    }

    companion object {
        private const val BUILT_IN_LIST = "adblock/hosts.txt"
        private const val DOWNLOADED_LIST = "adblock/hosts.txt"
        private const val HOSTS_URL = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts"
        private const val MIN_DOWNLOADED_HOSTS = 1_000

        private val WHITESPACE = Regex("\\s+")
        private val NOT_DOMAINS = setOf(
            "localhost",
            "localhost.localdomain",
            "local",
            "broadcasthost",
            "ip6-localhost",
            "ip6-loopback",
        )

        /**
         * Hides common ad slots that are served from the site's own domain, so host blocking can't catch them.
         */
        private const val COSMETIC_CSS = ".adsbygoogle, ins.adsbygoogle, div[id^='div-gpt-ad'], " +
            "iframe[id^='google_ads'], iframe[src*='doubleclick.net'], iframe[src*='googlesyndication.com'] " +
            "{ display: none !important; }"

        /** JavaScript that adds [COSMETIC_CSS] to the page once. */
        const val COSMETIC_SCRIPT = "(function() {" +
            "if (document.getElementById('kmk-adblock')) return;" +
            "var style = document.createElement('style');" +
            "style.id = 'kmk-adblock';" +
            "style.textContent = \"$COSMETIC_CSS\";" +
            "(document.head || document.documentElement).appendChild(style);" +
            "})();"

        /**
         * Reads hosts file lines ("0.0.0.0 ads.example.com") and plain domain lines ("ads.example.com").
         */
        fun parseHosts(lines: Sequence<String>): Set<String> {
            val hosts = HashSet<String>()
            lines.forEach { line ->
                val content = line.substringBefore('#').trim()
                if (content.isEmpty()) return@forEach
                val parts = content.split(WHITESPACE)
                val names = if (parts.size > 1 && parts[0].looksLikeIp()) parts.drop(1) else parts.take(1)
                names.forEach { name ->
                    val host = name.lowercase().trimEnd('.')
                    if ('.' in host && host !in NOT_DOMAINS && !host.looksLikeIp()) hosts += host
                }
            }
            return hosts
        }

        /**
         * The registrable domain of [url], e.g. "m.example.co.uk" for "https://m.example.co.uk/a" gives
         * "example.co.uk". Two URLs with the same site are the same website as far as the user is concerned.
         */
        fun siteOf(url: String?): String? {
            val httpUrl = url?.toHttpUrlOrNull() ?: return null
            return httpUrl.topPrivateDomain() ?: httpUrl.host
        }

        /** An empty response the WebView gets instead of a blocked resource. */
        fun emptyResponse() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

        private fun String.looksLikeIp() = ':' in this || all { it.isDigit() || it == '.' }
    }
}
