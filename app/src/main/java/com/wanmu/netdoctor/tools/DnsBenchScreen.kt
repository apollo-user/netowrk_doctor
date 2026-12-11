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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wanmu.netdoctor.core.export.Exporter
import com.wanmu.netdoctor.core.net.DnsBenchmark
import com.wanmu.netdoctor.core.util.Fmt
import com.wanmu.netdoctor.ui.AppColors
import com.wanmu.netdoctor.ui.BarChart
import com.wanmu.netdoctor.ui.Btn
import com.wanmu.netdoctor.ui.Chip
import com.wanmu.netdoctor.ui.EmptyHint
import com.wanmu.netdoctor.ui.ExportRow
import com.wanmu.netdoctor.ui.Field
import com.wanmu.netdoctor.ui.IfaceStore
import com.wanmu.netdoctor.ui.LocalPalette
import com.wanmu.netdoctor.ui.LogPanel
import com.wanmu.netdoctor.ui.Panel
import com.wanmu.netdoctor.ui.ProgressRow
import com.wanmu.netdoctor.ui.Segmented
import com.wanmu.netdoctor.ui.StatRow
import com.wanmu.netdoctor.ui.TableView
import com.wanmu.netdoctor.ui.ToolScreen
import com.wanmu.netdoctor.ui.rememberLongTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun DnsBenchScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val task = rememberLongTask()

    var protoFilter by remember { mutableStateOf(0) } // 0 全部 1 UDP 2 DoH 3 DoT
    var rounds by remember { mutableStateOf("1") }
    var timeout by remember { mutableStateOf("2500") }
    var showDomains by remember { mutableStateOf(false) }

    val results = remember { mutableStateListOf<DnsBenchmark.Result>() }
    val logs = remember { mutableStateListOf<String>() }
    var progress by remember { mutableStateOf("") }
    var elapsed by remember { mutableStateOf(0L) }

    fun log(s: String) {
        logs.add("[" + Fmt.time() + "] " + s)
        if (logs.size > 400) logs.removeAt(0)
    }

    // 运营商 DNS 来自所选网卡，运行时取一次；UDP 分组下排在最前面
    val systemDns = remember(IfaceStore.selectedName) {
        DnsBenchmark.fromSystemDns(
            com.wanmu.netdoctor.core.net.NetState.basics(ctx, IfaceStore.selectedName).dns
        )
    }
    val chosenServers: List<DnsBenchmark.Server> = when (protoFilter) {
        1 -> systemDns + DnsBenchmark.SERVERS.filter { it.proto == DnsBenchmark.Proto.UDP }
        2 -> DnsBenchmark.SERVERS.filter { it.proto == DnsBenchmark.Proto.DOH }
        3 -> DnsBenchmark.SERVERS.filter { it.proto == DnsBenchmark.Proto.DOT }
        else -> systemDns + DnsBenchmark.SERVERS
    }

    val sorted = results.sortedByDescending { it.score }

    fun start() {
        results.clear(); logs.clear(); progress = ""
        val list = chosenServers
        val roundsN = (rounds.toIntOrNull() ?: 1).coerceIn(1, 3)
        val timeoutMs = (timeout.toIntOrNull() ?: 2500).coerceIn(500, 10_000)
        task.start {
            val t0 = System.currentTimeMillis()
            log("开始 DNS 跑分：${list.size} 个服务器 × ${DnsBenchmark.DOMAINS.size} 个域名 × $roundsN 轮，超时 ${timeoutMs}ms")
            list.forEachIndexed { index, server ->
                progress = "(${index + 1}/${list.size}) ${server.name} · ${server.proto.label}"
                log("→ ${server.name} [${server.proto.label}] ${server.target}")
                val r = withContext(Dispatchers.IO) {
                    DnsBenchmark.testServer(
                        server = server,
                        domains = DnsBenchmark.DOMAINS,
                        rounds = roundsN,
                        timeoutMs = timeoutMs,
                        onQuery = { done, total, host, cost, ok ->
                            progress = "(${index + 1}/${list.size}) ${server.name} $done/$total"
                            if (!ok) log("   ✗ $host 失败" + if (cost > 0) " (${Fmt.ms(cost)})" else "")
                        }
                    )
                }
                results.add(r)
                log(
                    "   ${r.server.name}：成功 ${r.ok}/${r.total} · 平均 ${Fmt.ms(r.avgMs)} · P90 ${Fmt.ms(r.p90)} · 得分 " +
                        String.format("%.1f", r.score) + (if (r.lastError.isNotBlank()) " · 末次错误 ${r.lastError}" else "")
                )
            }
            elapsed = System.currentTimeMillis() - t0
            progress = "完成：${results.size} 个服务器，用时 ${Fmt.duration(elapsed)}"
            log("全部完成，用时 ${Fmt.duration(elapsed)}")
        }
    }

    ToolScreen(
        title = "DNS 跑分",
        desc = "UDP / DoH / DoT 公共 DNS 实测 · 10 个电商游戏域名 · 延迟与成功率打分",
        actions = {
            Btn(
                task.label("开始跑分", "停止"),
                onClick = { if (task.running) task.cancel() else start() },
                primary = !task.running,
                enabled = task.enabledForToggle()
            )
        }
    ) {
        Panel(title = "跑分配置", subtitle = "得分 = 成功率50% + 平均延迟35% + 抖动15%（延迟500ms、抖动200ms封顶）") {
            Segmented(listOf("全部", "UDP", "DoH", "DoT"), protoFilter) { protoFilter = it }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { Field("每域名轮数", rounds, { rounds = it }, number = true) }
                Box(Modifier.weight(1f)) { Field("超时(ms)", timeout, { timeout = it }, number = true) }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Chip("将测 ${chosenServers.size} 个服务器", AppColors.primary, true)
                Spacer(Modifier.width(8.dp))
                Chip("${DnsBenchmark.DOMAINS.size} 个域名 × ${(rounds.toIntOrNull() ?: 1).coerceIn(1, 3)} 轮", AppColors.accent, true)
                Spacer(Modifier.width(8.dp))
                Btn(if (showDomains) "收起域名" else "查看域名", onClick = { showDomains = !showDomains })
            }
            if (showDomains) {
                Spacer(Modifier.height(6.dp))
                DnsBenchmark.DOMAINS.forEach { d ->
                    Text(
                        "· ${d.host}  (${d.category})",
                        style = MaterialTheme.typography.bodySmall,
                        color = p.muted
                    )
                }
            }
            if (progress.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(progress, style = MaterialTheme.typography.labelSmall, color = AppColors.accent)
            }
        }

        if (results.isNotEmpty()) {
            val best = sorted.first()
            StatRow(
                listOf(
                    Triple("最快", best.server.name, null),
                    Triple("最高分", String.format("%.0f", best.score), null),
                    Triple("服务器", "${sorted.size}/${chosenServers.size}", null),
                    Triple("总耗时", Fmt.duration(elapsed), null),
                )
            )
        }

        Panel(title = "得分排名", subtitle = "按综合得分降序") {
            if (sorted.isEmpty()) {
                EmptyHint("开始后显示各服务器得分", 90)
            } else {
                BarChart(
                    items = sorted.take(8).map { it.server.name.take(4) to it.score.toFloat() },
                    height = 130,
                    maxValue = 100f,
                    labelFormat = { String.format("%.0f", it) }
                )
            }
        }

        Panel(title = "结果明细", subtitle = "成功率 / 平均 / P50 / P90 / 抖动 / 得分") {
            if (results.isEmpty()) {
                EmptyHint("尚未开始", 90)
            } else {
                TableView(
                    headers = listOf("服务器", "协议", "成功", "平均", "P50", "P90", "抖动", "得分"),
                    rows = sorted.map { r ->
                        listOf(
                            r.server.name,
                            r.server.proto.label,
                            "${(r.successRate * 100).toInt()}%",
                            if (r.avgMs >= 0) String.format("%.0f", r.avgMs) else "-",
                            if (r.p50 >= 0) String.format("%.0f", r.p50) else "-",
                            if (r.p90 >= 0) String.format("%.0f", r.p90) else "-",
                            String.format("%.0f", r.jitterMs),
                            String.format("%.1f", r.score)
                        )
                    },
                    weights = listOf(1.6f, 0.7f, 0.7f, 0.7f, 0.7f, 0.7f, 0.7f, 0.7f),
                    maxHeight = 340,
                    maxRows = 18
                )
                Spacer(Modifier.height(6.dp))
                sorted.filter { it.lastError.isNotBlank() }.forEach { r ->
                    Text(
                        "· ${r.server.name}: ${r.lastError}",
                        style = MaterialTheme.typography.labelSmall,
                        color = AppColors.warn
                    )
                }
            }
        }

        if (results.isNotEmpty()) {
            Panel(title = "分项对照", subtitle = "延迟越低越好；成功率不足说明该 DNS 在当前网络下不可用") {
                sorted.forEach { r ->
                    ProgressRow(
                        label = "${r.server.name} · ${r.server.proto.label} · ${String.format("%.1f", r.score)} 分",
                        percent = r.score.toFloat(),
                        color = when {
                            r.score >= 80 -> AppColors.ok
                            r.score >= 60 -> AppColors.accent
                            r.score >= 40 -> AppColors.warn
                            else -> AppColors.err
                        }
                    )
                }
            }
        }

        Panel(title = "过程日志") { LogPanel(logs.toList(), maxHeight = 220) }

        ExportRow(
            ctx = ctx,
            baseName = "dns_bench",
            title = "DNS 跑分报告",
            tables = {
                listOf(
                    Exporter.Table(
                        "得分排名",
                        listOf("服务器", "协议", "目标", "成功", "失败", "成功率", "平均ms", "P50", "P90", "抖动ms", "得分"),
                        sorted.map {
                            listOf(
                                it.server.name,
                                it.server.proto.label,
                                it.server.target,
                                it.ok.toString(),
                                it.fail.toString(),
                                String.format("%.1f%%", it.successRate * 100),
                                String.format("%.1f", it.avgMs),
                                String.format("%.1f", it.p50),
                                String.format("%.1f", it.p90),
                                String.format("%.1f", it.jitterMs),
                                String.format("%.1f", it.score)
                            )
                        }
                    ),
                    Exporter.Table(
                        "测试域名",
                        listOf("域名", "类别"),
                        DnsBenchmark.DOMAINS.map { listOf(it.host, it.category) }
                    )
                )
            },
            meta = {
                mapOf(
                    "服务器数" to sorted.size.toString(),
                    "每域名轮数" to (rounds.toIntOrNull() ?: 1).toString(),
                    "超时ms" to (timeout.toIntOrNull() ?: 2500).toString(),
                    "总耗时" to Fmt.duration(elapsed),
                )
            }
        )
    }
}
