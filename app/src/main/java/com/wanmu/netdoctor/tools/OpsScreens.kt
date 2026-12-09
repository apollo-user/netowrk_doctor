package com.wanmu.netdoctor.tools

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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.wanmu.netdoctor.BuildConfig
import com.wanmu.netdoctor.Prefs
import com.wanmu.netdoctor.core.export.Exporter
import com.wanmu.netdoctor.core.net.Net
import com.wanmu.netdoctor.core.net.NetState
import com.wanmu.netdoctor.core.net.PortScan
import com.wanmu.netdoctor.core.shell.RootShell
import com.wanmu.netdoctor.core.util.Fmt
import com.wanmu.netdoctor.ui.AppColors
import com.wanmu.netdoctor.ui.Btn
import com.wanmu.netdoctor.ui.Chip
import com.wanmu.netdoctor.ui.EmptyHint
import com.wanmu.netdoctor.ui.ExportRow
import com.wanmu.netdoctor.ui.Field
import com.wanmu.netdoctor.ui.FrameMeter
import com.wanmu.netdoctor.ui.rememberLongTask
import com.wanmu.netdoctor.ui.KV
import com.wanmu.netdoctor.ui.IfaceStore
import com.wanmu.netdoctor.ui.LocalPalette
import com.wanmu.netdoctor.ui.LogPanel
import com.wanmu.netdoctor.ui.Panel
import com.wanmu.netdoctor.ui.ProgressRow
import com.wanmu.netdoctor.ui.TableView
import com.wanmu.netdoctor.ui.ToolCommon
import com.wanmu.netdoctor.ui.ToolScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

// ===================================================================== 一键排障

private data class Scenario(val title: String, val desc: String, val target: String)

private val scenarios = listOf(
    Scenario("上不了网", "本机 / 网关 / DNS / 外网 / 代理", ""),
    Scenario("网站打不开", "DNS / 端口 / HTTP 状态", "www.baidu.com"),
    Scenario("端口不通", "目标端口 / 对照端口 / 建议", ""),
    Scenario("网速慢", "延迟 / 丢包 / 下载吞吐", ""),
    Scenario("摄像头离线", "端口 80/554 / 网关对照 / Web 探测", ""),
    Scenario("WiFi 弱/掉线", "关联状态 / 信号 / DNS / 下载", ""),
)

@Composable
fun TroubleshootScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var target by remember { mutableStateOf("223.5.5.5") }
    var running by remember { mutableStateOf(false) }
    val result = remember { mutableStateListOf<Pair<String, String>>() } // 级别 to 文本
    val logs = remember { mutableStateListOf<String>() }

    fun add(level: String, text: String) {
        result.add(level to text)
    }

    fun run(index: Int) {
        if (running) return
        running = true
        result.clear(); logs.clear()
        scope.launch {
            try {
                val b = NetState.basics(ctx, IfaceStore.selectedName)
                logs.add("场景: ${scenarios[index].title}")
                add("info", "网卡: ${b.transport} / ${b.ip.ifBlank { "无地址" }}")
                when (index) {
                    0 -> {
                        val gw = withContext(Dispatchers.IO) { if (b.gateway.isBlank()) null else Net.ping(b.gateway, 2, 2) }
                        if (gw == null) add("err", "无默认网关 → 检查是否连上 WiFi/网线") else
                            add(if (gw.recv > 0) "ok" else "err", "网关 ${b.gateway} ${if (gw.recv > 0) "可达 ${Fmt.ms(gw.avg)}" else "不可达 → 检查路由器/网线"}")

                        val dns = withContext(Dispatchers.IO) { Net.dnsTime("www.baidu.com") }
                        add(if (dns.ok) "ok" else "err", "DNS ${if (dns.ok) "解析 ${dns.costMs}ms" else "解析失败 → 换 DNS 或检查上游"}")

                        val wan = withContext(Dispatchers.IO) { Net.tcpConnect("223.5.5.5", 443, 3000) }
                        add(if (wan >= 0) "ok" else "err", "外网 ${if (wan >= 0) "可达 ${Fmt.ms(wan)}" else "不可达 → 可能是运营商/路由/NAT 问题"}")
                    }
                    1 -> {
                        val host = target.ifBlank { "www.baidu.com" }
                        val dns = withContext(Dispatchers.IO) { Net.dnsTime(host) }
                        add(if (dns.ok) "ok" else "err", "DNS: " + if (dns.ok) "${dns.costMs}ms → ${dns.addrs.firstOrNull()}" else "解析失败")
                        val t443 = withContext(Dispatchers.IO) { Net.tcpConnect(host, 443, 4000) }
                        val t80 = withContext(Dispatchers.IO) { Net.tcpConnect(host, 80, 4000) }
                        add(if (t443 >= 0) "ok" else "err", "443: " + if (t443 >= 0) Fmt.ms(t443) else "不通")
                        add(if (t80 >= 0) "ok" else "warn", "80: " + if (t80 >= 0) Fmt.ms(t80) else "不通")
                        if (t443 < 0 && t80 < 0 && dns.ok) add("warn", "DNS 正常但端口全不通 → 检查防火墙/代理/上游封禁")
                    }
                    2 -> {
                        val parts = target.split(":")
                        val host = parts.getOrNull(0) ?: target
                        val port = parts.getOrNull(1)?.toIntOrNull() ?: 80
                        val t = withContext(Dispatchers.IO) { Net.tcpConnect(host, port, 3000) }
                        add(if (t >= 0) "ok" else "err", "$host:$port " + if (t >= 0) "开放 ${Fmt.ms(t)}" else "不通")
                        val ctrl = withContext(Dispatchers.IO) { Net.tcpConnect(host, 443, 3000) }
                        add(if (ctrl >= 0) "info" else "warn", "对照端口 443: " + if (ctrl >= 0) "通（说明主机存活，可能是端口未监听/被拦）" else "也不通（可能主机离线/网段不通）")
                    }
                    3 -> {
                        val q = withContext(Dispatchers.IO) { Net.ping(target, 10, 2) }
                        add(if (q.lossPct < 5) "ok" else "warn", "丢包 ${Fmt.pct(q.lossPct)} · 平均 ${Fmt.ms(q.avg)} · 抖动 ${Fmt.ms(q.jitterMs)}")
                        val sp = withContext(Dispatchers.IO) { com.wanmu.netdoctor.core.net.Speed.download(com.wanmu.netdoctor.core.net.Speed.CF_DOWN + 3000000, 5L * 1024 * 1024, 8000) }
                        add(if (sp > 0) "info" else "warn", "下载吞吐约 " + (if (sp > 0) Fmt.mbps(sp) else "测量失败"))
                    }
                    4 -> {
                        val host = target
                        val p80 = withContext(Dispatchers.IO) { Net.tcpConnect(host, 80, 2500) }
                        val p554 = withContext(Dispatchers.IO) { Net.tcpConnect(host, 554, 2500) }
                        add(if (p80 >= 0 || p554 >= 0) "ok" else "err", "80: " + (if (p80 >= 0) "通" else "不通") + " · 554: " + (if (p554 >= 0) "通" else "不通"))
                        if (p80 >= 0) {
                            add("info", "RTSP 端口可达；可用「摄像头扫描」做厂商指纹与已知凭据预览")
                        } else if (p554 < 0) {
                            add("warn", "两个端口都不通 → 检查供电、网线、IP 是否被改、是否跨 VLAN")
                        }
                    }
                    else -> {
                        val link = com.wanmu.netdoctor.core.net.Wifi.link(ctx)
                        if (!link.connected) add("err", "未关联 WiFi") else {
                            add(if (link.rssi > -70) "ok" else "warn", "SSID ${link.ssid} · ${link.rssi}dBm · 信道 ${link.channel}")
                            add("info", "协商速率 ${link.linkSpeedMbps} Mbps")
                        }
                        val dns = withContext(Dispatchers.IO) { Net.dnsTime("www.baidu.com") }
                        add(if (dns.ok) "ok" else "warn", "DNS " + if (dns.ok) "${dns.costMs}ms" else "失败")
                    }
                }
                add("info", "排障只做只读探测，不修改任何网络配置")
            } catch (e: Throwable) {
                add("err", "异常: " + (e.message ?: e.javaClass.simpleName))
            } finally {
                running = false
            }
        }
    }

    ToolScreen(title = "一键排障", desc = "场景化只读探测 → 最可能原因 + 处置动作", actions = {
        Btn("导出报告", onClick = {
            val tables = listOf(
                Exporter.Table(
                    "排障结果",
                    listOf("级别", "结论"),
                    result.map { listOf(it.first, it.second) }
                )
            )
            ToolCommon.share(ctx, Exporter.writeHtml(ctx, "troubleshoot", "一键排障报告", tables))
        })
    }) {
        Panel(title = "选择场景") {
            Column {
                scenarios.forEachIndexed { i, s ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .background(LocalPalette.current.panelAlt, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(s.title, style = MaterialTheme.typography.bodyMedium, color = p.text)
                            Text(s.desc, style = MaterialTheme.typography.labelSmall, color = p.muted)
                        }
                        Btn("开始排查", onClick = { run(i) }, enabled = !running, primary = true)
                    }
                }
            }
        }

        Panel(title = "目标（端口/摄像头场景用）") {
            Field("目标", target, { target = it }, placeholder = "IP 或 IP:端口")
        }

        Panel(title = "结论") {
            if (result.isEmpty()) EmptyHint("选择一个场景开始") else
                result.forEach { (level, text) ->
                    Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(vertical = 2.dp)) {
                        Chip(
                            when (level) {
                                "ok" -> "正常"; "warn" -> "注意"; "err" -> "异常"; else -> "信息"
                            },
                            when (level) {
                                "ok" -> AppColors.ok; "warn" -> AppColors.warn; "err" -> AppColors.err; else -> AppColors.primary
                            },
                            filled = true
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(text, style = MaterialTheme.typography.bodySmall, color = p.text)
                    }
                }
        }

        Panel(title = "日志") { LogPanel(logs.toList()) }
    }
}

// ===================================================================== 巡检任务

private data class PatrolRow(
    val target: String,
    val icmp: String,
    val tcp: String,
    val http: String,
    val ok: Boolean,
)

@Composable
fun PatrolScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var targetsText by remember(IfaceStore.selectedName) {
        val gw = IfaceStore.gateway
        val dns = IfaceStore.dns
        val list = listOfNotNull(gw.takeIf { it.isNotBlank() }, dns.takeIf { it.isNotBlank() })
        mutableStateOf(if (list.isEmpty()) "" else list.joinToString("\n"))
    }
    var ports by remember { mutableStateOf("80,443,22") }
    var timeoutMs by remember { mutableStateOf("1500") }
    var concurrency by remember { mutableStateOf("6") }
    val task = rememberLongTask()
    val rows = remember { mutableStateListOf<PatrolRow>() }
    val logs = remember { mutableStateListOf<String>() }
    var lastRun by remember { mutableStateOf(Prefs.str(ctx, "patrol_last", "")) }

    fun run() {
        rows.clear(); logs.clear()
        val targets = targetsText.split("\n", ",", " ").map { it.trim() }.filter { it.isNotBlank() }.take(500)
        val portList = ports.split(",", " ").mapNotNull { it.trim().toIntOrNull() }
        val to = timeoutMs.toIntOrNull() ?: 1500
        task.start {
            try {
                logs.add("开始巡检 ${targets.size} 个目标，端口 $portList")
                for ((idx, t) in targets.withIndex()) {
                    val icmp = withContext(Dispatchers.IO) { Net.ping(t, 2, 2) }
                    val tcpOk = mutableListOf<Int>()
                    for (pt in portList) {
                        if (withContext(Dispatchers.IO) { Net.tcpConnect(t, pt, to) } >= 0) tcpOk.add(pt)
                    }
                    val httpCode = withContext(Dispatchers.IO) {
                        try {
                            val client = okhttp3.OkHttpClient.Builder()
                                .connectTimeout(to.toLong(), TimeUnit.MILLISECONDS)
                                .readTimeout(to.toLong(), TimeUnit.MILLISECONDS)
                                .build()
                            client.newCall(okhttp3.Request.Builder().url("http://$t/").build()).execute().use { it.code }
                        } catch (_: Throwable) {
                            -1
                        }
                    }
                    val row = PatrolRow(
                        target = t,
                        icmp = if (icmp.recv > 0) Fmt.ms(icmp.avg) else "不可达",
                        tcp = if (tcpOk.isEmpty()) "-" else tcpOk.joinToString(","),
                        http = if (httpCode > 0) httpCode.toString() else "-",
                        ok = icmp.recv > 0 || tcpOk.isNotEmpty() || httpCode > 0
                    )
                    rows.add(row)
                    logs.add("[${idx + 1}/${targets.size}] $t → icmp=${row.icmp} tcp=${row.tcp} http=${row.http}")
                }
                // 保存本次结果用于对比
                val arr = JSONArray()
                rows.forEach {
                    arr.put(JSONObject().apply {
                        put("t", it.target); put("ok", it.ok); put("icmp", it.icmp); put("tcp", it.tcp); put("http", it.http)
                    })
                }
                Prefs.put(ctx, "patrol_last", arr.toString())
                lastRun = arr.toString()
                logs.add("巡检完成：${rows.count { it.ok }}/${rows.size} 正常")
            } catch (e: Throwable) {
                logs.add("异常: " + (e.message ?: ""))
            }
        }
    }

    val prev: Map<String, Boolean> = remember(lastRun) {
        try {
            val arr = JSONArray(lastRun)
            (0 until arr.length()).associate {
                val o = arr.getJSONObject(it)
                o.optString("t") to o.optBoolean("ok")
            }
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    ToolScreen(
        title = "巡检任务",
        desc = "批量 ICMP/TCP/HTTP 巡检 · 与上次结果对比",
        actions = {
            Btn(
                task.label("开始巡检", "停止巡检"),
                onClick = { if (task.running) task.cancel() else run() },
                primary = !task.running,
                enabled = task.enabledForToggle()
            )
        }
    ) {
        Panel(title = "巡检配置") {
            Field("巡检目标（每行一个，最多 500）", targetsText, { targetsText = it }, singleLine = false)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(2f)) { Field("TCP 端口（逗号分隔）", ports, { ports = it }) }
                Box(Modifier.weight(1f)) { Field("超时(ms)", timeoutMs, { timeoutMs = it }, number = true) }
                Box(Modifier.weight(1f)) { Field("并发", concurrency, { concurrency = it }, number = true) }
            }
        }

        Panel(title = "结果", subtitle = "绿=正常 / 红=异常 / 灰=上次无记录") {
            if (rows.isEmpty()) EmptyHint("配置目标后开始巡检") else
                TableView(
                    headers = listOf("目标", "ICMP", "TCP", "HTTP", "变化"),
                    rows = rows.map {
                        val before = prev[it.target]
                        val change = when {
                            before == null -> "首次"
                            before == it.ok -> "无变化"
                            it.ok -> "恢复"
                            else -> "新增异常"
                        }
                        listOf(it.target, it.icmp, it.tcp, it.http, change)
                    },
                    weights = listOf(1.3f, 1f, 1f, 0.7f, 1f),
                    maxHeight = 300
                )
        }

        Panel(title = "日志") { LogPanel(logs.toList(), maxHeight = 140) }

        ExportRow(
            ctx = ctx,
            baseName = "patrol",
            title = "巡检报告",
            tables = {
                listOf(
                    Exporter.Table(
                        "巡检结果",
                        listOf("目标", "ICMP", "TCP", "HTTP", "正常"),
                        rows.map { listOf(it.target, it.icmp, it.tcp, it.http, if (it.ok) "是" else "否") }
                    )
                )
            }
        )
    }
}

// ===================================================================== 告警中心

@Composable
fun AlertCenterScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var alerts by remember { mutableStateOf(loadAlerts(ctx)) }

    fun refresh() {
        alerts = loadAlerts(ctx)
    }

    ToolScreen(
        title = "告警中心",
        desc = "历史告警聚合 · 确认与导出（本机存储）",
        actions = {
            Btn("刷新", onClick = { refresh() })
        }
    ) {
        Panel(title = "告警列表", subtitle = "共 ${alerts.size} 条") {
            if (alerts.isEmpty()) EmptyHint("暂无告警。巡检/链路监控产生异常时会写入这里。", 120)
            else TableView(
                headers = listOf("时间", "来源", "内容"),
                rows = alerts.map { listOf(it.t, it.src, it.msg) },
                weights = listOf(1.2f, 0.8f, 3f),
                maxHeight = 320
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn("全部清除", onClick = {
                Prefs.put(ctx, "alerts", "[]")
                refresh()
                ToolCommon.toast(ctx, "已清除")
            })
            Btn("写入一条测试告警", onClick = {
                addAlert(ctx, "测试", "这是一条测试告警")
                refresh()
            })
        }

        Panel(title = "说明") {
            Text(
                "告警在本地 JSON 中保存，最多保留 200 条。清除后不可恢复。",
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }

        ExportRow(
            ctx = ctx,
            baseName = "alerts",
            title = "告警中心",
            tables = { listOf(Exporter.Table("告警", listOf("时间", "来源", "内容"), alerts.map { listOf(it.t, it.src, it.msg) })) }
        )
    }
}

private data class Alert(val t: String, val src: String, val msg: String)

private fun loadAlerts(ctx: android.content.Context): List<Alert> {
    return try {
        val arr = JSONArray(Prefs.str(ctx, "alerts", "[]"))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Alert(o.optString("t"), o.optString("src"), o.optString("msg"))
        }.reversed()
    } catch (_: Throwable) {
        emptyList()
    }
}

fun addAlert(ctx: android.content.Context, src: String, msg: String) {
    try {
        val arr = JSONArray(Prefs.str(ctx, "alerts", "[]"))
        arr.put(JSONObject().apply {
            put("t", Fmt.dateTime()); put("src", src); put("msg", msg)
        })
        val trimmed = if (arr.length() > 200) {
            val n = JSONArray()
            for (i in arr.length() - 200 until arr.length()) n.put(arr.get(i))
            n
        } else arr
        Prefs.put(ctx, "alerts", trimmed.toString())
    } catch (_: Throwable) {
    }
}

// ===================================================================== 报告工单

@Composable
fun ReportScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    var title by remember { mutableStateOf("网络巡检报告") }
    var operator by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var generating by remember { mutableStateOf(false) }

    ToolScreen(title = "报告工单", desc = "汇总本机状态 / 巡检结果 / 告警，导出 HTML/CSV/JSON") {
        Panel(title = "报告信息") {
            Field("标题", title, { title = it })
            Spacer(Modifier.height(6.dp))
            Field("执行人", operator, { operator = it })
            Spacer(Modifier.height(6.dp))
            Field("备注", note, { note = it }, singleLine = false)
        }

        Panel(title = "报告内容") {
            KV("设备信息", "包含（型号/系统/内存/存储）")
            KV("网络状态", "包含（接口/网关/DNS/公网）")
            KV("巡检结果", "包含（上一次巡检）")
            KV("告警", "包含（最近 200 条）")
            KV("导出格式", "HTML / CSV / JSON")
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn(if (generating) "生成中…" else "生成并分享", primary = true, enabled = !generating, onClick = {
                generating = true
                scope.launch {
                    try {
                        val b = withContext(Dispatchers.IO) { NetState.basics(ctx, IfaceStore.selectedName) }
                        val info = withContext(Dispatchers.IO) { RootShell.deviceInfo() }
                        val tables = buildList {
                            add(Exporter.Table("设备信息", listOf("项目", "值"), info.map { listOf(it.key, it.value) }))
                            add(
                                Exporter.Table(
                                    "网络状态",
                                    listOf("项目", "值"),
                                    listOf(
                                        listOf("连接方式", b.transport),
                                        listOf("本机 IP", b.ip),
                                        listOf("网关", b.gateway),
                                        listOf("DNS", b.dns.joinToString(", ")),
                                        listOf("WiFi", if (b.wifi.connected) b.wifi.ssid + " " + b.wifi.rssi + "dBm" else "未连接"),
                                    )
                                )
                            )
                            add(Exporter.Table("告警", listOf("时间", "来源", "内容"), loadAlerts(ctx).map { listOf(it.t, it.src, it.msg) }))
                            if (note.isNotBlank()) add(Exporter.Table("备注", listOf("内容"), listOf(listOf(note))))
                        }
                        val meta = linkedMapOf<String, String>()
                        meta["标题"] = title
                        if (operator.isNotBlank()) meta["执行人"] = operator
                        meta["时间"] = Fmt.dateTime()
                        ToolCommon.share(ctx, Exporter.writeHtml(ctx, "report", title, tables, meta))
                    } catch (e: Throwable) {
                        ToolCommon.toast(ctx, "生成失败: " + (e.message ?: ""))
                    } finally {
                        generating = false
                    }
                }
            })
        }

        Panel(title = "说明") {
            Text(
                "报告在设备本地生成，通过系统分享面板发送（微信/邮件/网盘）。不含任何自动上传。",
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }
    }
}

// ===================================================================== 系统设置

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    var cacheSize by remember { mutableStateOf(dirSize(File(ctx.cacheDir, "exports"))) }
    var msg by remember { mutableStateOf("") }
    var measuring by remember { mutableStateOf(false) }
    var fpsInfo by remember { mutableStateOf("") }

    fun refresh() {
        cacheSize = dirSize(File(ctx.cacheDir, "exports"))
    }

    ToolScreen(title = "系统设置", desc = "缓存清理 · 数据重置 · 运行信息") {
        Panel(title = "存储") {
            KV("导出目录", File(ctx.cacheDir, "exports").absolutePath, mono = true)
            KV("导出占用", Fmt.bytes(cacheSize))
            KV("配置项", "SharedPreferences: netdoctor")
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("清理导出缓存", onClick = {
                    File(ctx.cacheDir, "exports").deleteRecursively()
                    refresh()
                    msg = "已清理"
                })
                Btn("重置全部设置", onClick = {
                    ctx.getSharedPreferences("netdoctor", android.content.Context.MODE_PRIVATE).edit().clear().apply()
                    msg = "已重置"
                })
            }
            if (msg.isNotBlank()) Text(msg, style = MaterialTheme.typography.labelSmall, color = AppColors.ok)
        }

        Panel(title = "运行信息") {
            KV("应用版本", BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")")
            KV("包名", BuildConfig.APPLICATION_ID)
            KV("构建类型", BuildConfig.BUILD_TYPE)
            KV("模块总数", ToolCatalog.all.size.toString())
            KV("批次 A/B/C", "${ToolCatalog.countA} / ${ToolCatalog.countB} / ${ToolCatalog.countC}")
        }

        Panel(title = "显示与性能", subtitle = "用来判断卡顿是「没高刷」还是「单帧太重」") {
            val dm = remember { displayInfo(ctx) }
            KV("屏幕刷新率", if (dm.second > 0f) String.format("%.1f Hz", dm.second) else "未知")
            KV("屏幕分辨率", dm.first)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn(if (measuring) "测量中…" else "测 2 秒帧率", primary = true, enabled = !measuring, onClick = {
                    measuring = true
                    fpsInfo = "测量中，请保持在当前页面上下滑动…"
                    FrameMeter.measure(2000) { avg, min, frames ->
                        measuring = false
                        fpsInfo = String.format("平均 %.1f fps · 最低 %.1f fps · 采样 %d 帧", avg, min, frames)
                    }
                })
            }
            if (fpsInfo.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(fpsInfo, style = MaterialTheme.typography.bodySmall, color = AppColors.accent)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "判读：屏幕 120Hz 但平均只有 ~60fps → 高刷没生效（v1.0.2 已主动申请最高显示模式）；" +
                    "平均 ~120fps 但「最低」很低 → 存在掉帧尖峰，属于单帧渲染过重。",
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }

        Panel(title = "崩溃日志", subtitle = "release 包也能取到堆栈") {
            val crashes = remember { crashFiles(ctx) }
            if (crashes.isEmpty()) {
                Text("无崩溃记录", style = MaterialTheme.typography.bodySmall, color = p.muted)
            } else {
                KV("最近一次", crashes.first().name, mono = true)
                KV("共", "${crashes.size} 条")
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Btn("分享最近一次", primary = true, onClick = { ToolCommon.share(ctx, crashes.first()) })
                    Btn("全部删除", onClick = {
                        crashes.forEach { it.delete() }
                        msg = "崩溃日志已清空"
                    })
                }
            }
        }

        Panel(title = "性能建议") {
            Text(
                "抓包、扫描、并发测试类功能会显著耗电，建议插电并避免长时间后台运行；Android 12+ 后台受限，切走会暂停前台服务。",
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }
    }
}

private fun dirSize(dir: File): Long {
    if (!dir.exists()) return 0
    return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}

/** 最近 3 条崩溃日志（由 NetDoctorApp 的全局 handler 落盘）。 */
private fun crashFiles(ctx: android.content.Context): List<File> {
    val dir = File(ctx.cacheDir, "crash")
    if (!dir.exists()) return emptyList()
    return dir.listFiles { f -> f.isFile && f.extension == "txt" }
        ?.sortedByDescending { it.lastModified() }
        ?.take(3) ?: emptyList()
}

@Suppress("DEPRECATION")
private fun displayInfo(ctx: android.content.Context): Pair<String, Float> = try {    val dm = ctx.resources.displayMetrics
    val wm = ctx.getSystemService(android.content.Context.WINDOW_SERVICE) as android.view.WindowManager
    val rate = wm.defaultDisplay.refreshRate
    val txt = "${dm.widthPixels} x ${dm.heightPixels}  (dp ${(dm.widthPixels / dm.density).toInt()} x ${(dm.heightPixels / dm.density).toInt()})"
    txt to rate
} catch (_: Throwable) {
    "未知" to 0f
}

// ===================================================================== 关于和支持

@Composable
fun AboutScreen() {
    val p = LocalPalette.current
    ToolScreen(title = "关于和支持", desc = "版本 · 权限说明 · 合规声明") {
        Panel(title = "网络测试工具箱") {
            KV("版本", BuildConfig.VERSION_NAME)
            KV("构建", BuildConfig.VERSION_CODE.toString())
            KV("对标", "桌面版 网络测试工具箱 V9.2")
            KV("模块", "${ToolCatalog.all.size} 个（A${ToolCatalog.countA} / B${ToolCatalog.countB} / C${ToolCatalog.countC}）")
        }

        Panel(title = "权限用途") {
            listOf(
                "INTERNET / ACCESS_NETWORK_STATE：所有探测与测速的基础",
                "ACCESS_FINE_LOCATION / NEARBY_WIFI_DEVICES：Android 限制，扫描 WiFi 列表必须",
                "FOREGROUND_SERVICE：长时间抓包/监控/服务端需要前台服务",
                "QUERY_ALL_PACKAGES：把连接映射到应用名",
                "POST_NOTIFICATIONS：前台服务与告警通知",
            ).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = p.text) }
        }

        Panel(title = "合规声明") {
            Text(
                "• 摄像头模块只做厂商指纹识别与你自查凭据下的 RTSP 预览，不含批量改密/固件升级/授权爆破。\n" +
                    "• 配置生成器只生成 CLI 文本，不连接设备、不下发。\n" +
                    "• 抓包/防火墙/日志能力需 root，请只在你自己拥有或已获授权的设备上使用。\n" +
                    "• 数据只存本机，除你主动配置的 API 外不产生任何外发流量。",
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }

        Panel(title = "已知限制") {
            Text(
                "• Android 无 Npcap，抓包依赖 tcpdump 或 VpnService；无 root 时只能抓自身流量。\n" +
                    "• 内网测速为内置 TCP 打流，与标准 iPerf3 不互通。\n" +
                    "• 远程桌面为参数管理 + 唤起外部 RDP 客户端，未内置 RDP 协议栈。\n" +
                    "• PDF 导出请使用 HTML 报表的「打印为 PDF」。",
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }
    }
}
