package com.wanmu.netdoctor.core.net

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build

/** WiFi 扫描与分析。Android 8.1+ 扫描必须授予定位权限，否则结果为空。 */
object Wifi {

    data class Ap(
        val ssid: String,
        val bssid: String,
        val rssi: Int,
        val freq: Int,
        val channel: Int,
        val band: String,
        val capabilities: String,
        val vendor: String,
        val estimatedDbm: Int,
    )

    data class Link(
        val connected: Boolean,
        val ssid: String,
        val bssid: String,
        val rssi: Int,
        val linkSpeedMbps: Int,
        val freq: Int,
        val channel: Int,
        val ip: String,
        val gateway: String,
        val dns: List<String>,
    )

    fun wifiManager(ctx: Context): WifiManager? =
        ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    @SuppressLint("MissingPermission")
    fun scan(ctx: Context): List<Ap> {
        val wm = wifiManager(ctx) ?: return emptyList()
        val results: List<ScanResult> = try {
            wm.scanResults ?: emptyList()
        } catch (_: SecurityException) {
            emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
        return results.map { r ->
            val ch = channelOf(r.frequency)
            Ap(
                ssid = if (r.SSID.isNullOrBlank()) "<隐藏网络>" else r.SSID,
                bssid = r.BSSID ?: "",
                rssi = r.level,
                freq = r.frequency,
                channel = ch,
                band = bandOf(r.frequency),
                capabilities = r.capabilities ?: "",
                vendor = Oui.vendor(r.BSSID ?: ""),
                estimatedDbm = rssiToDbm(r.level),
            )
        }.sortedByDescending { it.rssi }
    }

    @SuppressLint("MissingPermission")
    fun startScan(ctx: Context): Boolean = try {
        wifiManager(ctx)?.startScan() ?: false
    } catch (_: Throwable) {
        false
    }

    /** Windows 那样拿不到 dBm 时按百分比估算；这里保留原始 RSSI 并给出参考 dBm。 */
    fun rssiToDbm(level: Int): Int = (level - 100).coerceIn(-100, -30)

    /**
     * RSSI 区间（Android 为 -30..-90 左右）：
     * -50 极好 / -60 好 / -70 一般 / -80 差 / 更差很差
     */
    fun quality(rssi: Int): String = when {
        rssi >= -50 -> "极好"
        rssi >= -60 -> "好"
        rssi >= -70 -> "一般"
        rssi >= -80 -> "差"
        else -> "很差"
    }

    fun bandOf(freq: Int): String = when {
        freq in 2400..2500 -> "2.4G"
        freq in 4900..5900 -> "5G"
        freq in 5925..7125 -> "6G"
        else -> "未知"
    }

    fun channelOf(freq: Int): Int = when {
        freq == 2484 -> 14
        freq in 2412..2472 -> (freq - 2407) / 5
        freq in 5000..5895 -> (freq - 5000) / 5
        freq in 5955..7115 -> (freq - 5950) / 5
        else -> 0
    }

    /** 信道拥塞度：统计同频段同信道 AP 数量（0-100 归一到当前最多者）。 */
    fun congestion(aps: List<Ap>): List<Pair<String, Int>> {
        if (aps.isEmpty()) return emptyList()
        val grouped = aps.groupBy { it.band + " / CH" + it.channel }.mapValues { it.value.size }
        val max = grouped.values.maxOrNull() ?: 1
        return grouped.entries
            .sortedByDescending { it.value }
            .map { it.key to (it.value * 100 / max) }
    }

    private fun canScan(ctx: Context): Boolean {
        val wm = wifiManager(ctx) ?: return false
        return wm.isWifiEnabled
    }

    @SuppressLint("MissingPermission")
    fun link(ctx: Context): Link {
        val wm = wifiManager(ctx)
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        var ip = ""; var gw = ""; var dns = emptyList<String>()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && cm != null) {
                val network = cm.activeNetwork
                val props = cm.getLinkProperties(network)
                if (props != null) {
                    ip = props.linkAddresses.firstOrNull()?.address?.hostAddress ?: ""
                    gw = props.routes.firstOrNull { it.isDefaultRoute }?.gateway?.hostAddress ?: ""
                    dns = props.dnsServers.mapNotNull { it.hostAddress }
                }
            }
        } catch (_: Throwable) {
        }
        if (wm == null) return Link(false, "", "", 0, 0, 0, 0, ip, gw, dns)
        val info = try { wm.connectionInfo } catch (_: Throwable) { null }
        val ssid = info?.ssid?.trim('"') ?: ""
        return Link(
            connected = !ssid.isNullOrBlank() && ssid != "<unknown ssid>",
            ssid = ssid,
            bssid = info?.bssid ?: "",
            rssi = info?.rssi ?: 0,
            linkSpeedMbps = info?.linkSpeed ?: 0,
            freq = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) info?.frequency ?: 0 else 0,
            channel = channelOf(info?.frequency ?: 0),
            ip = ip,
            gateway = gw,
            dns = dns,
        )
    }
}
