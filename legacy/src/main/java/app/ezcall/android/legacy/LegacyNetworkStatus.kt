package app.ezcall.android.legacy

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.telephony.TelephonyManager

/** Read-only public API status. Never equate a Wi-Fi connection with a running hotspot. */
internal data class LegacyNetworkStatus(
    val wifi: Boolean?, val transport: String, val validated: Boolean?
) {
    companion object {
        fun read(context: Context): LegacyNetworkStatus {
            val wifi = runCatching {
                val manager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                when (manager.wifiState) {
                    WifiManager.WIFI_STATE_ENABLED -> true
                    WifiManager.WIFI_STATE_DISABLED -> false
                    else -> null
                }
            }.getOrNull()
            val capabilities = runCatching {
                val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                manager.activeNetwork?.let { manager.getNetworkCapabilities(it) }
            }.getOrNull()
            val transport = when {
                capabilities == null -> "unknown"
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
                else -> "other"
            }
            return LegacyNetworkStatus(wifi, transport,
                capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
        }
    }
}
