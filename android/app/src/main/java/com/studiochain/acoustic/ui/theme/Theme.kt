package com.studiochain.acoustic.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

@Stable
data class StudioColors(
    val isDark: Boolean,
    val bgDark: Color,
    val bgPanel: Color,
    val bgCard: Color,
    val borderSub: Color,
    val topHighlight: Color,
    val accent: Color,
    val accentBright: Color,
    val accentDeep: Color,
    val onAccent: Color,
    val textPri: Color,
    val textSec: Color,
    val textMuted: Color,
    val trackInactive: Color,
    val danger: Color,
)

private val DarkStudioColors = StudioColors(
    isDark = true,
    bgDark = Color(0xFF09090B),
    bgPanel = Color(0xFF0E0E12),
    bgCard = Color(0xFF131318),
    borderSub = Color(0x14FFFFFF),
    topHighlight = Color(0x14FFFFFF),
    accent = Color(0xFF10B981),
    accentBright = Color(0xFF34D399),
    accentDeep = Color(0xFF059669),
    onAccent = Color(0xFF042F2E),
    textPri = Color(0xFFF4F4F5),
    textSec = Color(0xFFA1A1AA),
    textMuted = Color(0xFF71717A),
    trackInactive = Color(0xFF272730),
    danger = Color(0xFFEF4444),
)

val LocalStudioColors = staticCompositionLocalOf { DarkStudioColors }

object StudioTheme {
    val colors: StudioColors
        @Composable get() = LocalStudioColors.current
}

private val FallbackDayScheme = lightColorScheme(
    primary = Color(0xFF059669),
    onPrimary = Color.White,
    secondary = Color(0xFF10B981),
    background = Color(0xFFF8FAFC),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFF1F5F9),
    onBackground = Color(0xFF0F172A),
    onSurface = Color(0xFF0F172A),
    onSurfaceVariant = Color(0xFF475569),
)

@Composable
fun StudioChainTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current

    val m3Scheme = if (darkTheme) {
        darkColorScheme(
            primary = DarkStudioColors.accent,
            secondary = DarkStudioColors.accentBright,
            background = DarkStudioColors.bgDark,
            surface = DarkStudioColors.bgPanel,
            surfaceVariant = DarkStudioColors.bgCard,
            onPrimary = DarkStudioColors.onAccent,
            onBackground = DarkStudioColors.textPri,
            onSurface = DarkStudioColors.textPri,
            error = DarkStudioColors.danger,
        )
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        // Day Mode: automatically matches the phone's current Material You wallpaper theme!
        dynamicLightColorScheme(context)
    } else {
        FallbackDayScheme
    }

    val studioColors = if (darkTheme) {
        DarkStudioColors
    } else {
        StudioColors(
            isDark = false,
            bgDark = m3Scheme.background,
            bgPanel = m3Scheme.surfaceContainerLow,
            bgCard = m3Scheme.surfaceContainerHigh,
            borderSub = m3Scheme.outlineVariant.copy(alpha = 0.55f),
            topHighlight = Color.White.copy(alpha = 0.65f),
            accent = m3Scheme.primary,
            accentBright = m3Scheme.primary,
            accentDeep = m3Scheme.secondary,
            onAccent = m3Scheme.onPrimary,
            textPri = m3Scheme.onSurface,
            textSec = m3Scheme.onSurfaceVariant,
            textMuted = m3Scheme.onSurfaceVariant.copy(alpha = 0.72f),
            trackInactive = m3Scheme.outlineVariant,
            danger = m3Scheme.error,
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(LocalStudioColors provides studioColors) {
        MaterialTheme(
            colorScheme = m3Scheme,
            content = content,
        )
    }
}
