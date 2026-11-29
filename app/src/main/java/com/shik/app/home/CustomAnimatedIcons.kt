package com.shik.app.home

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import com.shik.app.ui.theme.LocalShikReducedMotion
import kotlin.math.min

/** A fully Compose-drawn rocket. No bitmap, emoji, or external icon asset is used. */
@Composable
fun AnimatedRocketIcon(
    isLaunching: Boolean,
    modifier: Modifier = Modifier
) {
    val reducedMotion = LocalShikReducedMotion.current
    val launchProgress by animateFloatAsState(
        targetValue = if (isLaunching && !reducedMotion) 1f else 0f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 520, easing = FastOutSlowInEasing),
        label = "rocket_launch_progress"
    )

    Canvas(modifier = modifier) {
        val unit = min(size.width, size.height) / 120f
        val left = (size.width - 120f * unit) / 2f
        val top = (size.height - 120f * unit) / 2f
        withTransform({
            translate(left = left, top = top - launchProgress * 15f * unit)
            scale(scaleX = unit, scaleY = unit, pivot = Offset.Zero)
        }) {
            val body = Path().apply {
                moveTo(60f, 8f)
                cubicTo(73f, 21f, 81f, 39f, 81f, 59f)
                lineTo(81f, 76f)
                lineTo(60f, 94f)
                lineTo(39f, 76f)
                lineTo(39f, 59f)
                cubicTo(39f, 39f, 47f, 21f, 60f, 8f)
                close()
            }
            val leftFin = Path().apply {
                moveTo(40f, 58f)
                cubicTo(28f, 61f, 20f, 72f, 17f, 88f)
                lineTo(43f, 78f)
                close()
            }
            val rightFin = Path().apply {
                moveTo(80f, 58f)
                cubicTo(92f, 61f, 100f, 72f, 103f, 88f)
                lineTo(77f, 78f)
                close()
            }

            if (launchProgress > 0.02f) {
                val flameAlpha = launchProgress.coerceIn(0f, 1f)
                val flame = Path().apply {
                    moveTo(49f, 83f)
                    cubicTo(44f, 99f, 51f, 108f, 60f, 116f)
                    cubicTo(69f, 108f, 76f, 99f, 71f, 83f)
                    cubicTo(68f, 92f, 64f, 95f, 60f, 99f)
                    cubicTo(56f, 95f, 52f, 92f, 49f, 83f)
                    close()
                }
                drawPath(
                    path = flame,
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFF55E8FF).copy(alpha = flameAlpha), Color(0xFF1E50FF).copy(alpha = flameAlpha * 0.75f))
                    )
                )
                drawCircle(Color.White.copy(alpha = flameAlpha * 0.88f), radius = 4.2f, center = Offset(60f, 105f))
                drawCircle(Color(0xFF49DFFF).copy(alpha = flameAlpha), radius = 3f, center = Offset(35f, 99f - launchProgress * 5f))
                drawCircle(Color(0xFF49DFFF).copy(alpha = flameAlpha), radius = 2.5f, center = Offset(86f, 108f - launchProgress * 7f))
            } else {
                val flame = Path().apply {
                    moveTo(51f, 81f)
                    cubicTo(49f, 93f, 54f, 98f, 60f, 103f)
                    cubicTo(66f, 98f, 71f, 93f, 69f, 81f)
                    cubicTo(66f, 87f, 63f, 89f, 60f, 92f)
                    cubicTo(57f, 89f, 54f, 87f, 51f, 81f)
                    close()
                }
                drawPath(flame, Brush.verticalGradient(listOf(Color(0xFF8CF2FF), Color(0xFF2684FF))))
            }

            drawPath(leftFin, color = Color(0xFF1670F8))
            drawPath(rightFin, color = Color(0xFF1670F8))
            drawPath(body, brush = Brush.linearGradient(listOf(Color.White, Color(0xFFD7F4FF), Color(0xFF8DBDFF))))
            drawPath(body, color = Color(0xFF2A83FF), style = Stroke(width = 2.2f))
            drawCircle(
                brush = Brush.radialGradient(listOf(Color(0xFF80F1FF), Color(0xFF1762E8))),
                radius = 10.5f,
                center = Offset(60f, 50f)
            )
            drawCircle(color = Color.White.copy(alpha = 0.95f), radius = 3f, center = Offset(56f, 46f))
            drawLine(Color.White.copy(alpha = 0.9f), Offset(51f, 69f), Offset(69f, 69f), strokeWidth = 2f, cap = StrokeCap.Round)
            drawLine(Color(0xFF4A9CFF), Offset(54f, 76f), Offset(66f, 76f), strokeWidth = 2f, cap = StrokeCap.Round)
        }
    }
}

/** Custom-drawn receive tray with expanding radar rings while scanning. */
@Composable
fun AnimatedReceivePortalIcon(
    isScanning: Boolean,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val unit = min(size.width, size.height) / 120f
            val left = (size.width - 120f * unit) / 2f
            val top = (size.height - 120f * unit) / 2f
            withTransform({
                translate(left = left, top = top)
                scale(scaleX = unit, scaleY = unit, pivot = Offset.Zero)
            }) {
                val tray = Path().apply {
                    moveTo(24f, 57f)
                    lineTo(42f, 57f)
                    lineTo(50f, 70f)
                    lineTo(70f, 70f)
                    lineTo(78f, 57f)
                    lineTo(96f, 57f)
                    lineTo(89f, 91f)
                    cubicTo(88f, 96f, 84f, 99f, 79f, 99f)
                    lineTo(41f, 99f)
                    cubicTo(36f, 99f, 32f, 96f, 31f, 91f)
                    close()
                }
                drawPath(
                    path = tray,
                    brush = Brush.linearGradient(listOf(Color.White, Color(0xFFD8F2FF), Color(0xFF8FC5FF)))
                )
                drawPath(path = tray, color = Color(0xFF2385FF), style = Stroke(width = 3f, cap = StrokeCap.Round))

                val arrow = Path().apply {
                    moveTo(60f, 18f)
                    lineTo(60f, 61f)
                    moveTo(45f, 46f)
                    lineTo(60f, 61f)
                    lineTo(75f, 46f)
                }
                drawPath(path = arrow, color = Color.White, style = Stroke(width = 8f, cap = StrokeCap.Round))
                drawPath(path = arrow, color = Color(0xFF1762E8), style = Stroke(width = 3.6f, cap = StrokeCap.Round))
                drawLine(Color(0xFF42BFFF), Offset(43f, 85f), Offset(77f, 85f), strokeWidth = 3f, cap = StrokeCap.Round)
            }
        }
        val reducedMotion = LocalShikReducedMotion.current
        if (isScanning && !reducedMotion) {
            ReceiveRadarPulse(modifier = Modifier.matchParentSize())
        }
    }
}

@Composable
private fun ReceiveRadarPulse(modifier: Modifier = Modifier) {
    val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "receive_portal_radar")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = tween(1350, easing = FastOutSlowInEasing),
            repeatMode = androidx.compose.animation.core.RepeatMode.Restart
        ),
        label = "receive_portal_pulse"
    )

    Canvas(modifier = modifier) {
        val unit = min(size.width, size.height) / 120f
        val left = (size.width - 120f * unit) / 2f
        val top = (size.height - 120f * unit) / 2f
        withTransform({
            translate(left = left, top = top)
            scale(scaleX = unit, scaleY = unit, pivot = Offset.Zero)
        }) {
            for (ring in 0..2) {
                val phase = (pulse + ring * 0.33f) % 1f
                drawCircle(
                    color = Color(0xFF58DFFF).copy(alpha = (1f - phase) * 0.55f),
                    radius = 30f + phase * 24f,
                    center = Offset(60f, 48f),
                    style = Stroke(width = 1.8f)
                )
            }
        }
    }
}
