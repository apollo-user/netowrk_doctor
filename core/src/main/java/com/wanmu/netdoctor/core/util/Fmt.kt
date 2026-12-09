package com.wanmu.netdoctor.core.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** 统一的格式化工具，UI 与导出共用，保证口径一致。 */
object Fmt {

    fun bytes(v: Long): String {
        if (v < 0) return "-"
        if (v < 1024) return "$v B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var d = v.toDouble() / 1024.0
        var i = 0
        while (d >= 1024 && i < units.size - 1) {
            d /= 1024.0
            i++
        }
        return String.format(Locale.US, "%.2f %s", d, units[i])
    }

    fun rate(bytesPerSec: Double): String =
        if (bytesPerSec <= 0.0) "0 B/s" else bytes(bytesPerSec.toLong()) + "/s"

    fun mbps(bytesPerSec: Double): String =
        String.format(Locale.US, "%.2f Mbps", bytesPerSec * 8.0 / 1_000_000.0)

    fun ms(v: Double): String =
        if (v < 0) "-" else String.format(Locale.US, "%.1f ms", v)

    fun pct(v: Double): String = String.format(Locale.US, "%.0f%%", v)

    fun duration(ms: Long): String {
        if (ms < 1000) return "$ms ms"
        val m = TimeUnit.MILLISECONDS.toMinutes(ms)
        val s = TimeUnit.MILLISECONDS.toSeconds(ms) % 60
        return if (m > 0) "${m}m${s}s" else "${s}s"
    }

    fun time(ts: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ts))

    fun dateTime(ts: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(ts))

    fun fileStamp(ts: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date(ts))
}
