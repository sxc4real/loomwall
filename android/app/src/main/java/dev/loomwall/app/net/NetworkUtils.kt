package dev.loomwall.app.net

import android.content.Context
import android.net.wifi.WifiManager
import java.net.Inet4Address
import java.net.NetworkInterface

object NetworkUtils {
    fun getLocalIpv4(context: Context): String {
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            val candidates = mutableListOf<String>()
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (iface.name.startsWith("wlan", true)) return ip
                        candidates.add(ip)
                    }
                }
            }
            if (candidates.isNotEmpty()) return candidates.first()
        } catch (_: Throwable) {
        }
        return try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            val ipInt = wm.connectionInfo.ipAddress
            if (ipInt == 0) "0.0.0.0"
            else "${ipInt and 0xff}.${ipInt shr 8 and 0xff}.${ipInt shr 16 and 0xff}.${ipInt shr 24 and 0xff}"
        } catch (_: Throwable) {
            "0.0.0.0"
        }
    }
}
