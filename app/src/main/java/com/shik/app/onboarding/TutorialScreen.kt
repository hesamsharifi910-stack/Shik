package com.shik.app.onboarding

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.shik.app.ui.locale.shikString
import com.shik.app.ui.theme.ShikColors
import kotlinx.coroutines.launch

private data class TutorialPageContent(
    val titleFa: String,
    val titleEn: String,
    val descriptionFa: String,
    val descriptionEn: String
)

private val tutorialPages = listOf(
    TutorialPageContent(
        titleFa = "انتخاب و ارسال فایل",
        titleEn = "Select and send files",
        descriptionFa = "برنامه‌ها، عکس‌ها، ویدئوها، فایل‌ها یا مخاطبین را انتخاب کن و در حین انتقال هم موارد تازه به صف اضافه کن.",
        descriptionEn = "Pick apps, photos, videos, files, or contacts—and add more items anytime even mid-transfer."
    ),
    TutorialPageContent(
        titleFa = "اتصال امن با QR",
        titleEn = "Connect securely with QR",
        descriptionFa = "گیرنده کد QR را تولید می‌کند. فرستنده با دوربین کد را اسکن و رمز اتصال دستگاه گیرنده را تأیید می‌کند.",
        descriptionEn = "The receiver generates a local QR code. Scan it with the camera and confirm the receiver's connection password."
    ),
    TutorialPageContent(
        titleFa = "نمایش زنده و کنترل هر فایل",
        titleEn = "Live per-item control",
        descriptionFa = "درصد پیشرفت هر فایل، سرعت لحظه‌ای و پروفایل طرف مقابل را ببین و هر مورد را جداگانه لغو یا مدیریت کن.",
        descriptionEn = "Track each item's exact progress, inspect your peer's profile in the corner, or cancel queued items individually."
    )
)

@Composable
fun TutorialScreen(onFinish: () -> Unit) {
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { tutorialPages.size })
    val scope = rememberCoroutineScope()
    val currentPage = pagerState.currentPage
    val page = tutorialPages[currentPage]

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 22.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = shikString("آشنایی با شیک", "Meet Shik"),
            style = MaterialTheme.typography.headlineLarge,
            color = ShikColors.DeepBlue
        )
        Spacer(Modifier.height(12.dp))
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) { pageIndex ->
            val pageContent = tutorialPages[pageIndex]
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                TutorialIllustration(pageIndex, Modifier.size(240.dp))
                Spacer(Modifier.height(26.dp))
                Text(
                    text = shikString(pageContent.titleFa, pageContent.titleEn),
                    style = MaterialTheme.typography.headlineMedium,
                    color = ShikColors.TextPrimary
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = shikString(pageContent.descriptionFa, pageContent.descriptionEn),
                    style = MaterialTheme.typography.bodyLarge,
                    color = ShikColors.TextSecondary
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(tutorialPages.size) { index ->
                Spacer(
                    modifier = Modifier
                        .size(if (index == currentPage) 22.dp else 8.dp, 8.dp)
                        .background(
                            color = if (index == currentPage) ShikColors.RoyalBlue else Color(0x668CA6DA),
                            shape = CircleShape
                        )
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (currentPage > 0) {
                TextButton(onClick = { scope.launch { pagerState.animateScrollToPage(currentPage - 1) } }) {
                    Text(shikString("قبلی", "Back"))
                }
            } else {
                TextButton(onClick = onFinish) { Text(shikString("رد کردن", "Skip")) }
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = {
                    if (currentPage < tutorialPages.lastIndex) {
                        scope.launch { pagerState.animateScrollToPage(currentPage + 1) }
                    } else {
                        onFinish()
                    }
                }
            ) {
                Text(if (currentPage == tutorialPages.lastIndex) shikString("شروع استفاده", "Get started") else shikString("بعدی", "Next"))
            }
        }
    }
}

@Composable
private fun TutorialIllustration(page: Int, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val width = size.width
        val height = size.height
        val center = Offset(width / 2f, height / 2f)
        drawCircle(ShikColors.Cyan.copy(alpha = 0.12f), radius = width * 0.48f, center = center)
        drawCircle(ShikColors.RoyalBlue.copy(alpha = 0.12f), radius = width * 0.37f, center = center)

        when (page) {
            0 -> {
                val rocket = Path().apply {
                    moveTo(width * 0.50f, height * 0.16f)
                    cubicTo(width * 0.70f, height * 0.28f, width * 0.69f, height * 0.56f, width * 0.50f, height * 0.72f)
                    cubicTo(width * 0.31f, height * 0.56f, width * 0.30f, height * 0.28f, width * 0.50f, height * 0.16f)
                    close()
                }
                drawPath(rocket, ShikColors.White)
                drawPath(rocket, ShikColors.RoyalBlue, style = Stroke(width = 5f))
                drawCircle(ShikColors.Cyan, radius = width * 0.075f, center = Offset(width * 0.5f, height * 0.40f))
                val flame = Path().apply {
                    moveTo(width * 0.42f, height * 0.71f)
                    cubicTo(width * 0.43f, height * 0.91f, width * 0.50f, height * 0.88f, width * 0.50f, height * 0.99f)
                    cubicTo(width * 0.55f, height * 0.89f, width * 0.58f, height * 0.88f, width * 0.58f, height * 0.71f)
                    close()
                }
                drawPath(flame, ShikColors.Cyan)
                drawCircle(ShikColors.RoyalBlue, radius = 5f, center = Offset(width * 0.22f, height * 0.37f))
                drawCircle(ShikColors.RoyalBlue, radius = 4f, center = Offset(width * 0.78f, height * 0.56f))
            }
            1 -> {
                val left = width * 0.22f
                val top = height * 0.22f
                val unit = width * 0.11f
                drawRoundRect(
                    color = ShikColors.White,
                    topLeft = Offset(left, top),
                    size = Size(width * 0.56f, height * 0.56f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(20f)
                )
                drawRoundRect(
                    color = ShikColors.RoyalBlue,
                    topLeft = Offset(left, top),
                    size = Size(width * 0.56f, height * 0.56f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(20f),
                    style = Stroke(width = 5f)
                )
                val cells = listOf(
                    0 to 0, 1 to 0, 2 to 0, 0 to 1, 2 to 1, 0 to 2, 1 to 2, 2 to 2,
                    4 to 0, 5 to 0, 6 to 0, 4 to 1, 6 to 1, 4 to 2, 5 to 2, 6 to 2,
                    0 to 4, 1 to 4, 2 to 4, 0 to 5, 2 to 5, 0 to 6, 1 to 6, 2 to 6,
                    3 to 3, 5 to 4, 4 to 5, 6 to 6, 3 to 5
                )
                cells.forEach { (x, y) ->
                    drawRect(
                        color = ShikColors.DeepBlue,
                        topLeft = Offset(left + unit * (x + 0.45f), top + unit * (y + 0.45f)),
                        size = Size(unit * 0.58f, unit * 0.58f)
                    )
                }
            }
            else -> {
                drawRoundRect(
                    color = ShikColors.White,
                    topLeft = Offset(width * 0.25f, height * 0.43f),
                    size = Size(width * 0.50f, height * 0.39f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(24f)
                )
                drawRoundRect(
                    color = ShikColors.RoyalBlue,
                    topLeft = Offset(width * 0.25f, height * 0.43f),
                    size = Size(width * 0.50f, height * 0.39f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(24f),
                    style = Stroke(width = 5f)
                )
                drawArc(
                    color = ShikColors.RoyalBlue,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(width * 0.36f, height * 0.17f),
                    size = Size(width * 0.28f, height * 0.50f),
                    style = Stroke(width = 7f)
                )
                drawCircle(ShikColors.Cyan, radius = width * 0.045f, center = Offset(width * 0.5f, height * 0.61f))
            }
        }
    }
}
