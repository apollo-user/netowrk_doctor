package com.wanmu.netdoctor.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wanmu.netdoctor.core.export.Exporter
import com.wanmu.netdoctor.core.net.Net
import com.wanmu.netdoctor.core.net.NetState
import com.wanmu.netdoctor.core.net.Speed
import com.wanmu.netdoctor.core.net.SpeedtestNet
import com.wanmu.netdoctor.core.util.Fmt
import com.wanmu.netdoctor.ui.AppColors
import com.wanmu.netdoctor.ui.Btn
import com.wanmu.netdoctor.ui.Chip
import com.wanmu.netdoctor.ui.EmptyHint
import com.wanmu.netdoctor.ui.ExportRow
import com.wanmu.netdoctor.ui.Field
import com.wanmu.netdoctor.ui.LineChart
import com.wanmu.netdoctor.ui.IfaceStore
import com.wanmu.netdoctor.ui.LocalPalette
import com.wanmu.netdoctor.ui.LogPanel
import com.wanmu.netdoctor.ui.Panel
import com.wanmu.netdoctor.ui.Segmented
import com.wanmu.netdoctor.ui.Series
import com.wanmu.netdoctor.ui.StatRow
import com.wanmu.netdoctor.ui.TableView
import com.wanmu.netdoctor.ui.ToolScreen
import com.wanmu.netdoctor.ui.rememberLongTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.net.ServerSocket
import java.net.Socket
import kotlin.math.abs

// ===================================================================== 外网测速

@Composable
fun SpeedWanScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()

    var source by remember { mutableStateOf(0) }   // 0 Speedtest.net / 1 国内镜像 / 2 自定义
    var node by remember { mutableStateOf(0) }
    var custom by remember { mutableStateOf("") }
    var sizeMb by remember { mutableStateOf("25") }
    var running by remember { mutableStateOf(false) }
    var cooling by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var downMbps by remember { mutableStateOf(0.0) }
    var upMbps by remember { mutableStateOf(0.0) }
    var latency by remember { mutableStateOf(-1.0) }
    var jitter by remember { mutableStateOf(-1.0) }
    var stage by remember { mutableStateOf("待命") }
    val downSeries = remember { mutableStateListOf<Float>() }
    val upSeries = remember { mutableStateListOf<Float>() }
    val logs = remember { mutableStateListOf<String>() }

    fun log(s: String) {
        logs.add("[" + Fmt.time() + "] " + s)
        if (logs.size > 200) logs.removeAt(0)
    }

    fun start() {
        if (running) return
        downSeries.clear(); upSeries.clear(); logs.clear()
        running = true
        cooling = true
        scope.launch { delay(1000); cooling = false }
        job = scope.launch {
            try {
                if (source == 0) {
                    // ---- Speedtest.net 节点（非官方协议，自动选最近服务器） ----
                    stage = "选择服务器…"
                    log("拉取 Speedtest.net 服务器列表（按距离排序）…")
                    val pick = withContext(Dispatchers.IO) { SpeedtestNet.pickNearest() }
                    if (pick == null) {
                        log("无法获取服务器列表（可能被网络阻断），请切到「国内镜像」或「自定义」")
                        stage = "失败"
                        return@launch
                    }
                    val (srv, lat) = pick
                    log("服务器: " + srv.display)
                    log("主机: " + srv.host + " · 上传端点: " + srv.url)
                    latency = lat
                    jitter = -1.0
                    log("延迟 " + Fmt.ms(lat))

                    stage = "下行测速…"
                    val down = withContext(Dispatchers.IO) {
                        SpeedtestNet.download(srv, 10_000) { _, bps ->
                            downSeries.add((bps / 125000.0).toFloat())
                        }
                    }
                    downMbps = if (down > 0) down * 8 / 1e6 else 0.0
                    log("下行 " + Fmt.mbps(if (down > 0) down else 0.0))

                    stage = "上行测速…"
                    val up = withContext(Dispatchers.IO) {
                        SpeedtestNet.upload(srv, 10_000) { _, bps ->
                            upSeries.add((bps / 125000.0).toFloat())
                        }
                    }
                    upMbps = if (up > 0) up * 8 / 1e6 else 0.0
                    log("上行 " + Fmt.mbps(if (up > 0) up else 0.0))
                } else {
                    // ---- 镜像源 / 自定义 URL ----
                    val mb = (sizeMb.toIntOrNull() ?: 25).coerceIn(1, 200)
                    val ep = if (source == 1) Speed.ENDPOINTS.getOrNull(node) else null
                    val candidates = if (source == 2) {
                        listOf(custom)
                    } else {
                        ep?.urls?.invoke(mb) ?: listOf(Speed.DEFAULT_DOMESTIC.urls(mb).first())
                    }
                    val useRange = ep?.useRange ?: false
                    val host = runCatching { java.net.URI(candidates.first()).host }.getOrNull() ?: "-"
                    log("节点: ${ep?.label ?: "自定义"} · ${candidates.first()}")
                    log("测速主机: $host · Range=" + useRange)

                    stage = "测延迟…"
                    val rtts = mutableListOf<Double>()
                    repeat(6) {
                        val t = withContext(Dispatchers.IO) { Net.tcpConnect(host, 443, 3000) }
                        if (t >= 0) rtts.add(t)
                    }
                    latency = if (rtts.isEmpty()) -1.0 else rtts.average()
                    jitter = if (rtts.size >= 2) rtts.zipWithNext { a, b -> abs(a - b) }.average() else -1.0
                    log("延迟 ${Fmt.ms(latency)} 抖动 ${Fmt.ms(jitter)}")

                    stage = "下行测速…"
                    var down = -1.0
                    for (url in candidates) {
                        down = withContext(Dispatchers.IO) {
                            Speed.download(
                                url,
                                maxBytes = mb * 1024L * 1024L,
                                durationMs = 12_000,
                                range = useRange
                            ) { s -> downSeries.add((s.bps / 125000.0).toFloat()) }
                        }
                        if (down > 0) break
                        log("该地址不可用（反爬页/403/超时），换下一个：" + url)
                    }
                    downMbps = if (down > 0) down * 8 / 1e6 else 0.0
                    log("下行 " + Fmt.mbps(if (down > 0) down else 0.0))

                    stage = "上行测速…"
                    val upUrl = ep?.uploadUrl
                    if (upUrl == null) {
                        upMbps = 0.0
                        log("该节点没有上传接口（国内镜像站只提供下载），上行已跳过；要测上行请选 Speedtest.net 或 Cloudflare")
                    } else {
                        val up = withContext(Dispatchers.IO) {
                            Speed.upload(upUrl, bytes = 8L * 1024 * 1024) { s ->
                                upSeries.add((s.bps / 125000.0).toFloat())
                            }
                        }
                        upMbps = if (up > 0) up * 8 / 1e6 else 0.0
                        log("上行 " + Fmt.mbps(if (up > 0) up else 0.0))
                    }
                }
                stage = "完成"
            } catch (e: Throwable) {
                log("异常: " + (e.message ?: e.javaClass.simpleName))
                stage = "失败"
            } finally {
                running = false
            }
        }
    }

    ToolScreen(
        title = "外网测速",
        desc = "HTTP 下载/上传采样 · 带宽评估 · TCP 延迟与抖动",
        actions = {
            Btn(
                if (running) "停止" else if (cooling) "启动中…" else "开始测试",
                onClick = {
                    if (running) { job?.cancel(); job = null; running = false }
                    else if (!cooling) start()
                },
                primary = !running,
                enabled = running || !cooling
            )
        }
    ) {
        Panel(title = "测速配置", subtitle = "默认用 Speedtest.net 最近服务器；镜像源作为备用") {
            Segmented(listOf("Speedtest.net", "国内镜像", "自定义 URL"), source) { source = it }
            Spacer(Modifier.height(6.dp))
            when (source) {
                0 -> Text(
                    "自动拉取 Speedtest.net 服务器列表，按距离选最近节点，再测下行/上行各 10 秒。" +
                        "（官方 Ookla SDK 需商业授权，这里用同协议的公开服务器实现，结果口径一致）",
                    style = MaterialTheme.typography.labelSmall,
                    color = p.muted
                )
                1 -> Segmented(Speed.ENDPOINTS.map { it.label }, node) { node = it }
                else -> { /* 自定义 URL 在下面输入 */ }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                when (source) {
                    0 -> "当前：Speedtest.net 自动选点"
                    1 -> "当前节点：" + (Speed.ENDPOINTS.getOrNull(node)?.let { it.label + "（" + it.region + "）" } ?: "-")
                    else -> "当前：自定义 URL"
                },
                style = MaterialTheme.typography.labelSmall,
                color = p.muted
            )
            if (source == 2) {
                Spacer(Modifier.height(6.dp))
                Field("下载 URL", custom, { custom = it }, placeholder = "https://.../file.bin")
            }
            if (source != 0) {
                Spacer(Modifier.height(6.dp))
                Field("下载数据量 (MB)", sizeMb, { sizeMb = it }, number = true)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "说明：Speedtest.net 走其公开服务器（非官方 SDK）；镜像源只测下行；结果均受当前网络与节点负载影响。",
                style = MaterialTheme.typography.labelSmall,
                color = p.muted
            )
        }

        StatRow(
            listOf(
                Triple("下行", String.format("%.1f", downMbps), "Mbps"),
                Triple("上行", String.format("%.1f", upMbps), "Mbps"),
                Triple("延迟", if (latency >= 0) Fmt.ms(latency) else "-", null),
                Triple("抖动", if (jitter >= 0) Fmt.ms(jitter) else "-", null),
            )
        )

        Panel(title = "吞吐曲线", subtitle = "Mbps · 采样 200ms") {
            if (downSeries.size < 2 && upSeries.size < 2) {
                EmptyHint("开始后绘制实时 Mbps 曲线", 110)
            } else {
                LineChart(
                    series = listOfNotNull(
                        if (downSeries.size > 1) Series("下行", downSeries.toList(), AppColors.accent) else null,
                        if (upSeries.size > 1) Series("上行", upSeries.toList(), AppColors.warn) else null,
                    ),
                    height = 140,
                    valueFormat = { String.format("%.0f", it) }
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Chip(stage, if (stage == "完成") AppColors.ok else AppColors.primary, true)
                Spacer(Modifier.width(8.dp))
                if (running) Text("进行中…", style = MaterialTheme.typography.labelSmall, color = p.muted)
            }
        }

        Panel(title = "过程日志") { LogPanel(logs.toList()) }

        ExportRow(
            ctx = ctx,
            baseName = "speed_wan",
            title = "外网测速",
            tables = {
                listOf(
                    Exporter.Table(
                        "结果",
                        listOf("项目", "值"),
                        listOf(
                            listOf("下行(Mbps)", String.format("%.2f", downMbps)),
                            listOf("上行(Mbps)", String.format("%.2f", upMbps)),
                            listOf("延迟(ms)", if (latency >= 0) latency.toString() else "-"),
                            listOf("抖动(ms)", if (jitter >= 0) jitter.toString() else "-"),
                            listOf("时间", Fmt.dateTime()),
                        )
                    )
                )
            }
        )
    }
}

// ===================================================================== 内网测速（内置 TCP 打流）

@Composable
fun SpeedLanScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()

    var role by remember { mutableStateOf(0) } // 0 本机自测 1 服务端 2 客户端
    var serverPort by remember { mutableStateOf("5201") }
    var peer by remember { mutableStateOf("") }
    var seconds by remember { mutableStateOf("10") }
    var running by remember { mutableStateOf(false) }
    var serverSocket by remember { mutableStateOf<ServerSocket?>(null) }
    var mbps by remember { mutableStateOf(0.0) }
    var transferred by remember { mutableStateOf(0L) }
    val series = remember { mutableStateListOf<Float>() }
    val logs = remember { mutableStateListOf<String>() }

    fun log(s: String) {
        logs.add("[" + Fmt.time() + "] " + s)
        if (logs.size > 200) logs.removeAt(0)
    }

    fun startServer() {
        val port = serverPort.toIntOrNull() ?: 5201
        running = true
        scope.launch {
            try {
                val bindIp = IfaceStore.selected?.ipv4.orEmpty()
                val ss = if (bindIp.isNotBlank()) {
                    ServerSocket(port, 50, java.net.InetAddress.getByName(bindIp))
                } else {
                    ServerSocket(port)
                }
                serverSocket = ss
                log("服务端已启动，监听 " + (if (bindIp.isNotBlank()) bindIp else "0.0.0.0") + ":$port")
                while (running) {
                    val client = ss.accept()
                    log("客户端接入 ${client.inetAddress?.hostAddress}")
                    scope.launch(Dispatchers.IO) {
                        try {
                            val input = client.getInputStream()
                            val out = client.getOutputStream()
                            // 首字节：'D' = 我发（下载），'U' = 我收（上传）
                            val mode = input.read()
                            val t0 = System.nanoTime()
                            var total = 0L
                            val buf = ByteArray(64 * 1024)
                            val deadline = System.currentTimeMillis() + 60_000
                            if (mode == 'D'.code) {
                                while (System.currentTimeMillis() < deadline) {
                                    out.write(buf)
                                    total += buf.size
                                }
                            } else {
                                while (System.currentTimeMillis() < deadline) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    total += n
                                }
                            }
                            val secs = (System.nanoTime() - t0) / 1e9
                            log("本次传输 ${Fmt.bytes(total)} / ${String.format("%.1f", secs)}s = ${Fmt.mbps(total / secs)}")
                            client.close()
                        } catch (e: Throwable) {
                            log("会话异常: " + (e.message ?: ""))
                        }
                    }
                }
            } catch (e: Throwable) {
                log("服务端异常: " + (e.message ?: ""))
            }
        }
    }

    fun startClient() {
        if (peer.isBlank()) return
        val port = serverPort.toIntOrNull() ?: 5201
        val dur = (seconds.toIntOrNull() ?: 10) * 1000L
        running = true
        series.clear()
        scope.launch {
            try {
                val sock = Socket()
                sock.connect(java.net.InetSocketAddress(peer, port), 4000)
                val out = sock.getOutputStream()
                out.write('D'.code)
                out.flush()
                log("已连接 $peer:$port，开始接收数据 ${dur / 1000}s")
                val input: InputStream = sock.getInputStream()
                val buf = ByteArray(64 * 1024)
                val t0 = System.currentTimeMillis()
                var total = 0L
                var lastTotal = 0L
                var lastT = t0
                while (System.currentTimeMillis() - t0 < dur) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    val now = System.currentTimeMillis()
                    if (now - lastT >= 300) {
                        val inst = (total - lastTotal) * 8.0 / ((now - lastT) / 1000.0) / 1e6
                        series.add(inst.toFloat())
                        lastTotal = total
                        lastT = now
                    }
                }
                val secs = (System.currentTimeMillis() - t0) / 1000.0
                mbps = if (secs > 0) total * 8 / secs / 1e6 else 0.0
                transferred = total
                log("接收 ${Fmt.bytes(total)}，平均 " + String.format("%.2f Mbps", mbps))
                sock.close()
            } catch (e: Throwable) {
                log("客户端异常: " + (e.message ?: ""))
            } finally {
                running = false
            }
        }
    }

    ToolScreen(
        title = "内网测速",
        desc = "内置 TCP 打流 · 服务端/客户端 · 兼容 iPerf3 端口约定",
        actions = {
            Btn(
                if (running) "停止" else when (role) {
                    1 -> "启动服务"
                    else -> "开始测速"
                },
                onClick = {
                    if (running) {
                        running = false
                        try { serverSocket?.close() } catch (_: Throwable) {}
                        serverSocket = null
                        log("已停止")
                    } else when (role) {
                        1 -> startServer()
                        2 -> startClient()
                        else -> {
                            role = 1; startServer()
                            scope.launch {
                                delay(800)
                                role = 2
                                peer = "127.0.0.1"
                                startClient()
                            }
                        }
                    }
                },
                primary = true
            )
        }
    ) {
        Panel(title = "角色与参数") {
            Segmented(listOf("本机自测", "服务端", "客户端"), role) { role = it }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { Field("端口", serverPort, { serverPort = it }, number = true) }
                if (role != 1) Box(Modifier.weight(1f)) { Field("时长(s)", seconds, { seconds = it }, number = true) }
            }
            if (role == 2) {
                Spacer(Modifier.height(6.dp))
                Field("服务端 IP", peer, { peer = it }, placeholder = "例如 192.168.1.10")
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (role == 1) "服务端监听所有网卡，需与客户端在同一局域网。防火墙/路由器隔离会阻断连接。"
                else "客户端默认使用下载模式（服务端发、客户端收）；iPerf3 二进制未内置，如需与标准 iperf3 互通请用桌面端。",
                style = MaterialTheme.typography.labelSmall,
                color = p.muted
            )
        }

        StatRow(
            listOf(
                Triple("速率", String.format("%.1f", mbps), "Mbps"),
                Triple("传输量", Fmt.bytes(transferred), null),
                Triple("角色", when (role) { 1 -> "服务端"; 2 -> "客户端"; else -> "自测" }, null),
            )
        )

        Panel(title = "实时吞吐曲线", subtitle = "Mbps") {
            if (series.size < 2) EmptyHint("开始后绘制上传/下载 Mbps", 110)
            else LineChart(listOf(Series("吞吐", series.toList(), AppColors.primary)), height = 120)
        }

        Panel(title = "日志") { LogPanel(logs.toList()) }

        Panel(title = "本机地址", subtitle = "把这里显示的内网地址告诉对端") {
            NetState.basics(ctx, IfaceStore.selectedName).let { b ->
                Text(b.ip.ifBlank { "未获取到 IPv4" }, style = MaterialTheme.typography.bodyMedium, color = p.text)
                Text(if (b.transport == "WiFi") "WiFi: ${b.wifi.ssid}" else b.transport,
                    style = MaterialTheme.typography.labelSmall, color = p.muted)
            }
        }

        ExportRow(
            ctx = ctx,
            baseName = "speed_lan",
            title = "内网测速",
            tables = {
                listOf(
                    Exporter.Table(
                        "结果",
                        listOf("项目", "值"),
                        listOf(
                            listOf("角色", when (role) { 1 -> "服务端"; 2 -> "客户端"; else -> "自测" }),
                            listOf("速率(Mbps)", String.format("%.2f", mbps)),
                            listOf("传输量", Fmt.bytes(transferred)),
                            listOf("时间", Fmt.dateTime()),
                        )
                    )
                )
            }
        )
    }
}

// ===================================================================== 会话测试

@Composable
fun SessionScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var host by remember(IfaceStore.selectedName) { mutableStateOf(IfaceStore.gateway.ifBlank { IfaceStore.ipv4.ifBlank { "127.0.0.1" } }) }
    var port by remember { mutableStateOf("80") }
    var threads by remember { mutableStateOf("100") }
    var total by remember { mutableStateOf("1000") }
    val task = rememberLongTask()
    var ok by remember { mutableStateOf(0) }
    var fail by remember { mutableStateOf(0) }
    var avgMs by remember { mutableStateOf(0.0) }
    val trend = remember { mutableStateListOf<Float>() }
    val logs = remember { mutableStateListOf<String>() }

    fun start() {
        ok = 0; fail = 0; trend.clear(); logs.clear()
        val n = total.toIntOrNull() ?: 1000
        val th = (threads.toIntOrNull() ?: 100).coerceAtLeast(1)
        val p = port.toIntOrNull() ?: 80
        task.start {
            logs.add("开始并发连接：$host:$p，总 $n，并发 $th")
            val lat = java.util.Collections.synchronizedList(mutableListOf<Double>())
            var done = 0
            while (done < n && task.running) {
                val batch = minOf(th, n - done)
                val jobs = (1..batch).map {
                    async(Dispatchers.IO) {
                        val t = Net.tcpConnect(host, p, 2500)
                        if (t >= 0) lat.add(t)
                        t >= 0
                    }
                }
                val results = jobs.map { it.await() }
                val o = results.count { it }
                ok += o
                fail += results.size - o
                done += results.size
                trend.add((if (results.isEmpty()) 0f else o * 100f / results.size))
                if (lat.isNotEmpty()) avgMs = lat.average()
                if (trend.size > 120) trend.removeAt(0)
                logs.add("进度 $done/$n 成功 $ok 失败 $fail 均延迟 ${Fmt.ms(avgMs)}")
            }
            logs.add("完成：成功 $ok 失败 $fail，成功率 ${if (ok + fail > 0) ok * 100 / (ok + fail) else 0}%")
        }
    }

    ToolScreen(
        title = "会话测试",
        desc = "高并发 TCP 连接压测 · 成功/失败趋势",
        actions = {
            Btn(
                task.label("开始测试", "停止测试"),
                onClick = { if (task.running) task.cancel() else start() },
                primary = !task.running,
                enabled = task.enabledForToggle()
            )
        }
    ) {
        Panel(title = "测试配置") {
            Field("目标主机", host, { host = it })
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { Field("端口", port, { port = it }, number = true) }
                Box(Modifier.weight(1f)) { Field("并发", threads, { threads = it }, number = true) }
                Box(Modifier.weight(1f)) { Field("总次数", total, { total = it }, number = true) }
            }
        }

        StatRow(
            listOf(
                Triple("成功", ok.toString(), null),
                Triple("失败", fail.toString(), null),
                Triple("平均延迟", Fmt.ms(avgMs), null),
            )
        )

        Panel(title = "实时曲线", subtitle = "每批成功率 %") {
            if (trend.size < 2) EmptyHint("开始后显示成功/失败趋势", 100)
            else LineChart(listOf(Series("成功率", trend.toList(), AppColors.ok)), height = 120, yMax = 100f)
        }

        Panel(title = "运行日志") { LogPanel(logs.toList()) }

        ExportRow(
            ctx = ctx,
            baseName = "session_test",
            title = "会话测试",
            tables = {
                listOf(
                    Exporter.Table(
                        "结果",
                        listOf("项目", "值"),
                        listOf(
                            listOf("目标", "$host:$port"),
                            listOf("成功", ok.toString()),
                            listOf("失败", fail.toString()),
                            listOf("平均延迟(ms)", String.format("%.1f", avgMs)),
                        )
                    )
                )
            }
        )
    }
}
