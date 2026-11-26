package com.shik.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Lightweight glass surface.
 *
 * This intentionally uses translucent gradients and a luminous border instead of
 * blurring the composable's own layer. RenderEffect on a normal Compose layer
 * blurs that layer's content; it is not a true backdrop blur of content behind it.
 * The chosen implementation is predictable on API 24+ and inexpensive on low-end devices.
 */
fun Modifier.shikGlass(
    cornerRadius: Dp = 24.dp,
    elevation: Dp = 8.dp,
    tint: Color = ShikColors.GlassWhite
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .shadow(elevation = elevation, shape = shape, clip = false)
        .background(
            brush = Brush.linearGradient(
                colors = listOf(tint, Color.White.copy(alpha = 0.54f), Color(0x99DCEBFF))
            ),
            shape = shape
        )
        .border(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(Color.White.copy(alpha = 0.98f), ShikColors.Cyan.copy(alpha = 0.42f))
            ),
            shape = shape
        )
}
