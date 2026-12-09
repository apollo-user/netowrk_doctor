package com.wanmu.netdoctor.core.shell

import android.os.Build
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

/**
 * root 能力封装：不依赖 libsu，直接对接 su 可执行文件（Magisk / KernelSU / SuperSU 均兼容）。
 *
 * 设计要点：
 * - 一切执行都有超时，绝不无限等待（避免 UI 卡死）。
 * - su 不存在 / 被拒绝 / 超时，一律返回 RootResult(denied=true)，由调用方降级。
 * - 同时提供 `sh` 通道：权限不足时执行无特权 shell 命令（如 ping、ip 等仍可能可用）。
 */
object RootShell {

    data class RootResult(
        val code: Int,
        val out: String,
        val err: String = "",
        val timedOut: Boolean = false,
    ) {
        val ok: Boolean get() = code == 0 && !timedOut
        val text: String get() = (out + if (err.isNotBlank()) "\n" + err else "").trim()
    }

    @Volatile
    var lastProbe: Boolean? = null
        private set

    /** 是否存在 su 二进制（不代表已授权）。 */
    fun hasSuBinary(): Boolean {
        val candidates = listOf(
            "/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su",
            "/debug_ramdisk/su", "/data/adb/ksu/bin/su", "/data/adb/ap/bin/su",
            "/system/sbin/su", "/vendor/bin/su",
        )
        if (candidates.any { File(it).exists() }) return true
        return try {
            execSh("which su", 4000).let { it.ok && it.out.contains("/su") }
        } catch (_: Throwable) {
            false
        }
    }

    /** 试跑一次 `su -c id`，结果缓存供 UI 展示。 */
    fun isRooted(): Boolean {
        val r = exec("id", timeoutMs = 6000)
        val rooted = r.ok && r.out.contains("uid=0")
        lastProbe = rooted
        return rooted
    }

    fun rootSummary(): String {
        val r = exec("id", timeoutMs = 6000)
        return if (r.ok && r.out.contains("uid=0")) {
            "root 可用 · " + r.out.trim().take(120)
        } else {
            "未获得 root（" + (r.text.ifBlank { "su 不可用" }).take(120) + "）"
        }
    }

    /**
     * 以 root 执行命令。命令内部不要自己再拼 `su -c`。
     */
    fun exec(command: String, timeoutMs: Long = 15_000): RootResult =
        runProcess(arrayOf("su", "-c", command), timeoutMs)

    /** 以普通 shell 执行（无 root 时仍可用的只读命令）。 */
    fun execSh(command: String, timeoutMs: Long = 15_000): RootResult =
        runProcess(arrayOf("sh", "-c", command), timeoutMs)

    /** 有 root 走 root，没有则退回普通 shell。 */
    fun execAuto(command: String, timeoutMs: Long = 15_000): RootResult {
        val r = exec(command, timeoutMs)
        if (r.timedOut || (!r.ok && looksLikeDenied(r))) return execSh(command, timeoutMs)
        return r
    }

    private fun looksLikeDenied(r: RootResult): Boolean {
        val t = r.text.lowercase()
        return t.contains("permission denied") || t.contains("not allowed") ||
            t.contains("operation not permitted") || t.contains("su: not found") ||
            t.contains("inaccessible")
    }

    private fun runProcess(argv: Array<String>, timeoutMs: Long): RootResult {
        var proc: Process? = null
        return try {
            val pb = ProcessBuilder(*argv)
            pb.redirectErrorStream(false)
            proc = pb.start()
            val out = StringBuilder()
            val err = StringBuilder()
            val tOut = Thread {
                try {
                    BufferedReader(InputStreamReader(proc.inputStream)).useLines { lines ->
                        lines.forEach { out.appendLine(it) }
                    }
                } catch (_: Throwable) {
                }
            }
            val tErr = Thread {
                try {
                    BufferedReader(InputStreamReader(proc.errorStream)).useLines { lines ->
                        lines.forEach { err.appendLine(it) }
                    }
                } catch (_: Throwable) {
                }
            }
            tOut.isDaemon = true
            tErr.isDaemon = true
            tOut.start()
            tErr.start()

            val finished = proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
                tOut.join(300)
                tErr.join(300)
                RootResult(-1, out.toString(), err.toString(), timedOut = true)
            } else {
                tOut.join(800)
                tErr.join(800)
                RootResult(proc.exitValue(), out.toString(), err.toString())
            }
        } catch (e: Throwable) {
            try {
                proc?.destroyForcibly()
            } catch (_: Throwable) {
            }
            RootResult(-2, "", e.message ?: e.javaClass.simpleName)
        }
    }

    /** 设备基础信息，供“本机信息/安全自测”使用。 */
    fun deviceInfo(): Map<String, String> {
        val map = linkedMapOf<String, String>()
        map["型号"] = Build.MODEL
        map["厂商"] = Build.MANUFACTURER
        map["设备"] = Build.DEVICE
        map["Android"] = Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
        map["构建"] = Build.DISPLAY
        map["内核"] = execSh("uname -a", 4000).text.lineSequence().firstOrNull().orEmpty()
        map["ABI"] = Build.SUPPORTED_ABIS.joinToString(", ")
        map["SELinux"] = execSh("getenforce", 4000).text.ifBlank { "unknown" }
        return map
    }
}
