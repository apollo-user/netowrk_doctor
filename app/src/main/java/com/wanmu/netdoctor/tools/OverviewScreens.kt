package com.wanmu.netdoctor.tools

import android.os.Build
import androidx.compose.foundation.background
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
import androidx.compose.runtime.LaunchedEffect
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
import com.wanmu.netdoctor.core.net.Wifi
import com.wanmu.netdoctor.core.shell.RootShell
import com.wanmu.netdoctor.core.util.Fmt
import com.wanmu.netdoctor.ui.AppColors
import com.wanmu.netdoctor.ui.BarChart
import com.wanmu.netdoctor.ui.Btn
import com.wanmu.netdoctor.ui.Chip
import com.wanmu.netdoctor.ui.EmptyHint
import com.wanmu.netdoctor.ui.ExportRow
import com.wanmu.netdoctor.ui.Gauge
import com.wanmu.netdoctor.ui.KV
import com.wanmu.netdoctor.ui.LineChart
import com.wanmu.netdoctor.ui.IfaceStore
import com.wanmu.netdoctor.ui.LocalPalette
import com.wanmu.netdoctor.ui.LocalRoot
import com.wanmu.netdoctor.ui.LogPanel
import com.wanmu.netdoctor.ui.Loading
import com.wanmu.netdoctor.ui.Panel
import com.wanmu.netdoctor.ui.ProgressRow
import com.wanmu.netdoctor.ui.RadarChart
import com.wanmu.netdoctor.ui.Series
import com.wanmu.netdoctor.ui.StatRow
import com.wanmu.netdoctor.ui.ToolScreen
import com.wanmu.netdoctor.ui.rememberLongTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ===================================================================== 工作台

@Composable
fun WorkbenchScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()

    var basics by remember { mutableStateOf(NetState.basics(ctx, IfaceStore.selectedName)) }
    var rxRate by remember { mutableStateOf(0.0) }
    var txRate by remember { mutableStateOf(0.0) }
    var rxTotal by remember { mutableStateOf(0L) }
    var txTotal by remember { mutableStateOf(0L) }
    val rxSeries = remember { mutableStateListOf<Float>() }
    val txSeries = remember { mutableStateListOf<Float>() }

    var gatewayOk by remember { mutableStateOf<Boolean?>(null) }
    var dnsOk by remember { mutableStateOf<Boolean?>(null) }
    var wanOk by remember { mutableStateOf<Boolean?>(null) }
    var dnsMs by remember { mutableStateOf(-1L) }
    var checking by remember { mutableStateOf(false) }

    val sysMem = remember { NetState.systemMem() }
    val storage = remember { NetState.storage() }
    val rootState = com.wanmu.netdoctor.ui.LocalRoot.current

    suspend fun check() {
        checking = true
        val b = NetState.basics(ctx, IfaceStore.selectedName)
        basics = b
        gatewayOk = if (b.gateway.isBlank()) false else withContext(Dispatchers.IO) {
            val r = Net.ping(b.gateway, count = 2, timeoutSec = 2)
            r.recv > 0
        }
        val dns = withContext(Dispatchers.IO) { Net.dnsTime("www.baidu.com") }
        dnsMs = dns.costMs
        dnsOk = dns.ok
        wanOk = withContext(Dispatchers.IO) { Net.tcpConnect("223.5.5.5", 443, 2500) >= 0 }
        checking = false
    }

    LaunchedEffect(Unit) { check() }

    LaunchedEffect(Unit) {
        var lastRx = android.net.TrafficStats.getTotalRxBytes()
        var lastTx = android.net.TrafficStats.getTotalTxBytes()
        while (true) {
            delay(1000)
            val rx = android.net.TrafficStats.getTotalRxBytes()
            val tx = android.net.TrafficStats.getTotalTxBytes()
            rxRate = (rx - lastRx).coerceAtLeast(0).toDouble()
            txRate = (tx - lastTx).coerceAtLeast(0).toDouble()
            lastRx = rx
            lastTx = tx
            rxTotal = rx
            txTotal = tx
            rxSeries.add((rxRate / 1024).toFloat())
            txSeries.add((txRate / 1024).toFloat())
            if (rxSeries.size > 60) rxSeries.removeAt(0)
            if (txSeries.size > 60) txSeries.removeAt(0)
        }
    }

    val okCount = listOf(gatewayOk == true, dnsOk == true, wanOk == true).count { it }
    val healthy = okCount == 3

    ToolScreen(
        title = "工作台",
        desc = "网络状态总览 · 实时流量 · 本机信息",
        actions = {
            Btn("刷新", onClick = { scope.launch { check() } }, enabled = !checking)
        }
    ) {
        Panel(
            title = if (healthy) "网络正常 · 可以深度诊断" else "网络异常 · 建议先做健康检查",
            subtitle = "网关 / DNS / 外网 · 自动检测"
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    Text(
                        NetState.summary(ctx),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (healthy) AppColors.ok else AppColors.warn
                    )
                }
                Chip("$okCount/3", if (healthy) AppColors.ok else AppColors.warn, filled = true)
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                CheckTile("网关", gatewayOk, basics.gateway.ifBlank { "-" }, Modifier.weight(1f))
                CheckTile("DNS", dnsOk, if (dnsMs >= 0) "$dnsMs ms" else "-", Modifier.weight(1f))
                CheckTile("外网", wanOk, basics.transport, Modifier.weight(1f))
            }
            if (checking) {
                Spacer(Modifier.height(6.dp))
                Loading("正在检测…")
            }
        }

        StatRow(
            listOf(
                Triple("下行", Fmt.rate(rxRate), null),
                Triple("上行", Fmt.rate(txRate), null),
                Triple("本机 IP", basics.ip.ifBlank { "-" }, null),
            )
        )

        Panel(title = "流量趋势", subtitle = "近 60 秒 · 单位 KB/s") {
            if (rxSeries.size < 2) {
                EmptyHint("采样中…", 80)
            } else {
                LineChart(
                    series = listOf(
                        Series("下行", rxSeries.toList(), AppColors.accent),
                        Series("上行", txSeries.toList(), AppColors.warn),
                    ),
                    height = 110,
                    valueFormat = { it.toInt().toString() }
                )
            }
        }

        Panel(title = "本机概览") {
            KV("系统", Build.VERSION.RELEASE + " · " + Build.MODEL)
            KV("网络", basics.transport + if (basics.metered) "（计费）" else "（不计费）")
            KV("WiFi", if (basics.wifi.connected) "${basics.wifi.ssid} · ${basics.wifi.rssi} dBm" else "未连接")
            KV("DNS", basics.dns.joinToString(", ").ifBlank { "-" })
            KV("CPU", "${NetState.cpuCores()} 核 · ${NetState.cpuModel()}")
            KV("内存", "${Fmt.bytes(sysMem.first)} 可用 / ${Fmt.bytes(sysMem.second)}")
            KV("存储", "${Fmt.bytes(storage.first)} 可用 / ${Fmt.bytes(storage.second)}")
            KV("运行时长", NetState.uptimeText())
            KV("root", if (rootState == true) "已授权" else "未授权（部分功能降级）")
        }

        Panel(title = "累计流量") {
            KV("累计接收", Fmt.bytes(rxTotal))
            KV("累计发送", Fmt.bytes(txTotal))
            KV("本机 IPv4", basics.ip.ifBlank { "-" })
            KV("默认网关", basics.gateway.ifBlank { "-" })
            KV("更新时间", Fmt.dateTime())
        }

        ExportRow(
            ctx = ctx,
            baseName = "workbench",
            title = "工作台状态",
            tables = {
                listOf(
                    Exporter.Table(
                        "运行状态",
                        listOf("项目", "值"),
                        listOf(
                            listOf("时间", Fmt.dateTime()),
                            listOf("网络", NetState.summary(ctx)),
                            listOf("网关", basics.gateway),
                            listOf("DNS", basics.dns.joinToString(",")),
                            listOf("下行", Fmt.rate(rxRate)),
                            listOf("上行", Fmt.rate(txRate)),
                            listOf("累计接收", Fmt.bytes(rxTotal)),
                            listOf("累计发送", Fmt.bytes(txTotal)),
                        )
                    )
                )
            },
        )
    }
}

@Composable
private fun CheckTile(label: String, ok: Boolean?, value: String, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val color = when (ok) {
        true -> AppColors.ok
        false -> AppColors.err
        null -> p.muted
    }
    Column(
        modifier
            .padding(2.dp)
            .background(p.panelAlt, androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .width(6.dp)
                    .height(6.dp)
                    .background(color, androidx.compose.foundation.shape.CircleShape)
            )
            Spacer(Modifier.width(5.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = p.muted)
        }
        Text(value, style = MaterialTheme.typography.bodySmall, color = p.text, maxLines = 1)
    }
}

// ===================================================================== 本机信息

@Composable
fun DeviceInfoScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    var ifaces by remember { mutableStateOf(com.wanmu.netdoctor.core.net.Route.interfaces()) }
    var expanded by remember { mutableStateOf(false) }

    ToolScreen(
        title = "本机信息",
        desc = "型号 / 系统 / CPU / 内存 / 存储 / 网络接口",
        actions = { Btn("刷新", onClick = { ifaces = com.wanmu.netdoctor.core.net.Route.interfaces() }) }
    ) {
        Panel(title = "设备") {
            val info = remember { RootShell.deviceInfo() }
            info.forEach { (k, v) -> KV(k, v.ifBlank { "-" }, mono = k == "内核") }
            KV("CPU 核心", NetState.cpuCores().toString())
            KV("SDK", Build.VERSION.SDK_INT.toString())
            KV("指纹", Build.FINGERPRINT, mono = true)
        }

        Panel(title = "资源") {
            val mem = NetState.systemMem()
            val st = NetState.storage()
            val memPct = if (mem.second > 0) (100.0 - mem.first * 100.0 / mem.second) else 0.0
            val stPct = if (st.second > 0) (100.0 - st.first * 100.0 / st.second) else 0.0
            ProgressRow("内存占用 ${Fmt.bytes(mem.second - mem.first)} / ${Fmt.bytes(mem.second)}", memPct.toFloat())
            ProgressRow("存储占用 ${Fmt.bytes(st.second - st.first)} / ${Fmt.bytes(st.second)}", stPct.toFloat(), AppColors.accent)
            KV("Java 堆上限", Fmt.bytes(Runtime.getRuntime().maxMemory()))
            KV("运行时长", NetState.uptimeText())
        }

        Panel(title = "网络接口", subtitle = "共 ${ifaces.size} 个在线接口") {
            if (ifaces.isEmpty()) EmptyHint("未发现带地址的接口") else {
                ifaces.forEach { i ->
                    KV(i.name, "${i.ipv4.joinToString(", ")} ${if (i.ipv6.isNotEmpty()) "| v6:" + i.ipv6.size + "个" else ""}")
                    if (i.mac.isNotBlank()) KV("   MAC", i.mac, mono = true)
                }
            }
        }

        Panel(title = "说明") {
            Text(
                "本机信息全部来自 Android 公开 API 与 /proc，不需要 root。接口地址在 VPN 场景下可能显示 VPN 虚拟口地址。",
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }

        ExportRow(
            ctx = ctx,
            baseName = "device_info",
            title = "本机信息",
            tables = {
                listOf(
                    Exporter.Table(
                        "设备信息",
                        listOf("项目", "值"),
                        RootShell.deviceInfo().map { listOf(it.key, it.value) } +
                            listOf(
                                listOf("CPU 核心", NetState.cpuCores().toString()),
                                listOf("内存可用", Fmt.bytes(NetState.systemMem().first)),
                                listOf("存储可用", Fmt.bytes(NetState.storage().first)),
                            )
                    )
                )
            }
        )
    }
}

// ===================================================================== 网络健康

private data class HealthItem(
    val name: String,
    val weight: Int,
    val score: Int,
    val detail: String,
)

@Composable
fun HealthScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val task = rememberLongTask()
    val logs = remember { mutableStateListOf<String>() }
    val items = remember { mutableStateListOf<HealthItem>() }
    var score by remember { mutableStateOf(0) }

    fun log(s: String) {
        logs.add("[" + Fmt.time() + "] " + s)
        if (logs.size > 200) logs.removeAt(0)
    }

    suspend fun runBody() {
        run {
            items.clear()
            logs.clear()
            score = 0
            val b = NetState.basics(ctx, IfaceStore.selectedName)
            log("开始综合检查，网络类型=${b.transport}")

            // 1 网卡状态 (10)
            val nicOk = b.connected && b.ip.isNotBlank()
            items.add(HealthItem("网卡状态", 10, if (nicOk) 10 else 0, if (nicOk) "已连接 ${b.ip}" else "无有效地址"))
            log("网卡状态: ${if (nicOk) "正常" else "异常"}")

            // 2 网关连通 (20)
            var gwScore = 0
            var gwDetail = "无默认网关"
            if (b.gateway.isNotBlank()) {
                val r = withContext(Dispatchers.IO) { Net.ping(b.gateway, count = 3, timeoutSec = 2) }
                gwScore = when {
                    r.recv == 3 -> 20
                    r.recv == 2 -> 16
                    r.recv == 1 -> 10
                    else -> 0
                }
                gwDetail = if (r.recv > 0) "${b.gateway} 平均 ${Fmt.ms(r.avg)}" else "${b.gateway} 不可达"
            }
            items.add(HealthItem("网关连通", 20, gwScore, gwDetail))
            log("网关: $gwDetail")

            // 3 DNS 解析 (30)
            val dns = withContext(Dispatchers.IO) { Net.dnsTime("www.baidu.com") }
            val dnsScore = when {
                !dns.ok -> 0
                dns.costMs < 100 -> 30
                dns.costMs < 300 -> 26
                dns.costMs < 800 -> 20
                dns.costMs < 2000 -> 12
                else -> 6
            }
            items.add(HealthItem("DNS 解析", 30, dnsScore, if (dns.ok) "${dns.costMs} ms · ${dns.addrs.firstOrNull()}" else "解析失败"))
            log("DNS: ${if (dns.ok) "${dns.costMs}ms" else "失败"}")

            // 4 外网连接 (20)
            val t = withContext(Dispatchers.IO) { Net.tcpConnect("223.5.5.5", 443, 3000) }
            val wanScore = when {
                t < 0 -> 0
                t < 100 -> 20
                t < 300 -> 16
                t < 1000 -> 10
                else -> 6
            }
            items.add(HealthItem("外网连接", 20, wanScore, if (t >= 0) "TCP 握手 ${Fmt.ms(t)}" else "443 不可达"))
            log("外网: ${if (t >= 0) Fmt.ms(t) else "不可达"}")

            // 5 网络速度 (10)：默认国内节点（中科大），不再写死 Cloudflare
            val bps = withContext(Dispatchers.IO) {
                Speed.download(
                    Speed.DEFAULT_DOMESTIC.urls(3).first(),
                    maxBytes = 3L * 1024 * 1024,
                    durationMs = 6000,
                    range = Speed.DEFAULT_DOMESTIC.useRange
                )
            }
            val speedScore = when {
                bps <= 0 -> 0
                bps > 2_000_000 -> 10
                bps > 800_000 -> 8
                bps > 200_000 -> 6
                bps > 50_000 -> 3
                else -> 1
            }
            items.add(HealthItem("网络速度", 10, speedScore, if (bps > 0) Fmt.mbps(bps) else "测速失败"))
            log("测速: ${if (bps > 0) Fmt.mbps(bps) else "失败"}")

            // 6 链路质量 (5)
            val q = withContext(Dispatchers.IO) { Net.ping("223.5.5.5", count = 4, timeoutSec = 2) }
            val jitter = q.jitterMs
            val qScore = when {
                q.recv == 0 -> 0
                q.lossPct > 10 -> 1
                jitter > 60 -> 2
                jitter > 20 -> 3
                else -> 5
            }
            items.add(HealthItem("链路质量", 5, qScore, "丢包 ${Fmt.pct(q.lossPct)} · 抖动 ${Fmt.ms(jitter)}"))
            log("链路: 丢包 ${Fmt.pct(q.lossPct)} 抖动 ${Fmt.ms(jitter)}")

            score = items.sumOf { it.score }
            log("检查完成，综合评分 $score/100")
        }
    }

    ToolScreen(
        title = "网络健康",
        desc = "网卡 / 网关 / DNS / 外网 / 速度 / 链路 六项加权体检",
        actions = {
            Btn(
                task.label("开始检测", "停止检测"),
                onClick = { task.toggle { runBody() } },
                primary = !task.running,
                enabled = task.enabledForToggle()
            )
        }
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Gauge(if (items.isEmpty()) 0f else score.toFloat(), "综合评分", size = 120)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        items.isEmpty() -> "待命，点击开始检测"
                        score >= 85 -> "网络健康"
                        score >= 60 -> "存在可优化项"
                        else -> "网络异常，建议排障"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = when {
                        items.isEmpty() -> p.muted
                        score >= 85 -> AppColors.ok
                        score >= 60 -> AppColors.warn
                        else -> AppColors.err
                    }
                )
                Spacer(Modifier.height(6.dp))
                if (items.isNotEmpty()) {
                    Text(
                        "共 6 项 · 满分 100 · 权重按影响程度分配",
                        style = MaterialTheme.typography.labelSmall,
                        color = p.muted
                    )
                }
            }
        }

        Panel(title = "维度得分") {
            if (items.isEmpty()) {
                EmptyHint("开始后显示雷达图与柱状图", 120)
            } else {
                RadarChart(
                    labels = items.map { it.name },
                    values = items.map { if (it.weight > 0) it.score.toFloat() / it.weight else 0f },
                    size = 190
                )
                Spacer(Modifier.height(6.dp))
                BarChart(
                    items = items.map { it.name.take(2) to it.score.toFloat() },
                    height = 110,
                    maxValue = 30f
                )
            }
        }

        Panel(title = "检查项明细", subtitle = "得分 / 权重 · 详情") {
            if (items.isEmpty()) {
                EmptyHint("尚未检测", 100)
            } else {
                items.forEach { it ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(it.name, style = MaterialTheme.typography.bodySmall, color = p.text, modifier = Modifier.width(76.dp))
                        Text("${it.score}/${it.weight}", style = MaterialTheme.typography.bodySmall, color = if (it.score == it.weight) AppColors.ok else AppColors.warn, modifier = Modifier.width(52.dp))
                        Text(it.detail, style = MaterialTheme.typography.bodySmall, color = p.muted, modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        Panel(title = "流程日志") {
            LogPanel(logs.toList())
        }

        ExportRow(
            ctx = ctx,
            baseName = "health",
            title = "网络健康检查",
            tables = {
                listOf(
                    Exporter.Table(
                        "健康评分",
                        listOf("检查项", "得分", "权重", "详情"),
                        items.map { listOf(it.name, it.score.toString(), it.weight.toString(), it.detail) } +
                            listOf(listOf("综合评分", score.toString(), "100", ""))
                    )
                )
            },
        )
    }
}
