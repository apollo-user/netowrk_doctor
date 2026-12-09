package com.wanmu.netdoctor.core.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.Inet6Address

/**
 * 本机网络接口（按「可用网络」枚举，而不是裸 NetworkInterface）：
 * 只有 ConnectivityManager 的网络才带得出 网关 / DNS / 是否计费，也才能用于绑定 socket。
 *
 * 默认选择顺序：WLAN → 移动数据 → 以太网 → 其他 → VPN。
 * （用户要求：wlan、移动数据、其他）
 */
object NetIfaces {

    data class If(
        val name: String,
        val type: String,
        val priority: Int,
        val ipv4: String,
        val prefixLen: Int,
        val cidr: String,
        val ipv6: String,
        val mac: String,
        val gateway: String,
        val dns: List<String>,
        val metered: Boolean,
        val connected: Boolean,
    )

    fun priorityOf(caps: NetworkCapabilities): Int = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> 0
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> 1
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> 2
        caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> 3
        caps.hasTransport(NetworkCapabilities.TRANSPORT_USB) -> 4
        caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> 9
        else -> 5
    }

    fun typeOf(caps: NetworkCapabilities): String = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WLAN"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "移动数据"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "以太网"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "蓝牙共享"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_USB) -> "USB 共享"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
        else -> "其他"
    }

    fun list(ctx: Context): List<If> {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return emptyList()
        val out = mutableListOf<If>()
        try {
            cm.allNetworks.forEach { n: Network ->
                val caps = cm.getNetworkCapabilities(n) ?: return@forEach
                val lp: LinkProperties = cm.getLinkProperties(n) ?: return@forEach
                val name = lp.interfaceName ?: return@forEach
                val link4 = lp.linkAddresses.firstOrNull { it.address is Inet4Address }
                val v4 = link4?.address?.hostAddress ?: ""
                val plen = link4?.prefixLength ?: 0
                val cidr = if (v4.isNotBlank() && plen in 1..32) Cidr.parse("$v4/$plen")?.let {
                    Cidr.ipToString(it.network) + "/" + it.prefix
                } ?: "" else ""
                val v6 = lp.linkAddresses.map { it.address }
                    .firstOrNull { it is Inet6Address }?.hostAddress?.substringBefore('%') ?: ""
                val gw = lp.routes.firstOrNull { it.isDefaultRoute }?.gateway?.hostAddress ?: ""
                val dns = lp.dnsServers.mapNotNull { it.hostAddress }
                val mac = try {
                    java.net.NetworkInterface.getByName(name)
                        ?.hardwareAddress
                        ?.joinToString(":") { String.format("%02X", it) } ?: ""
                } catch (_: Throwable) {
                    ""
                }
                out.add(
                    If(
                        name = name,
                        type = typeOf(caps),
                        priority = priorityOf(caps),
                        ipv4 = v4,
                        prefixLen = plen,
                        cidr = cidr,
                        ipv6 = v6,
                        mac = mac,
                        gateway = gw,
                        dns = dns,
                        metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
                        connected = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
                    )
                )
            }
        } catch (_: Throwable) {
        }
        return out
            .distinctBy { it.name }
            .sortedWith(compareBy({ it.priority }, { it.name }))
    }

    /** 默认顺序：WLAN → 移动数据 → 其他；同优先级里优先有 IPv4 的。 */
    fun pickDefault(list: List<If>): If? =
        list.sortedWith(compareBy({ it.priority }, { if (it.ipv4.isNotBlank()) 0 else 1 }, { it.name }))
            .firstOrNull()
}
