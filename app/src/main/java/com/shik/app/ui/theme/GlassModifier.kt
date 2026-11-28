package com.shik.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Clean borderless translucent surface without hard rectangular borders.
 */
fun Modifier.shikGlass(
    cornerRadius: Dp = 24.dp,
    elevation: Dp = 6.dp,
    tint: Color = ShikColors.GlassWhite
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .shadow(elevation = elevation, shape = shape, clip = false)
        .background(
            brush = Brush.linearGradient(
                colors = listOf(tint, Color.White.copy(alpha = 0.72f), Color(0xB8E4F0FF))
            ),
            shape = shape
        )
}
