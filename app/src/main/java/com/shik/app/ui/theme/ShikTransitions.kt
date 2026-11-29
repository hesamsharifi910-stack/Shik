package com.shik.app.ui.theme

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.ui.unit.LayoutDirection

/**
 * Lightweight, GPU-friendly directional page transition tuned for smooth 60fps
 * performance even on entry-level devices: short 220ms eased horizontal offset
 * combined with quick alpha cross-dissolve and no clipping overhead.
 */
fun shikPageTransition(
    isForward: Boolean,
    layoutDirection: LayoutDirection,
    reducedMotion: Boolean = false
): ContentTransform {
    if (reducedMotion) {
        return ContentTransform(
            targetContentEnter = fadeIn(animationSpec = tween(durationMillis = 60)),
            initialContentExit = fadeOut(animationSpec = tween(durationMillis = 40)),
            sizeTransform = SizeTransform(clip = false)
        )
    }
    val rtlSign = if (layoutDirection == LayoutDirection.Rtl) -1 else 1
    val direction = (if (isForward) 1 else -1) * rtlSign

    val enter = slideInHorizontally(
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        initialOffsetX = { fullWidth -> (fullWidth / 4) * direction }
    ) + fadeIn(
        animationSpec = tween(durationMillis = 190, easing = FastOutSlowInEasing)
    )

    val exit = slideOutHorizontally(
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        targetOffsetX = { fullWidth -> -(fullWidth / 6) * direction }
    ) + fadeOut(
        animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing)
    )

    return ContentTransform(
        targetContentEnter = enter,
        initialContentExit = exit,
        sizeTransform = SizeTransform(clip = false)
    )
}
