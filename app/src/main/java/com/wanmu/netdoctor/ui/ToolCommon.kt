package com.wanmu.netdoctor.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.wanmu.netdoctor.core.export.Exporter
import java.io.File

/** 通用导出与分享工具。 */
object ToolCommon {

    fun mimeOf(file: File): String = when (file.extension.lowercase()) {
        "csv" -> "text/csv"
        "json" -> "application/json"
        "html" -> "text/html"
        "txt", "conf", "cfg" -> "text/plain"
        "pcap" -> "application/vnd.tcpdump.pcap"
        else -> "application/octet-stream"
    }

    fun share(ctx: Context, file: File) {
        try {
            val uri: Uri = Exporter.uri(ctx, file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mimeOf(file)
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, file.name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, "导出 " + file.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(chooser)
        } catch (e: Throwable) {
            Toast.makeText(ctx, "导出失败: " + (e.message ?: ""), Toast.LENGTH_LONG).show()
        }
    }

    fun toast(ctx: Context, msg: String) {
        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
    }
}

/**
 * 三键导出条：CSV / JSON / HTML。tables 用 lambda 延迟构造，避免空结果时白算。
 */
@Composable
fun ExportRow(
    ctx: Context,
    baseName: String,
    title: String,
    tables: () -> List<Exporter.Table>,
    meta: () -> Map<String, String> = { emptyMap() },
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Btn("导出 CSV", onClick = {
            try {
                ToolCommon.share(ctx, Exporter.writeCsv(ctx, baseName, tables()))
            } catch (e: Throwable) {
                ToolCommon.toast(ctx, "导出失败: " + (e.message ?: ""))
            }
        })
        Btn("导出 JSON", onClick = {
            try {
                ToolCommon.share(ctx, Exporter.writeJson(ctx, baseName, tables(), meta()))
            } catch (e: Throwable) {
                ToolCommon.toast(ctx, "导出失败: " + (e.message ?: ""))
            }
        })
        Btn("导出 HTML", onClick = {
            try {
                ToolCommon.share(ctx, Exporter.writeHtml(ctx, baseName, title, tables(), meta()))
            } catch (e: Throwable) {
                ToolCommon.toast(ctx, "导出失败: " + (e.message ?: ""))
            }
        })
    }
}
