package com.wanmu.netdoctor.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.wanmu.netdoctor.core.net.NetIfaces
import androidx.compose.runtime.mutableStateListOf

/**
 * 全局网卡选择：所有「本机 IP / 网卡」相关页面统一读取这里。
 * 默认顺序按用户要求：WLAN → 移动数据 → 其他。
 */
object IfaceStore {

    private val _items = mutableStateListOf<NetIfaces.If>()
    val items: List<NetIfaces.If> get() = _items

    var selectedName by mutableStateOf<String?>(null)
        private set

    var selected by mutableStateOf<NetIfaces.If?>(null)
        private set

    fun refresh(ctx: Context) {
        val list = try {
            NetIfaces.list(ctx)
        } catch (_: Throwable) {
            emptyList()
        }
        _items.clear()
        _items.addAll(list)
        val keep = list.firstOrNull { it.name == selectedName }
        val pick = keep ?: NetIfaces.pickDefault(list)
        selected = pick
        selectedName = pick?.name
    }

    fun select(name: String) {
        selectedName = name
        selected = _items.firstOrNull { it.name == name } ?: selected
    }

    val shortLabel: String
        get() = selected?.let { it.type + " · " + it.name } ?: "选择网卡"

    val ipOrDash: String
        get() = selected?.let { it.ipv4.ifBlank { it.ipv6.ifBlank { "无地址" } } } ?: "-"

    /** 所选网卡对应的网段（按真实掩码推导，不假设 /24）。 */
    val cidr: String
        get() = selected?.cidr.orEmpty()

    val ipv4: String
        get() = selected?.ipv4.orEmpty()

    val gateway: String
        get() = selected?.gateway.orEmpty()

    val dns: String
        get() = selected?.dns?.firstOrNull().orEmpty()
}

@Composable
fun IfaceChip(modifier: Modifier = Modifier, compact: Boolean = true) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    var expanded by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (IfaceStore.items.isEmpty()) IfaceStore.refresh(ctx)
    }

    val sel = IfaceStore.selected

    Box(modifier) {
        Row(
            Modifier
                .background(p.panelAlt, RoundedCornerShape(8.dp))
                .clickable { expanded = true }
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (compact) (sel?.type ?: "网卡") else (sel?.type ?: "网卡") + " · " + (sel?.ipv4?.ifBlank { sel?.ipv6 } ?: "-"),
                style = MaterialTheme.typography.labelSmall,
                color = if (sel != null) AppColors.accent else p.muted,
                maxLines = 1
            )
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Default.Refresh, contentDescription = "切换网卡", tint = p.muted, modifier = Modifier.size(12.dp))
        }

        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (IfaceStore.items.isEmpty()) {
                DropdownMenuItem(
                    text = { Text("未发现可用网络（检查 WiFi/数据开关）", style = MaterialTheme.typography.bodySmall) },
                    onClick = { expanded = false }
                )
            }
            IfaceStore.items.forEach { it ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(
                                (if (it.name == IfaceStore.selectedName) "✓ " else "") + it.type + " · " + it.name,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                it.ipv4.ifBlank { it.ipv6.ifBlank { "无地址" } } +
                                    (if (it.gateway.isNotBlank()) "  网关 " + it.gateway else ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = p.muted,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    },
                    onClick = {
                        IfaceStore.select(it.name)
                        expanded = false
                    }
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("刷新网卡列表", style = MaterialTheme.typography.bodySmall) },
                onClick = {
                    IfaceStore.refresh(ctx)
                    expanded = false
                }
            )
        }
    }
}
