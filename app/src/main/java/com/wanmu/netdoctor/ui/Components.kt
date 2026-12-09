package com.wanmu.netdoctor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// ---------------------------------------------------------------- 基础容器

@Composable
fun Panel(
    title: String? = null,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: @Composable (RowScope.() -> Unit)? = null,
    contentPadding: Int = 12,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalPalette.current
    Column(
        modifier = modifier
            .background(p.panel, RoundedCornerShape(12.dp))
            .border(1.dp, p.border, RoundedCornerShape(12.dp))
            .padding(contentPadding.dp)
    ) {
        if (title != null) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, color = p.text)
                    if (subtitle != null) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = p.muted)
                    }
                }
                if (trailing != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        trailing()
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        content()
    }
}

@Composable
fun ToolHeader(
    title: String,
    desc: String,
    actions: @Composable (RowScope.() -> Unit)? = null,
) {
    val p = LocalPalette.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = p.text)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = p.muted, maxLines = 2)
        }
        if (actions != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                actions()
            }
        }
    }
}

/** 可滚动页面骨架：所有工具页统一用它，保证窄屏可用。 */
@Composable
fun ToolScreen(
    title: String,
    desc: String,
    actions: @Composable (RowScope.() -> Unit)? = null,
    scrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalPalette.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        ToolHeader(title, desc, actions)
        if (scrollable) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) { content() }
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) { content() }
        }
    }
}

@Composable
fun Chip(text: String, color: Color, filled: Boolean = false) {
    val c = if (filled) color.copy(alpha = 0.18f) else Color.Transparent
    Box(
        Modifier
            .background(c, RoundedCornerShape(6.dp))
            .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

@Composable
fun StatTile(label: String, value: String, unit: String? = null, color: Color? = null) {
    val p = LocalPalette.current
    Column(
        Modifier
            .background(p.panelAlt, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = p.muted, maxLines = 1)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                value,
                style = MaterialTheme.typography.titleMedium,
                color = color ?: p.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (unit != null) {
                Spacer(Modifier.width(3.dp))
                Text(unit, style = MaterialTheme.typography.labelSmall, color = p.muted)
            }
        }
    }
}

@Composable
fun StatRow(items: List<Triple<String, String, String?>>) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        items.forEach { (label, value, unit) ->
            Box(Modifier.weight(1f)) { StatTile(label, value, unit) }
        }
    }
}

@Composable
fun KV(label: String, value: String, mono: Boolean = false, valueColor: Color? = null) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = p.muted, modifier = Modifier.width(96.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = valueColor ?: p.text,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
fun Btn(
    text: String,
    onClick: () -> Unit,
    primary: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val colors = if (primary) {
        ButtonDefaults.buttonColors(containerColor = AppColors.primary, contentColor = Color.White)
    } else {
        ButtonDefaults.outlinedButtonColors(contentColor = LocalPalette.current.text)
    }
    val shape = RoundedCornerShape(8.dp)
    if (primary) {
        Button(
            onClick = onClick,
            enabled = enabled,
            shape = shape,
            colors = colors,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            modifier = modifier.height(36.dp)
        ) { Text(text, style = MaterialTheme.typography.bodyMedium) }
    } else {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            shape = shape,
            colors = colors,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = modifier.height(36.dp)
        ) { Text(text, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    number: Boolean = false,
    singleLine: Boolean = true,
) {
    val p = LocalPalette.current
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        placeholder = placeholder?.let { { Text(it, style = MaterialTheme.typography.bodySmall) } },
        singleLine = singleLine,
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = p.text),
        shape = RoundedCornerShape(8.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = p.panelAlt,
            unfocusedContainerColor = p.panelAlt,
            disabledContainerColor = p.panelAlt,
            focusedTextColor = p.text,
            unfocusedTextColor = p.text,
            focusedIndicatorColor = AppColors.primary,
            unfocusedIndicatorColor = p.border,
            focusedLabelColor = AppColors.primary,
            unfocusedLabelColor = p.muted,
        ),
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .background(p.panelAlt, RoundedCornerShape(8.dp))
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        options.forEachIndexed { i, s ->
            val on = i == selected
            Box(
                Modifier
                    .background(if (on) AppColors.primary else Color.Transparent, RoundedCornerShape(6.dp))
                    .clickable { onSelect(i) }
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    s,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (on) Color.White else p.muted
                )
            }
        }
    }
}

@Composable
fun EmptyHint(text: String, height: Int = 120) {
    val p = LocalPalette.current
    Box(
        Modifier.fillMaxWidth().height(height.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = p.muted)
    }
}

/**
 * 日志面板。注意：外层 ToolScreen 已经是可滚动容器，这里不再嵌套 verticalScroll
 * （嵌套同向滚动容器会让手势分发变复杂、并显著抬高每帧测量成本，是实测卡顿来源之一）。
 * 只渲染最后 maxLines 行，其余用一行提示兜底；完整内容走「导出」。
 */
@Composable
fun LogPanel(lines: List<String>, modifier: Modifier = Modifier, maxHeight: Int = 180, maxLines: Int = 10) {
    val p = LocalPalette.current
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp, max = maxHeight.dp)
            .background(Color(0xFF080D18), RoundedCornerShape(8.dp))
            .border(1.dp, p.border, RoundedCornerShape(8.dp))
            .padding(8.dp)
    ) {
        if (lines.isEmpty()) {
            Text("暂无日志", style = MaterialTheme.typography.bodySmall, color = p.muted)
        } else {
            val shown = lines.takeLast(maxLines)
            Column {
                if (lines.size > maxLines) {
                    Text(
                        "… 仅显示最后 $maxLines 行 / 共 ${lines.size} 行",
                        style = MaterialTheme.typography.labelSmall,
                        color = p.muted
                    )
                }
                shown.forEach {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                        color = p.text,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * 表格。同样不内嵌滚动：只渲染前 maxRows 行，超出部分给提示。
 * 需要翻看全部数据请用该页的「导出 CSV」。
 */
@Composable
fun TableView(
    headers: List<String>,
    rows: List<List<String>>,
    weights: List<Float>? = null,
    maxHeight: Int = 320,
    maxRows: Int = 12,
) {
    val p = LocalPalette.current
    val w = weights ?: List(headers.size) { 1f }
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight.dp)
            .background(p.panelAlt, RoundedCornerShape(8.dp))
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(p.panel, RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            headers.forEachIndexed { i, h ->
                Text(
                    h,
                    style = MaterialTheme.typography.labelSmall,
                    color = p.muted,
                    modifier = Modifier.weight(w.getOrElse(i) { 1f })
                )
            }
        }
        HorizontalDivider(color = p.border)
        Column {
            rows.take(maxRows).forEachIndexed { idx, r ->
                if (idx % 2 == 1) {
                    Row(Modifier.fillMaxWidth().background(Color(0x0A3B82F6)).padding(horizontal = 8.dp, vertical = 5.dp)) {
                        r.forEachIndexed { i, c ->
                            Text(
                                c,
                                style = MaterialTheme.typography.bodySmall,
                                color = p.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(w.getOrElse(i) { 1f })
                            )
                        }
                    }
                } else {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp)) {
                        r.forEachIndexed { i, c ->
                            Text(
                                c,
                                style = MaterialTheme.typography.bodySmall,
                                color = p.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(w.getOrElse(i) { 1f })
                            )
                        }
                    }
                }
            }
            if (rows.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    Text("暂无数据", style = MaterialTheme.typography.bodySmall, color = p.muted)
                }
            } else if (rows.size > maxRows) {
                Text(
                    "… 共 ${rows.size} 条，显示前 $maxRows 条（导出查看全部）",
                    style = MaterialTheme.typography.labelSmall,
                    color = p.muted,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
fun ProgressRow(label: String, percent: Float, color: Color = AppColors.primary) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = p.muted, modifier = Modifier.weight(1f))
            Text("${percent.toInt()}%", style = MaterialTheme.typography.bodySmall, color = p.text)
        }
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .background(p.border, RoundedCornerShape(3.dp))
        ) {
            Box(
                Modifier
                    .fillMaxWidth(min(1f, max(0f, percent / 100f)))
                    .height(6.dp)
                    .background(color, RoundedCornerShape(3.dp))
            )
        }
    }
}

@Composable
fun Loading(label: String = "执行中…") {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = AppColors.accent)
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, color = LocalPalette.current.muted)
    }
}

// ---------------------------------------------------------------- 图表（Canvas 自绘）

data class Series(val name: String, val points: List<Float>, val color: Color)

@Composable
fun LineChart(
    series: List<Series>,
    modifier: Modifier = Modifier,
    height: Int = 140,
    yMax: Float? = null,
    valueFormat: (Float) -> String = { it.toInt().toString() },
) {
    val p = LocalPalette.current
    val all = series.flatMap { it.points }
    val top = yMax ?: (all.maxOrNull() ?: 1f).coerceAtLeast(1f)
    Column(modifier) {
        Row(Modifier.fillMaxWidth()) {
            Text(valueFormat(top), style = MaterialTheme.typography.labelSmall, color = p.muted)
            Spacer(Modifier.weight(1f))
            series.forEach {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).background(it.color, RoundedCornerShape(3.dp)))
                    Spacer(Modifier.width(4.dp))
                    Text(it.name, style = MaterialTheme.typography.labelSmall, color = p.muted)
                    Spacer(Modifier.width(8.dp))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Canvas(Modifier.fillMaxWidth().height(height.dp)) {
            val wpx = size.width
            val hpx = size.height
            // 网格
            for (i in 0..4) {
                val y = hpx * i / 4f
                drawLine(p.border.copy(alpha = 0.45f), Offset(0f, y), Offset(wpx, y), strokeWidth = 1f)
            }
            for (i in 0..5) {
                val x = wpx * i / 5f
                drawLine(p.border.copy(alpha = 0.25f), Offset(x, 0f), Offset(x, hpx), strokeWidth = 1f)
            }
            series.forEach { s ->
                val pts = s.points
                if (pts.size < 2) return@forEach
                val path = Path()
                val fill = Path()
                val step = wpx / (pts.size - 1).toFloat()
                pts.forEachIndexed { i, v ->
                    val x = step * i
                    val y = hpx - (v.coerceIn(0f, top) / top) * hpx
                    if (i == 0) {
                        path.moveTo(x, y)
                        fill.moveTo(x, hpx)
                        fill.lineTo(x, y)
                    } else {
                        path.lineTo(x, y)
                        fill.lineTo(x, y)
                    }
                }
                fill.lineTo(wpx, hpx)
                fill.close()
                drawPath(fill, s.color.copy(alpha = 0.12f))
                drawPath(path, s.color, style = Stroke(width = 2f, cap = StrokeCap.Round))
                pts.lastOrNull()?.let { last ->
                    val x = wpx
                    val y = hpx - (last.coerceIn(0f, top) / top) * hpx
                    drawCircle(s.color, radius = 3f, center = Offset(x, y))
                }
            }
        }
    }
}

@Composable
fun BarChart(
    items: List<Pair<String, Float>>,
    modifier: Modifier = Modifier,
    height: Int = 140,
    color: Color = AppColors.primary,
    maxValue: Float? = null,
    labelFormat: (Float) -> String = { it.toInt().toString() },
) {
    val p = LocalPalette.current
    val top = maxValue ?: (items.maxOfOrNull { it.second } ?: 1f).coerceAtLeast(1f)
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(height.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items.take(16).forEach { (label, v) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(labelFormat(v), style = MaterialTheme.typography.labelSmall, color = p.muted, maxLines = 1)
                    Spacer(Modifier.height(2.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(((v.coerceAtLeast(0f) / top) * (height - 28)).coerceAtLeast(2f).dp)
                            .background(color, RoundedCornerShape(3.dp))
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(label, style = MaterialTheme.typography.labelSmall, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun RadarChart(labels: List<String>, values: List<Float>, modifier: Modifier = Modifier, size: Int = 200) {
    val p = LocalPalette.current
    // 维度不足时直接返回占位，不能 coerceAtLeast(3)——那会让 n 大于实际列表长度，
    // 后续 values[i] 越界（网络健康逐项检测时就会命中，表现为检测中闪退）。
    val n = min(labels.size, values.size)
    if (n < 3) {
        Box(modifier.fillMaxWidth().height(size.dp), contentAlignment = Alignment.Center) {
            Text(
                "维度不足（当前 $n 项，至少 3 项）",
                style = MaterialTheme.typography.bodySmall,
                color = p.muted
            )
        }
        return
    }
    Canvas(modifier.fillMaxWidth().height(size.dp)) {
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val r = min(cx, cy) * 0.72f
        // 圈
        for (ring in 1..4) {
            val rr = r * ring / 4f
            val path = Path()
            for (i in 0 until n) {
                val a = (-Math.PI / 2 + 2 * Math.PI * i / n).toFloat()
                val x = cx + rr * cos(a)
                val y = cy + rr * sin(a)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawPath(path, p.border.copy(alpha = 0.5f), style = Stroke(width = 1f))
        }
        // 轴
        for (i in 0 until n) {
            val a = (-Math.PI / 2 + 2 * Math.PI * i / n).toFloat()
            drawLine(p.border.copy(alpha = 0.35f), Offset(cx, cy), Offset(cx + r * cos(a), cy + r * sin(a)), 1f)
        }
        // 数据
        val path = Path()
        for (i in 0 until n) {
            val v = values[i].coerceIn(0f, 1f)
            val a = (-Math.PI / 2 + 2 * Math.PI * i / n).toFloat()
            val x = cx + r * v * cos(a)
            val y = cy + r * v * sin(a)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, AppColors.accent.copy(alpha = 0.25f))
        drawPath(path, AppColors.accent, style = Stroke(width = 2f))
        for (i in 0 until n) {
            val v = values[i].coerceIn(0f, 1f)
            val a = (-Math.PI / 2 + 2 * Math.PI * i / n).toFloat()
            drawCircle(AppColors.accent, 3f, Offset(cx + r * v * cos(a), cy + r * v * sin(a)))
        }
    }
}

@Composable
fun Gauge(percent: Float, label: String, modifier: Modifier = Modifier, size: Int = 130) {
    val p = LocalPalette.current
    Box(modifier.size(size.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 10.dp.toPx()
            val r = (min(this.size.width, this.size.height) - stroke) / 2f
            drawCircle(p.border, radius = r, style = Stroke(width = stroke))
            val sweep = 360f * (percent.coerceIn(0f, 100f) / 100f)
            drawArc(
                color = when {
                    percent >= 80f -> AppColors.ok
                    percent >= 60f -> AppColors.warn
                    else -> AppColors.err
                },
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                percent.toInt().toString(),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = p.text
            )
            Text(label, style = MaterialTheme.typography.labelSmall, color = p.muted)
        }
    }
}
