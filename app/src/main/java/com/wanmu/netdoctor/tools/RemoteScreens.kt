package com.wanmu.netdoctor.tools

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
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
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.JSch
import com.wanmu.netdoctor.Prefs
import com.wanmu.netdoctor.core.export.Exporter
import com.wanmu.netdoctor.core.net.Net
import com.wanmu.netdoctor.core.net.NetState
import com.wanmu.netdoctor.core.util.Fmt
import com.wanmu.netdoctor.ui.AppColors
import com.wanmu.netdoctor.ui.Btn
import com.wanmu.netdoctor.ui.Chip
import com.wanmu.netdoctor.ui.EmptyHint
import com.wanmu.netdoctor.ui.ExportRow
import com.wanmu.netdoctor.ui.Field
import com.wanmu.netdoctor.ui.IfaceStore
import com.wanmu.netdoctor.ui.KV
import com.wanmu.netdoctor.ui.LocalPalette
import com.wanmu.netdoctor.ui.LogPanel
import com.wanmu.netdoctor.ui.Panel
import com.wanmu.netdoctor.ui.Segmented
import com.wanmu.netdoctor.ui.StatRow
import com.wanmu.netdoctor.ui.ToolCommon
import com.wanmu.netdoctor.ui.ToolScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID

// ===================================================================== 远程终端（SSH）

private data class SshResult(val ok: Boolean, val output: String)

@Composable
fun SshScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("22") }
    var user by remember { mutableStateOf("root") }
    var pwd by remember { mutableStateOf("") }
    var cmd by remember { mutableStateOf("uname -a") }
    var running by remember { mutableStateOf(false) }
    val logs = remember { mutableStateListOf<String>() }
    var lastOk by remember { mutableStateOf<Boolean?>(null) }

    fun run() {
        if (running || host.isBlank()) return
        running = true
        val portN = port.toIntOrNull() ?: 22
        scope.launch {
            logs.add("[${Fmt.time()}] 连接 $user@$host:$portN …")
            val r = withContext(Dispatchers.IO) {
                try {
                    val jsch = JSch()
                    val session = jsch.getSession(user, host, portN)
                    session.setPassword(pwd)
                    session.setConfig("StrictHostKeyChecking", "no")
                    session.timeout = 8000
                    session.connect(8000)
                    val ch = session.openChannel("exec") as ChannelExec
                    ch.setCommand(cmd)
                    ch.inputStream
                    ch.connect(5000)
                    val out = BufferedReader(InputStreamReader(ch.inputStream)).readText()
                    val err = BufferedReader(InputStreamReader(ch.errStream)).readText()
                    ch.disconnect()
                    session.disconnect()
                    SshResult(true, out + if (err.isNotBlank()) "\n[stderr]\n$err" else "")
                } catch (e: Throwable) {
                    SshResult(false, e.message ?: e.javaClass.simpleName)
                }
            }
            lastOk = r.ok
            logs.add("--- 输出 ---")
            r.output.lines().forEach { logs.add(it) }
            if (logs.size > 800) logs.subList(0, 200).clear()
            running = false
        }
    }

    ToolScreen(
        title = "远程终端",
        desc = "SSH 命令执行 · 主机密钥不校验（仅限可信内网）",
        actions = { Btn(if (running) "执行中…" else "连接并执行", onClick = { run() }, primary = true, enabled = !running) }
    ) {
        Panel(title = "连接参数") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(2f)) { Field("主机", host, { host = it }, placeholder = "192.168.1.1") }
                Box(Modifier.weight(1f)) { Field("端口", port, { port = it }, number = true) }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { Field("用户名", user, { user = it }) }
                Box(Modifier.weight(1f)) { Field("密码", pwd, { pwd = it }) }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "密码只保存在当前页面内存中，不写入磁盘；连接使用 InsecureSkipVerify 语义（不校验主机密钥），仅用于可信内网。",
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }

        Panel(title = "命令") {
            Field("命令", cmd, { cmd = it }, singleLine = false)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("uname -a", "ip a", "df -h", "free -m", "uptime").forEach {
                    Btn(it.take(8), onClick = { cmd = it })
                }
            }
        }

        StatRow(
            listOf(
                Triple("目标", if (host.isBlank()) "-" else "$host:$port", null),
                Triple("状态", when (lastOk) { true -> "成功"; false -> "失败"; else -> "未连接" }, null),
            )
        )

        Panel(title = "终端输出") { LogPanel(logs.toList(), maxHeight = 320) }

        ExportRow(
            ctx = ctx,
            baseName = "ssh_session",
            title = "SSH 会话",
            tables = { listOf(Exporter.Table("输出", listOf("行"), logs.map { listOf(it) })) }
        )
    }
}

// ===================================================================== 远程桌面

@Composable
fun RdpScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("3389") }
    var user by remember { mutableStateOf("Administrator") }
    var width by remember { mutableStateOf("1920") }
    var height by remember { mutableStateOf("1080") }
    var history by remember { mutableStateOf(loadRdpHistory(ctx)) }

    fun rdpBlob(): String = buildString {
        appendLine("full address:s:$host:$port")
        appendLine("username:s:$user")
        appendLine("desktopwidth:i:$width")
        appendLine("desktopheight:i:$height")
        appendLine("screen mode id:i:2")
        appendLine("authentication level:i:0")
    }

    ToolScreen(
        title = "远程桌面",
        desc = "RDP 连接参数管理 · 历史 · 唤起外部客户端",
        actions = { Btn("清空历史", onClick = { Prefs.put(ctx, "rdp_history", "[]"); history = emptyList() }) }
    ) {
        Panel(title = "连接参数") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(2f)) { Field("主机", host, { host = it }, placeholder = "192.168.1.10") }
                Box(Modifier.weight(1f)) { Field("端口", port, { port = it }, number = true) }
            }
            Spacer(Modifier.height(6.dp))
            Field("用户名", user, { user = it })
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { Field("宽", width, { width = it }, number = true) }
                Box(Modifier.weight(1f)) { Field("高", height, { height = it }, number = true) }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("保存到历史", primary = true, onClick = {
                    if (host.isBlank()) return@Btn
                    val arr = JSONArray(Prefs.str(ctx, "rdp_history", "[]"))
                    arr.put(JSONObject().apply {
                        put("host", host); put("port", port); put("user", user)
                        put("w", width); put("h", height); put("t", Fmt.dateTime())
                    })
                    Prefs.put(ctx, "rdp_history", arr.toString())
                    history = loadRdpHistory(ctx)
                })
                Btn("复制连接串", onClick = {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("rdp", rdpBlob()))
                    ToolCommon.toast(ctx, "已复制 RDP 参数")
                })
                Btn("尝试唤起客户端", onClick = {
                    val uri = "rdp://$host:$port"
                    try {
                        val i = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(uri))
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        ctx.startActivity(android.content.Intent.createChooser(i, "选择 RDP 客户端")
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (e: Throwable) {
                        ToolCommon.toast(ctx, "未安装 RDP 客户端（可装 Microsoft Remote Desktop）")
                    }
                })
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "本 App 未内置 RDP 协议栈：只管理与生成连接参数，并尝试唤起系统里已安装的 RDP 客户端。",
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }

        Panel(title = "历史记录", subtitle = "共 ${history.size} 条") {
            if (history.isEmpty()) EmptyHint("暂无历史。连接成功后自动记录（本版手动保存）。") else
                history.forEach { h ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${h.optString("user")}@${h.optString("host")}:${h.optString("port")}",
                                style = MaterialTheme.typography.bodyMedium, color = p.text)
                            Text(h.optString("t"), style = MaterialTheme.typography.labelSmall, color = p.muted)
                        }
                        Btn("填入", onClick = {
                            host = h.optString("host"); port = h.optString("port")
                            user = h.optString("user"); width = h.optString("w"); height = h.optString("h")
                        })
                    }
                }
        }

        Panel(title = "RDP 参数预览") {
            KV("地址", "$host:$port", mono = true)
            KV("用户", user)
            KV("分辨率", "$width x $height")
            Spacer(Modifier.height(6.dp))
            LogPanel(rdpBlob().lines(), maxHeight = 140)
        }
    }
}

private fun loadRdpHistory(ctx: Context): List<JSONObject> = try {
    val arr = JSONArray(Prefs.str(ctx, "rdp_history", "[]"))
    (0 until arr.length()).map { arr.getJSONObject(it) }.reversed()
} catch (_: Throwable) {
    emptyList()
}

// ===================================================================== 串口调试（蓝牙 SPP）

@SuppressLint("MissingPermission")
@Composable
fun SerialScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var connected by remember { mutableStateOf(false) }
    var socket by remember { mutableStateOf<BluetoothSocket?>(null) }
    var rx by remember { mutableStateOf("") }
    var tx by remember { mutableStateOf("") }
    var hex by remember { mutableStateOf(false) }
    var devices by remember { mutableStateOf(listOf<BluetoothDevice>()) }
    var target by remember { mutableStateOf<BluetoothDevice?>(null) }
    var reader by remember { mutableStateOf<Job?>(null) }
    val logs = remember { mutableStateListOf<String>() }

    fun loadDevices() {
        try {
            val adapter = BluetoothAdapter.getDefaultAdapter()
            if (adapter == null) {
                logs.add("本机无蓝牙适配器")
                return
            }
            if (!adapter.isEnabled) {
                logs.add("蓝牙未开启，请先在系统设置中打开")
                return
            }
            devices = adapter.bondedDevices?.toList() ?: emptyList()
            logs.add("已配对设备 ${devices.size} 个")
            if (devices.isEmpty()) logs.add("没有已配对设备。请先在系统蓝牙里配对串口模块（SPP）。")
        } catch (e: Throwable) {
            logs.add("读取设备失败: " + (e.message ?: ""))
        }
    }

    fun connect(dev: BluetoothDevice) {
        scope.launch(Dispatchers.IO) {
            try {
                val s = dev.createRfcommSocketToServiceRecord(UUID.fromString("00001101-0000-1000-8000-00805F9B34FB"))
                s.connect()
                socket = s
                connected = true
                logs.add("已连接 ${dev.name ?: dev.address}")
                reader = scope.launch(Dispatchers.IO) {
                    try {
                        val input = s.inputStream
                        val buf = ByteArray(1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            val text = if (hex) buf.copyOfRange(0, n).joinToString(" ") { String.format("%02X", it) }
                            else String(buf, 0, n, Charsets.UTF_8)
                            withContext(Dispatchers.Main) {
                                rx += text
                                if (rx.length > 8000) rx = rx.takeLast(6000)
                            }
                        }
                    } catch (e: Throwable) {
                        withContext(Dispatchers.Main) { logs.add("接收结束: " + (e.message ?: "")) }
                    }
                }
            } catch (e: Throwable) {
                withContext(Dispatchers.Main) {
                    logs.add("连接失败: " + (e.message ?: e.javaClass.simpleName))
                }
            }
        }
    }

    fun send() {
        val s = socket ?: return
        scope.launch(Dispatchers.IO) {
            try {
                val bytes = if (hex) {
                    tx.split(" ").filter { it.isNotBlank() }.map { it.toInt(16).toByte() }.toByteArray()
                } else tx.toByteArray()
                s.outputStream.write(bytes)
                s.outputStream.flush()
                withContext(Dispatchers.Main) { logs.add("发送 ${bytes.size} 字节") }
            } catch (e: Throwable) {
                withContext(Dispatchers.Main) { logs.add("发送失败: " + (e.message ?: "")) }
            }
        }
    }

    ToolScreen(
        title = "串口调试",
        desc = "蓝牙 SPP 串口收发（USB-Serial 需额外驱动库，本版未内置）",
        actions = { Btn("扫描已配对", onClick = { loadDevices() }) }
    ) {
        Panel(title = "设备") {
            if (devices.isEmpty()) EmptyHint("点击右上「扫描已配对」") else
                devices.forEach { d ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(d.name ?: "未命名", style = MaterialTheme.typography.bodyMedium, color = p.text)
                            Text(d.address, style = MaterialTheme.typography.labelSmall, color = p.muted)
                        }
                        Btn(if (connected) "已连接" else "连接", primary = true, enabled = !connected, onClick = { connect(d) })
                    }
                }
        }

        Panel(title = "收发") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Chip(if (connected) "已连接" else "未连接", if (connected) AppColors.ok else AppColors.muted)
                Spacer(Modifier.width(8.dp))
                Btn(if (hex) "HEX 模式" else "文本模式", onClick = { hex = !hex })
                Spacer(Modifier.width(8.dp))
                Btn("断开", onClick = {
                    try { socket?.close() } catch (_: Throwable) {}
                    reader?.cancel(); socket = null; connected = false
                })
            }
            Spacer(Modifier.height(6.dp))
            Field("发送内容", tx, { tx = it }, singleLine = false)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("发送", primary = true, enabled = connected, onClick = { send() })
                Btn("清空接收", onClick = { rx = "" })
                Btn("常用: AT", onClick = { tx = "AT\\r\\n" })
            }
        }

        Panel(title = "接收") {
            LogPanel(rx.lines(), maxHeight = 220)
        }

        Panel(title = "日志") { LogPanel(logs.toList(), maxHeight = 120) }

        Panel(title = "说明") {
            Text(
                "蓝牙 SPP（UUID 0x1101）走标准 SPP 协议；USB-Serial（CH340/CP2102/FTDI）需要 usb-serial-for-android 库与 USB 主机权限，" +
                    "本版未内置该库（避免引入 jitpack 依赖），如需可后续补。",
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }
    }
}

// ===================================================================== 网络服务（HTTP 文件服务）

@Composable
fun NetServiceScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var port by remember { mutableStateOf("8080") }
    var running by remember { mutableStateOf(false) }
    var server by remember { mutableStateOf<ServerSocket?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val logs = remember { mutableStateListOf<String>() }

    fun start() {
        if (running) return
        val pn = port.toIntOrNull() ?: 8080
        running = true
        job = scope.launch(Dispatchers.IO) {
            try {
                val ss = ServerSocket(pn)
                server = ss
                withContext(Dispatchers.Main) { logs.add("HTTP 服务已启动，端口 $pn") }
                while (running) {
                    val client = try { ss.accept() } catch (_: Throwable) { break }
                    scope.launch(Dispatchers.IO) {
                        try {
                            val reader = BufferedReader(InputStreamReader(client.getInputStream()))
                            val first = reader.readLine() ?: ""
                            var line = reader.readLine()
                            while (line != null && line.isNotBlank()) line = reader.readLine()
                            val path = first.split(" ").getOrNull(1) ?: "/"
                            withContext(Dispatchers.Main) { logs.add("请求 " + first.take(60)) }
                            val body = "<html><meta charset=utf-8><body style='font-family:sans-serif;background:#0b1020;color:#e5ecff'>" +
                                "<h2>NetworkDoctor 网络测试工具箱</h2><p>时间: ${Fmt.dateTime()}</p>" +
                                "<p>路径: $path</p><p>本服务仅用于局域网自测，请勿暴露到公网。</p></body></html>"
                            val resp = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
                                "Content-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body"
                            client.getOutputStream().write(resp.toByteArray())
                            client.getOutputStream().flush()
                        } catch (_: Throwable) {
                        } finally {
                            try { client.close() } catch (_: Throwable) {}
                        }
                    }
                }
            } catch (e: Throwable) {
                withContext(Dispatchers.Main) { logs.add("启动失败: " + (e.message ?: "")) }
            } finally {
                withContext(Dispatchers.Main) { running = false }
            }
        }
    }

    ToolScreen(
        title = "网络服务",
        desc = "HTTP 文件/状态服务（FTP/TFTP/DHCP/RADIUS 需另实现，本版先做 HTTP）",
        actions = {
            Btn(if (running) "停止" else "启动服务", primary = !running, onClick = {
                if (running) {
                    running = false
                    try { server?.close() } catch (_: Throwable) {}
                    job?.cancel()
                } else start()
            })
        }
    ) {
        Panel(title = "配置") {
            Field("监听端口", port, { port = it }, number = true)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Chip(if (running) "运行中" else "已停止", if (running) AppColors.ok else AppColors.muted)
                Spacer(Modifier.width(8.dp))
                Text(
                    NetState.basics(ctx, IfaceStore.selectedName).ip.ifBlank { "无地址" } + ":" + port,
                    style = MaterialTheme.typography.bodySmall,
                    color = p.text
                )
            }
        }

        Panel(title = "说明") {
            Text(
                "服务监听 0.0.0.0，局域网内均可访问。仅建议在可信网络使用；不要把端口映射到公网。" +
                    "HTTP 已实现，FTP/TFTP 为后续版本能力。",
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }

        Panel(title = "请求日志") { LogPanel(logs.toList(), maxHeight = 240) }
    }
}

// ===================================================================== AI 智能助手

@Composable
fun AiAssistantScreen() {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("请根据以下网络探测结果给出排障建议：") }
    var reply by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var attach by remember { mutableStateOf(true) }
    val base = Prefs.str(ctx, Prefs.KEY_AI_BASE, "")
    val key = Prefs.str(ctx, Prefs.KEY_AI_KEY, "")
    val model = Prefs.str(ctx, Prefs.KEY_AI_MODEL, "")
    val logs = remember { mutableStateListOf<String>() }

    fun send() {
        if (running) return
        if (base.isBlank() || key.isBlank() || model.isBlank()) {
            logs.add("未配置 AI 端点。请到「本机设置 → AI 端点」填写 Base URL / Key / 模型。")
            return
        }
        running = true; reply = ""; logs.clear()
        scope.launch {
            try {
                val b = NetState.basics(ctx, IfaceStore.selectedName)
                val context = if (attach) {
                    "\n\n[本机上下文]\n连接方式: ${b.transport}\n本机IP: ${b.ip}\n网关: ${b.gateway}\nDNS: ${b.dns.joinToString(",")}\n" +
                        "WiFi: ${if (b.wifi.connected) b.wifi.ssid + " " + b.wifi.rssi + "dBm" else "未连接"}"
                } else ""
                val payload = JSONObject().apply {
                    put("model", model)
                    put("messages", JSONArray().apply {
                        put(JSONObject().apply {
                            put("role", "system")
                            put("content", "你是网络运维助手，回答要短、可执行，给出命令与判断依据。")
                        })
                        put(JSONObject().apply {
                            put("role", "user")
                            put("content", input + context)
                        })
                    })
                }
                val text = withContext(Dispatchers.IO) {
                    try {
                        val client = okhttp3.OkHttpClient.Builder()
                            .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                            .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
                            .build()
                        val url = base.trimEnd('/') + "/chat/completions"
                        val body = payload.toString().toRequestBody("application/json".toMediaType())
                        val req = okhttp3.Request.Builder().url(url)
                            .header("Authorization", "Bearer $key")
                            .post(body).build()
                        client.newCall(req).execute().use { it.body?.string() ?: "" }
                    } catch (e: Throwable) {
                        "ERR: " + (e.message ?: "")
                    }
                }
                if (text.startsWith("ERR:")) {
                    reply = "请求失败：" + text
                } else {
                    try {
                        val o = JSONObject(text)
                        reply = o.getJSONArray("choices").getJSONObject(0)
                            .getJSONObject("message").optString("content", text)
                    } catch (_: Throwable) {
                        reply = text.take(4000)
                    }
                }
            } finally {
                running = false
            }
        }
    }

    ToolScreen(title = "AI 智能助手", desc = "OpenAI 兼容端点 · 结合本机探测结果给建议") {
        Panel(title = "端点状态") {
            KV("Base URL", base.ifBlank { "未配置" })
            KV("模型", model.ifBlank { "未配置" })
            KV("Key", if (key.isBlank()) "未配置" else "已配置（" + key.take(4) + "***）")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Btn(if (attach) "附带本机上下文：开" else "附带本机上下文：关", onClick = { attach = !attach })
            }
        }

        Panel(title = "提问") {
            Field("问题", input, { input = it }, singleLine = false)
            Spacer(Modifier.height(6.dp))
            Btn(if (running) "请求中…" else "发送", primary = true, enabled = !running, onClick = { send() })
        }

        Panel(title = "回复") {
            if (reply.isBlank()) EmptyHint("配置端点后提问，或先用左侧其它工具采集数据再让 AI 解读") else
                Text(reply, style = MaterialTheme.typography.bodySmall, color = p.text)
        }

        Panel(title = "日志") { LogPanel(logs.toList(), maxHeight = 100) }
    }
}

private typealias Job = kotlinx.coroutines.Job
