package com.shik.app.home

import android.os.Environment
import android.os.StatFs
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shik.app.BuildConfig
import com.shik.app.data.ShikUserProfile
import com.shik.app.data.UserPreferencesRepository
import com.shik.app.profile.ProfileAvatar
import com.shik.app.transfer.TransferBenchmarkResult
import com.shik.app.transfer.TransferBenchmarkRunner
import com.shik.app.transfer.TransferDeviceProfile
import com.shik.app.ui.locale.shikString
import com.shik.app.ui.theme.LocalShikReducedMotion
import com.shik.app.ui.theme.ShikColors
import com.shik.app.ui.theme.shikGlass
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ShikHomeScreen(
    profile: ShikUserProfile,
    repository: UserPreferencesRepository,
    onEditProfileClick: () -> Unit,
    onSendClick: () -> Unit,
    onReceiveClick: () -> Unit,
    onOptimizationClick: () -> Unit = {},
    onStorageClick: () -> Unit = {}
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val reducedMotion = LocalShikReducedMotion.current
    var isLaunching by remember { mutableStateOf(false) }
    var isScanning by remember { mutableStateOf(false) }
    var showGuideAndAboutDialog by remember { mutableStateOf(false) }
    var showBenchmarkDialog by remember { mutableStateOf(false) }
    var benchmarkRunning by remember { mutableStateOf(false) }
    var benchmarkResult by remember { mutableStateOf<TransferBenchmarkResult?>(null) }
    var benchmarkError by remember { mutableStateOf<String?>(null) }

    Box(modifier = Modifier.fillMaxSize().background(ShikColors.IceBackground)) {
        HomeBackdrop()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HomeHeader(
                profile = profile,
                onAboutClick = { showGuideAndAboutDialog = true },
                onThemeToggleClick = {
                    scope.launch { repository.updateDarkMode(!profile.isDarkMode) }
                },
                onEditProfileClick = onEditProfileClick,
                onLanguageSelected = { language -> scope.launch { repository.updateLanguage(language) } }
            )

            BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
                val horizontal = maxWidth >= 560.dp
                val boxGap = 8.dp
                val tileHeight = if (horizontal) {
                    (maxHeight - 196.dp).coerceIn(124.dp, 200.dp)
                } else {
                    ((maxHeight - 208.dp) / 2f).coerceIn(112.dp, 168.dp)
                }
                val iconCircleSize = if (tileHeight < 150.dp) 74.dp else if (horizontal) 94.dp else 86.dp
                val iconSize = if (tileHeight < 140.dp) 58.dp else if (horizontal) 82.dp else 72.dp
                val estimatedClusterHeight = if (horizontal) {
                    tileHeight + boxGap * 2 + 168.dp
                } else {
                    tileHeight * 2 + boxGap * 3 + 168.dp
                }
                val extraVerticalSpace = (maxHeight - estimatedClusterHeight).coerceAtLeast(0.dp)
                val topOffset = (extraVerticalSpace * 0.42f).coerceIn(0.dp, 34.dp)

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (topOffset > 0.dp) {
                        Spacer(modifier = Modifier.height(topOffset))
                    }

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(boxGap)
                    ) {
                        if (horizontal) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(boxGap),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ActionTile(
                                    title = shikString("ارسال", "Send"),
                                    subtitle = shikString("فایل‌ها را انتخاب و ارسال کن", "Choose files and send"),
                                    isPrimary = true,
                                    iconContainerSize = iconCircleSize,
                                    modifier = Modifier.weight(1f).height(tileHeight).testTag("home_send_tile"),
                                    icon = { AnimatedRocketIcon(isLaunching, Modifier.size(iconSize)) },
                                    onClick = {
                                        if (!reducedMotion) {
                                            isLaunching = true
                                            scope.launch { delay(850); isLaunching = false }
                                        }
                                        onSendClick()
                                    }
                                )
                                ActionTile(
                                    title = shikString("دریافت", "Receive"),
                                    subtitle = shikString("برای دریافت فایل آماده شو", "Get ready to receive"),
                                    isPrimary = false,
                                    iconContainerSize = iconCircleSize,
                                    modifier = Modifier.weight(1f).height(tileHeight).testTag("home_receive_tile"),
                                    icon = { AnimatedReceivePortalIcon(isScanning, Modifier.size(iconSize)) },
                                    onClick = {
                                        if (!reducedMotion) {
                                            isScanning = true
                                            scope.launch { delay(1250); isScanning = false }
                                        }
                                        onReceiveClick()
                                    }
                                )
                            }
                        } else {
                            ActionTile(
                                title = shikString("ارسال", "Send"),
                                subtitle = shikString("فایل‌ها را انتخاب و ارسال کن", "Choose files and send"),
                                isPrimary = true,
                                iconContainerSize = iconCircleSize,
                                modifier = Modifier.fillMaxWidth().height(tileHeight).testTag("home_send_tile"),
                                icon = { AnimatedRocketIcon(isLaunching, Modifier.size(iconSize)) },
                                onClick = {
                                    if (!reducedMotion) {
                                        isLaunching = true
                                        scope.launch { delay(850); isLaunching = false }
                                    }
                                    onSendClick()
                                }
                            )
                            ActionTile(
                                title = shikString("دریافت", "Receive"),
                                subtitle = shikString("برای دریافت فایل آماده شو", "Get ready to receive"),
                                isPrimary = false,
                                iconContainerSize = iconCircleSize,
                                modifier = Modifier.fillMaxWidth().height(tileHeight).testTag("home_receive_tile"),
                                icon = { AnimatedReceivePortalIcon(isScanning, Modifier.size(iconSize)) },
                                onClick = {
                                    if (!reducedMotion) {
                                        isScanning = true
                                        scope.launch { delay(1250); isScanning = false }
                                    }
                                    onReceiveClick()
                                }
                            )
                        }

                        DeviceOptimizationCard(
                            profile = profile,
                            onClick = onOptimizationClick
                        )
                        CompactStorageCard(onClick = onStorageClick)
                    }
                }
            }
        }
    }

    if (showGuideAndAboutDialog) {
        val email = "hesammeli26@gmail.com"
        val realVersion = BuildConfig.VERSION_NAME
        AlertDialog(
            onDismissRequest = { showGuideAndAboutDialog = false },
            modifier = Modifier.testTag("home_about_dialog"),
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.Info, contentDescription = null, tint = ShikColors.RoyalBlue)
                    Text(
                        text = shikString("راهنمای سریع و درباره شیک", "Quick Start & About Shik"),
                        fontWeight = FontWeight.Bold,
                        color = ShikColors.DeepBlue
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = shikString("راهنمای سریع", "Quick Start"),
                        style = MaterialTheme.typography.labelLarge,
                        color = ShikColors.RoyalBlue,
                        fontWeight = FontWeight.Bold
                    )
                    HelpStepRow(
                        title = shikString("۱. آماده‌سازی گیرنده", "1. Prepare receiver"),
                        detail = shikString("روی گوشی مقصد «دریافت» را بزن تا شبکه محلی و کد QR ساخته شود.", "Tap Receive on the destination phone to start the local hotspot and generate the QR code.")
                    )
                    HelpStepRow(
                        title = shikString("۲. انتخاب و اسکن", "2. Select & scan"),
                        detail = shikString("روی گوشی مقابل «ارسال» را بزن، فایل‌ها را انتخاب کن، QR را اسکن کن و رمز اتصال را وارد کن.", "Tap Send on the other phone, choose files, scan the QR code, and enter the receiver's connection password.")
                    )
                    HelpStepRow(
                        title = shikString("۳. ارسال دوطرفه بدون قطع اتصال", "3. Two-way persistent session"),
                        detail = shikString("پس از اتصال، هر دو گوشی در صفحه اتصال هستند و می‌توانند بدون اسکن مجدد فایل بفرستند، نصب کنند یا باز کنند.", "Once connected, both phones enter the connection screen and can send files either way without re-scanning, plus install APKs or open media.")
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = ShikColors.DividerColor
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = shikString("درباره شیک", "About Shik"),
                            style = MaterialTheme.typography.labelLarge,
                            color = ShikColors.RoyalBlue,
                            fontWeight = FontWeight.Bold
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = ShikColors.SurfaceTint
                        ) {
                            Text(
                                text = "Shik v$realVersion",
                                style = MaterialTheme.typography.labelMedium,
                                color = ShikColors.DeepBlue,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                                    .testTag("about_version_badge")
                            )
                        }
                    }
                    Text(
                        text = shikString("سازنده: حسام", "Manufacturer: Hesam"),
                        style = MaterialTheme.typography.titleSmall,
                        color = ShikColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = shikString(
                            "ساخته شده با ❤️ برای شما دوستان",
                            "Made with ❤️ for you friends"
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = ShikColors.TextPrimary
                    )
                    Text(
                        text = shikString(
                            "شیک برنامه‌ای از ناین پروجکتس است.",
                            "Shik is a program from Nine projects."
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = ShikColors.TextPrimary
                    )
                    Text(
                        text = shikString(
                            "لطفاً نظرات، مشکلات و پیشنهادات خود را برای ما ارسال کنید:",
                            "Please send us your feedback, problems and comments:"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = ShikColors.TextSecondary
                    )
                    OutlinedButton(
                        onClick = {
                            clipboardManager.setText(AnnotatedString(email))
                            val mailIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email")).apply {
                                putExtra(Intent.EXTRA_SUBJECT, "Shik v$realVersion Feedback")
                            }
                            runCatching { context.startActivity(mailIntent) }
                                .onFailure {
                                    Toast.makeText(
                                        context,
                                        if (profile.language == "fa") "ایمیل کپی شد: $email" else "Copied: $email",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("about_email_button")
                    ) {
                        Icon(Icons.Outlined.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text(email, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = {
                            showGuideAndAboutDialog = false
                            showBenchmarkDialog = true
                            if (!benchmarkRunning && benchmarkResult == null) {
                                benchmarkRunning = true
                                benchmarkError = null
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        runCatching {
                                            TransferBenchmarkRunner.runLoopbackBenchmark(
                                                totalBytes = TransferBenchmarkRunner.DEFAULT_BENCHMARK_BYTES,
                                                profile = TransferDeviceProfile.detect(context.applicationContext),
                                                spoolDirectory = context.cacheDir
                                            )
                                        }
                                    }
                                    benchmarkRunning = false
                                    res.onSuccess { benchmarkResult = it }
                                        .onFailure { benchmarkError = it.localizedMessage ?: "Benchmark failed." }
                                }
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("about_benchmark_button")
                    ) {
                        Icon(Icons.Outlined.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text(
                            shikString("آزمایش واقعی سرعت موتور انتقال", "Run Transfer Engine Benchmark"),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showGuideAndAboutDialog = false }) {
                    Text(shikString("بستن", "Close"))
                }
            }
        )
    }

    if (showBenchmarkDialog) {
        AlertDialog(
            onDismissRequest = { if (!benchmarkRunning) showBenchmarkDialog = false },
            modifier = Modifier.testTag("transfer_benchmark_dialog"),
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.Speed, contentDescription = null, tint = ShikColors.RoyalBlue)
                    Text(
                        text = shikString("بنچمارک موتور انتقال", "Transfer Engine Benchmark"),
                        fontWeight = FontWeight.Bold,
                        color = ShikColors.DeepBlue
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = shikString(
                            "این آزمایش یک انتقال رمزنگاری‌شده AES-GCM روی سوکت محلی و حافظه همین دستگاه اجرا می‌کند و سرعت واقعی، میانگین پایدار و حداکثر ثبت‌شده را بدون عددسازی نشان می‌دهد.",
                            "Measures an unthrottled local encrypted AES-GCM loopback stream + disk spool on this device and reports actual, sustained average, and peak throughput."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = ShikColors.TextSecondary
                    )
                    if (benchmarkRunning) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(vertical = 8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), color = ShikColors.RoyalBlue)
                            Text(
                                shikString("در حال اجرای آزمایش ۴۸ مگابایتی…", "Running 48 MiB streaming benchmark…"),
                                color = ShikColors.TextPrimary
                            )
                        }
                    }
                    benchmarkError?.let { err ->
                        Text(err, color = ShikColors.DangerRed, style = MaterialTheme.typography.bodySmall)
                    }
                    benchmarkResult?.let { res ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = ShikColors.SurfaceTint,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                BenchmarkStatRow(
                                    label = shikString("سرعت واقعی پایانی", "Actual (window)"),
                                    value = String.format(Locale.US, "%.1f MB/s", res.actualMBps)
                                )
                                BenchmarkStatRow(
                                    label = shikString("میانگین سرعت پایدار", "Sustained average"),
                                    value = String.format(Locale.US, "%.1f MB/s", res.sustainedAvgMBps)
                                )
                                BenchmarkStatRow(
                                    label = shikString("حداکثر سرعت ثبت‌شده", "Peak recorded"),
                                    value = String.format(Locale.US, "%.1f MB/s", res.peakMBps)
                                )
                                HorizontalDivider(color = ShikColors.DividerColor)
                                BenchmarkStatRow(
                                    label = shikString("پروفایل دستگاه", "Device profile"),
                                    value = "${res.deviceProfileLabel} (${res.chunkSizeBytes / 1024} KiB)"
                                )
                                BenchmarkStatRow(
                                    label = shikString("زمان کل / صحت داده", "Elapsed / Integrity"),
                                    value = "${res.elapsedMillis} ms • ${if (res.verifiedIntegrity) "OK" else "FAIL"}"
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !benchmarkRunning,
                    onClick = {
                        benchmarkRunning = true
                        benchmarkError = null
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                runCatching {
                                    TransferBenchmarkRunner.runLoopbackBenchmark(
                                        totalBytes = TransferBenchmarkRunner.DEFAULT_BENCHMARK_BYTES,
                                        profile = TransferDeviceProfile.detect(context.applicationContext),
                                        spoolDirectory = context.cacheDir
                                    )
                                }
                            }
                            benchmarkRunning = false
                            res.onSuccess { benchmarkResult = it }
                                .onFailure { benchmarkError = it.localizedMessage ?: "Benchmark failed." }
                        }
                    },
                    modifier = Modifier.testTag("rerun_benchmark_button")
                ) {
                    Text(shikString("اجرای مجدد", "Run again"))
                }
            },
            dismissButton = {
                Button(
                    enabled = !benchmarkRunning,
                    onClick = { showBenchmarkDialog = false }
                ) {
                    Text(shikString("بستن", "Close"))
                }
            }
        )
    }
}

@Composable
private fun BenchmarkStatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = ShikColors.TextSecondary)
        Text(value, style = MaterialTheme.typography.labelLarge, color = ShikColors.DeepBlue, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun HelpStepRow(title: String, detail: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = ShikColors.DeepBlue, fontWeight = FontWeight.Bold)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = ShikColors.TextSecondary)
    }
}

@Composable
private fun HomeHeader(
    profile: ShikUserProfile,
    onAboutClick: () -> Unit,
    onThemeToggleClick: () -> Unit,
    onEditProfileClick: () -> Unit,
    onLanguageSelected: (String) -> Unit
) {
    val themeIcon = if (profile.isDarkMode) Icons.Outlined.LightMode else Icons.Outlined.DarkMode
    val themeDesc = if (profile.isDarkMode) {
        shikString("حالت روز", "Switch to light mode")
    } else {
        shikString("حالت شب", "Switch to dark mode")
    }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .shikGlass(cornerRadius = 24.dp, elevation = 5.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        val wideLayout = maxWidth >= 460.dp
        if (wideLayout) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onEditProfileClick)
                        .testTag("home_profile_avatar_button")
                ) {
                    ProfileAvatar(profile.profilePictureUri, profile.presetAvatarId, size = 42.dp)
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Shik",
                        style = MaterialTheme.typography.titleMedium,
                        color = ShikColors.DeepBlue,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        text = profile.username.ifBlank { shikString("کاربر شیک", "Shik user") },
                        style = MaterialTheme.typography.labelMedium,
                        color = ShikColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                LanguageTogglePill(
                    selectedLanguage = profile.language,
                    onLanguageSelected = onLanguageSelected
                )

                HeaderCircleAction(
                    icon = themeIcon,
                    contentDescription = themeDesc,
                    tint = if (profile.isDarkMode) ShikColors.Cyan else ShikColors.DeepBlue,
                    tag = "home_theme_toggle_button",
                    onClick = onThemeToggleClick
                )
                HeaderCircleAction(
                    icon = Icons.Outlined.Info,
                    contentDescription = shikString("راهنمای سریع و درباره شیک", "Quick Start & About"),
                    tint = ShikColors.RoyalBlue,
                    tag = "home_about_button",
                    onClick = onAboutClick
                )
                HeaderCircleAction(
                    icon = Icons.Outlined.Edit,
                    contentDescription = shikString("ویرایش پروفایل", "Edit profile"),
                    tint = ShikColors.DeepBlue,
                    tag = "home_profile_edit_button",
                    onClick = onEditProfileClick
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(onClick = onEditProfileClick)
                            .testTag("home_profile_avatar_button")
                    ) {
                        ProfileAvatar(profile.profilePictureUri, profile.presetAvatarId, size = 42.dp)
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Shik",
                            style = MaterialTheme.typography.titleMedium,
                            color = ShikColors.DeepBlue,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        Text(
                            text = profile.username.ifBlank { shikString("کاربر شیک", "Shik user") },
                            style = MaterialTheme.typography.labelMedium,
                            color = ShikColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    HeaderCircleAction(
                        icon = themeIcon,
                        contentDescription = themeDesc,
                        tint = if (profile.isDarkMode) ShikColors.Cyan else ShikColors.DeepBlue,
                        tag = "home_theme_toggle_button",
                        onClick = onThemeToggleClick
                    )
                    HeaderCircleAction(
                        icon = Icons.Outlined.Info,
                        contentDescription = shikString("راهنمای سریع و درباره شیک", "Quick Start & About"),
                        tint = ShikColors.RoyalBlue,
                        tag = "home_about_button",
                        onClick = onAboutClick
                    )
                    HeaderCircleAction(
                        icon = Icons.Outlined.Edit,
                        contentDescription = shikString("ویرایش پروفایل", "Edit profile"),
                        tint = ShikColors.DeepBlue,
                        tag = "home_profile_edit_button",
                        onClick = onEditProfileClick
                    )
                }

                LanguageTogglePill(
                    selectedLanguage = profile.language,
                    onLanguageSelected = onLanguageSelected,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun HeaderCircleAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
    tag: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(ShikColors.SurfaceCard.copy(alpha = 0.88f))
            .clickable(onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint)
    }
}

@Composable
private fun LanguageTogglePill(
    selectedLanguage: String,
    onLanguageSelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = ShikColors.SurfaceCard.copy(alpha = 0.88f),
        modifier = modifier.heightIn(min = 42.dp).testTag("home_language_toggle")
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            LanguagePillOption(
                label = "فارسی",
                selected = selectedLanguage == "fa",
                onClick = { onLanguageSelected("fa") },
                modifier = Modifier.weight(1f, fill = false)
            )
            LanguagePillOption(
                label = "English",
                selected = selectedLanguage == "en",
                onClick = { onLanguageSelected("en") },
                modifier = Modifier.weight(1f, fill = false)
            )
        }
    }
}

@Composable
private fun LanguagePillOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(50),
        color = if (selected) ShikColors.RoyalBlue else Color.Transparent
    ) {
        Text(
            text = label,
            color = if (selected) ShikColors.White else ShikColors.DeepBlue,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun ActionTile(
    title: String,
    subtitle: String,
    isPrimary: Boolean,
    modifier: Modifier = Modifier,
    iconContainerSize: androidx.compose.ui.unit.Dp = 86.dp,
    icon: @Composable () -> Unit,
    onClick: () -> Unit
) {
    val gradient = if (isPrimary) {
        if (ShikColors.isDark) {
            listOf(Color(0xFF2855F7), Color(0xFF1D4ED8), Color(0xFF0EA5E9))
        } else {
            listOf(Color(0xFF1E50FF), Color(0xFF176FEF), Color(0xFF44D9FF))
        }
    } else {
        if (ShikColors.isDark) {
            listOf(Color(0xFF182640), Color(0xFF1E3254), Color(0xFF223D66))
        } else {
            listOf(Color(0xFFFFFFFF), Color(0xFFE9F5FF), Color(0xFFCDEBFF))
        }
    }
    val titleColor = if (isPrimary) ShikColors.White else ShikColors.DeepBlue
    val subtitleColor = if (isPrimary) ShikColors.White.copy(alpha = 0.86f) else ShikColors.TextSecondary

    Column(
        modifier = modifier
            .shadow(8.dp, RoundedCornerShape(28.dp))
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(gradient))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier.size(iconContainerSize).shadow(8.dp, CircleShape).clip(CircleShape)
                .background(if (isPrimary) ShikColors.White.copy(alpha = 0.16f) else ShikColors.SurfaceCard.copy(alpha = 0.72f))
                .shikGlass(cornerRadius = 100.dp, elevation = 0.dp, tint = if (isPrimary) ShikColors.White.copy(alpha = 0.12f) else ShikColors.SurfaceCard.copy(alpha = 0.68f)),
            contentAlignment = Alignment.Center
        ) {
            icon()
        }
        Spacer(Modifier.height(6.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, color = titleColor, fontWeight = FontWeight.Bold)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = subtitleColor, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DeviceOptimizationCard(
    profile: ShikUserProfile,
    onClick: () -> Unit
) {
    val reclaimableSubtitle = when {
        profile.lastReclaimableBytes > 0L -> shikString(
            "فضای قابل آزادسازی: ${formatBytes(profile.lastReclaimableBytes)}",
            "Reclaimable: ${formatBytes(profile.lastReclaimableBytes)}"
        )
        profile.batterySaverEnabled -> shikString(
            "حالت صرفه‌جویی باتری فعال است",
            "Battery Saver mode active"
        )
        else -> shikString(
            "بررسی حافظه، کارایی، امنیت و سلامت",
            "Inspect storage, performance, security & health"
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 82.dp)
            .shikGlass(cornerRadius = 22.dp, elevation = 6.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 12.dp)
            .testTag("home_device_optimization_card"),
        verticalArrangement = Arrangement.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(ShikColors.SurfaceTint),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.HealthAndSafety,
                    contentDescription = null,
                    tint = ShikColors.RoyalBlue,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    shikString("بهینه‌سازی دستگاه", "Device Optimization"),
                    style = MaterialTheme.typography.titleSmall,
                    color = ShikColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = reclaimableSubtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = ShikColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = if (profile.batterySaverEnabled) ShikColors.SuccessTint else ShikColors.SurfaceTint,
                modifier = Modifier.testTag("home_optimization_status_badge")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (profile.batterySaverEnabled) {
                        Icon(
                            Icons.Outlined.BatterySaver,
                            contentDescription = null,
                            tint = ShikColors.SuccessGreen,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Text(
                        text = if (profile.batterySaverEnabled) {
                            shikString("صرفه‌جویی", "Eco")
                        } else {
                            shikString("اسکن", "Optimize")
                        },
                        color = if (profile.batterySaverEnabled) ShikColors.SuccessGreen else ShikColors.DeepBlue,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactStorageCard(onClick: () -> Unit) {
    val reducedMotion = LocalShikReducedMotion.current
    val animDuration = if (reducedMotion) 0 else 650
    val colorDuration = if (reducedMotion) 0 else 300
    val storage = remember {
        runCatching {
            val stat = StatFs(Environment.getDataDirectory().absolutePath)
            val total = stat.totalBytes.coerceAtLeast(1L)
            val available = stat.availableBytes.coerceAtLeast(0L)
            StorageSnapshot(totalBytes = total, availableBytes = available)
        }.getOrElse { StorageSnapshot(totalBytes = 1L, availableBytes = 0L) }
    }
    val usedFraction = (1f - storage.availableBytes.toFloat() / storage.totalBytes.toFloat()).coerceIn(0f, 1f)
    val isCriticalStorage = usedFraction > 0.90f
    val animatedUsed by animateFloatAsState(
        targetValue = usedFraction,
        animationSpec = tween(animDuration, easing = FastOutSlowInEasing),
        label = "storage_usage_animation"
    )
    val barStartColor by animateColorAsState(
        targetValue = if (isCriticalStorage) ShikColors.DangerRed else ShikColors.RoyalBlue,
        animationSpec = tween(colorDuration),
        label = "storage_bar_start"
    )
    val barEndColor by animateColorAsState(
        targetValue = if (isCriticalStorage) ShikColors.DangerRedLight else ShikColors.Cyan,
        animationSpec = tween(colorDuration),
        label = "storage_bar_end"
    )
    val trackColor by animateColorAsState(
        targetValue = if (isCriticalStorage) ShikColors.DangerTrack else ShikColors.TrackColor,
        animationSpec = tween(colorDuration),
        label = "storage_track_color"
    )
    val accentBgColor by animateColorAsState(
        targetValue = if (isCriticalStorage) ShikColors.DangerTint else ShikColors.SurfaceTint,
        animationSpec = tween(colorDuration),
        label = "storage_accent_bg"
    )
    val accentFgColor by animateColorAsState(
        targetValue = if (isCriticalStorage) ShikColors.DangerRed else ShikColors.RoyalBlue,
        animationSpec = tween(colorDuration),
        label = "storage_accent_fg"
    )
    val percentTextColor by animateColorAsState(
        targetValue = if (isCriticalStorage) ShikColors.DangerRed else ShikColors.DeepBlue,
        animationSpec = tween(colorDuration),
        label = "storage_percent_text_color"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 82.dp)
            .shikGlass(cornerRadius = 22.dp, elevation = 6.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 12.dp)
            .testTag("home_storage_card"),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(accentBgColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Outlined.Storage, contentDescription = null, tint = accentFgColor, modifier = Modifier.size(18.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(shikString("حافظه دستگاه و فایل‌ها", "Device storage & files"), style = MaterialTheme.typography.titleSmall, color = ShikColors.TextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = shikString("آزاد: ${formatBytes(storage.availableBytes)}", "Available: ${formatBytes(storage.availableBytes)}"),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isCriticalStorage) ShikColors.DangerRed else ShikColors.TextSecondary,
                    maxLines = 1
                )
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = accentBgColor,
                modifier = Modifier.testTag("home_storage_percent_badge")
            ) {
                Text(
                    text = "${(animatedUsed * 100).toInt()}%",
                    color = percentTextColor,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape)
                .background(trackColor)
                .testTag("home_storage_progress_bar")
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedUsed)
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(Brush.horizontalGradient(listOf(barStartColor, barEndColor)))
            )
        }
    }
}

@Composable
private fun HomeBackdrop() {
    Box(modifier = Modifier.fillMaxSize()) {
        val topGlow = if (ShikColors.isDark) Color(0xFF1D4ED8).copy(alpha = 0.28f) else Color(0xFF9BEFFF).copy(alpha = 0.42f)
        val bottomGlow = if (ShikColors.isDark) Color(0xFF0EA5E9).copy(alpha = 0.16f) else Color(0xFF8FAFFF).copy(alpha = 0.24f)
        Box(
            modifier = Modifier.align(Alignment.TopEnd).size(280.dp)
                .background(Brush.radialGradient(listOf(topGlow, Color.Transparent)))
        )
        Box(
            modifier = Modifier.align(Alignment.BottomStart).size(300.dp)
                .background(Brush.radialGradient(listOf(bottomGlow, Color.Transparent)))
        )
    }
}

private data class StorageSnapshot(val totalBytes: Long, val availableBytes: Long)

private fun formatBytes(bytes: Long): String {
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unitIndex = 0
    while (value >= 1024.0 && unitIndex < units.lastIndex) {
        value /= 1024.0
        unitIndex++
    }
    return String.format(Locale.US, "%.1f %s", value, units[unitIndex])
}
