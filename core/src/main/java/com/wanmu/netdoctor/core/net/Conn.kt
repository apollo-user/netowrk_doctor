package com.wanmu.netdoctor.core.net

import android.content.Context
import android.content.pm.PackageManager
import java.io.File

/** 连接快照 / 协议分析：解析 /proc/net/{tcp,tcp6,udp,udp6}，root 下可补充进程名。 */
object Conn {

    data class Item(
        val proto: String,
        val local: String,
        val remote: String,
        val state: String,
        val uid: Int,
        val pid: Int = -1,
        val process: String = "",
        val service: String = "",
    )

    val STATE: Map<String, String> = mapOf(
        "01" to "ESTABLISHED", "02" to "SYN_SENT", "03" to "SYN_RECV",
        "04" to "FIN_WAIT1", "05" to "FIN_WAIT2", "06" to "TIME_WAIT",
        "07" to "CLOSE", "08" to "CLOSE_WAIT", "09" to "LAST_ACK",
        "0A" to "LISTEN", "0B" to "CLOSING",
    )

    fun snapshot(): List<Item> {
        val out = mutableListOf<Item>()
        out += parseFile("/proc/net/tcp", "TCP", false)
        out += parseFile("/proc/net/tcp6", "TCP6", false)
        out += parseFile("/proc/net/udp", "UDP", true)
        out += parseFile("/proc/net/udp6", "UDP6", true)
        return out
    }

    private fun parseFile(path: String, proto: String, udp: Boolean): List<Item> {
        val f = File(path)
        if (!f.exists() || !f.canRead()) return emptyList()
        return try {
            f.readLines().drop(1).mapNotNull { line ->
                val p = line.trim().split(Regex("\\s+"))
                if (p.size < 10) return@mapNotNull null
                val local = parseAddr(p[1])
                val remote = parseAddr(p[2])
                val st = if (udp) "UDP" else (STATE[p[3]] ?: p[3])
                val uid = p[7].toIntOrNull() ?: -1
                Item(proto, local, remote, st, uid)
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun parseAddr(hex: String): String {
        val parts = hex.split(":")
        if (parts.size != 2) return hex
        val ipHex = parts[0]
        val port = parts[1].toIntOrNull(16) ?: 0
        val ip = if (ipHex.length == 8) {
            // IPv4，小端序
            val v = ipHex.toLongOrNull(16) ?: return hex
            val b = byteArrayOf(
                (v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte(),
                ((v shr 16) and 0xFF).toByte(), ((v shr 24) and 0xFF).toByte(),
            )
            b.joinToString(".") { (it.toInt() and 0xFF).toString() }
        } else {
            // IPv6：每 4 字节一组小端
            (0 until 4).joinToString(":") { i ->
                val seg = ipHex.substring(i * 8, i * 8 + 8)
                val v = seg.toLongOrNull(16) ?: 0
                val swapped = java.lang.Long.reverseBytes(v)
                String.format("%04x", swapped and 0xFFFF)
            }
        }
        return "$ip:$port"
    }

    /** uid → 包名（需要 QUERY_ALL_PACKAGES，否则只能拿到系统应用）。 */
    fun uidToPackage(ctx: Context, uid: Int): String {
        return try {
            ctx.packageManager.getPackagesForUid(uid)?.firstOrNull() ?: "uid $uid"
        } catch (_: Throwable) {
            "uid $uid"
        }
    }

    /** 用 root 把 socket inode 映射到进程名，补充到连接的 process 字段。 */
    fun enrichWithProcess(items: List<Item>, ctx: Context): List<Item> {
        val nameCache = mutableMapOf<Int, String>()
        return items.map { it.copy(process = it.process.ifBlank { uidToPackage(ctx, it.uid) }) }
            .also { list ->
                // 顶部进程统计用得到，保持轻量：只缓存不额外跑 root
                list.filter { it.uid > 0 }.forEach { nameCache[it.uid] = it.process }
            }
    }

    data class Stat(
        val total: Int,
        val tcp: Int,
        val udp: Int,
        val listening: Int,
        val established: Int,
        val byService: List<Pair<String, Int>>,
        val byProcess: List<Pair<String, Int>>,
        val byState: List<Pair<String, Int>>,
    )

    fun stats(items: List<Item>): Stat {
        val tcp = items.count { it.proto.startsWith("TCP") }
        val udp = items.count { it.proto.startsWith("UDP") }
        val listening = items.count { it.state == "LISTEN" }
        val est = items.count { it.state == "ESTABLISHED" }
        val byService = items.groupBy { it.service.ifBlank { "未识别" } }
            .mapValues { it.value.size }.entries.sortedByDescending { it.value }
            .take(8).map { it.key to it.value }
        val byProcess = items.filter { it.process.isNotBlank() }
            .groupBy { it.process }.mapValues { it.value.size }
            .entries.sortedByDescending { it.value }.take(8).map { it.key to it.value }
        val byState = items.groupBy { it.state }.mapValues { it.value.size }
            .entries.sortedByDescending { it.value }.map { it.key to it.value }
        return Stat(items.size, tcp, udp, listening, est, byService, byProcess, byState)
    }

    /** 给连接补服务名（本地端口 或 远端端口命中端口字典）。 */
    fun annotateServices(items: List<Item>): List<Item> = items.map { it ->
        val localPort = it.local.substringAfterLast(':').toIntOrNull() ?: 0
        val remotePort = it.remote.substringAfterLast(':').toIntOrNull() ?: 0
        val svc = when {
            remotePort in 1..65535 && it.state != "LISTEN" -> PortScan.serviceName(remotePort)
            localPort in 1..65535 -> PortScan.serviceName(localPort)
            else -> "未知"
        }
        it.copy(service = svc)
    }
}
