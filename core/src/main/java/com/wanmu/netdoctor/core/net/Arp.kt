package com.wanmu.netdoctor.core.net

import com.wanmu.netdoctor.core.shell.RootShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File

/** ARP 表读取（/proc/net/arp 免 root 可读）与 MAC 相关工具。 */
object Arp {

    data class Entry(val ip: String, val mac: String, val device: String, val flags: String) {
        val complete: Boolean get() = mac != "00:00:00:00:00:00" && mac.isNotBlank()
    }

    fun table(): List<Entry> {
        val f = File("/proc/net/arp")
        if (!f.exists() || !f.canRead()) return emptyList()
        return try {
            f.readLines().drop(1).mapNotNull { line ->
                val p = line.trim().split(Regex("\\s+"))
                if (p.size < 6) return@mapNotNull null
                Entry(ip = p[0], mac = p[3], device = p[5], flags = p[2])
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /**
     * 主动填充 ARP 缓存（并发探测一遍目标），再读表，可显著提高主机发现/冲突检测命中率。
     */
    suspend fun primeAndRead(hosts: List<String>, concurrency: Int = 48): List<Entry> {
        val sem = Semaphore(concurrency.coerceIn(1, 128))
        coroutineScope {
            hosts.map { h ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        try {
                            Net.alive(h, 600)
                        } catch (_: Throwable) {
                        }
                    }
                }
            }.awaitAll()
        }
        return table()
    }

    /** 生成 WOL 魔术包。 */
    fun magicPacket(mac: String): ByteArray? {
        val clean = mac.replace(":", "").replace("-", "").trim()
        if (clean.length != 12) return null
        val bytes = ByteArray(6)
        for (i in 0 until 6) {
            bytes[i] = clean.substring(i * 2, i * 2 + 2).toIntOrNull(16)?.toByte() ?: return null
        }
        val out = ByteArray(6 + 16 * 6)
        for (i in 0 until 6) out[i] = 0xFF.toByte()
        for (rep in 0 until 16) {
            for (i in 0 until 6) out[6 + rep * 6 + i] = bytes[i]
        }
        return out
    }

    /** 归一化 MAC 文本。 */
    fun normalize(mac: String): String {
        val clean = mac.replace(Regex("[^0-9a-fA-F]"), "")
        if (clean.length != 12) return mac.trim()
        return clean.chunked(2).joinToString(":") { it.uppercase() }
    }

    fun isLocalMac(mac: String): Boolean {
        val n = normalize(mac)
        return n.startsWith("A2:") || n.startsWith("02:") || n.startsWith("00:00:00")
    }

    /** root 下核对某个 IP 的 ARP 记录（冲突检测的增强证据）。 */
    fun rootArpProbe(ip: String): String? {
        val r = RootShell.exec("arp -an 2>/dev/null | grep ' $ip ' | head -3", 6000)
        return if (r.ok) r.text.ifBlank { null } else null
    }
}
