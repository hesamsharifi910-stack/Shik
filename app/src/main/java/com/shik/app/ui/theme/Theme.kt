package com.shik.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val ShikLightColorScheme = lightColorScheme(
    primary = ShikColors.RoyalBlue,
    onPrimary = ShikColors.White,
    secondary = ShikColors.Cyan,
    onSecondary = ShikColors.DeepBlue,
    background = ShikColors.IceBackground,
    onBackground = ShikColors.TextPrimary,
    surface = ShikColors.White,
    onSurface = ShikColors.TextPrimary
)

@Composable
fun ShikTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ShikLightColorScheme,
        typography = ShikTypography,
        content = content
    )
}
