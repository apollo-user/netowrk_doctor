package com.wanmu.netdoctor.ui

import android.view.Choreographer

/**
 * 帧率探针：用 Choreographer 统计一段时间内的真实出帧间隔。
 *
 * 用途：区分「应用被钉在 60Hz」和「每帧渲染太重」两种卡顿——
 * - 屏幕 120Hz 但实测 ~60fps  → 高刷没生效（窗口显示模式问题）；
 * - 屏幕 120Hz 且实测 ~120fps → 帧率没问题，卡顿来自单帧耗时/掉帧尖峰（看 minFps）。
 */
object FrameMeter {

    fun measure(durationMs: Long = 2000, onDone: (avgFps: Double, minFps: Double, frames: Int) -> Unit) {
        val ch = Choreographer.getInstance()
        val times = ArrayList<Long>(512)
        val start = System.nanoTime()
        var cancelled = false

        fun loop(frameTimeNanos: Long) {
            if (cancelled) return
            times.add(frameTimeNanos)
            if (System.nanoTime() - start < durationMs * 1_000_000L) {
                ch.postFrameCallback { loop(it) }
            } else {
                val deltas = times.zipWithNext { a, b -> (b - a) / 1_000_000.0 }
                if (deltas.isEmpty()) {
                    onDone(0.0, 0.0, 0)
                } else {
                    val avg = 1000.0 / deltas.average()
                    val worst = 1000.0 / deltas.max()
                    onDone(avg, worst, times.size)
                }
            }
        }
        ch.postFrameCallback { loop(it) }
    }
}
