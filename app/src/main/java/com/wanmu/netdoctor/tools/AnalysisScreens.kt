package com.wanmu.netdoctor.tools

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import com.wanmu.netdoctor.core.net.Conn
import com.wanmu.netdoctor.core.net.Net
import com.wanmu.netdoctor.core.net.PortScan
import com.wanmu.netdoctor.core.net.Wifi
import com.wanmu.netdoctor.core.util.Fmt
import com.wanmu.netdoctor.ui.AppColors
import com.wanmu.netdoctor.ui.BarChart
import com.wanmu.netdoctor.ui.Btn
import com.wanmu.netdoctor.ui.Chip
import com.wanmu.netdoctor.ui.EmptyHint
import com.wanmu.netdoctor.ui.ExportRow
import com.wanmu.netdoctor.ui.Field
import com.wanmu.netdoctor.ui.KV
import com.wanmu.netdoctor.ui.LineChart
import com.wanmu.netdoctor.ui.LocalPalette
import com.wanmu.netdoctor.ui.LogPanel
import com.wanmu.netdoctor.ui.Panel
import com.wanmu.netdoctor.ui.ProgressRow
import com.wanmu.netdoctor.ui.Series
import com.wanmu.netdoctor.ui.StatRow
import com.wanmu.netdoctor.ui.TableView
import com.wanmu.netdoctor.ui.ToolScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

// ===================================================================== WiFi 分析

@Composable
fun WifiScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val aps = remember { mutableStateListOf<Wifi.Ap>() }
    var scanning by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf(Wifi.link(ctx)) }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ -> }

    fun requestPerms() {
        val perms = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.NEARBY_WIFI_DEVICES)
            }
        }
        permLauncher.launch(perms.toTypedArray())
    }

    fun doScan() {
        scanning = true
        scope.launch {
            Wifi.startScan(ctx)
            delay(2500)
            val list = withContext(Dispatchers.IO) { Wifi.scan(ctx) }
            aps.clear(); aps.addAll(list)
            link = Wifi.link(ctx)
            scanning = false
        }
    }

    ToolScreen(
        title = "WiFi 分析",
        desc = "2.4G/5G 扫描 · 信号强度排行 · 信道拥挤度",
        actions = {
            Btn(if (scanning) "扫描中…" else "开始扫描", primary = true, onClick = { requestPerms(); doScan() })
        }
    ) {
        Panel(title = "当前连接") {
            if (!link.connected) {
                EmptyHint("未连接 WiFi（或权限未授予）", 70)
            } else {
                KV("SSID", link.ssid)
                KV("BSSID", link.bssid, mono = true)
                KV("信号", "${link.rssi} dBm · ${Wifi.quality(link.rssi)}")
                KV("频段", "${Wifi.bandOf(link.freq)} · 信道 ${link.channel}")
                KV("协商速率", "${link.linkSpeedMbps} Mbps")
                KV("本机 IP", link.ip.ifBlank { "-" })
            }
        }

        Panel(title = "扫描提示") {
            Text(
                "Android 11+ 扫描 WiFi 列表需要定位权限（系统限制）。若列表为空：确认已授予定位权限、WiFi 已打开、并等待 2-3 秒重新扫描。",
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }

        StatRow(
            listOf(
                Triple("接入点", aps.size.toString(), null),
                Triple("2.4G", aps.count { it.band == "2.4G" }.toString(), null),
                Triple("5G", aps.count { it.band == "5G" }.toString(), null),
            )
        )

        Panel(title = "接入点列表", subtitle = "按信号强度排序 · 共 ${aps.size}") {
            if (aps.isEmpty()) EmptyHint("点击「开始扫描」获取周边 WiFi") else {
                TableView(
                    headers = listOf("SSID", "强度", "频段", "信道", "厂商"),
                    rows = aps.map {
                        listOf(it.ssid, "${it.rssi} dBm ${Wifi.quality(it.rssi)}", it.band, it.channel.toString(), it.vendor)
                    },
                    weights = listOf(1.6f, 1.1f, 0.6f, 0.6f, 1.1f),
                    maxHeight = 260
                )
            }
        }

        Panel(title = "信道拥挤度", subtitle = "同频段同信道 AP 数量归一化") {
            val cong = Wifi.congestion(aps)
            if (cong.isEmpty()) EmptyHint("暂无数据") else {
                BarChart(
                    items = cong.take(12).map { it.first.substringAfter("/ ") to it.second.toFloat() },
                    height = 110,
                    maxValue = 100f,
                    color = AppColors.warn,
                    labelFormat = { it.toInt().toString() }
                )
            }
        }

        ExportRow(
            ctx = ctx,
            baseName = "wifi_scan",
            title = "WiFi 分析",
            tables = {
                listOf(
                    Exporter.Table(
                        "接入点",
                        listOf("SSID", "BSSID", "RSSI", "频段", "信道", "厂商", "加密"),
                        aps.map {
                            listOf(it.ssid, it.bssid, it.rssi.toString(), it.band, it.channel.toString(), it.vendor, it.capabilities)
                        }
                    )
                )
            }
        )
    }
}

// ===================================================================== 协议分析

@Composable
fun ProtocolScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val items = remember { mutableStateListOf<Conn.Item>() }
    var stat by remember { mutableStateOf<Conn.Stat?>(null) }
    var loading by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }

    fun refresh() {
        loading = true
        scope.launch {
            val raw = withContext(Dispatchers.IO) { Conn.snapshot() }
            val annotated = withContext(Dispatchers.IO) {
                Conn.annotateServices(Conn.enrichWithProcess(raw, ctx))
            }
            items.clear(); items.addAll(annotated)
            stat = Conn.stats(annotated)
            loading = false
        }
    }

    val shown = items.filter {
        filter.isBlank() || it.local.contains(filter) || it.remote.contains(filter) ||
            it.state.contains(filter, true) || it.service.contains(filter, true) ||
            it.process.contains(filter, true)
    }

    ToolScreen(
        title = "协议分析",
        desc = "实时连接快照 · 服务识别 · 进程 TOP（/proc/net/*）",
        actions = {
            Btn(if (loading) "读取中…" else "刷新快照", onClick = { refresh() }, primary = true, enabled = !loading)
        }
    ) {
        stat?.let { s ->
            StatRow(
                listOf(
                    Triple("连接总数", s.total.toString(), null),
                    Triple("TCP", s.tcp.toString(), null),
                    Triple("UDP", s.udp.toString(), null),
                    Triple("监听", s.listening.toString(), null),
                    Triple("已建立", s.established.toString(), null),
                )
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { Field("过滤（IP/端口/状态/进程）", filter, { filter = it }) }
        }

        stat?.let { s ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Panel("服务 TOP", Modifier.weight(1f)) {
                    if (s.byService.isEmpty()) EmptyHint("无", 60) else
                        s.byService.take(6).forEach { (k, v) -> ProgressRow(k, (v * 100f / maxOf(1, s.byService.first().second))) }
                }
                Panel("进程 TOP", Modifier.weight(1f)) {
                    if (s.byProcess.isEmpty()) EmptyHint("无", 60) else
                        s.byProcess.take(6).forEach { (k, v) -> ProgressRow(k, (v * 100f / maxOf(1, s.byProcess.first().second)), AppColors.accent) }
                }
            }
        }

        Panel(title = "连接明细", subtitle = "共 ${shown.size} 条") {
            if (shown.isEmpty()) EmptyHint("点击「刷新快照」读取当前连接") else {
                TableView(
                    headers = listOf("协议", "状态", "本地", "远端", "服务", "进程"),
                    rows = shown.take(200).map {
                        listOf(it.proto, it.state, it.local, it.remote, it.service, it.process)
                    },
                    weights = listOf(0.7f, 1.1f, 1.5f, 1.5f, 1f, 1f),
                    maxHeight = 300
                )
            }
        }

        Panel(title = "说明") {
            Text(
                "数据来自 /proc/net/tcp、tcp6、udp、udp6，免 root 可读。进程名在 Android 9+ 需要 root 才能精确映射，未授权时按 uid 显示包名。",
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }

        ExportRow(
            ctx = ctx,
            baseName = "protocol",
            title = "协议分析 · 连接快照",
            tables = {
                listOf(
                    Exporter.Table(
                        "连接",
                        listOf("协议", "状态", "本地", "远端", "服务", "进程", "uid"),
                        shown.map { listOf(it.proto, it.state, it.local, it.remote, it.service, it.process, it.uid.toString()) }
                    )
                )
            }
        )
    }
}

// ===================================================================== 流量监控

@Composable
fun TrafficScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    var running by remember { mutableStateOf(true) }
    var rx by remember { mutableStateOf(0.0) }
    var tx by remember { mutableStateOf(0.0) }
    var rxTotal by remember { mutableStateOf(0L) }
    var txTotal by remember { mutableStateOf(0L) }
    var mobileRx by remember { mutableStateOf(0L) }
    val rxSeries = remember { mutableStateListOf<Float>() }
    val txSeries = remember { mutableStateListOf<Float>() }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        var lastRx = android.net.TrafficStats.getTotalRxBytes()
        var lastTx = android.net.TrafficStats.getTotalTxBytes()
        while (true) {
            delay(if (running) 1000 else 100000)
            if (!running) continue
            val r = android.net.TrafficStats.getTotalRxBytes()
            val t = android.net.TrafficStats.getTotalTxBytes()
            rx = (r - lastRx).coerceAtLeast(0).toDouble()
            tx = (t - lastTx).coerceAtLeast(0).toDouble()
            lastRx = r; lastTx = t
            rxTotal = r; txTotal = t
            mobileRx = android.net.TrafficStats.getMobileRxBytes()
            rxSeries.add((rx / 1024).toFloat())
            txSeries.add((tx / 1024).toFloat())
            if (rxSeries.size > 120) rxSeries.removeAt(0)
            if (txSeries.size > 120) txSeries.removeAt(0)
        }
    }

    ToolScreen(
        title = "流量监控",
        desc = "实时上下行 · 累计收发 · 吞吐曲线（TrafficStats）",
        actions = {
            Btn(if (running) "暂停" else "继续", onClick = { running = !running }, primary = !running)
        }
    ) {
        StatRow(
            listOf(
                Triple("下行", Fmt.rate(rx), null),
                Triple("上行", Fmt.rate(tx), null),
                Triple("累计接收", Fmt.bytes(rxTotal), null),
                Triple("累计发送", Fmt.bytes(txTotal), null),
            )
        )

        Panel(title = "吞吐趋势", subtitle = "近 120 秒 · KB/s") {
            if (rxSeries.size < 2) EmptyHint("采样中…", 90) else
                LineChart(
                    series = listOf(
                        Series("下行", rxSeries.toList(), AppColors.accent),
                        Series("上行", txSeries.toList(), AppColors.warn),
                    ),
                    height = 140
                )
        }

        Panel(title = "累计") {
            KV("累计接收", Fmt.bytes(rxTotal))
            KV("累计发送", Fmt.bytes(txTotal))
            KV("移动数据接收", Fmt.bytes(mobileRx))
            KV("采样间隔", "1 秒")
            Text(
                "TrafficStats 统计的是设备全部接口的累计值，包含后台流量；暂停只停止采样，不清零计数。",
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }

        ExportRow(
            ctx = ctx,
            baseName = "traffic",
            title = "流量监控",
            tables = {
                listOf(
                    Exporter.Table(
                        "采样",
                        listOf("序号", "下行(KB/s)", "上行(KB/s)"),
                        rxSeries.mapIndexed { i, v -> listOf(i.toString(), v.toString(), txSeries.getOrElse(i) { 0f }.toString()) }
                    )
                )
            }
        )
    }
}

// ===================================================================== 链路监控

private data class LinkSample(val ts: Long, val target: String, val rtt: Double, val ok: Boolean)

@Composable
fun LinkMonitorScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var targetA by remember { mutableStateOf("223.5.5.5") }
    var targetB by remember { mutableStateOf("119.29.29.29") }
    var interval by remember { mutableStateOf("2") }
    var running by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    val samples = remember { mutableStateListOf<LinkSample>() }
    val alerts = remember { mutableStateListOf<String>() }
    val series = remember { mutableStateListOf<Float>() }

    fun start() {
        if (running) return
        running = true
        job = scope.launch {
            while (running) {
                val t0 = System.currentTimeMillis()
                val a = withContext(Dispatchers.IO) { Net.ping(targetA, count = 1, timeoutSec = 2) }
                val s = LinkSample(t0, targetA, a.avg, a.recv > 0)
                samples.add(s)
                if (samples.size > 600) samples.removeAt(0)
                series.add(if (a.recv > 0) a.avg.toFloat() else 0f)
                if (series.size > 120) series.removeAt(0)
                if (a.recv == 0) alerts.add("[${Fmt.time(t0)}] $targetA 不可达")
                if (samples.size % 30 == 0) {
                    val b = withContext(Dispatchers.IO) { Net.ping(targetB, count = 1, timeoutSec = 2) }
                    if (b.recv == 0) alerts.add("[${Fmt.time()}] $targetB 不可达")
                }
                val cost = System.currentTimeMillis() - t0
                delay((interval.toIntOrNull() ?: 2) * 1000L - cost.coerceAtLeast(0))
            }
        }
    }

    val okCount = samples.count { it.ok }
    val warnCount = samples.size - okCount
    val avg = if (okCount > 0) samples.filter { it.ok }.map { it.rtt }.average() else 0.0
    val jitter = samples.filter { it.ok }.zipWithNext { a, b -> abs(a.rtt - b.rtt) }.takeIf { it.isNotEmpty() }?.average() ?: 0.0

    ToolScreen(
        title = "链路监控",
        desc = "延迟曲线 · OK/WARN 统计 · 抖动与告警",
        actions = {
            Btn(if (running) "停止" else "启动监控", onClick = {
                if (running) { running = false; job?.cancel() } else start()
            }, primary = !running)
        }
    ) {
        Panel(title = "监控目标") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { Field("主目标", targetA, { targetA = it }) }
                Box(Modifier.weight(1f)) { Field("备用目标", targetB, { targetB = it }) }
                Box(Modifier.width(90.dp)) { Field("间隔(s)", interval, { interval = it }, number = true) }
            }
        }

        StatRow(
            listOf(
                Triple("OK", okCount.toString(), null),
                Triple("WARN", warnCount.toString(), null),
                Triple("可用率", if (samples.isEmpty()) "-" else Fmt.pct(okCount * 100.0 / samples.size), null),
                Triple("均延迟", Fmt.ms(avg), null),
                Triple("均抖动", Fmt.ms(jitter), null),
            )
        )

        Panel(title = "延迟曲线", subtitle = "ms") {
            if (series.size < 2) EmptyHint("启动后显示延迟曲线", 110) else
                LineChart(listOf(Series("延迟", series.toList(), AppColors.accent)), height = 130)
        }

        Panel(title = "告警", subtitle = "共 ${alerts.size} 条") {
            if (alerts.isEmpty()) EmptyHint("暂无告警", 60) else
                Column {
                    alerts.takeLast(8).forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = AppColors.warn)
                    }
                }
        }

        Panel(title = "采样明细", subtitle = "最近 ${minOf(samples.size, 40)} 条") {
            if (samples.isEmpty()) EmptyHint("暂无数据", 60) else
                TableView(
                    headers = listOf("时间", "目标", "延迟", "状态"),
                    rows = samples.takeLast(40).map {
                        listOf(Fmt.time(it.ts), it.target, Fmt.ms(it.rtt), if (it.ok) "OK" else "WARN")
                    },
                    weights = listOf(1f, 1.2f, 1f, 0.8f),
                    maxHeight = 220
                )
        }

        ExportRow(
            ctx = ctx,
            baseName = "link_monitor",
            title = "链路监控",
            tables = {
                listOf(
                    Exporter.Table(
                        "采样",
                        listOf("时间", "目标", "延迟(ms)", "状态"),
                        samples.map { listOf(Fmt.dateTime(it.ts), it.target, it.rtt.toString(), if (it.ok) "OK" else "WARN") }
                    ),
                    Exporter.Table(
                        "汇总",
                        listOf("项目", "值"),
                        listOf(
                            listOf("样本数", samples.size.toString()),
                            listOf("可用率", if (samples.isEmpty()) "-" else Fmt.pct(okCount * 100.0 / samples.size)),
                            listOf("平均延迟", Fmt.ms(avg)),
                            listOf("平均抖动", Fmt.ms(jitter)),
                        )
                    )
                )
            }
        )
    }
}

// ===================================================================== 连接测试

@Composable
fun ConnectTestScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var host by remember { mutableStateOf("www.baidu.com") }
    var port by remember { mutableStateOf("443") }
    var url by remember { mutableStateOf("https://www.baidu.com") }
    var running by remember { mutableStateOf(false) }
    val logs = remember { mutableStateListOf<String>() }
    var tcpMs by remember { mutableStateOf(-1.0) }
    var dnsMs by remember { mutableStateOf(-1L) }
    var httpCode by remember { mutableStateOf(-1) }
    var httpMs by remember { mutableStateOf(-1L) }

    fun log(s: String) {
        logs.add("[" + Fmt.time() + "] " + s)
    }

    fun run() {
        if (running) return
        running = true; logs.clear()
        scope.launch {
            try {
                log("DNS 解析 $host …")
                val d = withContext(Dispatchers.IO) { Net.dnsTime(host) }
                dnsMs = d.costMs
                log("DNS " + (if (d.ok) "${d.costMs}ms → ${d.addrs.firstOrNull()}" else "失败"))

                log("TCP 连接 $host:${port} …")
                tcpMs = withContext(Dispatchers.IO) { Net.tcpConnect(host, port.toIntOrNull() ?: 443, 4000) }
                log(if (tcpMs >= 0) "TCP 握手 ${Fmt.ms(tcpMs)}" else "TCP 连接失败")

                log("HTTP 请求 $url …")
                val r = withContext(Dispatchers.IO) {
                    try {
                        val t0 = System.nanoTime()
                        val client = okhttp3.OkHttpClient.Builder()
                            .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                            .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                            .build()
                        val resp = client.newCall(
                            okhttp3.Request.Builder().url(url).header("User-Agent", "NetDoctor/1.0").build()
                        ).execute()
                        val ms = (System.nanoTime() - t0) / 1_000_000
                        resp.use { it.code to ms }
                    } catch (e: Throwable) {
                        -1 to -1L
                    }
                }
                httpCode = r.first
                httpMs = r.second
                log(if (httpCode > 0) "HTTP $httpCode · ${httpMs}ms" else "HTTP 请求失败")
            } catch (e: Throwable) {
                log("异常: " + (e.message ?: ""))
            } finally {
                running = false
            }
        }
    }

    ToolScreen(
        title = "连接测试",
        desc = "DNS / TCP / HTTP 分段连通性验证",
        actions = { Btn(if (running) "测试中…" else "开始测试", onClick = { run() }, primary = true, enabled = !running) }
    ) {
        Panel(title = "参数") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(2f)) { Field("主机", host, { host = it }) }
                Box(Modifier.weight(1f)) { Field("端口", port, { port = it }, number = true) }
            }
            Spacer(Modifier.height(6.dp))
            Field("HTTP URL", url, { url = it })
        }

        StatRow(
            listOf(
                Triple("DNS", if (dnsMs >= 0) "${dnsMs}ms" else "-", null),
                Triple("TCP", if (tcpMs >= 0) Fmt.ms(tcpMs) else "-", null),
                Triple("HTTP", if (httpCode > 0) "$httpCode · ${httpMs}ms" else "-", null),
            )
        )

        Panel(title = "结果") {
            KV("DNS", if (dnsMs >= 0) "${dnsMs} ms" else "失败")
            KV("TCP 握手", if (tcpMs >= 0) Fmt.ms(tcpMs) else "失败")
            KV("HTTP 状态", if (httpCode > 0) httpCode.toString() else "失败")
            KV("HTTP 耗时", if (httpMs >= 0) "${httpMs} ms" else "-")
        }

        Panel(title = "日志") { LogPanel(logs.toList()) }

        ExportRow(
            ctx = ctx,
            baseName = "connect_test",
            title = "连接测试",
            tables = {
                listOf(
                    Exporter.Table(
                        "结果",
                        listOf("项目", "值"),
                        listOf(
                            listOf("主机", host),
                            listOf("DNS(ms)", dnsMs.toString()),
                            listOf("TCP(ms)", tcpMs.toString()),
                            listOf("HTTP", httpCode.toString()),
                            listOf("HTTP(ms)", httpMs.toString()),
                        )
                    )
                )
            }
        )
    }
}
