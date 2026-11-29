package com.shik.app.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

object ShikColors {
    var isDark by mutableStateOf(false)
        private set

    fun applyTheme(darkTheme: Boolean) {
        isDark = darkTheme
    }

    val White = Color(0xFFFFFFFF)

    val IceBackground: Color
        get() = if (isDark) Color(0xFF0B1220) else Color(0xFFF4F7FE)

    val SurfaceCard: Color
        get() = if (isDark) Color(0xFF131D31) else Color(0xFFFFFFFF)

    val SurfaceElevated: Color
        get() = if (isDark) Color(0xFF1A2740) else Color(0xFFFFFFFF)

    val SurfaceTint: Color
        get() = if (isDark) Color(0xFF1B2D4F) else Color(0xFFE7F2FF)

    val SurfaceSelected: Color
        get() = if (isDark) Color(0xFF1E3561) else Color(0xFFE3EEFF)

    val SurfaceMuted: Color
        get() = if (isDark) Color(0xFF10192A) else Color(0xFFF6F7FB)

    val TrackColor: Color
        get() = if (isDark) Color(0xFF223352) else Color(0xFFE0EBFA)

    val DividerColor: Color
        get() = if (isDark) Color(0xFF243656) else Color(0xFFDCE8FA)

    val RoyalBlue: Color
        get() = if (isDark) Color(0xFF4F7CFF) else Color(0xFF1E50FF)

    val DeepBlue: Color
        get() = if (isDark) Color(0xFF8BB2FF) else Color(0xFF0038FF)

    val Cyan: Color
        get() = if (isDark) Color(0xFF38BDF8) else Color(0xFF48DFFF)

    val GlassWhite: Color
        get() = if (isDark) Color(0xD9152238) else Color(0xBFFFFFFF)

    val GlassSecondary: Color
        get() = if (isDark) Color(0xCC182742) else Color(0xB8FFFFFF)

    val GlassAccent: Color
        get() = if (isDark) Color(0xCC1D3152) else Color(0xB8E4F0FF)

    val GlassBorder: Color
        get() = if (isDark) Color(0x4D4F7CFF) else Color(0xCCFFFFFF)

    val TextPrimary: Color
        get() = if (isDark) Color(0xFFF1F5F9) else Color(0xFF10204A)

    val TextSecondary: Color
        get() = if (isDark) Color(0xFF94A3B8) else Color(0xFF66759B)

    val SuccessGreen: Color
        get() = if (isDark) Color(0xFF34D399) else Color(0xFF168653)

    val SuccessTint: Color
        get() = if (isDark) Color(0xFF103126) else Color(0xFFE7F7EF)

    val WarningTint: Color
        get() = if (isDark) Color(0xFF332611) else Color(0xFFFFF3E0)

    val WarningText: Color
        get() = if (isDark) Color(0xFFFBBF24) else Color(0xFF8A5300)

    val DangerRed: Color
        get() = if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)

    val DangerRedLight: Color
        get() = if (isDark) Color(0xFFFCA5A5) else Color(0xFFF87171)

    val DangerTint: Color
        get() = if (isDark) Color(0xFF3B1620) else Color(0xFFFEE2E2)

    val DangerTrack: Color
        get() = if (isDark) Color(0xFF4C1D29) else Color(0xFFFAD8D8)
}
