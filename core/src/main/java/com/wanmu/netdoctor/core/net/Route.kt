package com.wanmu.netdoctor.core.net

import com.wanmu.netdoctor.core.shell.RootShell
import java.io.File

/** 路由表 / 邻居 / 接口信息。 */
object Route {

    data class Item(
        val dest: String,
        val gateway: String,
        val mask: String,
        val flags: String,
        val iface: String,
        val metric: String = "",
    )

    private fun hexToIp(hex: String): String {
        val v = hex.toLongOrNull(16) ?: return hex
        return listOf(
            v and 0xFF, (v shr 8) and 0xFF, (v shr 16) and 0xFF, (v shr 24) and 0xFF,
        ).joinToString(".")
    }

    /** IPv4 路由：/proc/net/route 免 root 可读。 */
    fun ipv4(): List<Item> {
        val f = File("/proc/net/route")
        if (!f.exists()) return emptyList()
        return try {
            f.readLines().drop(1).mapNotNull { line ->
                val p = line.trim().split(Regex("\\s+"))
                if (p.size < 8) return@mapNotNull null
                Item(
                    dest = hexToIp(p[1]),
                    gateway = hexToIp(p[2]),
                    mask = hexToIp(p[7]),
                    flags = p[3],
                    iface = p[0],
                    metric = p.size.let { if (it > 6) p[6] else "" },
                )
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /** IPv6 路由：/proc/net/ipv6_route。 */
    fun ipv6(): List<Item> {
        val f = File("/proc/net/ipv6_route")
        if (!f.exists()) return emptyList()
        return try {
            f.readLines().mapNotNull { line ->
                val p = line.trim().split(Regex("\\s+"))
                if (p.size < 10) return@mapNotNull null
                val dest = p[0]
                val prefixLen = p[1].toIntOrNull(16) ?: 0
                val gw = p[4]
                Item(
                    dest = compressV6(dest) + "/" + prefixLen,
                    gateway = compressV6(gw),
                    mask = "/$prefixLen",
                    flags = p[8],
                    iface = p[9],
                )
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun compressV6(hex32: String): String {
        if (hex32.length != 32) return hex32
        val groups = (0 until 8).map { i -> hex32.substring(i * 4, i * 4 + 4).toIntOrNull(16) ?: 0 }
        // 简化压缩：连续 0 段用 ::
        var bestStart = -1; var bestLen = 0; var curStart = -1; var curLen = 0
        for ((i, g) in groups.withIndex()) {
            if (g == 0) {
                if (curStart < 0) { curStart = i; curLen = 0 }
                curLen++
                if (curLen > bestLen) { bestLen = curLen; bestStart = curStart }
            } else {
                curStart = -1; curLen = 0
            }
        }
        val hex = groups.joinToString(":") { Integer.toHexString(it) }
        if (bestLen < 2) return hex
        val head = groups.subList(0, bestStart).joinToString(":") { Integer.toHexString(it) }
        val tail = groups.subList(bestStart + bestLen, groups.size).joinToString(":") { Integer.toHexString(it) }
        return "$head::$tail"
    }

    /** root 下拿 `ip route` 原始输出，作为 /proc 之外的对照。 */
    fun viaRoot(): String {
        val r = RootShell.exec("ip -4 route 2>/dev/null; echo '---'; ip -6 route 2>/dev/null", 8000)
        return if (r.ok) r.text else ""
    }

    data class Iface(
        val name: String,
        val ipv4: List<String>,
        val ipv6: List<String>,
        val mac: String,
        val up: Boolean,
    )

    /** 枚举本机接口与地址（Java NetworkInterface，免 root）。 */
    fun interfaces(): List<Iface> = try {
        java.net.NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().mapNotNull { nif ->
            if (!nif.isUp) return@mapNotNull null
            val v4 = mutableListOf<String>()
            val v6 = mutableListOf<String>()
            nif.inetAddresses.toList().forEach { addr ->
                val host = addr.hostAddress?.substringBefore('%') ?: return@forEach
                if (addr is java.net.Inet4Address) v4 += host else v6 += host
            }
            Iface(
                name = nif.name,
                ipv4 = v4,
                ipv6 = v6,
                mac = nif.hardwareAddress?.joinToString(":") { String.format("%02X", it) } ?: "",
                up = nif.isUp,
            )
        }.filter { it.ipv4.isNotEmpty() || it.ipv6.isNotEmpty() }
    } catch (_: Throwable) {
        emptyList()
    }
}
