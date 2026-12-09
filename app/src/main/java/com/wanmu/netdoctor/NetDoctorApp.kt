package com.wanmu.netdoctor

import android.app.Application
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class NetDoctorApp : Application() {

    override fun onCreate() {
        super.onCreate()
        installCrashLogger()
    }

    /**
     * 全局未捕获异常落盘：崩溃时把堆栈写到 cacheDir/crash/crash_<时间>.txt。
     * 目的：release 包也能拿到可复现的堆栈，不用每次都让用户开 logcat 或换 debug 包。
     */
    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val dir = File(cacheDir, "crash").apply { mkdirs() }
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val head = buildString {
                    appendLine("time: $stamp")
                    appendLine("thread: ${thread.name}")
                    appendLine("app: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) ${BuildConfig.BUILD_TYPE}")
                    appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                    appendLine("-----")
                }
                File(dir, "crash_$stamp.txt").writeText(head + sw.toString())
            } catch (_: Throwable) {
                // 落盘失败不能影响原流程
            }
            previous?.uncaughtException(thread, throwable)
        }
    }
}
