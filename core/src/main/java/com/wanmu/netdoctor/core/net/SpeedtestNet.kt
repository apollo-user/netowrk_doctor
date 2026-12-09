package com.wanmu.netdoctor.core.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

/**
 * Speedtest.net 节点测速（按 speedtest.net 的公开协议实现，等价于 speedtest-cli 的思路）。
 *
 * 说明：
 * - 官方 Ookla Speedtest SDK 是**商业授权**（需要 license key，且不从公开仓库分发），无法直接编进公开构建；
 *   本类用同一批测速服务器 + 同样的 HTTP 收发方式得到等价结果，不需要任何 key。
 * - 服务器列表来自 `speedtest.net/api/js/servers`，按 distance 排序取最近节点。
 * - 下载用各服务器的 `random4000x4000.jpg`，上传 POST 到 `upload.php`，与官方 CLI 一致。
 * - 这些服务器属第三方，可用性会变；失败时由上层回退到镜像源。
 */
object SpeedtestNet {

    private const val UA = "Mozilla/5.0 (Linux; Android 14) NetDoctor/1.0"

    data class Server(
        val id: String,
        val name: String,
        val sponsor: String,
        val country: String,
        val host: String,
        val url: String,
        val distanceKm: Double,
    ) {
        val display: String get() = "$sponsor · $name ($country) · ${distanceKm.toInt()} km"
        val port: Int get() = host.substringAfterLast(':', "80").toIntOrNull() ?: 80
        val hostOnly: String get() = host.substringBeforeLast(':')
    }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    /** 服务器列表，已按距离升序。 */
    suspend fun servers(limit: Int = 12): List<Server> = withContext(Dispatchers.IO) {
        val out = mutableListOf<Server>()
        try {
            val req = Request.Builder()
                .url("https://www.speedtest.net/api/js/servers?engine=js&limit=$limit&https_functional=true")
                .header("User-Agent", UA)
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful || body.isBlank()) return@withContext emptyList()
                val arr = JSONArray(body)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val url = o.optString("url")
                    if (url.isBlank()) continue
                    out.add(
                        Server(
                            id = o.optString("id"),
                            name = o.optString("name"),
                            sponsor = o.optString("sponsor"),
                            country = o.optString("country"),
                            host = o.optString("host"),
                            url = url,
                            distanceKm = o.optDouble("distance", 9999.0),
                        )
                    )
                }
            }
        } catch (_: Throwable) {
        }
        out.sortedBy { it.distanceKm }
    }

    /** TCP 握手到该服务器的耗时（ms），失败 -1。 */
    suspend fun latency(server: Server): Double = withContext(Dispatchers.IO) {
        val t0 = System.nanoTime()
        try {
            Socket().use { s ->
                s.connect(InetSocketAddress(server.hostOnly, server.port), 3000)
                (System.nanoTime() - t0) / 1_000_000.0
            }
        } catch (_: Throwable) {
            -1.0
        }
    }

    /**
     * 固定时长下载：循环拉 random4000x4000.jpg（每次带随机 query 防缓存），累计字节算速率。
     * 返回 B/s，失败 -1。
     */
    suspend fun download(
        server: Server,
        durationMs: Long = 10_000,
        onProgress: (bytes: Long, bps: Double) -> Unit = { _, _ -> },
    ): Double = withContext(Dispatchers.IO) {
        val base = if (server.url.endsWith("upload.php")) {
            server.url.substringBeforeLast("upload.php")
        } else server.url
        var total = 0L
        val t0 = System.currentTimeMillis()
        var lastT = t0
        var lastBytes = 0L
        try {
            while (System.currentTimeMillis() - t0 < durationMs) {
                val url = base + "random4000x4000.jpg?x=" + System.nanoTime()
                val req = Request.Builder().url(url).header("User-Agent", UA).build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext if (total > 0) total / ((System.currentTimeMillis() - t0) / 1000.0) else -1.0
                    val src = resp.body?.byteStream() ?: return@use
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = src.read(buf)
                        if (n < 0) break
                        total += n
                        val now = System.currentTimeMillis()
                        if (now - lastT >= 300) {
                            val inst = (total - lastBytes) * 1000.0 / (now - lastT)
                            onProgress(total, inst)
                            lastT = now
                            lastBytes = total
                        }
                        if (now - t0 >= durationMs) break
                    }
                }
                if (total == 0L) return@withContext -1.0
            }
        } catch (_: Throwable) {
            if (total == 0L) return@withContext -1.0
        }
        val secs = (System.currentTimeMillis() - t0) / 1000.0
        if (secs <= 0) -1.0 else total / secs
    }

    /**
     * 固定时长上传：向 upload.php POST 随机数据（官方 CLI 同款方式）。
     * 返回 B/s，失败 -1。
     */
    suspend fun upload(
        server: Server,
        durationMs: Long = 10_000,
        onProgress: (bytes: Long, bps: Double) -> Unit = { _, _ -> },
    ): Double = withContext(Dispatchers.IO) {
        val chunk = ByteArray(64 * 1024)
        java.util.Random().nextBytes(chunk)
        var total = 0L
        val t0 = System.currentTimeMillis()
        var lastT = t0
        var lastBytes = 0L
        // 首个请求用较小 body，避免慢上行时一个 4MB 请求就吃掉整段时长；
        // 之后按实测速率把 body 调到「约 3 秒的量」。
        var payloadSize = 512 * 1024
        try {
            while (System.currentTimeMillis() - t0 < durationMs) {
                val size = payloadSize
                var sentThisRequest = 0L
                val body = object : RequestBody() {
                    override fun contentType() = "application/octet-stream".toMediaType()
                    override fun contentLength() = size.toLong()
                    override fun writeTo(sink: okio.BufferedSink) {
                        var sent = 0
                        while (sent < size) {
                            val n = minOf(chunk.size, size - sent)
                            sink.write(chunk, 0, n)
                            sent += n
                            sentThisRequest += n
                            total += n
                            val now = System.currentTimeMillis()
                            if (now - lastT >= 300) {
                                val inst = (total - lastBytes) * 1000.0 / (now - lastT)
                                onProgress(total, inst)
                                lastT = now
                                lastBytes = total
                            }
                        }
                    }
                }
                val reqStart = System.currentTimeMillis()
                val req = Request.Builder()
                    .url(server.url)
                    .header("User-Agent", UA)
                    .post(body)
                    .build()
                client.newCall(req).execute().use { }
                if (sentThisRequest == 0L) break
                val reqSecs = (System.currentTimeMillis() - reqStart) / 1000.0
                if (reqSecs > 0) {
                    val rate = sentThisRequest / reqSecs
                    payloadSize = (rate * 3).toInt().coerceIn(256 * 1024, 16 * 1024 * 1024)
                }
            }
        } catch (_: Throwable) {
            if (total == 0L) return@withContext -1.0
        }
        val secs = (System.currentTimeMillis() - t0) / 1000.0
        if (secs <= 0 || total == 0L) -1.0 else total / secs
    }

    /** 取最近服务器并测延迟消耗的最短路径（一次调用完成选点）。 */
    suspend fun pickNearest(): Pair<Server, Double>? {
        val list = servers(12)
        if (list.isEmpty()) return null
        for (s in list.take(5)) {
            val l = latency(s)
            if (l >= 0) return s to l
        }
        return list.first() to -1.0
    }
}
