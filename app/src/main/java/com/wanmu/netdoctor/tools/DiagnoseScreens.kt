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
import com.wanmu.netdoctor.core.export.Exporter
import com.wanmu.netdoctor.core.net.Arp
import com.wanmu.netdoctor.core.net.Cidr
import com.wanmu.netdoctor.core.net.Net
import com.wanmu.netdoctor.core.net.NetState
import com.wanmu.netdoctor.core.net.Oui
import com.wanmu.netdoctor.core.net.PortScan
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
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ===================================================================== Ping

@Composable
fun PingScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()

    var target by remember { mutableStateOf("223.5.5.5") }
    var count by remember { mutableStateOf("10") }
    var size by remember { mutableStateOf("32") }
    var timeout by remember { mutableStateOf("3") }
    var mode by remember { mutableStateOf(0) }
    var tcpPort by remember { mutableStateOf("443") }
    var useTcp by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }

    val samples = remember { mutableStateListOf<Net.PingSample>() }
    val rttSeries = remember { mutableStateListOf<Float>() }
    var stat by remember { mutableStateOf<Net.PingStat?>(null) }
    val logs = remember { mutableStateListOf<String>() }
    var quick by remember { mutableStateOf("") }

    fun reset() {
        samples.clear(); rttSeries.clear(); stat = null; logs.clear()
    }

    fun start() {
        if (target.isBlank()) return
        reset()
        running = true
        job = scope.launch {
            try {
                when (mode) {
                    0, 1 -> {
                        val c = if (mode == 0) (count.toIntOrNull() ?: 10) else 100000
                        if (useTcp) {
                            val port = tcpPort.toIntOrNull() ?: 443
                            for (i in 1..c) {
                                val r = withContext(Dispatchers.IO) { Net.tcpConnect(target, port, (timeout.toIntOrNull() ?: 3) * 1000) }
                                val s = Net.PingSample(i, r, null, r >= 0)
                                samples.add(s)
                                if (r >= 0) rttSeries.add(r.toFloat())
                                logs.add("seq=$i ${if (r >= 0) "tcp ${Fmt.ms(r)}" else "超时"}")
                                delay(500)
                            }
                            stat = Net.PingStat(target, c, samples.count { it.ok }, 0.0, 0.0, 0.0, 0.0, 0.0, samples.toList())
                        } else {
                            val r = Net.ping(
                                host = target,
                                count = c,
                                size = size.toIntOrNull() ?: 32,
                                timeoutSec = timeout.toIntOrNull() ?: 3,
                                onSample = { s ->
                                    samples.add(s)
                                    if (s.ok) rttSeries.add(s.rttMs.toFloat())
                                    logs.add("seq=${s.seq} ${if (s.ok) Fmt.ms(s.rttMs) else "超时/不可达"}")
                                }
                            )
                            stat = r
                        }
                    }
                    2 -> {
                        val hosts = target.split(",", " ", "\n").map { it.trim() }.filter { it.isNotBlank() }
                        hosts.forEach { h ->
                            val r = Net.ping(h, count = 2, timeoutSec = 2)
                            logs.add("$h → ${if (r.recv > 0) Fmt.ms(r.avg) else "不可达"} 丢包 ${Fmt.pct(r.lossPct)}")
                            samples.add(Net.PingSample(samples.size + 1, r.avg, null, r.recv > 0))
                        }
                    }
                    else -> {
                        val hosts = Net.expandCidr(target)
                        logs.add("网段扫描 ${hosts.size} 个地址…")
                        hosts.chunked(32).forEach { chunk ->
                            chunk.map { h ->
                                scope.launch(Dispatchers.IO) {
                                    val r = Net.ping(h, count = 1, timeoutSec = 1)
                                    if (r.recv > 0) {
                                        logs.add("$h 存活 ${Fmt.ms(r.avg)}")
                                    }
                                }
                            }.forEach { it.join() }
                        }
                    }
                }
            } catch (e: Throwable) {
                logs.add("中断/异常: " + (e.message ?: e.javaClass.simpleName))
            } finally {
                running = false
            }
        }
    }

    ToolScreen(
        title = "Ping 测试",
        desc = "连通性与时延实时探测 · 丢包 / 抖动统计 · RTT 曲线",
        actions = {
            Btn(if (running) "停止" else "开始 Ping", onClick = {
                if (running) { job?.cancel(); running = false } else start()
            }, primary = true)
        }
    ) {
        Panel(title = "探测配置") {
            Segmented(listOf("单个", "持续", "批量", "网段"), mode) { mode = it }
            Spacer(Modifier.height(8.dp))
            Field(
                label = if (mode >= 2) "目标（逗号分隔）" else "目标",
                value = target,
                onChange = { target = it },
                placeholder = "IP 或域名"
            )
            Spacer(Modifier.height(6.dp))
            if (mode == 0 || mode == 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        Field("次数", count, { count = it }, number = true)
                    }
                    Box(Modifier.weight(1f)) {
                        Field("包大小", size, { size = it }, number = true)
                    }
                    Box(Modifier.weight(1f)) {
                        Field("超时(s)", timeout, { timeout = it }, number = true)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Chip(if (useTcp) "TCP Ping 开" else "ICMP Ping", if (useTcp) AppColors.accent else AppColors.primary, true)
                    Spacer(Modifier.width(8.dp))
                    Btn(if (useTcp) "切回 ICMP" else "改用 TCP", onClick = { useTcp = !useTcp })
                    if (useTcp) {
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.width(110.dp)) { Field("端口", tcpPort, { tcpPort = it }, number = true) }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("223.5.5.5" to "阿里 DNS", "8.8.8.8" to "Google", "网关" to "本机网关").forEach { (v, label) ->
                    Btn(label, onClick = {
                        target = if (label == "本机网关") NetState.basics(ctx, IfaceStore.selectedName).gateway.ifBlank { "192.168.1.1" } else v
                    })
                }
            }
        }

        stat?.let { s ->
            StatRow(
                listOf(
                    Triple("发送", s.sent.toString(), null),
                    Triple("接收", s.recv.toString(), null),
                    Triple("丢包", Fmt.pct(s.lossPct), null),
                    Triple("平均", Fmt.ms(s.avg), null),
                    Triple("抖动", Fmt.ms(s.jitterMs), null),
                )
            )
        }

        Panel(title = "时延曲线", subtitle = "逐包 RTT，虚线为平均值") {
            if (rttSeries.size < 2) {
                EmptyHint("开始后实时绘制 RTT 曲线", 110)
            } else {
                LineChart(
                    series = listOf(Series("RTT", rttSeries.toList(), AppColors.accent)),
                    height = 120,
                    valueFormat = { it.toInt().toString() + "ms" }
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "最小 ${Fmt.ms(stat?.min ?: -1.0)} · 最大 ${Fmt.ms(stat?.max ?: -1.0)} · 平均 ${Fmt.ms(stat?.avg ?: -1.0)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = p.muted
                )
            }
        }

        Panel(title = "逐包结果", subtitle = "最近 ${minOf(samples.size, 60)} 条") {
            if (samples.isEmpty()) EmptyHint("暂无数据", 80) else {
                TableView(
                    headers = listOf("序号", "时延", "TTL", "结果"),
                    rows = samples.takeLast(60).map {
                        listOf(
                            it.seq.toString(),
                            if (it.ok) Fmt.ms(it.rttMs) else "-",
                            it.ttl?.toString() ?: "-",
                            if (it.ok) "成功" else (it.note.take(20).ifBlank { "超时" })
                        )
                    },
                    weights = listOf(0.8f, 1.2f, 0.8f, 2.2f),
                    maxHeight = 260
                )
            }
        }

        Panel(title = "原始输出") { LogPanel(logs.toList(), maxHeight = 160) }

        ExportRow(
            ctx = ctx,
            baseName = "ping",
            title = "Ping 测试结果 · $target",
            tables = {
                listOf(
                    Exporter.Table(
                        "逐包",
                        listOf("序号", "时延(ms)", "TTL", "结果"),
                        samples.map { listOf(it.seq.toString(), if (it.ok) it.rttMs.toString() else "-", it.ttl?.toString() ?: "-", if (it.ok) "成功" else "失败") }
                    ),
                    Exporter.Table(
                        "统计",
                        listOf("项目", "值"),
                        listOf(
                            listOf("目标", target),
                            listOf("发送", (stat?.sent ?: 0).toString()),
                            listOf("接收", (stat?.recv ?: 0).toString()),
                            listOf("丢包", Fmt.pct(stat?.lossPct ?: 0.0)),
                            listOf("最小", Fmt.ms(stat?.min ?: -1.0)),
                            listOf("平均", Fmt.ms(stat?.avg ?: -1.0)),
                            listOf("最大", Fmt.ms(stat?.max ?: -1.0)),
                            listOf("抖动", Fmt.ms(stat?.jitterMs ?: 0.0)),
                        )
                    )
                )
            }
        )
    }
}

// ===================================================================== 路由追踪

@Composable
fun TraceScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var target by remember { mutableStateOf("223.5.5.5") }
    var maxHop by remember { mutableStateOf("20") }
    var running by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    val hops = remember { mutableStateListOf<Net.Hop>() }
    val logs = remember { mutableStateListOf<String>() }

    ToolScreen(
        title = "路由追踪",
        desc = "逐跳时延 · IP 定位 · 快速模式（等价 tracert）",
        actions = {
            Btn(if (running) "停止" else "开始追踪", onClick = {
                if (running) { job?.cancel(); running = false } else {
                    hops.clear(); logs.clear(); running = true
                    job = scope.launch {
                        try {
                            Net.traceroute(target, maxHop.toIntOrNull() ?: 20) { h ->
                                hops.add(h)
                                logs.add("hop ${h.ttl}  ${h.addr}  ${if (h.rttMs >= 0) Fmt.ms(h.rttMs) else "*"}  ${h.note}")
                            }
                        } catch (e: Throwable) {
                            logs.add("异常: " + (e.message ?: ""))
                        } finally { running = false }
                    }
                }
            }, primary = true)
        }
    ) {
        Panel(title = "目标") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(2f)) { Field("目标地址/域名", target, { target = it }) }
                Box(Modifier.weight(1f)) { Field("最大跳数", maxHop, { maxHop = it }, number = true) }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("阿里 DNS", onClick = { target = "223.5.5.5" })
                Btn("百度", onClick = { target = "www.baidu.com" })
                Btn("Cloudflare", onClick = { target = "1.1.1.1" })
            }
        }

        StatRow(
            listOf(
                Triple("已发现跳数", hops.count { it.addr != "*" }.toString(), null),
                Triple("是否到达", if (hops.any { it.reached }) "是" else "否", null),
                Triple("最后跳", hops.lastOrNull()?.addr ?: "-", null),
            )
        )

        Panel(title = "跳列表", subtitle = "逐跳 RTT 与备注") {
            if (hops.isEmpty()) EmptyHint("等待探测…", 100) else {
                TableView(
                    headers = listOf("跳", "地址", "时延", "备注"),
                    rows = hops.map {
                        listOf(it.ttl.toString(), it.addr, if (it.rttMs >= 0) Fmt.ms(it.rttMs) else "*", it.note)
                    },
                    weights = listOf(0.6f, 2f, 1f, 1.4f),
                    maxHeight = 260
                )
            }
        }

        Panel(title = "路径时延曲线") {
            val pts = hops.filter { it.rttMs >= 0 }.map { it.rttMs.toFloat() }
            if (pts.size < 2) EmptyHint("开始后按跳绘制 RTT", 100) else
                LineChart(listOf(Series("逐跳 RTT", pts, AppColors.primary)), height = 120)
        }

        Panel(title = "实时日志") { LogPanel(logs.toList()) }

        ExportRow(
            ctx = ctx,
            baseName = "traceroute",
            title = "路由追踪 · $target",
            tables = {
                listOf(
                    Exporter.Table(
                        "路径",
                        listOf("跳", "地址", "时延(ms)", "备注"),
                        hops.map { listOf(it.ttl.toString(), it.addr, if (it.rttMs >= 0) it.rttMs.toString() else "-", it.note) }
                    )
                )
            }
        )
    }
}

// ===================================================================== 端口扫描

@Composable
fun PortScanScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var target by remember { mutableStateOf(NetState.basics(ctx, IfaceStore.selectedName).gateway.ifBlank { "127.0.0.1" }) }
    var preset by remember { mutableStateOf(0) }
    var from by remember { mutableStateOf("1") }
    var to by remember { mutableStateOf("1024") }
    var threads by remember { mutableStateOf("128") }
    var timeout by remember { mutableStateOf("800") }
    val task = rememberLongTask()
    var progress by remember { mutableStateOf("") }
    val found = remember { mutableStateListOf<PortScan.Result>() }
    val logs = remember { mutableStateListOf<String>() }

    fun start() {
        found.clear(); logs.clear()
        task.start {
            try {
                val ports = when (preset) {
                    0 -> PortScan.commonPorts()
                    1 -> PortScan.range(1, 1024)
                    else -> PortScan.range(from.toIntOrNull() ?: 1, to.toIntOrNull() ?: 1024)
                }
                progress = "扫描 ${ports.size} 个端口…"
                logs.add("目标 $target，端口 ${ports.size} 个，线程 ${threads}")
                val r = PortScan.scan(
                    host = target,
                    ports = ports,
                    concurrency = threads.toIntOrNull() ?: 128,
                    timeoutMs = timeout.toIntOrNull() ?: 800,
                    onFound = { f ->
                        found.add(f)
                        logs.add("开放 ${f.port} ${f.service} ${if (f.banner.isNotBlank()) "banner=" + f.banner.take(40) else ""}")
                    }
                )
                progress = "完成，开放 ${r.size} 个端口"
                logs.add(progress)
            } catch (e: Throwable) {
                logs.add("异常: " + (e.message ?: ""))
            }
        }
    }

    ToolScreen(
        title = "端口扫描",
        desc = "TCP 端口探测 · Banner 服务识别 · 风险分级",
        actions = {
            Btn(
                task.label("开始扫描", "停止扫描"),
                onClick = { if (task.running) task.cancel() else start() },
                primary = !task.running,
                enabled = task.enabledForToggle()
            )
        }
    ) {
        Panel(title = "扫描配置") {
            Field("目标", target, { target = it })
            Spacer(Modifier.height(6.dp))
            Segmented(listOf("常用端口", "1-1024", "自定义范围"), preset) { preset = it }
            if (preset == 2) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { Field("起始", from, { from = it }, number = true) }
                    Box(Modifier.weight(1f)) { Field("结束", to, { to = it }, number = true) }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { Field("线程", threads, { threads = it }, number = true) }
                Box(Modifier.weight(1f)) { Field("超时(ms)", timeout, { timeout = it }, number = true) }
            }
            if (progress.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(progress, style = MaterialTheme.typography.labelSmall, color = AppColors.accent)
            }
        }

        StatRow(
            listOf(
                Triple("开放端口", found.size.toString(), null),
                Triple("高风险", found.count { it.risk == "高风险" }.toString(), null),
                Triple("中风险", found.count { it.risk == "中风险" }.toString(), null),
            )
        )

        Panel(title = "服务卡片", subtitle = "点击查看 Banner 详情") {
            if (found.isEmpty()) EmptyHint("开始扫描后显示服务卡片") else {
                found.take(40).forEach { r ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Chip(r.port.toString(), AppColors.primary, true)
                        Spacer(Modifier.width(8.dp))
                        Text(r.service, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(90.dp))
                        Text(
                            if (r.banner.isNotBlank()) r.banner.take(30) else "无 banner",
                            style = MaterialTheme.typography.labelSmall,
                            color = LocalPalette.current.muted,
                            modifier = Modifier.weight(1f)
                        )
                        Chip(r.risk, when (r.risk) {
                            "高风险" -> AppColors.err
                            "中风险" -> AppColors.warn
                            else -> AppColors.ok
                        })
                    }
                }
            }
        }

        Panel(title = "实时日志") { LogPanel(logs.toList()) }

        ExportRow(
            ctx = ctx,
            baseName = "portscan",
            title = "端口扫描 · $target",
            tables = {
                listOf(
                    Exporter.Table(
                        "开放端口",
                        listOf("端口", "服务", "风险", "时延(ms)", "Banner"),
                        found.map { listOf(it.port.toString(), it.service, it.risk, it.latencyMs.toString(), it.banner) }
                    )
                )
            }
        )
    }
}

// ===================================================================== 主机发现

private data class Host(val ip: String, val mac: String, val vendor: String, val role: String, val rtt: Double)

@Composable
fun HostScanScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var cidr by remember(IfaceStore.selectedName) {
        val ip = NetState.basics(ctx, IfaceStore.selectedName).ip
        val base = if (ip.isNotBlank() && ip.contains('.')) ip.substringBeforeLast('.') + ".0/24" else "192.168.1.0/24"
        mutableStateOf(base)
    }
    var threads by remember { mutableStateOf("48") }
    val task = rememberLongTask()
    var progress by remember { mutableStateOf(0) }
    val hosts = remember { mutableStateListOf<Host>() }
    val logs = remember { mutableStateListOf<String>() }
    var wolMac by remember { mutableStateOf("") }

    fun start() {
        hosts.clear(); logs.clear(); progress = 0
        task.start {
            try {
                val list = Net.expandCidr(cidr)
                logs.add("网段 $cidr 共 ${list.size} 个地址")
                val gw = NetState.basics(ctx, IfaceStore.selectedName).gateway
                val arp = withContext(Dispatchers.IO) { Arp.primeAndRead(list, threads.toIntOrNull() ?: 48) }
                logs.add("ARP 表命中 ${arp.size} 条")
                arp.forEach { e ->
                    val role = when {
                        e.ip == gw -> "网关"
                        e.mac.startsWith("FF:FF:FF") -> "广播"
                        else -> "主机"
                    }
                    hosts.add(Host(e.ip, e.mac, Oui.vendor(e.mac), role, -1.0))
                }
                // 对 ARP 未覆盖的地址做一次快速 TCP 存活判定（先收集再回主线程，避免并发写状态）
                val known = arp.map { it.ip }.toSet()
                val candidates = list.filter { it !in known }
                val extra = kotlinx.coroutines.coroutineScope {
                    candidates.map { ip ->
                        async(Dispatchers.IO) {
                            val rtt = Net.tcpConnect(ip, 445, 400)
                            if (rtt >= 0) Host(ip, "", "未知厂商", "主机(TCP)", rtt) else null
                        }
                    }.awaitAll().filterNotNull()
                }
                hosts.addAll(extra)
                logs.add("完成，存活 ${hosts.size} 台")
            } catch (e: Throwable) {
                logs.add("异常: " + (e.message ?: ""))
            }
        }
    }

    ToolScreen(
        title = "主机发现",
        desc = "Ping / TCP / ARP 探测 · MAC 厂商识别 · WOL 唤醒",
        actions = {
            Btn(
                task.label("开始扫描", "停止扫描"),
                onClick = { if (task.running) task.cancel() else start() },
                primary = !task.running,
                enabled = task.enabledForToggle()
            )
        }
    ) {
        Panel(title = "扫描配置") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(2f)) { Field("网段", cidr, { cidr = it }) }
                Box(Modifier.weight(1f)) { Field("线程", threads, { threads = it }, number = true) }
            }
            if (task.running) {
                Spacer(Modifier.height(6.dp))
                Text("已探测 $progress 个地址", style = MaterialTheme.typography.labelSmall, color = AppColors.accent)
            }
        }

        StatRow(
            listOf(
                Triple("存活主机", hosts.size.toString(), null),
                Triple("网关", hosts.count { it.role == "网关" }.toString(), null),
                Triple("厂商已知", hosts.count { it.vendor != "未知厂商" }.toString(), null),
            )
        )

        Panel(title = "主机列表", subtitle = "存活主机 · 点击查看（MAC / 厂商 / 角色）") {
            if (hosts.isEmpty()) EmptyHint("开始扫描后显示主机卡片") else {
                TableView(
                    headers = listOf("IP", "MAC", "厂商", "角色"),
                    rows = hosts.sortedBy { it.ip }.map { listOf(it.ip, it.mac.ifBlank { "-" }, it.vendor, it.role) },
                    weights = listOf(1.2f, 1.5f, 1.2f, 0.9f),
                    maxHeight = 280
                )
            }
        }

        Panel(title = "WOL 局域网唤醒") {
            Field("目标 MAC", wolMac, { wolMac = it }, placeholder = "AA:BB:CC:DD:EE:FF")
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("发送魔术包", primary = true, onClick = {
                    val mac = wolMac.ifBlank { hosts.firstOrNull { it.mac.isNotBlank() }?.mac ?: "" }
                    val pkt = Arp.magicPacket(mac)
                    if (pkt == null) {
                        logs.add("MAC 格式错误：$mac")
                    } else {
                        scope.launch(Dispatchers.IO) {
                            try {
                                val addr = java.net.InetAddress.getByName("255.255.255.255")
                                val sock = java.net.DatagramSocket()
                                sock.broadcast = true
                                sock.send(java.net.DatagramPacket(pkt, pkt.size, addr, 9))
                                sock.close()
                                logs.add("已向 $mac 发送 WOL 魔术包（UDP 9 广播）")
                            } catch (e: Throwable) {
                                logs.add("发送失败: " + (e.message ?: ""))
                            }
                        }
                    }
                })
                Btn("清空", onClick = { hosts.clear(); logs.clear() })
            }
        }

        Panel(title = "实时日志") { LogPanel(logs.toList()) }

        ExportRow(
            ctx = ctx,
            baseName = "hostscan",
            title = "主机发现 · $cidr",
            tables = {
                listOf(
                    Exporter.Table(
                        "存活主机",
                        listOf("IP", "MAC", "厂商", "角色", "时延"),
                        hosts.map { listOf(it.ip, it.mac, it.vendor, it.role, if (it.rtt >= 0) it.rtt.toString() else "") }
                    )
                )
            }
        )
    }
}

// ===================================================================== IP 冲突检测

private data class Conflict(val ip: String, val macs: List<String>, val verdict: String)

@Composable
fun IpConflictScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var cidr by remember(IfaceStore.selectedName) {
        val ip = NetState.basics(ctx, IfaceStore.selectedName).ip
        mutableStateOf(if (ip.isNotBlank() && ip.contains('.')) ip.substringBeforeLast('.') + ".0/24" else "192.168.1.0/24")
    }
    var running by remember { mutableStateOf(false) }
    val results = remember { mutableStateListOf<Conflict>() }
    val logs = remember { mutableStateListOf<String>() }
    var elapsed by remember { mutableStateOf(0L) }
    val task = rememberLongTask()

    fun start() {
        results.clear(); logs.clear()
        val t0 = System.currentTimeMillis()
        task.start {
            try {
                val list = Net.expandCidr(cidr)
                logs.add("读取 ARP 表并探测 $cidr …")
                val entries = withContext(Dispatchers.IO) { Arp.primeAndRead(list, 48) }
                elapsed = System.currentTimeMillis() - t0
                val grouped = entries.filter { it.complete }.groupBy { it.ip }
                grouped.forEach { (ip, es) ->
                    val macs = es.map { Arp.normalize(it.mac) }.distinct()
                    when {
                        macs.size > 1 -> results.add(Conflict(ip, macs, "冲突（同 IP 多 MAC）"))
                        macs.size == 1 && Oui.isRandomMac(macs[0]) -> results.add(Conflict(ip, macs, "仅后端主机/随机 MAC"))
                        else -> results.add(Conflict(ip, macs, "正常"))
                    }
                }
                // 游离：ARP 有记录但 ping 不通
                val alive: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
                grouped.keys.chunked(32).forEach { chunk ->
                    chunk.map { ip ->
                        scope.launch(Dispatchers.IO) {
                            if (Net.alive(ip, 800)) alive.add(ip)
                        }
                    }.forEach { it.join() }
                }
                grouped.keys.filter { it !in alive }.forEach { ip ->
                    val macs = grouped[ip]?.map { Arp.normalize(it.mac) }?.distinct() ?: emptyList()
                    results.add(Conflict(ip, macs, "游离（有 ARP 无响应）"))
                }
                logs.add("完成：共 ${results.size} 条记录")
            } catch (e: Throwable) {
                logs.add("异常: " + (e.message ?: ""))
            }
        }
    }

    ToolScreen(
        title = "IP 冲突检测",
        desc = "ARP 表联合探测 · 同 IP 多 MAC / 随机 MAC 告警",
        actions = {
            Btn(
                task.label("开始检测", "停止检测"),
                onClick = { if (task.running) task.cancel() else start() },
                primary = !task.running,
                enabled = task.enabledForToggle()
            )
        }
    ) {
        Panel(title = "配置范围") {
            Field("网段 / 范围", cidr, { cidr = it }, placeholder = "192.168.1.0/24")
            Spacer(Modifier.height(6.dp))
            Text(
                "判定规则：同一 IP 出现多个 MAC 判为冲突；随机/本地管理 MAC 单独标注；有 ARP 记录但探测无响应标为游离。",
                style = MaterialTheme.typography.labelSmall,
                color = LocalPalette.current.muted
            )
        }

        StatRow(
            listOf(
                Triple("冲突", results.count { it.verdict.startsWith("冲突") }.toString(), null),
                Triple("游离", results.count { it.verdict.startsWith("游离") }.toString(), null),
                Triple("正常", results.count { it.verdict == "正常" }.toString(), null),
                Triple("耗时", Fmt.duration(elapsed), null),
            )
        )

        Panel(title = "检测结果") {
            if (results.isEmpty()) EmptyHint("配置范围后开始检测") else {
                TableView(
                    headers = listOf("IP", "MAC", "判定"),
                    rows = results.map { listOf(it.ip, it.macs.joinToString(" / "), it.verdict) },
                    weights = listOf(1.1f, 2.2f, 1.6f),
                    maxHeight = 300
                )
            }
        }

        Panel(title = "实时日志") { LogPanel(logs.toList()) }

        ExportRow(
            ctx = ctx,
            baseName = "ipconflict",
            title = "IP 冲突检测 · $cidr",
            tables = {
                listOf(
                    Exporter.Table(
                        "检测结果",
                        listOf("IP", "MAC", "判定"),
                        results.map { listOf(it.ip, it.macs.joinToString("/"), it.verdict) }
                    )
                )
            }
        )
    }
}
