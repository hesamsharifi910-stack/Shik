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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shik.app.data.ShikUserProfile
import com.shik.app.data.UserPreferencesRepository
import com.shik.app.profile.ProfileAvatar
import com.shik.app.ui.locale.shikString
import com.shik.app.ui.theme.ShikColors
import com.shik.app.ui.theme.shikGlass
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ShikHomeScreen(
    profile: ShikUserProfile,
    repository: UserPreferencesRepository,
    onEditProfileClick: () -> Unit,
    onSendClick: () -> Unit,
    onReceiveClick: () -> Unit,
    onStorageClick: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    var isLaunching by remember { mutableStateOf(false) }
    var isScanning by remember { mutableStateOf(false) }
    var showHelpDialog by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize().background(ShikColors.IceBackground)) {
        HomeBackdrop()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            HomeHeader(
                profile = profile,
                onHelpClick = { showHelpDialog = true },
                onEditProfileClick = onEditProfileClick,
                onLanguageSelected = { language -> scope.launch { repository.updateLanguage(language) } }
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = shikString("چه کاری می‌خواهی انجام بدهی؟", "What would you like to do?"),
                    style = MaterialTheme.typography.headlineSmall,
                    color = ShikColors.TextPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = shikString("ارسال و دریافت فایل، ساده و امن", "Share files simply and securely"),
                    style = MaterialTheme.typography.bodySmall,
                    color = ShikColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f, fill = false)) {
                val horizontal = maxWidth >= 560.dp
                if (horizontal) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ActionTile(
                            title = shikString("ارسال", "Send"),
                            subtitle = shikString("فایل‌ها را انتخاب و ارسال کن", "Choose files and send"),
                            isPrimary = true,
                            modifier = Modifier.weight(1f).testTag("home_send_tile"),
                            icon = { AnimatedRocketIcon(isLaunching, Modifier.size(96.dp)) },
                            onClick = {
                                isLaunching = true
                                scope.launch { delay(850); isLaunching = false }
                                onSendClick()
                            }
                        )
                        ActionTile(
                            title = shikString("دریافت", "Receive"),
                            subtitle = shikString("برای دریافت فایل آماده شو", "Get ready to receive"),
                            isPrimary = false,
                            modifier = Modifier.weight(1f).testTag("home_receive_tile"),
                            icon = { AnimatedReceivePortalIcon(isScanning, Modifier.size(96.dp)) },
                            onClick = {
                                isScanning = true
                                scope.launch { delay(1250); isScanning = false }
                                onReceiveClick()
                            }
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ActionTile(
                            title = shikString("ارسال", "Send"),
                            subtitle = shikString("فایل‌ها را انتخاب و ارسال کن", "Choose files and send"),
                            isPrimary = true,
                            modifier = Modifier.fillMaxWidth().testTag("home_send_tile"),
                            icon = { AnimatedRocketIcon(isLaunching, Modifier.size(86.dp)) },
                            onClick = {
                                isLaunching = true
                                scope.launch { delay(850); isLaunching = false }
                                onSendClick()
                            }
                        )
                        ActionTile(
                            title = shikString("دریافت", "Receive"),
                            subtitle = shikString("برای دریافت فایل آماده شو", "Get ready to receive"),
                            isPrimary = false,
                            modifier = Modifier.fillMaxWidth().testTag("home_receive_tile"),
                            icon = { AnimatedReceivePortalIcon(isScanning, Modifier.size(86.dp)) },
                            onClick = {
                                isScanning = true
                                scope.launch { delay(1250); isScanning = false }
                                onReceiveClick()
                            }
                        )
                    }
                }
            }

            CompactStorageCard(onClick = onStorageClick)
        }
    }

    if (showHelpDialog) {
        AlertDialog(
            onDismissRequest = { showHelpDialog = false },
            title = { Text(shikString("راهنمای سریع شیک", "Shik quick guide"), fontWeight = FontWeight.Bold, color = ShikColors.DeepBlue) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                }
            },
            confirmButton = {
                Button(onClick = { showHelpDialog = false }) {
                    Text(shikString("متوجه شدم", "Got it"))
                }
            }
        )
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
    onHelpClick: () -> Unit,
    onEditProfileClick: () -> Unit,
    onLanguageSelected: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .shikGlass(cornerRadius = 24.dp, elevation = 5.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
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

        // Spacious segmented language toggle using space gained from removing extra box
        Surface(
            shape = RoundedCornerShape(50),
            color = Color.White.copy(alpha = 0.85f),
            modifier = Modifier.heightIn(min = 42.dp).testTag("home_language_toggle")
        ) {
            Row(
                modifier = Modifier.padding(3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                LanguagePillOption(
                    label = "فارسی",
                    selected = profile.language == "fa",
                    onClick = { onLanguageSelected("fa") }
                )
                LanguagePillOption(
                    label = "EN",
                    selected = profile.language == "en",
                    onClick = { onLanguageSelected("en") }
                )
            }
        }

        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.82f))
                .clickable(onClick = onHelpClick)
                .testTag("home_help_button"),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Outlined.HelpOutline, contentDescription = shikString("راهنما", "Help"), tint = ShikColors.RoyalBlue)
        }

        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.82f))
                .clickable(onClick = onEditProfileClick)
                .testTag("home_profile_edit_button"),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Outlined.Edit, contentDescription = shikString("ویرایش پروفایل", "Edit profile"), tint = ShikColors.DeepBlue)
        }
    }
}

@Composable
private fun LanguagePillOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(50),
        color = if (selected) ShikColors.RoyalBlue else Color.Transparent
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else ShikColors.DeepBlue,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun ActionTile(
    title: String,
    subtitle: String,
    isPrimary: Boolean,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
    onClick: () -> Unit
) {
    val gradient = if (isPrimary) {
        listOf(Color(0xFF1E50FF), Color(0xFF176FEF), Color(0xFF44D9FF))
    } else {
        listOf(Color(0xFFFFFFFF), Color(0xFFE9F5FF), Color(0xFFCDEBFF))
    }
    val titleColor = if (isPrimary) Color.White else ShikColors.DeepBlue
    val subtitleColor = if (isPrimary) Color.White.copy(alpha = 0.86f) else ShikColors.TextSecondary

    Column(
        modifier = modifier
            .shadow(8.dp, RoundedCornerShape(28.dp))
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(gradient))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier.size(116.dp).shadow(8.dp, CircleShape).clip(CircleShape)
                .background(if (isPrimary) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.72f))
                .shikGlass(cornerRadius = 100.dp, elevation = 0.dp, tint = if (isPrimary) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.68f)),
            contentAlignment = Alignment.Center
        ) {
            icon()
        }
        Text(title, style = MaterialTheme.typography.titleLarge, color = titleColor, fontWeight = FontWeight.Bold)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = subtitleColor, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CompactStorageCard(onClick: () -> Unit) {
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
        animationSpec = tween(650, easing = FastOutSlowInEasing),
        label = "storage_usage_animation"
    )
    val barStartColor by animateColorAsState(
        targetValue = if (isCriticalStorage) ShikColors.DangerRed else ShikColors.RoyalBlue,
        animationSpec = tween(300),
        label = "storage_bar_start"
    )
    val barEndColor by animateColorAsState(
        targetValue = if (isCriticalStorage) ShikColors.DangerRedLight else ShikColors.Cyan,
        animationSpec = tween(300),
        label = "storage_bar_end"
    )
    val trackColor by animateColorAsState(
        targetValue = if (isCriticalStorage) ShikColors.DangerTrack else Color(0xFFDCE8FA),
        animationSpec = tween(300),
        label = "storage_track_color"
    )
    val accentBgColor by animateColorAsState(
        targetValue = if (isCriticalStorage) ShikColors.DangerTint else Color(0xFFE4F1FF),
        animationSpec = tween(300),
        label = "storage_accent_bg"
    )
    val accentFgColor by animateColorAsState(
        targetValue = if (isCriticalStorage) ShikColors.DangerRed else ShikColors.RoyalBlue,
        animationSpec = tween(300),
        label = "storage_accent_fg"
    )
    val percentTextColor by animateColorAsState(
        targetValue = if (isCriticalStorage) ShikColors.DangerRed else ShikColors.DeepBlue,
        animationSpec = tween(300),
        label = "storage_percent_text_color"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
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
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Outlined.Wifi, contentDescription = null, tint = accentFgColor, modifier = Modifier.size(14.dp))
                    Text("${(animatedUsed * 100).toInt()}%", color = percentTextColor, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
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
        Box(
            modifier = Modifier.align(Alignment.TopEnd).size(280.dp)
                .background(Brush.radialGradient(listOf(Color(0xFF9BEFFF).copy(alpha = 0.42f), Color.Transparent)))
        )
        Box(
            modifier = Modifier.align(Alignment.BottomStart).size(300.dp)
                .background(Brush.radialGradient(listOf(Color(0xFF8FAFFF).copy(alpha = 0.24f), Color.Transparent)))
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
