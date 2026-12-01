package com.moyu.dlna.util

import android.content.Context
import android.net.wifi.WifiManager
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.SocketException
import java.util.Locale

object NetworkUtils {

    /** 获取当前 WiFi 的局域网 IPv4 地址 */
    fun getLocalIp(context: Context): String? {
        try {
            @Suppress("DEPRECATION")
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val ip = wifi?.connectionInfo?.ipAddress ?: 0
            if (ip != 0 && ip != -1) {
                return String.format(
                    Locale.US, "%d.%d.%d.%d",
                    ip and 0xFF, ip shr 8 and 0xFF, ip shr 16 and 0xFF, ip shr 24 and 0xFF
                )
            }
        } catch (_: Exception) {
        }
        return try {
            NetworkInterface.getNetworkInterfaces().toList()
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress }
                ?.hostAddress
        } catch (_: Exception) {
            null
        }
    }

    /** 找到与给定 IP 对应的、支持多播的网卡 */
    fun findMulticastInterface(ip: String?): NetworkInterface? {
        if (ip.isNullOrBlank()) return null
        return try {
            NetworkInterface.getNetworkInterfaces().toList().firstOrNull { ni ->
                ni.supportsMulticast() && ni.inetAddresses.toList().any {
                    it is Inet4Address && it.hostAddress == ip
                }
            }
        } catch (_: SocketException) {
            null
        }
    }
}
