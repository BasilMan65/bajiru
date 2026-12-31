package eu.kanade.tachiyomi.util.system

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.provider.Settings

/**
 * Shortcuts to the VPN app already on the device. Komikku doesn't run a VPN itself: Android allows only one VPN at a
 * time, so a built-in one would switch off the user's own. For routing only this app, see the proxy settings.
 */
object VpnShortcut {

    /**
     * VPN apps installed on the device, as package name to app name, sorted by name.
     */
    fun installedVpnApps(context: Context): Map<String, String> {
        val packageManager = context.packageManager
        val intent = Intent(VpnService.SERVICE_INTERFACE)
        val services = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentServices(intent, 0)
        }
        return services
            .mapNotNull { it.serviceInfo?.applicationInfo }
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }
            .map { it.packageName to it.loadLabel(packageManager).toString() }
            .sortedBy { (_, name) -> name.lowercase() }
            .toMap()
    }

    /**
     * Opens the VPN app with [packageName], or Android's VPN settings when it's empty or no longer installed.
     */
    fun open(context: Context, packageName: String) {
        val appIntent = packageName
            .takeIf { it.isNotEmpty() }
            ?.let { context.packageManager.getLaunchIntentForPackage(it) }
        val intent = (appIntent ?: Intent(Settings.ACTION_VPN_SETTINGS))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            context.toast(e.message)
        }
    }

    /**
     * Whether a VPN carries the device's traffic right now.
     */
    fun isVpnActive(context: Context): Boolean {
        val connectivityManager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(connectivityManager.activeNetwork) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }
}
