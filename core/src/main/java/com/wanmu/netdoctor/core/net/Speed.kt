package com.wanmu.netdoctor.core.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.MediaType.Companion.toMediaType
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** 吞吐测速：HTTP 下载/上传采样，输出字节速率（B/s）。 */
object Speed {

    data class Sample(val elapsedMs: Long, val bps: Double, val totalBytes: Long)

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    /** Cloudflare 公共测速点，无需 key；国内网络可能受限，作为「国际节点」保留。 */
    const val CF_DOWN = "https://speed.cloudflare.com/__down?bytes="
    const val CF_UP = "https://speed.cloudflare.com/__up"

    /**
     * 测速节点。默认走国内免费节点（中科大 / 南大 LibreSpeed 后端），
     * Cloudflare 仅作为国际节点备选——它在大陆经常被限速甚至不可达。
     *
     * LibreSpeed 后端约定：
     * - 下载：GET backend/garbage.php?ckSize=<MB 整数>，返回该 MB 数的随机数据
     * - 上传：POST backend/empty.php，服务端丢弃请求体，用来测上行
     */
    data class Endpoint(
        val label: String,
        val region: String,
        val downUrl: (mb: Int) -> String,
        val upUrl: String,
    )

    val ENDPOINTS: List<Endpoint> = listOf(
        Endpoint(
            label = "中科大",
            region = "国内",
            downUrl = { mb -> "https://test.ustc.edu.cn/backend/garbage.php?ckSize=${mb.coerceAtLeast(1)}" },
            upUrl = "https://test.ustc.edu.cn/backend/empty.php",
        ),
        Endpoint(
            label = "南京大学",
            region = "国内",
            downUrl = { mb -> "https://test.nju.edu.cn/backend/garbage.php?ckSize=${mb.coerceAtLeast(1)}" },
            upUrl = "https://test.nju.edu.cn/backend/empty.php",
        ),
        Endpoint(
            label = "Cloudflare",
            region = "国际",
            downUrl = { mb -> CF_DOWN + (mb.coerceAtLeast(1) * 1024 * 1024) },
            upUrl = CF_UP,
        ),
    )

    /** 网络健康等内置探测用的默认节点（国内、小流量）。 */
    val DEFAULT_DOMESTIC: Endpoint get() = ENDPOINTS[0]

    suspend fun download(
        url: String,
        maxBytes: Long = 25L * 1024 * 1024,
        durationMs: Long = 10_000,
        onSample: (Sample) -> Unit = {},
    ): Double = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).header("User-Agent", "NetDoctor/1.0").build()
        var total = 0L
        val t0 = System.nanoTime()
        var lastBytes = 0L
        var lastTs = t0
        try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext -1.0
                val body = resp.body ?: return@withContext -1.0
                val src = body.byteStream()
                val buf = ByteArray(64 * 1024)
                while (coroutineContext.isActive) {
                    val n = src.read(buf)
                    if (n < 0) break
                    total += n
                    val now = System.nanoTime()
                    if (now - lastTs >= 200_000_000L) {
                        val dt = (now - lastTs) / 1e9
                        val inst = (total - lastBytes) / dt
                        onSample(Sample((now - t0) / 1_000_000, inst, total))
                        lastBytes = total
                        lastTs = now
                    }
                    val elapsed = (now - t0) / 1_000_000
                    if (total >= maxBytes || elapsed >= durationMs) break
                }
            }
        } catch (_: Throwable) {
            if (total == 0L) return@withContext -1.0
        }
        val secs = (System.nanoTime() - t0) / 1e9
        if (secs <= 0) -1.0 else total / secs
    }

    suspend fun upload(
        url: String,
        bytes: Long = 8L * 1024 * 1024,
        onSample: (Sample) -> Unit = {},
    ): Double = withContext(Dispatchers.IO) {
        val payload = ByteArray(bytes.toInt().coerceAtMost(16 * 1024 * 1024))
        var total = 0L
        val t0 = System.nanoTime()
        var lastBytes = 0L
        var lastTs = t0
        try {
            val body = object : RequestBody() {
                override fun contentType() = "application/octet-stream".toMediaType()
                override fun contentLength() = payload.size.toLong()
                override fun writeTo(sink: okio.BufferedSink) {
                    val chunk = 32 * 1024
                    var off = 0
                    while (off < payload.size) {
                        val n = minOf(chunk, payload.size - off)
                        sink.write(payload, off, n)
                        off += n
                        total += n
                        val now = System.nanoTime()
                        if (now - lastTs >= 200_000_000L) {
                            val dt = (now - lastTs) / 1e9
                            onSample(Sample((now - t0) / 1_000_000, (total - lastBytes) / dt, total))
                            lastBytes = total
                            lastTs = now
                        }
                    }
                }
            }
            val req = Request.Builder().url(url).post(body).header("User-Agent", "NetDoctor/1.0").build()
            client.newCall(req).execute().use { }
        } catch (_: Throwable) {
            if (total == 0L) return@withContext -1.0
        }
        val secs = (System.nanoTime() - t0) / 1e9
        if (secs <= 0) -1.0 else total / secs
    }
}
