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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wanmu.netdoctor.Prefs
import com.wanmu.netdoctor.core.export.Exporter
import com.wanmu.netdoctor.core.net.Arp
import com.wanmu.netdoctor.core.net.Cidr
import com.wanmu.netdoctor.core.net.ConfigGen
import com.wanmu.netdoctor.core.net.Net
import com.wanmu.netdoctor.core.net.NetState
import com.wanmu.netdoctor.core.net.Oui
import com.wanmu.netdoctor.core.net.Route
import com.wanmu.netdoctor.core.util.Fmt
import com.wanmu.netdoctor.ui.AppColors
import com.wanmu.netdoctor.ui.Btn
import com.wanmu.netdoctor.ui.Chip
import com.wanmu.netdoctor.ui.EmptyHint
import com.wanmu.netdoctor.ui.ExportRow
import com.wanmu.netdoctor.ui.Field
import com.wanmu.netdoctor.ui.KV
import com.wanmu.netdoctor.ui.IfaceStore
import com.wanmu.netdoctor.ui.LocalPalette
import com.wanmu.netdoctor.ui.LogPanel
import com.wanmu.netdoctor.ui.Panel
import com.wanmu.netdoctor.ui.Segmented
import com.wanmu.netdoctor.ui.TableView
import com.wanmu.netdoctor.ui.ToolCommon
import com.wanmu.netdoctor.ui.ToolScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

// ===================================================================== 子网计算

@Composable
fun SubnetScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    var input by remember(IfaceStore.selectedName) {
        mutableStateOf(IfaceStore.cidr.ifBlank { "" })
    }
    var mode by remember { mutableStateOf(0) }
    var vlsmNeeds by remember { mutableStateOf("50,20,10,5") }
    var summaryList by remember { mutableStateOf("10.0.0.0/24,10.0.1.0/24") }
    var result by remember { mutableStateOf<Cidr.Parsed?>(null) }
    var vlsmResult by remember { mutableStateOf(listOf<Cidr.Subnet>()) }
    var summaryResult by remember { mutableStateOf(listOf<String>()) }

    ToolScreen(title = "子网计算", desc = "IPv4 子网 · VLSM · 路由汇总 · 掩码换算") {
        Panel(title = "输入") {
            Segmented(listOf("子网计算", "VLSM", "路由汇总"), mode) { mode = it }
            Spacer(Modifier.height(8.dp))
            when (mode) {
                0 -> Field("CIDR 或 IP", input, { input = it }, placeholder = "192.168.6.0/24")
                1 -> {
                    Field("基础网段", input, { input = it })
                    Spacer(Modifier.height(6.dp))
                    Field("各子网需求主机数（逗号分隔）", vlsmNeeds, { vlsmNeeds = it })
                }
                else -> Field("网段列表（逗号分隔）", summaryList, { summaryList = it })
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("计算", primary = true, onClick = {
                    when (mode) {
                        0 -> result = Cidr.parse(input)
                        1 -> {
                            val base = Cidr.parse(input)
                            val needs = vlsmNeeds.split(",", " ", "\n").mapNotNull { it.trim().toIntOrNull() }
                            vlsmResult = if (base != null) Cidr.vlsm(input, needs) else emptyList()
                        }
                        else -> summaryResult = Cidr.summarize(summaryList.split(",", " ", "\n").map { it.trim() }.filter { it.isNotBlank() })
                    }
                })
                Btn("清空", onClick = {
                    result = null; vlsmResult = emptyList(); summaryResult = emptyList()
                })
            }
        }

        when (mode) {
            0 -> {
                val r = result
                Panel(title = "结果") {
                    if (r == null) EmptyHint("输入网段后点击计算") else {
                        KV("网络地址", Cidr.ipToString(r.network), mono = true)
                        KV("广播地址", Cidr.ipToString(r.broadcast), mono = true)
                        KV("子网掩码", Cidr.maskToString(r.mask) + " / " + r.prefix, mono = true)
                        KV("反掩码", Cidr.maskToString(r.wildcard), mono = true)
                        KV("可用主机数", r.hostCount.toString())
                        KV("地址总数", r.totalCount.toString())
                        KV("首个可用", Cidr.ipToString(r.firstHost), mono = true)
                        KV("最后可用", Cidr.ipToString(r.lastHost), mono = true)
                        KV("地址类型", when {
                            r.network in 0x0A000000L..0x0AFFFFFFL -> "私有 A 类"
                            r.network in 0xAC100000L..0xAC1FFFFFL -> "私有 B 类"
                            r.network in 0xC0A80000L..0xC0A8FFFFL -> "私有 C 类"
                            r.network in 0x7F000000L..0x7FFFFFFFL -> "回环"
                            else -> "公网/其他"
                        })
                    }
                }
            }
            1 -> Panel(title = "VLSM 划分") {
                if (vlsmResult.isEmpty()) EmptyHint("按需求主机数从大到小分配") else
                    TableView(
                        headers = listOf("子网", "需求", "可用", "首地址", "末地址"),
                        rows = vlsmResult.map {
                            listOf(it.cidr, it.need.toString(), it.usable.toString(), it.first, it.last)
                        },
                        weights = listOf(1.4f, 0.7f, 0.7f, 1.2f, 1.2f)
                    )
            }
            else -> Panel(title = "汇总结果") {
                if (summaryResult.isEmpty()) EmptyHint("输入多个网段后汇总") else
                    summaryResult.forEach { Text(it, color = AppColors.accent, style = MaterialTheme.typography.bodyMedium) }
            }
        }

        Panel(title = "常用速查") {
            listOf("192.168.0.0/24 → 254 台", "10.0.0.0/8 → 16777214 台", "/30 → 2 台（点对点）", "/31 → 2 台（RFC3021）").forEach {
                Text(it, style = MaterialTheme.typography.bodySmall, color = p.muted)
            }
        }

        ExportRow(
            ctx = ctx,
            baseName = "subnet",
            title = "子网计算",
            tables = {
                listOf(
                    Exporter.Table(
                        "结果",
                        listOf("项目", "值"),
                        result?.let {
                            listOf(
                                listOf("网络地址", Cidr.ipToString(it.network)),
                                listOf("掩码", Cidr.maskToString(it.mask)),
                                listOf("前缀", "/${it.prefix}"),
                                listOf("反掩码", Cidr.maskToString(it.wildcard)),
                                listOf("可用主机", it.hostCount.toString()),
                                listOf("首地址", Cidr.ipToString(it.firstHost)),
                                listOf("末地址", Cidr.ipToString(it.lastHost)),
                            )
                        } ?: emptyList()
                    )
                )
            }
        )
    }
}

// ===================================================================== IP 信息检测

@Composable
fun IpInfoScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var publicIp by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var isp by remember { mutableStateOf("") }
    var queryIp by remember { mutableStateOf("") }
    var queryResult by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    val ifaces = remember { mutableStateOf(Route.interfaces()) }
    val logs = remember { mutableStateListOf<String>() }

    fun fetchPublic() {
        loading = true
        scope.launch {
            try {
                val api = Prefs.str(ctx, Prefs.KEY_IP_API, "")
                val text = withContext(Dispatchers.IO) {
                    try {
                        val client = okhttp3.OkHttpClient.Builder()
                            .connectTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
                            .readTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
                            .build()
                        val url = if (api.isBlank()) "https://api.ipify.org?format=json" else api.replace("{ip}", "")
                        val req = okhttp3.Request.Builder().url(url).build()
                        client.newCall(req).execute().use { it.body?.string() ?: "" }
                    } catch (e: Throwable) {
                        ""
                    }
                }
                logs.add("公网查询返回: " + text.take(120))
                if (text.isNotBlank()) {
                    try {
                        val o = JSONObject(text)
                        publicIp = o.optString("ip", o.optString("query", ""))
                        if (o.has("country") || o.has("regionName")) {
                            location = listOf(o.optString("country"), o.optString("regionName"), o.optString("city"))
                                .filter { it.isNotBlank() }.joinToString(" ")
                            isp = o.optString("isp", o.optString("org", ""))
                        }
                    } catch (_: Throwable) {
                        publicIp = text.trim()
                    }
                }
            } finally {
                loading = false
            }
        }
    }

    fun query() {
        if (queryIp.isBlank()) return
        loading = true
        scope.launch {
            try {
                val api = Prefs.str(ctx, Prefs.KEY_IP_API, "")
                if (api.isBlank()) {
                    queryResult = "未配置归属地 API。到「本机设置」填写 {ip} 模板（例如 https://ip-api.com/json/{ip}?lang=zh-CN），或在工作台已知该地无法联网时改用离线判断。"
                } else {
                    val url = api.replace("{ip}", queryIp.trim())
                    val text = withContext(Dispatchers.IO) {
                        try {
                            val client = okhttp3.OkHttpClient()
                            client.newCall(okhttp3.Request.Builder().url(url).build()).execute()
                                .use { it.body?.string() ?: "" }
                        } catch (e: Throwable) {
                            ""
                        }
                    }
                    queryResult = if (text.isBlank()) "查询失败（网络或 API 不可用）" else text.take(600)
                }
            } finally {
                loading = false
            }
        }
    }

    ToolScreen(
        title = "IP 信息检测",
        desc = "本机地址 · 公网出口 IP · 归属地与运营商",
        actions = { Btn(if (loading) "查询中…" else "刷新", onClick = { ifaces.value = Route.interfaces(); fetchPublic() }, enabled = !loading) }
    ) {
        Panel(title = "公网出口") {
            KV("公网 IP", publicIp.ifBlank { "未获取（点击刷新）" }, mono = true)
            if (location.isNotBlank()) KV("归属地", location)
            if (isp.isNotBlank()) KV("运营商", isp)
        }

        Panel(title = "本机接口") {
            val list = ifaces.value
            if (list.isEmpty()) EmptyHint("未获取到接口地址") else
                list.forEach { i ->
                    KV(i.name, i.ipv4.joinToString(", ").ifBlank { i.ipv6.firstOrNull() ?: "-" })
                    if (i.mac.isNotBlank()) KV("  MAC", i.mac, mono = true)
                }
        }

        Panel(title = "指定 IP 查询") {
            Field("IP 地址", queryIp, { queryIp = it }, placeholder = "例如 8.8.8.8")
            Spacer(Modifier.height(6.dp))
            Btn("查询", primary = true, onClick = { query() })
            if (queryResult.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(queryResult, style = MaterialTheme.typography.bodySmall, color = p.muted)
            }
        }

        Panel(title = "日志") { LogPanel(logs.toList()) }

        ExportRow(
            ctx = ctx,
            baseName = "ip_info",
            title = "IP 信息",
            tables = {
                listOf(
                    Exporter.Table(
                        "接口",
                        listOf("接口", "IPv4", "IPv6", "MAC"),
                        ifaces.value.map { listOf(it.name, it.ipv4.joinToString(","), it.ipv6.joinToString(","), it.mac) }
                    ),
                    Exporter.Table(
                        "公网",
                        listOf("项目", "值"),
                        listOf(
                            listOf("公网 IP", publicIp),
                            listOf("归属地", location),
                            listOf("运营商", isp),
                        )
                    )
                )
            }
        )
    }
}

// ===================================================================== MAC 地址

@Composable
fun MacScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var vendor by remember { mutableStateOf("") }
    var style by remember { mutableStateOf(0) }
    var converted by remember { mutableStateOf("") }
    val arp = remember { mutableStateListOf<Arp.Entry>() }

    ToolScreen(
        title = "MAC 地址",
        desc = "OUI 厂商查询 · 格式转换 · 本机 ARP 表可视化",
        actions = {
            Btn("刷新 ARP", onClick = {
                scope.launch {
                    val list = withContext(Dispatchers.IO) { Arp.table() }
                    arp.clear(); arp.addAll(list)
                }
            })
        }
    ) {
        Panel(title = "厂商查询 / 转换") {
            Field("MAC 地址", query, { query = it }, placeholder = "AA:BB:CC:DD:EE:FF 或 AABBCCDDEEFF")
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Segmented(listOf("冒号", "横线", "连写", "点分"), style) { style = it }
                Btn("查询并转换", primary = true, onClick = {
                    vendor = Oui.vendor(query).let { if (it == "未知厂商") "未知厂商（本地库未收录）" else it }
                    converted = Oui.format(
                        query,
                        when (style) {
                            0 -> "colon"; 1 -> "dash"; 2 -> "plain"; else -> "dot"
                        }
                    )
                })
            }
            Spacer(Modifier.height(8.dp))
            if (vendor.isNotBlank()) KV("厂商", vendor)
            if (converted.isNotBlank()) KV("转换结果", converted, mono = true)
            if (Oui.isRandomMac(query)) {
                Spacer(Modifier.height(4.dp))
                Chip("随机/本地管理 MAC", AppColors.warn)
            }
        }

        Panel(title = "本机 ARP 表", subtitle = "共 ${arp.size} 条") {
            if (arp.isEmpty()) EmptyHint("点击右上「刷新 ARP」读取 /proc/net/arp") else
                TableView(
                    headers = listOf("IP", "MAC", "厂商", "接口"),
                    rows = arp.map { listOf(it.ip, it.mac, Oui.vendor(it.mac), it.device) },
                    weights = listOf(1.2f, 1.6f, 1.2f, 0.8f)
                )
        }

        Panel(title = "说明") {
            Text(
                "OUI 库为内置常见厂商子集（约 80 条），未命中显示未知；完整 IEEE 库可后续导入。随机 MAC（第 2 位为 1）常见于 Android/iOS 隐私 MAC。",
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }

        ExportRow(
            ctx = ctx,
            baseName = "mac",
            title = "MAC 与 ARP",
            tables = {
                listOf(
                    Exporter.Table(
                        "ARP",
                        listOf("IP", "MAC", "厂商", "接口"),
                        arp.map { listOf(it.ip, it.mac, Oui.vendor(it.mac), it.device) }
                    )
                )
            }
        )
    }
}

// ===================================================================== 路由表

@Composable
fun RouteTableScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    var v4 by remember { mutableStateOf(Route.ipv4()) }
    var v6 by remember { mutableStateOf(Route.ipv6()) }
    var ifaces by remember { mutableStateOf(Route.interfaces()) }
    var rootRaw by remember { mutableStateOf("") }

    ToolScreen(
        title = "路由表",
        desc = "IPv4 / IPv6 路由与接口（/proc 免 root）",
        actions = {
            Btn("刷新", onClick = {
                v4 = Route.ipv4(); v6 = Route.ipv6(); ifaces = Route.interfaces()
            })
        }
    ) {
        Panel(title = "IPv4 路由", subtitle = "共 ${v4.size} 条") {
            if (v4.isEmpty()) EmptyHint("未读取到路由") else
                TableView(
                    headers = listOf("目标", "网关", "掩码", "接口", "Flags"),
                    rows = v4.map { listOf(it.dest, it.gateway, it.mask, it.iface, it.flags) },
                    weights = listOf(1.3f, 1.3f, 1.3f, 0.9f, 0.7f)
                )
        }

        Panel(title = "IPv6 路由", subtitle = "共 ${v6.size} 条") {
            if (v6.isEmpty()) EmptyHint("无 IPv6 路由") else
                TableView(
                    headers = listOf("目标", "网关", "接口", "Flags"),
                    rows = v6.map { listOf(it.dest, it.gateway, it.iface, it.flags) },
                    weights = listOf(1.8f, 1.8f, 0.9f, 0.7f)
                )
        }

        Panel(title = "接口") {
            ifaces.forEach { i ->
                KV(i.name, i.ipv4.joinToString(", ").ifBlank { "-" })
            }
        }

        Panel(title = "root 原始输出", subtitle = "ip route（需 root，无 root 显示为空）") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("读取", onClick = { rootRaw = Route.viaRoot() })
            }
            if (rootRaw.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                LogPanel(rootRaw.lines(), maxHeight = 160)
            }
        }

        ExportRow(
            ctx = ctx,
            baseName = "route",
            title = "路由表",
            tables = {
                listOf(
                    Exporter.Table(
                        "IPv4",
                        listOf("目标", "网关", "掩码", "接口", "flags"),
                        v4.map { listOf(it.dest, it.gateway, it.mask, it.iface, it.flags) }
                    ),
                    Exporter.Table(
                        "IPv6",
                        listOf("目标", "网关", "接口", "flags"),
                        v6.map { listOf(it.dest, it.gateway, it.iface, it.flags) }
                    )
                )
            }
        )
    }
}

// ===================================================================== 配置生成器

@Composable
fun ConfigGenScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    var vendor by remember { mutableStateOf(0) }
    var kind by remember { mutableStateOf(0) }
    var vlanId by remember { mutableStateOf("10") }
    var vlanName by remember { mutableStateOf("Office") }
    var ifacePrefix by remember { mutableStateOf("GigabitEthernet0/0/") }
    var from by remember { mutableStateOf("1") }
    var to by remember { mutableStateOf("4") }
    var iface by remember { mutableStateOf("GigabitEthernet0/0/24") }
    var allowed by remember { mutableStateOf("10 20 30") }
    var nativeVlan by remember { mutableStateOf("1") }
    var output by remember { mutableStateOf("") }

    val vendors = ConfigGen.Vendor.entries

    ToolScreen(title = "网络配置生成器", desc = "华为 / H3C / Cisco / 锐捷 CLI 模板 · 只生成不下发") {
        Panel(title = "生成参数") {
            Segmented(vendors.map { it.label }, vendor) { vendor = it }
            Spacer(Modifier.height(6.dp))
            Segmented(listOf("VLAN + Access", "Trunk 干道"), kind) { kind = it }
            Spacer(Modifier.height(8.dp))
            if (kind == 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { Field("VLAN ID", vlanId, { vlanId = it }, number = true) }
                    Box(Modifier.weight(1f)) { Field("VLAN 名称", vlanName, { vlanName = it }) }
                }
                Spacer(Modifier.height(6.dp))
                Field("接口前缀", ifacePrefix, { ifacePrefix = it })
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { Field("起始端口", from, { from = it }, number = true) }
                    Box(Modifier.weight(1f)) { Field("结束端口", to, { to = it }, number = true) }
                }
            } else {
                Field("接口", iface, { iface = it })
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { Field("放行 VLAN", allowed, { allowed = it }) }
                    Box(Modifier.weight(1f)) { Field("PVID", nativeVlan, { nativeVlan = it }, number = true) }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("生成配置", primary = true, onClick = {
                    output = if (kind == 0) {
                        ConfigGen.vlanAccess(
                            vendors[vendor],
                            vlanId.toIntOrNull() ?: 10,
                            vlanName,
                            ifacePrefix,
                            from.toIntOrNull() ?: 1,
                            to.toIntOrNull() ?: 4,
                            vlanName
                        )
                    } else {
                        ConfigGen.trunk(
                            vendors[vendor],
                            iface,
                            allowed,
                            nativeVlan.toIntOrNull(),
                            "Uplink"
                        )
                    }
                })
                Btn("复制", onClick = {
                    if (output.isNotBlank()) {
                        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("config", output))
                        ToolCommon.toast(ctx, "已复制到剪贴板")
                    }
                })
                Btn("导出 .txt", onClick = {
                    if (output.isNotBlank()) {
                        ToolCommon.share(ctx, Exporter.writeText(ctx, "config_" + vendors[vendor].label, "txt", output))
                    }
                })
            }
        }

        Panel(title = "生成结果", subtitle = "只生成文本，不连接设备、不下发") {
            if (output.isBlank()) EmptyHint("填写参数后点击生成") else
                LogPanel(output.lines(), maxHeight = 320)
        }

        Panel(title = "安全提示") {
            Text(
                "生成结果仅供参考，上机前请核对设备型号、软件版本与现有配置。本工具不包含任何自动下发/登录设备的能力。",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.warn
            )
        }
    }
}

// ===================================================================== 本机设置

@Composable
fun AppSettingsScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    var ipApi by remember { mutableStateOf(Prefs.str(ctx, Prefs.KEY_IP_API, "")) }
    var aiBase by remember { mutableStateOf(Prefs.str(ctx, Prefs.KEY_AI_BASE, "")) }
    var aiKey by remember { mutableStateOf(Prefs.str(ctx, Prefs.KEY_AI_KEY, "")) }
    var aiModel by remember { mutableStateOf(Prefs.str(ctx, Prefs.KEY_AI_MODEL, "")) }
    var saved by remember { mutableStateOf("") }

    ToolScreen(title = "本机设置", desc = "归属地 API · AI 端点 · 本地偏好（全部仅存本机）") {
        Panel(title = "IP 归属地 API") {
            Field("模板 URL（{ip} 为占位）", ipApi, { ipApi = it }, placeholder = "https://ip-api.com/json/{ip}?lang=zh-CN")
            Spacer(Modifier.height(6.dp))
            Text(
                "留空则只显示公网出口 IP，不做归属地解析。第三方 API 的可用性与隐私政策由你自行评估。",
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }

        Panel(title = "AI 端点（OpenAI 兼容）") {
            Field("Base URL", aiBase, { aiBase = it }, placeholder = "https://api.openai.com/v1")
            Spacer(Modifier.height(6.dp))
            Field("API Key", aiKey, { aiKey = it }, placeholder = "sk-...")
            Spacer(Modifier.height(6.dp))
            Field("模型", aiModel, { aiModel = it }, placeholder = "gpt-4o-mini / qwen-plus …")
        }

        Panel(title = "关于数据") {
            KV("存储位置", "SharedPreferences（本机私有目录）")
            KV("是否上传", "否，除你主动配置的 API 外不联网")
            KV("导出目录", "应用 cache/exports，通过系统分享导出")
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn("保存", primary = true, onClick = {
                Prefs.put(ctx, Prefs.KEY_IP_API, ipApi.trim())
                Prefs.put(ctx, Prefs.KEY_AI_BASE, aiBase.trim())
                Prefs.put(ctx, Prefs.KEY_AI_KEY, aiKey.trim())
                Prefs.put(ctx, Prefs.KEY_AI_MODEL, aiModel.trim())
                saved = "已保存 " + Fmt.time()
                ToolCommon.toast(ctx, "设置已保存")
            })
            Btn("清空", onClick = {
                ipApi = ""; aiBase = ""; aiKey = ""; aiModel = ""
                Prefs.put(ctx, Prefs.KEY_IP_API, "")
                Prefs.put(ctx, Prefs.KEY_AI_BASE, "")
                Prefs.put(ctx, Prefs.KEY_AI_KEY, "")
                Prefs.put(ctx, Prefs.KEY_AI_MODEL, "")
                saved = ""
            })
        }
        if (saved.isNotBlank()) {
            Text(saved, style = MaterialTheme.typography.labelSmall, color = AppColors.ok)
        }
    }
}
