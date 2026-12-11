package com.wanmu.netdoctor.tools

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.ui.graphics.vector.ImageVector

enum class ToolGroup(val label: String) {
    OVERVIEW("概览"),
    DIAGNOSE("诊断检测"),
    SPEED("速度测试"),
    ANALYSIS("网络分析"),
    MONITOR("监控运维"),
    SERVICE("网络服务"),
    REMOTE("远程工具"),
    UTIL("实用工具"),
    OPS("运维闭环"),
    SMART("智能系统"),
}

/**
 * 全量工具目录：42 个入口，与参考软件 V9.2 的分组一一对应。
 * batch: A = 无需 root，B = 需 root（含降级），C = 远程/外设/AI
 */
enum class Tool(
    val group: ToolGroup,
    val title: String,
    val desc: String,
    val icon: ImageVector,
    val batch: Char,
) {
    // 概览
    Workbench(ToolGroup.OVERVIEW, "工作台", "网络状态总览 · 本机信息 · 实时流量", Icons.Default.Home, 'A'),
    DeviceInfo(ToolGroup.OVERVIEW, "本机信息", "型号 / 系统 / CPU / 内存 / 存储 / 接口", Icons.Default.Info, 'A'),

    // 诊断检测
    Health(ToolGroup.DIAGNOSE, "网络健康", "一键综合检测：网卡 / 网关 / DNS / 外网 / 速度 / 链路", Icons.Default.CheckCircle, 'A'),
    Ping(ToolGroup.DIAGNOSE, "Ping 测试", "单个 / 持续 / 批量 / 网段 / TCP · 丢包与抖动", Icons.Default.PlayArrow, 'A'),
    Trace(ToolGroup.DIAGNOSE, "路由追踪", "逐跳时延 · IP 归属地定位 · 快速模式", Icons.Default.Place, 'A'),
    PortScan(ToolGroup.DIAGNOSE, "端口扫描", "TCP 探测 · Banner 识别 · 风险分级", Icons.Default.Search, 'A'),
    HostScan(ToolGroup.DIAGNOSE, "主机发现", "Ping/TCP/ARP · MAC 厂商 · WOL 唤醒", Icons.Default.List, 'A'),
    Camera(ToolGroup.DIAGNOSE, "摄像头扫描", "厂商指纹识别 · 已知凭据 RTSP 预览", Icons.Default.Face, 'B'),
    Security(ToolGroup.DIAGNOSE, "安全自测", "root / ADB / 锁屏 / 加密 / 暴露端口自检", Icons.Default.Lock, 'B'),
    LogAudit(ToolGroup.DIAGNOSE, "日志审计", "logcat 关键字审计 · 时间线", Icons.Default.MoreVert, 'B'),
    IpConflict(ToolGroup.DIAGNOSE, "IP 冲突检测", "ARP 表比对 · 同 IP 多 MAC 告警", Icons.Default.Warning, 'A'),

    // 速度测试
    SpeedWan(ToolGroup.SPEED, "外网测速", "HTTP 下载/上传采样 · 带宽评估 · 抖动", Icons.Default.Share, 'A'),
    SpeedLan(ToolGroup.SPEED, "内网测速", "内置 TCP 打流 · 兼容 iPerf3 · 双向", Icons.Default.Star, 'A'),
    Session(ToolGroup.SPEED, "会话测试", "高并发 TCP 连接压测 · 成功/失败趋势", Icons.Default.Call, 'A'),

    // 网络分析
    Capture(ToolGroup.ANALYSIS, "数据包抓包", "tcpdump · BPF 过滤 · PCAP 导入导出", Icons.Default.Create, 'B'),
    Dhcp(ToolGroup.ANALYSIS, "DHCP 检测", "Discover 探测 · 多服务器告警 · 租约", Icons.Default.Refresh, 'B'),
    Wifi(ToolGroup.ANALYSIS, "WiFi 分析", "2.4G/5G 扫描 · 信号排行 · 信道拥塞", Icons.Default.Notifications, 'A'),
    Protocol(ToolGroup.ANALYSIS, "协议分析", "连接快照 · 服务识别 · 进程 TOP", Icons.Default.MoreVert, 'A'),
    DnsBench(ToolGroup.ANALYSIS, "DNS 跑分", "UDP / DoH / DoT 公共 DNS 实测 · 延迟与成功率打分", Icons.Default.Refresh, 'A'),
    EdgePort(ToolGroup.ANALYSIS, "终端端口", "LLDP/CDP 邻居 · 定位接入交换机端口", Icons.Default.LocationOn, 'B'),

    // 监控运维
    Traffic(ToolGroup.MONITOR, "流量监控", "实时上下行 · 累计收发 · 吞吐曲线", Icons.Default.Share, 'A'),
    LinkMonitor(ToolGroup.MONITOR, "链路监控", "延迟曲线 · OK/WARN · 告警导出", Icons.Default.Favorite, 'A'),

    // 网络服务
    NetService(ToolGroup.SERVICE, "网络服务", "HTTP / FTP / TFTP 服务端 · 请求日志", Icons.Default.Build, 'C'),
    Firewall(ToolGroup.SERVICE, "防火墙配置", "规则查看 · 模板 · 开关（需 root）", Icons.Default.Lock, 'B'),

    // 远程工具
    Ssh(ToolGroup.REMOTE, "远程终端", "SSH / Telnet 多标签终端", Icons.Default.Send, 'C'),
    Rdp(ToolGroup.REMOTE, "远程桌面", "RDP 连接参数与历史", Icons.Default.Person, 'C'),
    Serial(ToolGroup.REMOTE, "串口调试", "USB-Serial / 蓝牙 SPP 收发", Icons.Default.Build, 'C'),

    // 实用工具
    Subnet(ToolGroup.UTIL, "子网计算", "IPv4/IPv6 · VLSM · 路由汇总 · 反掩码", Icons.Default.Edit, 'A'),
    IpInfo(ToolGroup.UTIL, "IP 信息检测", "本机地址 · 公网出口 · 归属地", Icons.Default.Place, 'A'),
    Mac(ToolGroup.UTIL, "MAC 地址", "OUI 厂商查询 · 格式转换 · ARP 表", Icons.Default.Star, 'A'),
    WifiPwd(ToolGroup.UTIL, "WiFi 密码", "读取本机已保存的 WiFi 配置（需 root）", Icons.Default.Lock, 'B'),
    RouteTable(ToolGroup.UTIL, "路由表", "IPv4/IPv6 路由 · 接口", Icons.Default.List, 'A'),
    ConnectTest(ToolGroup.UTIL, "连接测试", "TCP / HTTP / DNS / 代理连通性", Icons.Default.CheckCircle, 'A'),
    AppSettings(ToolGroup.UTIL, "本机设置", "主题 / 超时 / 导出路径 / API 配置", Icons.Default.Settings, 'A'),

    // 运维闭环
    Troubleshoot(ToolGroup.OPS, "一键排障", "场景化只读探测 → 最可能原因 + 处置动作", Icons.Default.Build, 'A'),
    Patrol(ToolGroup.OPS, "巡检任务", "批量 ICMP/TCP/HTTP 巡检 · 与上次对比", Icons.Default.DateRange, 'A'),
    Baseline(ToolGroup.OPS, "基线快照", "配置快照 · 差异比对", Icons.Default.Star, 'B'),
    AlertCenter(ToolGroup.OPS, "告警中心", "告警聚合 · 确认 · 导出", Icons.Default.Warning, 'A'),
    Report(ToolGroup.OPS, "报告工单", "生成交付报告 · CSV/JSON/HTML", Icons.Default.Email, 'A'),
    ConfigGen(ToolGroup.OPS, "配置生成", "华为/H3C/Cisco/锐捷 CLI 模板，只生成不下发", Icons.Default.Create, 'A'),

    // 智能系统
    AiAssistant(ToolGroup.SMART, "AI 智能助手", "可配置 OpenAI 兼容端点 · 结果解读", Icons.Default.Face, 'C'),
    Settings(ToolGroup.SMART, "系统设置", "黑洞/导出/清理/关于", Icons.Default.Settings, 'A'),
    About(ToolGroup.SMART, "关于和支持", "版本 · 权限说明 · 合规声明", Icons.Default.Info, 'A'),
    ;

    val id: String get() = name
}

object ToolCatalog {
    val all: List<Tool> = Tool.entries.toList()
    val groups: List<Pair<ToolGroup, List<Tool>>> =
        ToolGroup.entries.map { g -> g to all.filter { it.group == g } }
    fun byGroup(g: ToolGroup): List<Tool> = all.filter { it.group == g }
    val countA: Int get() = all.count { it.batch == 'A' }
    val countB: Int get() = all.count { it.batch == 'B' }
    val countC: Int get() = all.count { it.batch == 'C' }
}
