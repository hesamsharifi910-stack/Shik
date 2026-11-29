package com.shik.app.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

val LocalShikReducedMotion = staticCompositionLocalOf { false }

private val ShikLightColorScheme = lightColorScheme(
    primary = Color(0xFF1E50FF),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF48DFFF),
    onSecondary = Color(0xFF0038FF),
    background = Color(0xFFF4F7FE),
    onBackground = Color(0xFF10204A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF10204A),
    surfaceVariant = Color(0xFFE7F2FF),
    onSurfaceVariant = Color(0xFF66759B),
    error = Color(0xFFDC2626),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF991B1B)
)

private val ShikDarkColorScheme = darkColorScheme(
    primary = Color(0xFF4F7CFF),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF38BDF8),
    onSecondary = Color(0xFF06162E),
    background = Color(0xFF0B1220),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF131D31),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1B2D4F),
    onSurfaceVariant = Color(0xFF94A3B8),
    error = Color(0xFFF87171),
    errorContainer = Color(0xFF3B1620),
    onErrorContainer = Color(0xFFFCA5A5)
)

@Composable
fun ShikTheme(
    darkTheme: Boolean = false,
    reducedMotion: Boolean = false,
    content: @Composable () -> Unit
) {
    ShikColors.applyTheme(darkTheme)
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
    CompositionLocalProvider(LocalShikReducedMotion provides reducedMotion) {
        MaterialTheme(
            colorScheme = if (darkTheme) ShikDarkColorScheme else ShikLightColorScheme,
            typography = ShikTypography,
            content = content
        )
    }
}
