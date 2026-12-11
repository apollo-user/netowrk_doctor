package com.wanmu.netdoctor.tools

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.wanmu.netdoctor.ui.AppColors
import com.wanmu.netdoctor.ui.Chip
import com.wanmu.netdoctor.ui.EmptyHint
import com.wanmu.netdoctor.ui.LocalPalette
import com.wanmu.netdoctor.ui.Panel
import com.wanmu.netdoctor.ui.ToolScreen

/** 工具路由：42 个入口对应 42 个独立页面。 */
@Composable
fun ToolHost(tool: Tool) {
    when (tool) {
        // 概览
        Tool.Workbench -> WorkbenchScreen()
        Tool.DeviceInfo -> DeviceInfoScreen()

        // 诊断检测
        Tool.Health -> HealthScreen()
        Tool.Ping -> PingScreen()
        Tool.Trace -> TraceScreen()
        Tool.PortScan -> PortScanScreen()
        Tool.HostScan -> HostScanScreen()
        Tool.Camera -> CameraScreen()
        Tool.Security -> SecurityScreen()
        Tool.LogAudit -> LogAuditScreen()
        Tool.IpConflict -> IpConflictScreen()

        // 速度测试
        Tool.SpeedWan -> SpeedWanScreen()
        Tool.SpeedLan -> SpeedLanScreen()
        Tool.Session -> SessionScreen()

        // 网络分析
        Tool.Capture -> CaptureScreen()
        Tool.Dhcp -> DhcpScreen()
        Tool.Wifi -> WifiScreen()
        Tool.Protocol -> ProtocolScreen()
        Tool.DnsBench -> DnsBenchScreen()
        Tool.EdgePort -> EdgePortScreen()

        // 监控运维
        Tool.Traffic -> TrafficScreen()
        Tool.LinkMonitor -> LinkMonitorScreen()

        // 网络服务
        Tool.NetService -> NetServiceScreen()
        Tool.Firewall -> FirewallScreen()

        // 远程工具
        Tool.Ssh -> SshScreen()
        Tool.Rdp -> RdpScreen()
        Tool.Serial -> SerialScreen()

        // 实用工具
        Tool.Subnet -> SubnetScreen()
        Tool.IpInfo -> IpInfoScreen()
        Tool.Mac -> MacScreen()
        Tool.WifiPwd -> WifiPwdScreen()
        Tool.RouteTable -> RouteTableScreen()
        Tool.ConnectTest -> ConnectTestScreen()
        Tool.AppSettings -> AppSettingsScreen()

        // 运维闭环
        Tool.Troubleshoot -> TroubleshootScreen()
        Tool.Patrol -> PatrolScreen()
        Tool.Baseline -> BaselineScreen()
        Tool.AlertCenter -> AlertCenterScreen()
        Tool.Report -> ReportScreen()
        Tool.ConfigGen -> ConfigGenScreen()

        // 智能系统
        Tool.AiAssistant -> AiAssistantScreen()
        Tool.Settings -> SettingsScreen()
        Tool.About -> AboutScreen()
    }
}

@Composable
fun PlaceholderScreen(tool: Tool) {
    val p = LocalPalette.current
    ToolScreen(
        title = tool.title,
        desc = tool.desc,
        actions = {
            Chip(
                when (tool.batch) {
                    'A' -> "批次 A"
                    'B' -> "批次 B · 需 root"
                    else -> "批次 C"
                },
                when (tool.batch) {
                    'A' -> AppColors.ok
                    'B' -> AppColors.warn
                    else -> AppColors.primary
                },
                filled = true
            )
        }
    ) {
        Panel(title = "模块状态") {
            Text(
                "该模块已登记在目录中，交互页在对应批次实现。",
                style = MaterialTheme.typography.bodyMedium,
                color = p.text
            )
            Spacer(Modifier.height(6.dp))
            Text(
                when (tool.batch) {
                    'A' -> "批次 A：无需 root，普通权限即可运行。"
                    'B' -> "批次 B：优先使用 root；未授权时给出降级提示而不是崩溃。"
                    else -> "批次 C：远程/外设/AI，涉及第三方协议与端点。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }
        EmptyHint("功能待接入", 160)
    }
}
