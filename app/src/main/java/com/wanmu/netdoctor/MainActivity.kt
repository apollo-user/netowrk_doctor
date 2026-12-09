package com.wanmu.netdoctor

import android.os.Build
import android.os.Bundle
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.wanmu.netdoctor.ui.AppShell
import com.wanmu.netdoctor.ui.NetDoctorTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        // 必须在 setContent 之前设置窗口显示模式，否则不生效
        applyMaxRefreshRate()
        super.onCreate(savedInstanceState)
        // targetSdk 35 在 Android 15+ 强制 edge-to-edge：声明为不避让系统栏，
        // 由 Compose 侧用 WindowInsets.safeDrawing 自己留出状态栏/导航栏空间。
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        setContent {
            NetDoctorTheme(dark = true) {
                AppShell()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun currentDisplay(): Display? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display
        else windowManager.defaultDisplay

    /**
     * 主动申请屏幕支持的最高刷新率。
     *
     * 背景：Compose 的帧时钟跟随 Choreographer，而 Choreographer 跟随「窗口所在显示模式」。
     * 多数国产 ROM（小米/OPPO/vivo 等）默认把非游戏类应用钉在 60Hz，即使屏幕是 120Hz；
     * 不显式指定 preferredDisplayModeId 时，应用拿不到高刷，滑动就会明显比系统应用「黏」。
     */
    private fun applyMaxRefreshRate() {
        try {
            val d = currentDisplay() ?: return
            val modes = d.supportedModes
            if (modes.isNullOrEmpty()) return
            val best = modes.maxByOrNull { it.refreshRate } ?: return
            val lp = window.attributes
            lp.preferredDisplayModeId = best.modeId
            window.attributes = lp
        } catch (_: Throwable) {
            // 某些设备/分屏场景不允许改显示模式，忽略即可，不影响功能
        }
    }

    /** 当前实际刷新率，供「本机设置」显示，作为高刷是否生效的证据。 */
    fun currentRefreshRate(): Float = try {
        currentDisplay()?.refreshRate ?: 0f
    } catch (_: Throwable) {
        0f
    }
}
