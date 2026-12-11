package com.wanmu.netdoctor.core.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.math.abs
import kotlin.random.Random

/**
 * DNS 跑分：对常见公共 DNS（UDP / DoH / DoT）逐个解析一批真实域名，统计成功率与延迟并打分。
 *
 * 协议实现全部手写，不引第三方 DNS 库：
 * - UDP 53：裸报文（12 字节头 + QNAME + QTYPE=A + QCLASS=IN）
 * - DoH：RFC 8484，POST application/dns-message 到 https 端点
 * - DoT：RFC 7858，TLS 853 + 2 字节长度前缀
 */
object DnsBenchmark {

    enum class Proto(val label: String) { UDP("UDP"), DOH("DoH"), DOT("DoT") }

    data class Server(
        val name: String,
        val proto: Proto,
        /** UDP/DoT 用 host，DoH 用完整 URL。 */
        val target: String,
        val note: String = "",
    )

    data class Domain(val host: String, val category: String)

    /** 10 个常见电商 / 游戏 / 内容域名（解析结果只用于打点，不参与排名权重）。 */
    val DOMAINS: List<Domain> = listOf(
        Domain("www.taobao.com", "电商"),
        Domain("www.jd.com", "电商"),
        Domain("www.pinduoduo.com", "电商"),
        Domain("www.alipay.com", "电商/支付"),
        Domain("www.mi.com", "电商"),
        Domain("lol.qq.com", "游戏"),
        Domain("dnf.qq.com", "游戏"),
        Domain("game.163.com", "游戏"),
        Domain("www.bilibili.com", "内容"),
        Domain("store.steampowered.com", "游戏"),
    )

    val SERVERS: List<Server> = listOf(
        // ---- 明文 UDP ----
        Server("阿里 DNS", Proto.UDP, "223.5.5.5"),
        Server("阿里 DNS (备)", Proto.UDP, "223.6.6.6"),
        Server("腾讯 DNS", Proto.UDP, "119.29.29.29"),
        Server("百度 DNS", Proto.UDP, "180.76.76.76"),
        Server("114 DNS", Proto.UDP, "114.114.114.114"),
        Server("Cloudflare(海外)", Proto.UDP, "1.1.1.1"),
        Server("Google(海外)", Proto.UDP, "8.8.8.8"),
        Server("Quad9(海外)", Proto.UDP, "9.9.9.9"),
        // ---- DoH ----
        Server("阿里 DoH", Proto.DOH, "https://dns.alidns.com/dns-query"),
        Server("腾讯 DoH", Proto.DOH, "https://doh.pub/dns-query"),
        Server("360 DoH", Proto.DOH, "https://doh.360.cn/dns-query"),
        Server("Cloudflare DoH(海外)", Proto.DOH, "https://cloudflare-dns.com/dns-query"),
        Server("Google DoH(海外)", Proto.DOH, "https://dns.google/dns-query"),
        // ---- DoT ----
        Server("阿里 DoT", Proto.DOT, "dns.alidns.com"),
        Server("腾讯 DoT", Proto.DOT, "dot.pub"),
        Server("Cloudflare DoT(海外)", Proto.DOT, "one.one.one.one"),
        Server("Google DoT(海外)", Proto.DOT, "dns.google"),
    )

    data class Result(
        val server: Server,
        val ok: Int,
        val fail: Int,
        val latencies: List<Double>,
        val lastError: String = "",
    ) {
        val total: Int get() = ok + fail
        val successRate: Double get() = if (total == 0) 0.0 else ok.toDouble() / total
        val avgMs: Double get() = if (latencies.isEmpty()) -1.0 else latencies.average()
        val minMs: Double get() = latencies.minOrNull() ?: -1.0
        val maxMs: Double get() = latencies.maxOrNull() ?: -1.0
        val p50: Double get() = percentile(50.0)
        val p90: Double get() = percentile(90.0)
        val jitterMs: Double
            get() = if (latencies.size < 2) 0.0 else latencies.zipWithNext { a, b -> abs(a - b) }.average()

        fun percentile(p: Double): Double {
            if (latencies.isEmpty()) return -1.0
            val s = latencies.sorted()
            val idx = ((p / 100.0) * (s.size - 1)).toInt().coerceIn(0, s.size - 1)
            return s[idx]
        }

        /**
         * 0-100 分：成功率 50% + 平均延迟 35% + 抖动 15%。
         * 延迟按 500ms 封顶线性衰减，抖动按 200ms 封顶；都设上限是为了避免一次异常把分打成 0。
         */
        val score: Double
            get() {
                val latencyFactor = if (avgMs <= 0) 0.0 else (1.0 - (avgMs / 500.0).coerceIn(0.0, 1.0))
                val jitterFactor = (1.0 - (jitterMs / 200.0).coerceIn(0.0, 1.0))
                return (100.0 * (0.50 * successRate + 0.35 * latencyFactor + 0.15 * jitterFactor))
                    .coerceIn(0.0, 100.0)
            }
    }

    private val dohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    /**
     * 跑一个服务器：对每个域名查询 rounds 轮，返回结果。
     */
    suspend fun testServer(
        server: Server,
        domains: List<Domain>,
        rounds: Int = 1,
        timeoutMs: Int = 2500,
        onQuery: (done: Int, total: Int, host: String, costMs: Double, ok: Boolean) -> Unit = { _, _, _, _, _ -> },
    ): Result = withContext(Dispatchers.IO) {
        val lats = mutableListOf<Double>()
        var ok = 0
        var fail = 0
        var lastErr = ""
        val total = domains.size * rounds.coerceAtLeast(1)
        var done = 0
        repeat(rounds.coerceAtLeast(1)) {
            for (d in domains) {
                val (okThis, cost, err) = query(server, d.host, timeoutMs)
                done++
                if (okThis) {
                    ok++
                    lats.add(cost)
                } else {
                    fail++
                    if (err.isNotBlank()) lastErr = err
                }
                onQuery(done, total, d.host, cost, okThis)
            }
        }
        Result(server, ok, fail, lats, lastErr)
    }

    private fun query(server: Server, host: String, timeoutMs: Int): Triple<Boolean, Double, String> {
        return try {
            val t0 = System.nanoTime()
            val resp = when (server.proto) {
                Proto.UDP -> queryUdp(server.target, host, timeoutMs)
                Proto.DOH -> queryDoh(server.target, host, timeoutMs)
                Proto.DOT -> queryDot(server.target, host, timeoutMs)
            }
            val cost = (System.nanoTime() - t0) / 1_000_000.0
            val parsed = DnsWire.parse(resp)
            when {
                parsed == null -> Triple(false, cost, "响应无法解析")
                parsed.rcode != 0 -> Triple(false, cost, "rcode=${parsed.rcode}")
                parsed.aRecords.isEmpty() -> Triple(false, cost, "无 A 记录")
                else -> Triple(true, cost, "")
            }
        } catch (e: Throwable) {
            Triple(false, -1.0, e.javaClass.simpleName + ": " + (e.message ?: ""))
        }
    }

    private fun queryUdp(dnsHost: String, name: String, timeoutMs: Int): ByteArray {
        val id = Random.nextInt(1, 65535)
        val payload = DnsWire.buildQuery(id, name)
        DatagramSocket().use { sock ->
            sock.soTimeout = timeoutMs
            val addr = java.net.InetAddress.getByName(dnsHost)
            sock.send(DatagramPacket(payload, payload.size, addr, 53))
            val buf = ByteArray(1500)
            val resp = DatagramPacket(buf, buf.size)
            sock.receive(resp)
            return buf.copyOf(resp.length)
        }
    }

    private fun queryDoh(url: String, name: String, timeoutMs: Int): ByteArray {
        val id = Random.nextInt(1, 65535)
        val payload = DnsWire.buildQuery(id, name)
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/dns-message")
            .header("Content-Type", "application/dns-message")
            .post(payload.toRequestBody("application/dns-message".toMediaType()))
            .build()
        dohClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            return resp.body?.bytes() ?: throw IllegalStateException("空响应")
        }
    }

    private fun queryDot(host: String, name: String, timeoutMs: Int): ByteArray {
        val id = Random.nextInt(1, 65535)
        val payload = DnsWire.buildQuery(id, name)
        val factory: SSLSocketFactory = javax.net.ssl.SSLContext.getInstance("TLS")
            .apply { init(null, null, null) }
            .socketFactory
        // createSocket(host, port) 会带 SNI 并做证书校验（用 IP 会因证书域名不符失败）
        val socket = factory.createSocket(host, 853) as SSLSocket
        socket.use { s ->
            s.soTimeout = timeoutMs
            s.startHandshake()
            val out = s.outputStream
            out.write(byteArrayOf(((payload.size shr 8) and 0xFF).toByte(), (payload.size and 0xFF).toByte()))
            out.write(payload)
            out.flush()
            val input: InputStream = s.inputStream
            val lenBuf = ByteArray(2)
            readFully(input, lenBuf, 2)
            val len = ((lenBuf[0].toInt() and 0xFF) shl 8) or (lenBuf[1].toInt() and 0xFF)
            if (len <= 0 || len > 4096) throw IllegalStateException("长度异常 $len")
            val resp = ByteArray(len)
            readFully(input, resp, len)
            return resp
        }
    }

    private fun readFully(input: InputStream, buf: ByteArray, len: Int) {
        var off = 0
        while (off < len) {
            val n = input.read(buf, off, len - off)
            if (n < 0) throw IllegalStateException("连接提前关闭")
            off += n
        }
    }
}

/** 极简 DNS 报文编解码，只覆盖 A 记录查询所需。 */
object DnsWire {

    data class Parsed(val rcode: Int, val answers: Int, val aRecords: List<String>)

    fun buildQuery(id: Int, name: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        fun w16(v: Int) {
            out.write((v shr 8) and 0xFF)
            out.write(v and 0xFF)
        }
        w16(id)
        w16(0x0100) // RD=1
        w16(1)      // qdcount
        w16(0); w16(0); w16(0)
        name.trim('.').split('.').forEach { label ->
            val bytes = label.toByteArray(Charsets.US_ASCII)
            out.write(bytes.size and 0x3F)
            out.write(bytes)
        }
        out.write(0)
        w16(1) // QTYPE A
        w16(1) // QCLASS IN
        return out.toByteArray()
    }

    fun parse(data: ByteArray): Parsed? {
        if (data.size < 12) return null
        val rcode = data[3].toInt() and 0x0F
        val qd = ((data[4].toInt() and 0xFF) shl 8) or (data[5].toInt() and 0xFF)
        val an = ((data[6].toInt() and 0xFF) shl 8) or (data[7].toInt() and 0xFF)
        var pos = 12
        // 跳过 question
        repeat(qd) {
            while (pos < data.size) {
                val len = data[pos].toInt() and 0xFF
                pos++
                if (len == 0) break
                pos += len
            }
            pos += 4
        }
        val a = mutableListOf<String>()
        repeat(an) {
            if (pos + 10 > data.size) return@repeat
            // name：可能是压缩指针
            val b = data[pos].toInt() and 0xFF
            if (b and 0xC0 == 0xC0) {
                pos += 2
            } else {
                while (pos < data.size && (data[pos].toInt() and 0xFF) != 0) {
                    pos += (data[pos].toInt() and 0xFF) + 1
                }
                pos++
            }
            if (pos + 10 > data.size) return@repeat
            val type = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
            val rdLen = ((data[pos + 8].toInt() and 0xFF) shl 8) or (data[pos + 9].toInt() and 0xFF)
            val rdStart = pos + 10
            if (rdStart + rdLen > data.size) return@repeat
            if (type == 1 && rdLen == 4) {
                a.add(
                    (0 until 4).joinToString(".") {
                        (data[rdStart + it].toInt() and 0xFF).toString()
                    }
                )
            }
            pos = rdStart + rdLen
        }
        return Parsed(rcode, an, a)
    }
}
