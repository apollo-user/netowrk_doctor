package com.wanmu.netdoctor.core.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Environment
import android.os.StatFs
import java.io.File

/** 本机网络/资源状态聚合，工作台与本机信息共用。 */
object NetState {

    data class Basics(
        val connected: Boolean,
        val transport: String,
        val ip: String,
        val gateway: String,
        val dns: List<String>,
        val wifi: Wifi.Link,
        val metered: Boolean,
        val iface: String = "",
    ) {
        val gatewayOkText: String get() = gateway.ifBlank { "无" }
    }

    fun basics(ctx: Context, ifaceName: String? = null): Basics {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        var connected = false
        var transport = "无网络"
        var ip = ""
        var gateway = ""
        var dns: List<String> = emptyList()
        var metered = false
        var iface = ""
        try {
            if (cm != null) {
                // 指定网卡时优先用它对应的网络；找不到再退回系统当前活动网络
                val network = cm.allNetworks.firstOrNull { n ->
                    ifaceName != null && cm.getLinkProperties(n)?.interfaceName == ifaceName
                } ?: cm.activeNetwork
                val caps = cm.getNetworkCapabilities(network)
                if (caps != null) {
                    connected = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                    transport = when {
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WiFi"
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "移动网络"
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "以太网"
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                        else -> "其他"
                    }
                }
                val props = cm.getLinkProperties(network)
                if (props != null) {
                    iface = props.interfaceName ?: ""
                    ip = props.linkAddresses.map { it.address }
                        .firstOrNull { it is java.net.Inet4Address }?.hostAddress ?: ""
                    gateway = props.routes.firstOrNull { it.isDefaultRoute }?.gateway?.hostAddress ?: ""
                    dns = props.dnsServers.mapNotNull { it.hostAddress }
                }
            }
        } catch (_: Throwable) {
        }
        return Basics(connected, transport, ip, gateway, dns, Wifi.link(ctx), metered, iface)
    }

    fun cpuCores(): Int = Runtime.getRuntime().availableProcessors()

    fun cpuModel(): String = try {
        File("/proc/cpuinfo").readLines()
            .firstOrNull { it.lowercase().startsWith("hardware") || it.lowercase().startsWith("model name") }
            ?.substringAfter(':')?.trim() ?: Build.HARDWARE
    } catch (_: Throwable) {
        Build.HARDWARE
    }

    /** 返回 (可用, 总量)，单位字节。 */
    fun mem(): Pair<Long, Long> {
        val rt = Runtime.getRuntime()
        val max = rt.maxMemory()
        val free = rt.freeMemory()
        return (free to max)
    }

    /** 系统内存（读 /proc/meminfo，比 Java 堆更接近任务管理器口径）。 */
    fun systemMem(): Pair<Long, Long> {
        return try {
            var total = 0L
            var avail = 0L
            File("/proc/meminfo").forEachLine { line ->
                when {
                    line.startsWith("MemTotal:") -> total = line.filter { it.isDigit() }.toLong() * 1024
                    line.startsWith("MemAvailable:") -> avail = line.filter { it.isDigit() }.toLong() * 1024
                }
            }
            if (total == 0L) 0L to 0L else avail to total
        } catch (_: Throwable) {
            0L to 0L
        }
    }

    fun storage(): Pair<Long, Long> {
        return try {
            val st = StatFs(Environment.getDataDirectory().absolutePath)
            val avail = st.availableBytes
            val total = st.totalBytes
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) avail to total else 0L to 0L
        } catch (_: Throwable) {
            0L to 0L
        }
    }

    /** 系统运行时长。 */
    fun uptimeText(): String {
        val ms = android.os.SystemClock.elapsedRealtime()
        val h = ms / 3_600_000
        val m = (ms % 3_600_000) / 60_000
        return "${h}h ${m}m"
    }

    /** 网络能力一句话。 */
    fun summary(ctx: Context): String {
        val b = basics(ctx)
        return when {
            !b.connected -> "当前无网络连接"
            b.transport == "WiFi" && b.wifi.connected -> "${b.transport} · ${b.wifi.ssid} · RSSI ${b.wifi.rssi}"
            else -> "${b.transport} · ${b.ip.ifBlank { "无 IPv4" }}"
        }
    }
}
