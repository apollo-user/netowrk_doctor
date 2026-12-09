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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.wanmu.netdoctor.Prefs
import com.wanmu.netdoctor.core.export.Exporter
import com.wanmu.netdoctor.core.net.Arp
import com.wanmu.netdoctor.core.net.Cidr
import com.wanmu.netdoctor.core.net.Net
import com.wanmu.netdoctor.core.net.NetState
import com.wanmu.netdoctor.core.net.Oui
import com.wanmu.netdoctor.core.net.PortScan
import com.wanmu.netdoctor.core.shell.RootShell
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
import com.wanmu.netdoctor.ui.StatRow
import com.wanmu.netdoctor.ui.rememberLongTask
import com.wanmu.netdoctor.ui.TableView
import com.wanmu.netdoctor.ui.ToolCommon
import com.wanmu.netdoctor.ui.ToolScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface

/** root 门禁提示：无 root 时明确降级而不是崩溃。 */
@Composable
fun RootNotice(required: Boolean = true) {
    val p = LocalPalette.current
    val root = LocalRootOrNull()
    if (root == true) return
    Panel(title = "需要 root 权限", modifier = Modifier.fillMaxWidth()) {
        Text(
            if (root == null) "正在检测 root…"
            else "未获得 root。本页的抓包/规则读取/配置读取能力不可用；可以点下面的按钮重新申请（Magisk/KernelSU 会弹授权框）。",
            style = MaterialTheme.typography.bodySmall,
            color = if (root == null) p.muted else AppColors.warn
        )
    }
}

@Composable
private fun LocalRootOrNull(): Boolean? = com.wanmu.netdoctor.ui.LocalRoot.current

// ===================================================================== 数据包抓包

private data class CapStat(val packets: Int, val tcp: Int, val udp: Int, val icmp: Int, val other: Int, val size: Long)

private fun parsePcap(file: File): CapStat {
    if (!file.exists() || file.length() < 24) return CapStat(0, 0, 0, 0, 0, 0)
    var tcp = 0; var udp = 0; var icmp = 0; var other = 0; var count = 0
    try {
        java.io.RandomAccessFile(file, "r").use { raf ->
            raf.seek(24)
            val hdr = ByteArray(16)
            val buf = ByteArray(65536)
            while (raf.filePointer + 16 <= raf.length()) {
                if (raf.read(hdr) < 16) break
                val inclLen = ((hdr[8].toInt() and 0xFF) or ((hdr[9].toInt() and 0xFF) shl 8) or
                    ((hdr[10].toInt() and 0xFF) shl 16) or ((hdr[11].toInt() and 0xFF) shl 24))
                if (inclLen <= 0 || inclLen > buf.size) break
                val read = raf.read(buf, 0, inclLen)
                if (read < inclLen) break
                count++
                // 以太网：14 字节头，0x0800 = IPv4
                if (read > 23) {
                    val et = ((buf[12].toInt() and 0xFF) shl 8) or (buf[13].toInt() and 0xFF)
                    if (et == 0x0800) {
                        val proto = buf[23].toInt() and 0xFF
                        when (proto) {
                            6 -> tcp++
                            17 -> udp++
                            1 -> icmp++
                            else -> other++
                        }
                    } else other++
                }
            }
        }
    } catch (_: Throwable) {
    }
    return CapStat(count, tcp, udp, icmp, other, file.length())
}

@Composable
fun CaptureScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val root = com.wanmu.netdoctor.ui.LocalRoot.current
    var bpf by remember { mutableStateOf("tcp or udp or icmp") }
    var countLimit by remember { mutableStateOf("200") }
    var seconds by remember { mutableStateOf("20") }
    var running by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var stat by remember { mutableStateOf<CapStat?>(null) }
    var haveTcpdump by remember { mutableStateOf<Boolean?>(null) }
    val logs = remember { mutableStateListOf<String>() }
    val capFile = remember { File(ctx.cacheDir, "capture.pcap") }

    LaunchedEffect(Unit) {
        haveTcpdump = withContext(Dispatchers.IO) {
            val r = RootShell.exec("which tcpdump || ls /system/xbin/tcpdump /system/bin/tcpdump 2>/dev/null", 6000)
            r.ok && r.text.contains("tcpdump")
        }
        logs.add("tcpdump 可用: " + (haveTcpdump == true))
    }

    fun start() {
        if (running) return
        running = true
        logs.clear()
        if (capFile.exists()) capFile.delete()
        val sec = seconds.toIntOrNull() ?: 20
        val cnt = countLimit.toIntOrNull() ?: 200
        val filter = bpf.trim()
        job = scope.launch {
            try {
                // 后台抓包 + 超时自动结束（tcpdump -G N -W 1 定时轮转一次即退出）
                val cmd = buildString {
                    append("tcpdump -i any -n -s 0 -w ${capFile.absolutePath} ")
                    if (filter.isNotBlank()) append("'$filter' ")
                    if (cnt > 0) append("-c $cnt ")
                    append("-G $sec -W 1 2>&1")
                }
                logs.add("执行: $cmd")
                val r = withContext(Dispatchers.IO) { RootShell.exec(cmd, (sec + 12) * 1000L) }
                logs.add(r.text.take(500))
                if (!capFile.exists()) {
                    logs.add("未生成抓包文件：可能无 tcpdump 或未授权 root")
                } else {
                    stat = withContext(Dispatchers.IO) { parsePcap(capFile) }
                    logs.add("抓包完成：${stat?.packets} 个包，${Fmt.bytes(capFile.length())}")
                }
            } catch (e: Throwable) {
                logs.add("异常: " + (e.message ?: ""))
            } finally {
                running = false
            }
        }
    }

    ToolScreen(
        title = "数据包抓包",
        desc = "tcpdump 抓包 · BPF 过滤 · PCAP 导出（需 root）",
        actions = {
            Btn(if (running) "抓包中…" else "开始抓包", onClick = { start() }, primary = true, enabled = !running)
        }
    ) {
        RootNotice()

        Panel(title = "抓包配置") {
            Field("BPF 过滤（留空抓全部）", bpf, { bpf = it }, placeholder = "host 192.168.1.1 and port 80")
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { Field("最多包数", countLimit, { countLimit = it }, number = true) }
                Box(Modifier.weight(1f)) { Field("最长秒数", seconds, { seconds = it }, number = true) }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Chip(
                    when (root) {
                        true -> "root 已授权"
                        false -> "无 root"
                        else -> "检测中"
                    },
                    if (root == true) AppColors.ok else AppColors.warn
                )
                Spacer(Modifier.width(8.dp))
                Chip(if (haveTcpdump == true) "tcpdump 可用" else "tcpdump 未知", if (haveTcpdump == true) AppColors.ok else AppColors.muted)
            }
        }

        stat?.let { s ->
            StatRow(
                listOf(
                    Triple("数据包", s.packets.toString(), null),
                    Triple("TCP", s.tcp.toString(), null),
                    Triple("UDP", s.udp.toString(), null),
                    Triple("其他/ICMP", (s.icmp + s.other).toString(), null),
                    Triple("文件", Fmt.bytes(s.size), null),
                )
            )
        }

        Panel(title = "导出") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("分享 PCAP", primary = true, onClick = {
                    if (capFile.exists()) ToolCommon.share(ctx, capFile)
                    else logs.add("没有可导出的 pcap")
                })
                Btn("统计分析", onClick = {
                    scope.launch {
                        stat = withContext(Dispatchers.IO) { parsePcap(capFile) }
                    }
                })
                Btn("清空文件", onClick = { capFile.delete(); stat = null })
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "PCAP 为标准 libpcap 格式，可直接用 Wireshark 打开。Android 无 Npcap，抓包依赖 root + tcpdump；无 root 时本页整体降级不可用（可用 VpnService 方案，本版未实现）。",
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }

        Panel(title = "实时日志") { LogPanel(logs.toList(), maxHeight = 200) }
    }
}

// ===================================================================== DHCP 检测

@Composable
fun DhcpScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val root = com.wanmu.netdoctor.ui.LocalRoot.current
    var running by remember { mutableStateOf(false) }
    var iface by remember { mutableStateOf(NetState.basics(ctx, IfaceStore.selectedName).ip) }
    val offers = remember { mutableStateListOf<Triple<String, String, String>>() }
    val logs = remember { mutableStateListOf<String>() }

    fun run() {
        if (running) return
        running = true; offers.clear(); logs.clear()
        scope.launch {
            try {
                logs.add("构造 DHCP Discover，绑定 UDP 68 发送广播…")
                val sock = DatagramSocket(68)
                sock.broadcast = true
                sock.soTimeout = 5000
                val pkt = buildDhcpDiscover()
                val addr = InetAddress.getByName("255.255.255.255")
                sock.send(DatagramPacket(pkt, pkt.size, addr, 67))
                logs.add("已发送 Discover，等待 Offer 5 秒…")
                val buf = ByteArray(1500)
                val deadline = System.currentTimeMillis() + 5000
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val resp = DatagramPacket(buf, buf.size)
                        sock.receive(resp)
                        val d = resp.data
                        val serverId = readOption(d, 54)?.joinToString(".") { (it.toInt() and 0xFF).toString() } ?: "未知"
                        val lease = readOption(d, 51)?.let {
                            if (it.size >= 4) (((it[0].toLong() and 0xFF) shl 24) or ((it[1].toLong() and 0xFF) shl 16) or
                                ((it[2].toLong() and 0xFF) shl 8) or (it[3].toLong() and 0xFF)).toString() + " 秒" else "未知"
                        } ?: "未知"
                        val yiaddr = listOf(d[16], d[17], d[18], d[19]).joinToString(".") { (it.toInt() and 0xFF).toString() }
                        offers.add(Triple(serverId, yiaddr, lease))
                        logs.add("收到 Offer：服务器 $serverId 分配 $yiaddr 租约 $lease")
                    } catch (_: java.net.SocketTimeoutException) {
                        break
                    }
                }
                sock.close()
                if (offers.isEmpty()) logs.add("未收到 Offer（可能被网络隔离，或需要 root 才能绑定 68）")
            } catch (e: Throwable) {
                logs.add("失败: " + (e.message ?: e.javaClass.simpleName) + " —— 绑定 68 端口需要 root")
            } finally {
                running = false
            }
        }
    }

    ToolScreen(
        title = "DHCP 检测",
        desc = "广播 Discover · 多 DHCP 服务器告警 · 租约时长（需 root）",
        actions = { Btn(if (running) "检测中…" else "开始检测", onClick = { run() }, primary = true, enabled = !running) }
    ) {
        RootNotice()

        Panel(title = "说明") {
            Text(
                "Android 上绑定 UDP 68 需要 root。检测会广播 DHCP Discover，正常网络只会有一台服务器应答；" +
                    "出现多台说明存在私接 DHCP（路由器 LAN-LAN 误接 / 私接无线路由）。本页只读，不申请地址、不修改任何配置。",
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }

        StatRow(
            listOf(
                Triple("DHCP 服务器", offers.size.toString(), null),
                Triple("风险", if (offers.size > 1) "存在私接" else if (offers.isEmpty()) "-" else "正常", null),
            )
        )

        Panel(title = "服务器列表") {
            if (offers.isEmpty()) EmptyHint("开始后显示 DHCP 服务器卡片") else
                TableView(
                    headers = listOf("服务器", "分配地址", "租约"),
                    rows = offers.map { listOf(it.first, it.second, it.third) },
                    weights = listOf(1.4f, 1.4f, 1f)
                )
        }

        Panel(title = "日志") { LogPanel(logs.toList()) }
    }
}

private fun buildDhcpDiscover(): ByteArray {
    val pkt = ByteArray(244)
    pkt[0] = 1 // BOOTREQUEST
    pkt[1] = 1 // Ethernet
    pkt[2] = 6 // hlen
    pkt[3] = 0
    // xid
    val xid = (System.nanoTime() and 0xFFFFFFFFL).toInt()
    pkt[4] = (xid ushr 24).toByte(); pkt[5] = (xid ushr 16).toByte()
    pkt[6] = (xid ushr 8).toByte(); pkt[7] = xid.toByte()
    pkt[10] = 0x80.toByte() // broadcast flag
    // chaddr 任意
    for (i in 0 until 6) pkt[28 + i] = (0x02 + i).toByte()
    pkt[236] = 99.toByte(); pkt[237] = 130.toByte(); pkt[238] = 83.toByte(); pkt[239] = 99.toByte()
    var i = 240
    pkt[i++] = 53; pkt[i++] = 1; pkt[i++] = 1 // DHCP Discover
    pkt[i++] = 55; pkt[i++] = 3; pkt[i++] = 1; pkt[i++] = 3; pkt[i++] = 6
    pkt[i++] = 255.toByte()
    return pkt
}

private fun readOption(data: ByteArray, code: Int): ByteArray? {
    var i = 240
    while (i < data.size) {
        val c = data[i].toInt() and 0xFF
        if (c == 255) return null
        if (c == 0) { i++; continue }
        if (i + 1 >= data.size) return null
        val len = data[i + 1].toInt() and 0xFF
        if (i + 2 + len > data.size) return null
        if (c == code) return data.copyOfRange(i + 2, i + 2 + len)
        i += 2 + len
    }
    return null
}

// ===================================================================== 终端端口（LLDP/CDP）

@Composable
fun EdgePortScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var seconds by remember { mutableStateOf("20") }
    var running by remember { mutableStateOf(false) }
    val neighbors = remember { mutableStateListOf<List<String>>() }
    val logs = remember { mutableStateListOf<String>() }
    val capFile = remember { File(ctx.cacheDir, "lldp.pcap") }

    fun run() {
        if (running) return
        running = true; neighbors.clear(); logs.clear()
        val sec = seconds.toIntOrNull() ?: 20
        scope.launch {
            try {
                if (capFile.exists()) capFile.delete()
                logs.add("监听 LLDP(0x88cc)/CDP 帧 ${sec}s …")
                val cmd = "tcpdump -i any -n -s 0 -w ${capFile.absolutePath} 'ether proto 0x88cc or (ether[20:2] == 0x2000)' -G $sec -W 1 2>&1"
                val r = withContext(Dispatchers.IO) { RootShell.exec(cmd, (sec + 10) * 1000L) }
                logs.add(r.text.take(300))
                if (!capFile.exists()) {
                    logs.add("未抓到（需 root + 交换机开启 LLDP/CDP 通告）")
                } else {
                    logs.add("抓包文件 ${Fmt.bytes(capFile.length())}，解析 TLVs…")
                    val parsed = withContext(Dispatchers.IO) { parseLldp(capFile) }
                    neighbors.addAll(parsed)
                    logs.add("解析到 ${parsed.size} 条邻居")
                }
            } catch (e: Throwable) {
                logs.add("异常: " + (e.message ?: ""))
            } finally {
                running = false
            }
        }
    }

    ToolScreen(
        title = "终端端口",
        desc = "LLDP/CDP 邻居 · 定位本机接在哪台交换机的哪个口（需 root）",
        actions = { Btn(if (running) "监听中…" else "开始扫描", onClick = { run() }, primary = true, enabled = !running) }
    ) {
        RootNotice()
        Panel(title = "参数") {
            Field("监听时长(s)", seconds, { seconds = it }, number = true)
            Spacer(Modifier.height(6.dp))
            Text(
                "原理：抓取交换机周期性发送的 LLDP/CDP 帧，解析 Chassis ID / Port ID / System Name。交换机未开启 LLDP 时抓不到。",
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }
        Panel(title = "邻居", subtitle = "共 ${neighbors.size}") {
            if (neighbors.isEmpty()) EmptyHint("点击开始扫描后显示邻居") else
                TableView(
                    headers = listOf("交换机", "端口", "管理地址", "协议"),
                    rows = neighbors,
                    weights = listOf(1.6f, 1.2f, 1.3f, 0.7f)
                )
        }
        Panel(title = "日志") { LogPanel(logs.toList()) }
    }
}

private fun parseLldp(file: File): List<List<String>> {
    val out = mutableListOf<List<String>>()
    try {
        java.io.RandomAccessFile(file, "r").use { raf ->
            raf.seek(24)
            val hdr = ByteArray(16)
            while (raf.filePointer + 16 <= raf.length()) {
                if (raf.read(hdr) < 16) break
                val len = ((hdr[8].toInt() and 0xFF) or ((hdr[9].toInt() and 0xFF) shl 8) or
                    ((hdr[10].toInt() and 0xFF) shl 16) or ((hdr[11].toInt() and 0xFF) shl 24))
                if (len <= 0 || len > 65535) break
                val buf = ByteArray(len)
                if (raf.read(buf) < len) break
                if (len < 14 + 14 + 2) continue
                val et = ((buf[12].toInt() and 0xFF) shl 8) or (buf[13].toInt() and 0xFF)
                if (et != 0x88CC) continue
                var i = 14
                var chassis = ""; var port = ""; var sysName = ""; var mgmt = ""
                while (i + 2 <= len) {
                    val tlv = ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)
                    val type = (tlv shr 9) and 0x7F
                    val l = tlv and 0x1FF
                    if (i + 2 + l > len) break
                    val body = buf.copyOfRange(i + 2, i + 2 + l)
                    when (type) {
                        1 -> chassis = txt(body)
                        2 -> port = txt(body)
                        5 -> sysName = txt(body)
                        8 -> if (body.size >= 2) mgmt = listOf(body[0], body[1]).joinToString(".") { (it.toInt() and 0xFF).toString() }
                    }
                    i += 2 + l
                }
                out.add(listOf(chassis.ifBlank { "-" }, port.ifBlank { "-" }, mgmt.ifBlank { "-" }, "LLDP · $sysName"))
            }
        }
    } catch (_: Throwable) {
    }
    return out
}

private fun txt(b: ByteArray): String = b.toString(Charsets.UTF_8).filter { it.isLetterOrDigit() || it in ".-_ /:" }.trim()

// ===================================================================== WiFi 密码

@Composable
fun WifiPwdScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    val rows = remember { mutableStateListOf<List<String>>() }
    val logs = remember { mutableStateListOf<String>() }

    fun read() {
        if (running) return
        running = true; rows.clear(); logs.clear()
        scope.launch {
            try {
                val paths = listOf(
                    "/data/misc/apexdata/com.android.wifi/WifiConfigStore.xml",
                    "/data/misc/wifi/WifiConfigStore.xml",
                    "/data/misc/wifi/wpa_supplicant.conf",
                    "/data/vendor/wifi/wpa/wpa_supplicant.conf",
                )
                for (path in paths) {
                    val r = withContext(Dispatchers.IO) { RootShell.exec("cat $path 2>/dev/null | head -400", 8000) }
                    if (r.ok && r.text.isNotBlank()) {
                        logs.add("读取 $path（${r.text.length} 字符）")
                        parseWifiConfig(r.text).forEach { rows.add(it) }
                        if (rows.isNotEmpty()) break
                    }
                }
                if (rows.isEmpty()) logs.add("未读到配置：可能未 root，或系统使用不同存储路径")
            } catch (e: Throwable) {
                logs.add("异常: " + (e.message ?: ""))
            } finally {
                running = false
            }
        }
    }

    ToolScreen(
        title = "WiFi 密码",
        desc = "读取本机已保存的 WiFi 配置（需 root，只读）",
        actions = { Btn(if (running) "读取中…" else "读取本机配置", onClick = { read() }, primary = true, enabled = !running) }
    ) {
        RootNotice()
        Panel(title = "说明") {
            Text(
                "仅读取本机已保存的 WiFi 配置，用于找回自己设备的密码；不包含破解、抓握手包、字典攻击等任何能力。" +
                    "不同 Android 版本存储路径与加密方式不同（WPA3/SAE 通常不可逆），读不到属正常。",
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }
        Panel(title = "已保存网络", subtitle = "共 ${rows.size}") {
            if (rows.isEmpty()) EmptyHint("点击读取后显示") else
                TableView(
                    headers = listOf("SSID", "密码/预共享密钥", "安全类型"),
                    rows = rows,
                    weights = listOf(1.4f, 1.6f, 1f)
                )
        }
        Panel(title = "日志") { LogPanel(logs.toList()) }
    }
}

private fun parseWifiConfig(text: String): List<List<String>> {
    val out = mutableListOf<List<String>>()
    if (text.contains("<string name=\"ConfigKey\">")) {
        // WifiConfigStore.xml 结构
        val ssidRe = Regex("<string name=\"SSID\">\"?([^\"<]*)\"?</string>")
        val pskRe = Regex("<string name=\"PreSharedKey\">\"?([^\"<]*)\"?</string>")
        val typeRe = Regex("<string name=\"SecurityType\">([^<]*)</string>")
        val ssids = ssidRe.findAll(text).map { it.groupValues[1] }.toList()
        val psks = pskRe.findAll(text).map { it.groupValues[1] }.toList()
        val types = typeRe.findAll(text).map { it.groupValues[1] }.toList()
        for (i in ssids.indices) {
            out.add(
                listOf(
                    ssids[i],
                    psks.getOrElse(i) { "" }.ifBlank { "（未保存/不可读）" },
                    types.getOrElse(i) { "-" }
                )
            )
        }
    } else {
        val re = Regex("network=\\{([^}]*)}", RegexOption.DOT_MATCHES_ALL)
        re.findAll(text).forEach { m ->
            val body = m.groupValues[1]
            fun f(k: String) = Regex("$k=(.*)").find(body)?.groupValues?.get(1)?.trim()?.trim('"')
            val ssid = f("ssid") ?: return@forEach
            val psk = f("psk") ?: f("password") ?: ""
            out.add(listOf(ssid, psk.ifBlank { "（开放/未保存）" }, if (psk.isBlank()) "OPEN" else "WPA-PSK"))
        }
    }
    return out
}

// ===================================================================== 防火墙配置

@Composable
fun FirewallScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var rules by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    val logs = remember { mutableStateListOf<String>() }
    var filter by remember { mutableStateOf("") }

    fun load() {
        loading = true
        scope.launch {
            val txt = withContext(Dispatchers.IO) {
                val a = RootShell.exec("iptables -L -n -v --line-numbers 2>&1 | head -200", 10000)
                val b = RootShell.exec("nft list ruleset 2>/dev/null | head -200", 10000)
                buildString {
                    appendLine("# iptables")
                    appendLine(a.text.ifBlank { "（空）" })
                    if (b.text.isNotBlank()) {
                        appendLine("# nftables")
                        appendLine(b.text)
                    }
                }
            }
            rules = txt
            loading = false
        }
    }

    ToolScreen(
        title = "防火墙配置",
        desc = "iptables/nftables 规则查看 · 模板 · 开关（需 root，写操作二次确认）",
        actions = { Btn(if (loading) "读取中…" else "刷新规则", onClick = { load() }, enabled = !loading) }
    ) {
        RootNotice()

        Panel(title = "规则") {
            Field("过滤（关键字）", filter, { filter = it })
            Spacer(Modifier.height(6.dp))
            if (rules.isBlank()) EmptyHint("点击刷新读取当前规则") else {
                val lines = rules.lines().filter { filter.isBlank() || it.contains(filter, true) }
                LogPanel(lines, maxHeight = 300)
            }
        }

        Panel(title = "快捷模板（只生成命令文本，不自动执行）") {
            listOf(
                "查看规则计数" to "iptables -L -n -v",
                "放行某端口" to "iptables -I INPUT -p tcp --dport 8080 -j ACCEPT",
                "查看 NAT" to "iptables -t nat -L -n -v",
            ).forEach { (k, v) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(k, style = MaterialTheme.typography.bodySmall, color = p.text, modifier = Modifier.width(120.dp))
                    Text(v, style = MaterialTheme.typography.bodySmall, color = p.muted, modifier = Modifier.weight(1f))
                    Btn("复制", onClick = {
                        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("cmd", v))
                        ToolCommon.toast(ctx, "已复制")
                    })
                }
            }
        }

        Panel(title = "执行自定义命令") {
            var cmd by remember { mutableStateOf("") }
            Field("命令（root 执行，请自行确认）", cmd, { cmd = it }, placeholder = "iptables -L -n")
            Spacer(Modifier.height(6.dp))
            Btn("执行", primary = true, onClick = { if (cmd.isNotBlank()) confirm = cmd })
        }

        Panel(title = "日志") { LogPanel(logs.toList()) }

        confirm?.let { cmd ->
            AlertDialog(
                onDismissRequest = { confirm = null },
                title = { Text("确认执行 root 命令？") },
                text = { Text(cmd, style = MaterialTheme.typography.bodySmall) },
                confirmButton = {
                    TextButton(onClick = {
                        confirm = null
                        scope.launch {
                            val r = withContext(Dispatchers.IO) { RootShell.exec(cmd, 15000) }
                            logs.add("$ " + cmd)
                            logs.add(r.text.take(500).ifBlank { "exit ${r.code}" })
                            addAlert(ctx, "防火墙", "执行了命令: " + cmd)
                        }
                    }) { Text("执行") }
                },
                dismissButton = { TextButton(onClick = { confirm = null }) { Text("取消") } },
            )
        }
    }
}

// ===================================================================== 安全自测

@Composable
fun SecurityScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    val items = remember { mutableStateListOf<Pair<String, String>>() } // 名称 to 结论
    var score by remember { mutableStateOf(0) }

    fun run() {
        if (running) return
        running = true; items.clear()
        scope.launch {
            val list = mutableListOf<Pair<String, String>>()
            val root = withContext(Dispatchers.IO) { RootShell.isRooted() }
            list.add("root 状态" to if (root) "已 root（便利但扩大攻击面）" else "未 root（更安全）")

            val adb = android.provider.Settings.Global.getInt(ctx.contentResolver, android.provider.Settings.Global.ADB_ENABLED, 0) == 1
            list.add("USB 调试" to if (adb) "已开启（建议关闭）" else "未开启")

            val dev = android.provider.Settings.Global.getInt(ctx.contentResolver, android.provider.Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
            list.add("开发者选项" to if (dev) "已开启" else "未开启")

            val km = ctx.getSystemService(android.content.Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
            list.add("锁屏" to if (km?.isDeviceSecure == true) "已设置安全锁" else "无锁屏（风险）")

            val enc = android.provider.Settings.Global.getString(ctx.contentResolver, "encrypted_state") ?: ""
            list.add("存储加密" to if (enc.contains("encrypted", true) || android.os.Build.VERSION.SDK_INT >= 30) "系统级默认加密" else "未知")

            val selinux = withContext(Dispatchers.IO) { RootShell.execSh("getenforce", 4000).text.ifBlank { "N/A" } }
            list.add("SELinux" to selinux)

            val patch = android.os.Build.VERSION.SECURITY_PATCH
            list.add("安全补丁" to (patch.ifBlank { "未知" }))

            val b = NetState.basics(ctx, IfaceStore.selectedName)
            list.add("当前网络" to (b.transport + " / " + b.ip.ifBlank { "无地址" }))

            val exposed = withContext(Dispatchers.IO) {
                com.wanmu.netdoctor.core.net.Conn.snapshot().count { it.state == "LISTEN" && it.local.startsWith("0.0.0.0") }
            }
            list.add("对外监听端口" to "$exposed 个（0.0.0.0 监听）")

            items.addAll(list)
            val bad = list.count { it.second.contains("风险") || it.second.contains("已 root") || it.second.contains("已开启") }
            score = (100 - bad * 12).coerceIn(0, 100)
            running = false
        }
    }

    ToolScreen(
        title = "安全自测",
        desc = "root / ADB / 锁屏 / 加密 / SELinux / 监听端口 自检",
        actions = { Btn(if (running) "检测中…" else "开始自检", onClick = { run() }, primary = true, enabled = !running) }
    ) {
        StatRow(listOf(Triple("安全分", if (items.isEmpty()) "-" else score.toString(), null), Triple("检查项", items.size.toString(), null)))
        Panel(title = "检查项") {
            if (items.isEmpty()) EmptyHint("开始后逐项检查") else
                items.forEach { (k, v) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Text(k, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(110.dp), color = p.text)
                        Text(v, style = MaterialTheme.typography.bodySmall, color = p.muted)
                    }
                }
        }
        Panel(title = "说明") {
            Text(
                "自测只读取系统状态，不修改任何设置。root/ADB 属双刃剑：便利但扩大攻击面，是否保留由你决定。",
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }
        ExportRow(
            ctx = ctx,
            baseName = "security",
            title = "安全自测",
            tables = { listOf(Exporter.Table("结果", listOf("检查项", "结论"), items.map { listOf(it.first, it.second) })) }
        )
    }
}

// ===================================================================== 日志审计

@Composable
fun LogAuditScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var keywords by remember { mutableStateOf("error,exception,denied,timeout,failed") }
    var limit by remember { mutableStateOf("1500") }
    var running by remember { mutableStateOf(false) }
    val hits = remember { mutableStateListOf<String>() }
    val logs = remember { mutableStateListOf<String>() }

    fun run() {
        if (running) return
        running = true; hits.clear(); logs.clear()
        scope.launch {
            try {
                val n = limit.toIntOrNull() ?: 1500
                val r = withContext(Dispatchers.IO) { RootShell.exec("logcat -d -t $n 2>/dev/null", 15000) }
                if (r.text.isBlank()) {
                    logs.add("logcat 读取为空：Android 10+ 普通应用只能读自身日志，全量需要 root")
                } else {
                    val keys = keywords.split(",", " ").map { it.trim().lowercase() }.filter { it.isNotBlank() }
                    val lines = r.text.lines()
                    logs.add("读取 ${lines.size} 行日志，关键字: ${keys.joinToString(",")}")
                    lines.filter { line -> keys.any { line.lowercase().contains(it) } }.forEach { hit ->
                        if (hits.size < 500) hits.add(hit.take(300))
                    }
                    logs.add("命中 ${hits.size} 条")
                }
            } catch (e: Throwable) {
                logs.add("异常: " + (e.message ?: ""))
            } finally {
                running = false
            }
        }
    }

    ToolScreen(
        title = "日志审计",
        desc = "logcat 关键字审计（全量需 root）",
        actions = { Btn(if (running) "读取中…" else "开始审计", onClick = { run() }, primary = true, enabled = !running) }
    ) {
        Panel(title = "参数") {
            Field("关键字（逗号分隔）", keywords, { keywords = it })
            Spacer(Modifier.height(6.dp))
            Field("读取最近行数", limit, { limit = it }, number = true)
        }
        Panel(title = "命中", subtitle = "共 ${hits.size} 条") {
            if (hits.isEmpty()) EmptyHint("开始后显示命中日志") else LogPanel(hits.toList(), maxHeight = 340)
        }
        Panel(title = "过程") { LogPanel(logs.toList(), maxHeight = 100) }
        ExportRow(
            ctx = ctx,
            baseName = "log_audit",
            title = "日志审计",
            tables = { listOf(Exporter.Table("命中", listOf("日志"), hits.map { listOf(it) })) }
        )
    }
}

// ===================================================================== 基线快照

@Composable
fun BaselineScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf("") }
    var diff by remember { mutableStateOf("") }
    val logs = remember { mutableStateListOf<String>() }

    fun snapshot(): String {
        val b = NetState.basics(ctx, IfaceStore.selectedName)
        val json = JSONObject()
        json.put("time", Fmt.dateTime())
        json.put("transport", b.transport)
        json.put("ip", b.ip)
        json.put("gateway", b.gateway)
        json.put("dns", JSONArray(b.dns))
        val routes = JSONArray()
        com.wanmu.netdoctor.core.net.Route.ipv4().forEach {
            routes.put(it.dest + "|" + it.gateway + "|" + it.mask + "|" + it.iface)
        }
        json.put("routes", routes)
        val arp = JSONArray()
        Arp.table().forEach { arp.put(it.ip + "|" + it.mac) }
        json.put("arp", arp)
        return json.toString(2)
    }

    ToolScreen(title = "基线快照", desc = "网络配置快照 · 与上次对比") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn("生成快照", primary = true, onClick = { current = snapshot() })
            Btn("保存为新基线", onClick = {
                if (current.isBlank()) current = snapshot()
                Prefs.put(ctx, "baseline", current)
                logs.add("已保存基线 " + Fmt.time())
            })
            Btn("与基线对比", onClick = {
                val old = Prefs.str(ctx, "baseline", "")
                if (old.isBlank()) logs.add("尚无基线，请先保存") else {
                    val now = if (current.isBlank()) snapshot() else current
                    val a = old.lines().toSet()
                    val b = now.lines().toSet()
                    val added = b - a
                    val removed = a - b
                    diff = buildString {
                        appendLine("新增 ${added.size} 行 / 移除 ${removed.size} 行")
                        added.forEach { appendLine("+ $it") }
                        removed.forEach { appendLine("- $it") }
                    }
                    logs.add("对比完成：+${added.size} -${removed.size}")
                }
            })
        }

        Panel(title = "当前快照") {
            if (current.isBlank()) EmptyHint("点击生成快照") else LogPanel(current.lines(), maxHeight = 240)
        }
        Panel(title = "差异") {
            if (diff.isBlank()) EmptyHint("与基线对比后显示差异") else LogPanel(diff.lines(), maxHeight = 240)
        }
        Panel(title = "日志") { LogPanel(logs.toList(), maxHeight = 100) }

        ExportRow(
            ctx = ctx,
            baseName = "baseline",
            title = "基线快照",
            tables = { listOf(Exporter.Table("差异", listOf("变更"), diff.lines().map { listOf(it) })) }
        )
    }
}

// ===================================================================== 摄像头扫描（合规版：仅指纹 + 已知凭据预览）

@Composable
fun CameraScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var cidr by remember(IfaceStore.selectedName) {
        val ip = NetState.basics(ctx, IfaceStore.selectedName).ip
        mutableStateOf(if (ip.contains('.')) ip.substringBeforeLast('.') + ".0/24" else "192.168.1.0/24")
    }
    val task = rememberLongTask()
    var progress by remember { mutableStateOf(0) }
    val found = remember { mutableStateListOf<List<String>>() }
    val logs = remember { mutableStateListOf<String>() }
    var rtspUser by remember { mutableStateOf("admin") }
    var rtspPwd by remember { mutableStateOf("") }

    fun start() {
        found.clear(); logs.clear(); progress = 0
        task.start {
            try {
                val hosts = Net.expandCidr(cidr)
                logs.add("扫描 ${hosts.size} 个地址的 80/554/8000 …")
                hosts.chunked(32).forEach { chunk ->
                    val res = kotlinx.coroutines.coroutineScope {
                        chunk.map { ip ->
                            async(Dispatchers.IO) {
                                val p80 = Net.tcpConnect(ip, 80, 500)
                                val p554 = Net.tcpConnect(ip, 554, 500)
                                val p8000 = Net.tcpConnect(ip, 8000, 400)
                                if (p80 < 0 && p554 < 0 && p8000 < 0) null else {
                                    var server = ""
                                    var vendor = "未知"
                                    if (p80 >= 0) {
                                        try {
                                            val client = okhttp3.OkHttpClient.Builder()
                                                .connectTimeout(1200, java.util.concurrent.TimeUnit.MILLISECONDS)
                                                .readTimeout(1500, java.util.concurrent.TimeUnit.MILLISECONDS)
                                                .build()
                                            val resp = client.newCall(
                                                okhttp3.Request.Builder().url("http://$ip/").build()
                                            ).execute()
                                            server = resp.header("Server") ?: ""
                                            resp.close()
                                            vendor = when {
                                                server.contains("Hikvision", true) || server.contains("webs", true) -> "海康威视"
                                                server.contains("Dahua", true) -> "大华"
                                                server.contains("uniview", true) || server.contains("Uniview", true) -> "宇视"
                                                server.contains("TP-LINK", true) || server.contains("TP-LINK", true) -> "普联/摄像头"
                                                server.contains("Boa", true) -> "通用嵌入式 Web"
                                                else -> if (server.isBlank()) "未知" else "通用"
                                            }
                                        } catch (_: Throwable) {
                                        }
                                    }
                                    listOf(
                                        ip,
                                        if (p80 >= 0) "80" else "-",
                                        if (p554 >= 0) "554" else "-",
                                        if (p8000 >= 0) "8000" else "-",
                                        vendor,
                                        server.take(40)
                                    )
                                }
                            }
                        }.awaitAll().filterNotNull()
                    }
                    found.addAll(res)
                    progress += chunk.size
                    delay(30)
                }
                logs.add("完成，发现 ${found.size} 个疑似设备")
            } catch (e: Throwable) {
                logs.add("异常: " + (e.message ?: ""))
            } finally {
                running = false
            }
        }
    }

    ToolScreen(
        title = "摄像头扫描",
        desc = "厂商指纹识别 · 已知凭据 RTSP 预览（不含批量升级/爆破）",
        actions = {
            Btn(
                task.label("开始扫描", "停止扫描"),
                onClick = { if (task.running) task.cancel() else start() },
                primary = !task.running,
                enabled = task.enabledForToggle()
            )
        }
    ) {
        Panel(title = "扫描范围") {
            Field("网段", cidr, { cidr = it })
            if (running) {
                Spacer(Modifier.height(6.dp))
                Text("已探测 $progress 个地址", style = MaterialTheme.typography.labelSmall, color = AppColors.accent)
            }
        }

        StatRow(
            listOf(
                Triple("疑似设备", found.size.toString(), null),
                Triple("RTSP(554)", found.count { it[2] == "554" }.toString(), null),
                Triple("HTTP(80)", found.count { it[1] == "80" }.toString(), null),
            )
        )

        Panel(title = "设备列表", subtitle = "指纹来自 HTTP Server 头，仅作初步判断") {
            if (found.isEmpty()) EmptyHint("开始扫描后显示设备卡片") else
                TableView(
                    headers = listOf("IP", "80", "554", "8000", "厂商", "Server"),
                    rows = found,
                    weights = listOf(1.1f, 0.4f, 0.4f, 0.5f, 0.9f, 1.4f),
                    maxHeight = 260
                )
        }

        Panel(title = "RTSP 预览（仅用你自己的账号密码）") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { Field("用户名", rtspUser, { rtspUser = it }) }
                Box(Modifier.weight(1f)) { Field("密码", rtspPwd, { rtspPwd = it }) }
            }
            Spacer(Modifier.height(6.dp))
            val target = found.firstOrNull { it[2] == "554" }?.get(0) ?: ""
            Btn("用系统播放器打开首选 RTSP", primary = true, enabled = target.isNotBlank(), onClick = {
                val url = "rtsp://" + (if (rtspUser.isNotBlank()) "$rtspUser:$rtspPwd@" else "") + target + ":554/"
                try {
                    val intent = android.content.Intent(
                        android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse(url)
                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    ctx.startActivity(android.content.Intent.createChooser(intent, "选择播放器").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Throwable) {
                    ToolCommon.toast(ctx, "没有可用的 RTSP 播放器")
                }
            })
            Spacer(Modifier.height(6.dp))
            Text(
                "本模块不包含授权批量升级、批量改密、固件下发、凭据爆破等能力（需求阶段已确认剔除）。" +
                    "只对你自己拥有或已获书面授权的设备使用。",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.warn
            )
        }

        Panel(title = "日志") { LogPanel(logs.toList()) }

        ExportRow(
            ctx = ctx,
            baseName = "camera",
            title = "摄像头扫描",
            tables = { listOf(Exporter.Table("设备", listOf("IP", "80", "554", "8000", "厂商", "Server"), found)) }
        )
    }
}
