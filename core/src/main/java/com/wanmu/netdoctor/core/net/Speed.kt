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
     * 测速节点。
     *
     * 实测结论（2026-12-10，本机直连）：
     * - test.ustc.edu.cn / test.nju.edu.cn 的 LibreSpeed 后端**不可用**：
     *   前者返回 500 "not ustc"（仅校内 IP），后者返回反爬 HTML（不是数据）。
     * - 国内可用的是各镜像站的大文件（支持 Range，实测 4~17 MB/s）：
     *   腾讯云 ubuntu/ls-lR.gz、中科大 ubuntu-releases ISO、华为云 ubuntu/ls-lR.gz。
     * - 上行只有 Cloudflare __up 实测可用（200，约 300 KB/s），国内镜像站没有上传接口。
     */
    data class Endpoint(
        val label: String,
        val region: String,
        val detail: String,
        /** 依次尝试的下载地址；null 表示不支持。 */
        val urls: (mb: Int) -> List<String>,
        /** 上传地址；null = 该节点不支持上行测速。 */
        val uploadUrl: String?,
        /** 是否用 HTTP Range 精确取 N MB（镜像大文件必须开，否则会白下几百 MB）。 */
        val useRange: Boolean,
    )

    const val TENCENT_LISTING = "https://mirrors.cloud.tencent.com/ubuntu/ls-lR.gz"
    const val USTC_ISO = "https://mirrors.ustc.edu.cn/ubuntu-releases/22.04/ubuntu-22.04.5-desktop-amd64.iso"
    const val USTC_ISO_2404 = "https://mirrors.ustc.edu.cn/ubuntu-releases/24.04/ubuntu-24.04.4-desktop-amd64.iso"
    const val HUAWEI_LISTING = "https://mirrors.huaweicloud.com/ubuntu/ls-lR.gz"
    const val HUAWEI_ISO_2404 = "https://mirrors.huaweicloud.com/ubuntu-releases/24.04/ubuntu-24.04.4-desktop-amd64.iso"

    val ENDPOINTS: List<Endpoint> = listOf(
        Endpoint(
            label = "腾讯云镜像",
            region = "国内",
            detail = "mirrors.cloud.tencent.com · 实测最快",
            urls = { _ -> listOf(TENCENT_LISTING) },
            uploadUrl = null,
            useRange = true,
        ),
        Endpoint(
            label = "中科大镜像",
            region = "国内",
            detail = "mirrors.ustc.edu.cn · LTS ISO",
            urls = { _ -> listOf(USTC_ISO, USTC_ISO_2404) },
            uploadUrl = null,
            useRange = true,
        ),
        Endpoint(
            label = "华为云镜像",
            region = "国内",
            detail = "mirrors.huaweicloud.com",
            urls = { _ -> listOf(HUAWEI_LISTING, HUAWEI_ISO_2404) },
            uploadUrl = null,
            useRange = true,
        ),
        Endpoint(
            label = "Cloudflare",
            region = "国际",
            detail = "唯一支持上行测速的节点",
            urls = { mb -> listOf(CF_DOWN + (mb.coerceAtLeast(1) * 1024 * 1024)) },
            uploadUrl = CF_UP,
            useRange = false,
        ),
    )

    /** 网络健康等内置探测用的默认节点（国内、小流量）。 */
    val DEFAULT_DOMESTIC: Endpoint get() = ENDPOINTS[0]

    suspend fun download(
        url: String,
        maxBytes: Long = 25L * 1024 * 1024,
        durationMs: Long = 10_000,
        range: Boolean = false,
        onSample: (Sample) -> Unit = {},
    ): Double = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url).header("User-Agent", "NetDoctor/1.0")
        if (range && maxBytes > 0) builder.header("Range", "bytes=0-" + (maxBytes - 1))
        val req = builder.build()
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
                // 反爬/错误页（HTML）不是测速数据，直接判失败，
                // 否则会把 3KB 的挑战页面当成「测出来 0.3 Mbps」。
                var first = true
                while (coroutineContext.isActive) {
                    val n = src.read(buf)
                    if (n < 0) break
                    if (first) {
                        first = false
                        val head = String(buf, 0, minOf(n, 32)).trimStart()
                        if (head.startsWith("<")) return@withContext -1.0
                    }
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
