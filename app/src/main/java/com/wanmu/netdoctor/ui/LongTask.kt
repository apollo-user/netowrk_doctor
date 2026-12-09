package com.wanmu.netdoctor.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 长耗时任务统一状态机，解决三件事：
 * 1. 二次点击取消（running 时按钮变成「停止」）；
 * 2. 启动后 1 秒冷冻期，避免手抖连点导致刚启动就被自己取消；
 * 3. 只允许一个任务实例，取消后不会留下野协程。
 */
@Stable
class LongTask(private val scope: CoroutineScope) {

    var running by mutableStateOf(false)
        private set

    /** 冷却中：为 true 时启动按钮不可点（通常是刚启动的前 1 秒）。 */
    var cooling by mutableStateOf(false)
        private set

    private var job: Job? = null

    fun toggle(block: suspend CoroutineScope.() -> Unit) {
        if (running) {
            cancel()
            return
        }
        if (cooling) return
        start(block)
    }

    fun start(block: suspend CoroutineScope.() -> Unit) {
        if (running || cooling) return
        running = true
        cooling = true
        scope.launch {
            delay(1000)
            cooling = false
        }
        job = scope.launch {
            try {
                block()
            } finally {
                running = false
                job = null
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        running = false
    }

    /** 按钮文案：运行中显示「停止/取消」，冷却中显示「启动中…」。 */
    fun label(idle: String, busy: String = "停止"): String = when {
        running -> busy
        cooling -> "启动中…"
        else -> idle
    }

    fun enabledForToggle(): Boolean = running || !cooling
}

@Composable
fun rememberLongTask(): LongTask {
    val scope = rememberCoroutineScope()
    return remember { LongTask(scope) }
}
