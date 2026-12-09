package com.wanmu.netdoctor.core.export

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.wanmu.netdoctor.core.util.Fmt
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 统一导出：CSV / JSON / HTML / TXT。
 * PDF 不内置二进制生成器，导出 HTML 后可用系统「打印为 PDF」，避免引入重型依赖。
 */
object Exporter {

    data class Table(val title: String, val headers: List<String>, val rows: List<List<String>>)

    private fun dir(ctx: Context): File {
        val d = File(ctx.cacheDir, "exports")
        if (!d.exists()) d.mkdirs()
        return d
    }

    fun file(ctx: Context, name: String): File = File(dir(ctx), name)

    fun uri(ctx: Context, f: File): Uri =
        FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)

    fun writeCsv(ctx: Context, baseName: String, tables: List<Table>): File {
        val f = file(ctx, baseName + "_" + Fmt.fileStamp() + ".csv")
        f.bufferedWriter().use { w ->
            tables.forEachIndexed { idx, t ->
                if (idx > 0) w.appendLine()
                w.appendLine(t.title)
                w.appendLine(t.headers.joinToString(",") { escape(it) })
                t.rows.forEach { r -> w.appendLine(r.joinToString(",") { escape(it) }) }
            }
        }
        return f
    }

    fun writeJson(ctx: Context, baseName: String, tables: List<Table>, meta: Map<String, String> = emptyMap()): File {
        val f = file(ctx, baseName + "_" + Fmt.fileStamp() + ".json")
        val root = JSONObject()
        root.put("app", "NetworkDoctor")
        root.put("time", Fmt.dateTime())
        meta.forEach { (k, v) -> root.put(k, v) }
        val arr = JSONArray()
        tables.forEach { t ->
            val o = JSONObject()
            o.put("title", t.title)
            val h = JSONArray(); t.headers.forEach { h.put(it) }
            o.put("headers", h)
            val rows = JSONArray()
            t.rows.forEach { r ->
                val row = JSONArray(); r.forEach { row.put(it) }
                rows.put(row)
            }
            o.put("rows", rows)
            arr.put(o)
        }
        root.put("tables", arr)
        f.writeText(root.toString(2))
        return f
    }

    fun writeHtml(ctx: Context, baseName: String, title: String, tables: List<Table>, meta: Map<String, String> = emptyMap()): File {
        val f = file(ctx, baseName + "_" + Fmt.fileStamp() + ".html")
        val sb = StringBuilder()
        sb.appendLine("<!doctype html><html lang=zh-CN><head><meta charset=utf-8>")
        sb.appendLine("<meta name=viewport content='width=device-width,initial-scale=1'>")
        sb.appendLine("<title>$title</title>")
        sb.appendLine(
            "<style>body{font-family:-apple-system,'Segoe UI',Roboto,sans-serif;background:#0b1020;color:#e5ecff;padding:20px}" +
                "h1{font-size:20px}table{border-collapse:collapse;width:100%;margin:10px 0 24px;font-size:13px}" +
                "th,td{border:1px solid #22314f;padding:6px 8px;text-align:left}" +
                "th{background:#16203a}tr:nth-child(even){background:#101a30}" +
                ".meta{color:#8ea3c9;font-size:12px;margin-bottom:12px}h2{font-size:15px;color:#7dd3fc}" +
                "code{color:#a5b4fc}</style></head><body>"
        )
        sb.appendLine("<h1>$title</h1>")
        sb.appendLine("<div class=meta>导出时间 ${Fmt.dateTime()} · NetworkDoctor</div>")
        if (meta.isNotEmpty()) {
            sb.appendLine("<div class=meta>")
            meta.forEach { (k, v) -> sb.appendLine("<code>$k</code>: ${esc(v)} &nbsp; ") }
            sb.appendLine("</div>")
        }
        tables.forEach { t ->
            sb.appendLine("<h2>${esc(t.title)}</h2><table><tr>")
            t.headers.forEach { sb.appendLine("<th>${esc(it)}</th>") }
            sb.appendLine("</tr>")
            t.rows.forEach { r ->
                sb.appendLine("<tr>")
                r.forEach { sb.appendLine("<td>${esc(it)}</td>") }
                sb.appendLine("</tr>")
            }
            sb.appendLine("</table>")
        }
        sb.appendLine("</body></html>")
        f.writeText(sb.toString())
        return f
    }

    fun writeText(ctx: Context, baseName: String, ext: String, content: String): File {
        val f = file(ctx, baseName + "_" + Fmt.fileStamp() + "." + ext)
        f.writeText(content)
        return f
    }

    private fun escape(s: String): String =
        if (s.contains(',') || s.contains('"') || s.contains('\n')) "\"" + s.replace("\"", "\"\"") + "\"" else s

    private fun esc(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
