package com.wanmu.netdoctor.core.net

/** IPv4 / IPv6 子网计算，纯本地运算，无网络依赖。 */
object Cidr {

    data class Parsed(
        val network: Long,
        val prefix: Int,
        val baseText: String,
    ) {

        val mask: Long get() = if (prefix == 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
        val wildcard: Long get() = mask.inv() and 0xFFFFFFFFL
        val broadcast: Long get() = (network or wildcard) and 0xFFFFFFFFL
        val firstHost: Long get() = if (prefix >= 31) network else network + 1
        val lastHost: Long get() = if (prefix >= 31) broadcast else broadcast - 1
        val hostCount: Long get() = if (prefix >= 31) (if (prefix == 32) 1 else 2) else (1L shl (32 - prefix)) - 2
        val totalCount: Long get() = 1L shl (32 - prefix)

        fun hosts(): List<String> {
            if (hostCount <= 0) return emptyList()
            val capped = minOf(hostCount, 65536L)
            return (0 until capped).map { ipToString(firstHost + it) }
        }
    }

    fun parse(text: String): Parsed? {
        val raw = text.trim()
        if (raw.isBlank()) return null
        val parts = raw.split("/")
        val ipText = parts[0]
        var prefix = if (parts.size > 1) parts[1].toIntOrNull() ?: return null else 32
        val ip = ipToLong(ipText) ?: return null
        if (prefix < 0 || prefix > 32) return null
        val mask = if (prefix == 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
        return Parsed(ip and mask, prefix, ipText)
    }

    fun ipToLong(text: String): Long? {
        val p = text.trim().split(".")
        if (p.size != 4) return null
        var v = 0L
        for (seg in p) {
            val n = seg.toIntOrNull() ?: return null
            if (n < 0 || n > 255) return null
            v = (v shl 8) or n.toLong()
        }
        return v and 0xFFFFFFFFL
    }

    fun ipToString(v: Long): String {
        val x = v and 0xFFFFFFFFL
        return listOf((x ushr 24) and 0xFF, (x ushr 16) and 0xFF, (x ushr 8) and 0xFF, x and 0xFF)
            .joinToString(".")
    }

    fun maskToString(mask: Long): String = ipToString(mask and 0xFFFFFFFFL)

    fun prefixOf(mask: Long): Int {
        var p = 0
        var m = mask and 0xFFFFFFFFL
        while (m and 0x80000000L != 0L) {
            p++
            m = (m shl 1) and 0xFFFFFFFFL
        }
        return p
    }

    /** VLSM 划分：按需求主机数生成子网。 */
    data class Subnet(val cidr: String, val need: Int, val usable: Int, val first: String, val last: String, val broadcast: String)

    fun vlsm(base: String, needs: List<Int>): List<Subnet> {
        var cursor = parse(base) ?: return emptyList()
        var cur = cursor.network
        val out = mutableListOf<Subnet>()
        for (need in needs.sortedDescending()) {
            // 需要 need 个可用主机 → 2^n - 2 >= need
            var hostBits = 0
            while ((1L shl hostBits) - 2 < need) hostBits++
            val prefix = 32 - hostBits
            val mask = if (prefix == 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
            val net = cur and mask
            val bc = (net or (mask.inv() and 0xFFFFFFFFL)) and 0xFFFFFFFFL
            val p = Parsed(net, prefix, ipToString(net))
            out += Subnet(
                cidr = ipToString(net) + "/" + prefix,
                need = need,
                usable = p.hostCount.toInt(),
                first = ipToString(p.firstHost),
                last = ipToString(p.lastHost),
                broadcast = ipToString(bc),
            )
            cur = bc + 1
            if (cur > (parse(base)?.broadcast ?: return out)) break
        }
        return out
    }

    /** 路由汇总：给定若干网段，输出最小聚合前缀。 */
    fun summarize(cidrs: List<String>): List<String> {
        val nets = cidrs.mapNotNull { parse(it) }
        if (nets.isEmpty()) return emptyList()
        val minPrefix = nets.minOf { it.prefix }
        var prefix = minPrefix
        var netPart = nets[0].network and (if (prefix == 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL)
        for (n in nets) {
            while (prefix > 0) {
                val mask = if (prefix == 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
                if ((n.network and mask) == (netPart and mask)) break
                prefix--
            }
        }
        val mask = if (prefix == 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
        return listOf(ipToString(netPart and mask) + "/" + prefix)
    }
}
