package com.wanmu.netdoctor.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** 与参考软件一致的深色科技风配色。 */
object AppColors {
    val bg = Color(0xFF0B1020)
    val bgAlt = Color(0xFF0E1424)
    val panel = Color(0xFF131C2E)
    val panelAlt = Color(0xFF17233A)
    val border = Color(0xFF22314F)
    val primary = Color(0xFF3B82F6)
    val primaryDim = Color(0xFF1D4ED8)
    val accent = Color(0xFF22D3EE)
    val ok = Color(0xFF22C55E)
    val warn = Color(0xFFF59E0B)
    val err = Color(0xFFEF4444)
    val text = Color(0xFFE5ECFF)
    val muted = Color(0xFF8EA3C9)
    val grid = Color(0xFF1B2740)
}

data class AppPalette(
    val bg: Color,
    val panel: Color,
    val panelAlt: Color,
    val border: Color,
    val text: Color,
    val muted: Color,
)

val LocalPalette = staticCompositionLocalOf {
    AppPalette(
        bg = AppColors.bg,
        panel = AppColors.panel,
        panelAlt = AppColors.panelAlt,
        border = AppColors.border,
        text = AppColors.text,
        muted = AppColors.muted,
    )
}

private val DarkScheme = darkColorScheme(
    primary = AppColors.primary,
    onPrimary = Color.White,
    primaryContainer = AppColors.primaryDim,
    secondary = AppColors.accent,
    background = AppColors.bg,
    onBackground = AppColors.text,
    surface = AppColors.panel,
    onSurface = AppColors.text,
    surfaceVariant = AppColors.panelAlt,
    onSurfaceVariant = AppColors.muted,
    outline = AppColors.border,
    error = AppColors.err,
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF1D4ED8),
    secondary = Color(0xFF0891B2),
    background = Color(0xFFF5F7FB),
    surface = Color.White,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE8EEF9),
)

private val AppTypography = Typography(
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 14.sp),
    bodyMedium = TextStyle(fontSize = 13.sp),
    bodySmall = TextStyle(fontSize = 12.sp),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun NetDoctorTheme(dark: Boolean = true, content: @Composable () -> Unit) {
    val useDark = dark || isSystemInDarkTheme()
    val scheme = if (useDark) DarkScheme else LightScheme
    val palette = if (useDark) {
        AppPalette(
            bg = AppColors.bg,
            panel = AppColors.panel,
            panelAlt = AppColors.panelAlt,
            border = AppColors.border,
            text = AppColors.text,
            muted = AppColors.muted,
        )
    } else {
        AppPalette(
            bg = Color(0xFFF5F7FB),
            panel = Color.White,
            panelAlt = Color(0xFFEFF4FC),
            border = Color(0xFFD6E0F0),
            text = Color(0xFF0F172A),
            muted = Color(0xFF5B6B85),
        )
    }
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, content = content)
    }
}
