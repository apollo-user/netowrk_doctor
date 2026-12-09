package com.wanmu.netdoctor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.wanmu.netdoctor.core.shell.RootShell
import com.wanmu.netdoctor.tools.Tool
import com.wanmu.netdoctor.tools.ToolCatalog
import com.wanmu.netdoctor.tools.ToolGroup
import com.wanmu.netdoctor.tools.ToolHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

val LocalRoot = staticCompositionLocalOf<Boolean?> { null }

@Composable
fun AppShell() {
    val ctx = LocalContext.current
    var current by remember { mutableStateOf(Tool.Workbench) }
    var rootState by remember { mutableStateOf<Boolean?>(null) }
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    LaunchedEffect(Unit) {
        rootState = withContext(Dispatchers.IO) { RootShell.isRooted() }
    }

    CompositionLocalProvider(LocalRoot provides rootState) {
        // 底色铺满整个窗口（包括状态栏/导航栏区域），内容整体避开系统栏。
        // targetSdk 35 在 Android 15+ 强制 edge-to-edge，不自己处理 insets 就会被状态栏盖住。
        Box(Modifier.fillMaxSize().background(LocalPalette.current.bg)) {
            BoxWithConstraints(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
            val wide = maxWidth >= 900.dp
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    Sidebar(
                        current = current,
                        rootState = rootState,
                        modifier = Modifier.width(240.dp).fillMaxHeight(),
                        onSelect = { current = it },
                    )
                    Box(Modifier.weight(1f).fillMaxHeight()) { ToolHost(current) }
                }
            } else {
                // Material3 抽屉：自带边缘滑动开合与硬件加速动画，替代手写遮罩。
                ModalNavigationDrawer(
                    drawerState = drawerState,
                    gesturesEnabled = true,
                    scrimColor = Color.Black.copy(alpha = 0.5f),
                    drawerContent = {
                        ModalDrawerSheet(
                            modifier = Modifier.width(288.dp).fillMaxHeight(),
                            drawerContainerColor = LocalPalette.current.bg,
                            drawerContentColor = LocalPalette.current.text,
                        ) {
                            Sidebar(
                                current = current,
                                rootState = rootState,
                                modifier = Modifier.fillMaxSize(),
                                onSelect = {
                                    current = it
                                    scope.launch { drawerState.close() }
                                },
                            )
                        }
                    }
                ) {
                    Column(Modifier.fillMaxSize()) {
                        CompactTopBar(
                            title = current.title,
                            rootState = rootState,
                            onMenu = { scope.launch { drawerState.open() } },
                        )
                        Box(Modifier.weight(1f).fillMaxWidth()) { ToolHost(current) }
                    }
                }
                BackHandler(enabled = drawerState.isOpen) {
                    scope.launch { drawerState.close() }
                }
            }
            }
        }
    }
}

@Composable
private fun CompactTopBar(title: String, rootState: Boolean?, onMenu: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .background(p.panel)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(34.dp)
                .background(p.panelAlt, RoundedCornerShape(8.dp))
                .clickable { onMenu() },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Menu, contentDescription = "菜单", tint = p.text)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = p.text)
            Text("网络测试工具箱 V1.0.9", style = MaterialTheme.typography.labelSmall, color = p.muted)
        }
        IfaceChip(compact = true)
        Spacer(Modifier.width(6.dp))
        RootBadge(rootState)
    }
}

@Composable
fun RootBadge(rootState: Boolean?) {
    val text = when (rootState) {
        true -> "root"
        false -> "无 root"
        null -> "…"
    }
    val color = when (rootState) {
        true -> AppColors.ok
        false -> AppColors.muted
        null -> AppColors.muted
    }
    Chip(text, color)
}

@Composable
fun Sidebar(
    current: Tool,
    rootState: Boolean?,
    modifier: Modifier = Modifier,
    onSelect: (Tool) -> Unit,
) {
    val p = LocalPalette.current
    Column(
        modifier
            .background(p.panel)
            .border(1.dp, p.border)
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text("网络测试工具箱", style = MaterialTheme.typography.titleMedium, color = p.text)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("V1.0.9", style = MaterialTheme.typography.labelSmall, color = p.muted)
                Spacer(Modifier.width(8.dp))
                RootBadge(rootState)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "${ToolCatalog.all.size} 个模块 · A${ToolCatalog.countA} / B${ToolCatalog.countB} / C${ToolCatalog.countC}",
                style = MaterialTheme.typography.labelSmall,
                color = p.muted
            )
            Spacer(Modifier.height(8.dp))
            IfaceChip(compact = false)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
        LazyColumn(Modifier.fillMaxSize().padding(bottom = 12.dp)) {
            ToolCatalog.groups.forEach { (group, tools) ->
                item(key = "g_" + group.name) {
                    GroupHeader(group)
                }
                items(tools, key = { it.name }) { tool ->
                    SidebarItem(tool, tool == current) { onSelect(tool) }
                }
            }
        }
    }
}

@Composable
private fun GroupHeader(group: ToolGroup) {
    Row(
        Modifier.fillMaxWidth().padding(start = 14.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            group.label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = AppColors.accent.copy(alpha = 0.85f)
        )
    }
}

@Composable
private fun SidebarItem(tool: Tool, selected: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 1.dp)
            .background(if (selected) AppColors.primary.copy(alpha = 0.16f) else Color.Transparent, RoundedCornerShape(7.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            tool.icon,
            contentDescription = null,
            tint = if (selected) AppColors.accent else p.muted,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            tool.title,
            style = MaterialTheme.typography.bodyMedium,
            color = if (selected) p.text else p.muted,
            modifier = Modifier.weight(1f)
        )
        if (tool.batch == 'B' || tool.batch == 'C') {
            Text(
                tool.batch.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = if (tool.batch == 'B') AppColors.warn else AppColors.muted
            )
        }
    }
}
