package com.wanmu.netdoctor.core.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

/**
 * 网络探测核心：Ping / TCP Ping / DNS / 路由追踪。
 * 全部走系统自带可执行文件或 Socket，不需要 root；root 只是在抓包类功能里才必需。
 */
object Net {

    data class PingSample(
        val seq: Int,
        val rttMs: Double,
        val ttl: Int?,
        val ok: Boolean,
        val note: String = "",
    )

    data class PingStat(
        val host: String,
        val sent: Int,
        val recv: Int,
        val lossPct: Double,
        val min: Double,
        val avg: Double,
        val max: Double,
        val jitterMs: Double,
        val samples: List<PingSample>,
    )

    /** 单个目标是否存在，用于主机发现等批量场景。 */
    suspend fun alive(host: String, timeoutMs: Int = 900): Boolean = withContext(Dispatchers.IO) {
        if (host.isBlank()) return@withContext false
        try {
            if (InetAddress.getByName(host).isReachable(timeoutMs)) return@withContext true
        } catch (_: Throwable) {
        }
        for (port in intArrayOf(80, 443, 22)) {
            if (tcpConnect(host, port, timeoutMs) >= 0) return@withContext true
        }
        false
    }

    /** TCP 握手耗时（ms），失败返回 -1。 */
    suspend fun tcpConnect(host: String, port: Int, timeoutMs: Int = 1500): Double =
        withContext(Dispatchers.IO) {
            val begin = System.nanoTime()
            try {
                Socket().use { s ->
                    s.connect(InetSocketAddress(host, port), timeoutMs)
                    (System.nanoTime() - begin) / 1_000_000.0
                }
            } catch (_: Throwable) {
                -1.0
            }
        }

    fun resolve(host: String): List<String> = try {
        InetAddress.getAllByName(host).map { it.hostAddress ?: "" }.filter { it.isNotBlank() }
    } catch (_: Throwable) {
        emptyList()
    }

    data class DnsResult(val host: String, val costMs: Long, val addrs: List<String>) {
        val ok: Boolean get() = addrs.isNotEmpty()
    }

    suspend fun dnsTime(host: String): DnsResult = withContext(Dispatchers.IO) {
        val t0 = System.nanoTime()
        val addrs = resolve(host)
        DnsResult(host, (System.nanoTime() - t0) / 1_000_000, addrs)
    }

    /**
     * 执行 ping 并逐包回调。返回统计。取消协程会终止进程。
     */
    suspend fun ping(
        host: String,
        count: Int = 4,
        size: Int = 32,
        timeoutSec: Int = 3,
        intervalMs: Int = 500,
        onSample: (PingSample) -> Unit = {},
    ): PingStat = withContext(Dispatchers.IO) {
        val cmd = buildList {
            add("ping")
            add("-c"); add(count.coerceIn(1, 100000).toString())
            if (size > 0) { add("-s"); add(size.toString()) }
            add("-W"); add(timeoutSec.coerceIn(1, 30).toString())
            if (intervalMs > 0) { add("-i"); add(String.format("%.2f", intervalMs / 1000.0)) }
            add(host)
        }
        val samples = mutableListOf<PingSample>()
        var lossPct = -1.0
        var minV = -1.0; var avgV = -1.0; var maxV = -1.0
        var proc: Process? = null
        try {
            proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val reader = BufferedReader(InputStreamReader(proc.inputStream))
            var seq = 0
            val reTime = Regex("""time[=<]\s*([0-9.]+)\s*ms""")
            val reTtl = Regex("""ttl=(\d+)""", RegexOption.IGNORE_CASE)
            val reLoss = Regex("""([0-9.]+)%\s*packet\s*loss""", RegexOption.IGNORE_CASE)
            val reRtt = Regex("""min/avg/max(?:/mdev)?\s*=\s*([0-9.]+)/([0-9.]+)/([0-9.]+)""")
            val reIcmpErr = Regex("""(Destination .*?Unreachable|Time to live exceeded|No route to host)""", RegexOption.IGNORE_CASE)

            while (coroutineContext.isActive) {
                val line = reader.readLine() ?: break
                if (line.contains("bytes from") || line.contains("time=")) {
                    seq++
                    val m = reTime.find(line)
                    val ttl = reTtl.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    val rtt = m?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: -1.0
                    val s = PingSample(seq, rtt, ttl, rtt >= 0, line.trim())
                    samples += s
                    onSample(s)
                } else if (reIcmpErr.containsMatchIn(line) && line.contains("icmp_seq")) {
                    seq++
                    val s = PingSample(seq, -1.0, null, false, line.trim())
                    samples += s
                    onSample(s)
                } else {
                    reLoss.find(line)?.let { lossPct = it.groupValues[1].toDoubleOrNull() ?: -1.0 }
                    reRtt.find(line)?.let {
                        minV = it.groupValues[1].toDoubleOrNull() ?: -1.0
                        avgV = it.groupValues[2].toDoubleOrNull() ?: -1.0
                        maxV = it.groupValues[3].toDoubleOrNull() ?: -1.0
                    }
                }
            }
        } catch (_: Throwable) {
        } finally {
            try { proc?.destroyForcibly() } catch (_: Throwable) {}
        }

        val good = samples.filter { it.ok }
        val recv = good.size
        val sent = maxOf(samples.size, if (count > 0 && count < 100000) count else samples.size)
        val loss = if (lossPct >= 0) lossPct else if (sent > 0) (sent - recv) * 100.0 / sent else 100.0
        val avg = if (avgV >= 0) avgV else if (good.isNotEmpty()) good.map { it.rttMs }.average() else -1.0
        val jitter = if (good.size >= 2) {
            good.zipWithNext { a, b -> abs(a.rttMs - b.rttMs) }.average()
        } else 0.0

        PingStat(
            host = host,
            sent = sent,
            recv = recv,
            lossPct = loss,
            min = if (minV >= 0) minV else good.minOfOrNull { it.rttMs } ?: -1.0,
            avg = avg,
            max = if (maxV >= 0) maxV else good.maxOfOrNull { it.rttMs } ?: -1.0,
            jitterMs = jitter,
            samples = samples,
        )
    }

    data class Hop(
        val ttl: Int,
        val addr: String,
        val rttMs: Double,
        val reached: Boolean,
        val note: String = "",
    )

    /**
     * 路由追踪：逐 TTL 探测（等价 tracert），无 root 可用。
     * Android 自带 ping 对 TTL 耗尽的回显格式在不同厂商有差异，这里同时匹配 From/bytes from。
     */
    suspend fun traceroute(
        host: String,
        maxHop: Int = 30,
        perHopTimeoutSec: Int = 2,
        onHop: (Hop) -> Unit = {},
    ): List<Hop> = withContext(Dispatchers.IO) {
        val result = mutableListOf<Hop>()
        val targetIp = resolve(host).firstOrNull() ?: host
        val reFrom = Regex("""[Ff]rom\s+([0-9a-fA-F:.]+)""")
        val reBytes = Regex("""bytes from\s+([0-9a-fA-F:.]+)""")
        val reTime = Regex("""time[=<]\s*([0-9.]+)\s*ms""")
        val reTtl = Regex("""Time to live exceeded""", RegexOption.IGNORE_CASE)

        for (ttl in 1..maxHop) {
            if (!coroutineContext.isActive) break
            val cmd = arrayOf(
                "sh", "-c",
                "ping -c 1 -W $perHopTimeoutSec -t $ttl $targetIp 2>&1"
            )
            val text = try {
                val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
                val out = p.inputStream.bufferedReader().readText()
                p.waitFor()
                out
            } catch (_: Throwable) {
                ""
            }
            val addr = (reFrom.find(text) ?: reBytes.find(text))?.groupValues?.getOrNull(1) ?: "*"
            val rtt = reTime.find(text)?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: -1.0
            val reached = addr == targetIp || (rtt >= 0 && !reTtl.containsMatchIn(text) && addr != "*")
            val note = when {
                reTtl.containsMatchIn(text) -> "TTL 耗尽"
                text.contains("Destination Host Unreachable", true) -> "主机不可达"
                text.contains("100% packet loss") -> "超时"
                else -> ""
            }
            val hop = Hop(ttl, addr, rtt, reached, note)
            result += hop
            onHop(hop)
            if (reached && addr == targetIp) break
        }
        result
    }

    /** 生成网段内所有可用 IP（/31 及更小范围由调用方限制）。 */
    fun expandCidr(cidr: String): List<String> {
        val parsed = Cidr.parse(cidr) ?: return emptyList()
        return parsed.hosts()
    }
}
