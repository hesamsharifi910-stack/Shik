package com.shik.app.home

import android.os.StatFs
import android.os.Environment
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.shik.app.R
import com.shik.app.data.ShikUserProfile
import com.shik.app.data.UserPreferencesRepository
import com.shik.app.profile.EditProfileDialog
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
    onSendClick: () -> Unit,
    onReceiveClick: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var showProfileEditor by remember { mutableStateOf(false) }
    var isLaunching by remember { mutableStateOf(false) }
    var isScanning by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize().background(ShikColors.IceBackground)) {
        HomeBackdrop()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            HomeHeader(
                profile = profile,
                onSettingsClick = { showProfileEditor = true },
                onLanguageSelected = { language -> scope.launch { repository.updateLanguage(language) } }
            )

            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = shikString("چه کاری می‌خواهی انجام بدهی؟", "What would you like to do?"),
                    style = MaterialTheme.typography.headlineSmall,
                    color = ShikColors.TextPrimary,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = shikString("ارسال و دریافت فایل، ساده و سریع", "Share files simply and quickly"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = ShikColors.TextSecondary,
                    textAlign = TextAlign.Center
                )
            }

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val horizontal = maxWidth >= 560.dp
                if (horizontal) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        ActionTile(
                            title = shikString("ارسال", "Send"),
                            subtitle = shikString("فایل‌ها را انتخاب و ارسال کن", "Choose files and send them"),
                            isPrimary = true,
                            modifier = Modifier.weight(1f),
                            icon = { AnimatedRocketIcon(isLaunching, Modifier.size(112.dp)) },
                            onClick = {
                                isLaunching = true
                                scope.launch { delay(850); isLaunching = false }
                                onSendClick()
                            }
                        )
                        ActionTile(
                            title = shikString("دریافت", "Receive"),
                            subtitle = shikString("برای دریافت فایل آماده شو", "Get ready to receive files"),
                            isPrimary = false,
                            modifier = Modifier.weight(1f),
                            icon = { AnimatedReceivePortalIcon(isScanning, Modifier.size(112.dp)) },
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
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ActionTile(
                            title = shikString("ارسال", "Send"),
                            subtitle = shikString("فایل‌ها را انتخاب و ارسال کن", "Choose files and send them"),
                            isPrimary = true,
                            modifier = Modifier.fillMaxWidth(),
                            icon = { AnimatedRocketIcon(isLaunching, Modifier.size(100.dp)) },
                            onClick = {
                                isLaunching = true
                                scope.launch { delay(850); isLaunching = false }
                                onSendClick()
                            }
                        )
                        ActionTile(
                            title = shikString("دریافت", "Receive"),
                            subtitle = shikString("برای دریافت فایل آماده شو", "Get ready to receive files"),
                            isPrimary = false,
                            modifier = Modifier.fillMaxWidth(),
                            icon = { AnimatedReceivePortalIcon(isScanning, Modifier.size(100.dp)) },
                            onClick = {
                                isScanning = true
                                scope.launch { delay(1250); isScanning = false }
                                onReceiveClick()
                            }
                        )
                    }
                }
            }

            StorageAndConnectionCard()
            Spacer(modifier = Modifier.height(2.dp))
        }
    }

    if (showProfileEditor) {
        EditProfileDialog(
            initialProfile = profile,
            repository = repository,
            onDismiss = { showProfileEditor = false },
            onSaved = { showProfileEditor = false }
        )
    }
}

@Composable
private fun HomeHeader(
    profile: ShikUserProfile,
    onSettingsClick: () -> Unit,
    onLanguageSelected: (String) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().shikGlass(cornerRadius = 26.dp, elevation = 5.dp).padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            modifier = Modifier.size(42.dp),
            shape = RoundedCornerShape(14.dp),
            color = Color.White.copy(alpha = 0.72f)
        ) {
            androidx.compose.foundation.Image(
                painter = painterResource(R.drawable.ic_shik_logo),
                contentDescription = "Shik logo",
                modifier = Modifier.padding(2.dp)
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text("Shik", style = MaterialTheme.typography.titleLarge, color = ShikColors.DeepBlue, fontWeight = FontWeight.Bold)
            Text(
                text = profile.username.ifBlank { shikString("کاربر شیک", "Shik user") },
                style = MaterialTheme.typography.bodySmall,
                color = ShikColors.TextSecondary,
                maxLines = 1
            )
        }
        ProfileAvatar(profile.profilePictureUri, profile.presetAvatarId, size = 42.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(0.dp)) {
            TextButton(onClick = { onLanguageSelected("fa") }, contentPadding = PaddingValues(horizontal = 5.dp, vertical = 0.dp)) {
                Text("فا", color = if (profile.language == "fa") ShikColors.DeepBlue else ShikColors.TextSecondary, fontWeight = if (profile.language == "fa") FontWeight.Bold else FontWeight.Normal)
            }
            TextButton(onClick = { onLanguageSelected("en") }, contentPadding = PaddingValues(horizontal = 5.dp, vertical = 0.dp)) {
                Text("EN", color = if (profile.language == "en") ShikColors.DeepBlue else ShikColors.TextSecondary, fontWeight = if (profile.language == "en") FontWeight.Bold else FontWeight.Normal)
            }
        }
        Box(
            modifier = Modifier.size(42.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.72f)).clickable(onClick = onSettingsClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Outlined.Settings, contentDescription = shikString("تنظیمات پروفایل", "Profile settings"), tint = ShikColors.DeepBlue)
        }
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
            .shadow(8.dp, RoundedCornerShape(30.dp))
            .clip(RoundedCornerShape(30.dp))
            .background(Brush.linearGradient(gradient))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier.size(148.dp).shadow(9.dp, CircleShape).clip(CircleShape)
                .background(if (isPrimary) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.72f))
                .shikGlass(cornerRadius = 100.dp, elevation = 0.dp, tint = if (isPrimary) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.68f)),
            contentAlignment = Alignment.Center
        ) {
            icon()
        }
        Text(title, style = MaterialTheme.typography.headlineSmall, color = titleColor, fontWeight = FontWeight.Bold)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = subtitleColor, textAlign = TextAlign.Center)
    }
}

@Composable
private fun StorageAndConnectionCard() {
    val storage = remember {
        runCatching {
            val stat = StatFs(Environment.getDataDirectory().absolutePath)
            val total = stat.totalBytes.coerceAtLeast(1L)
            val available = stat.availableBytes.coerceAtLeast(0L)
            StorageSnapshot(totalBytes = total, availableBytes = available)
        }.getOrElse { StorageSnapshot(totalBytes = 1L, availableBytes = 0L) }
    }
    val usedFraction = (1f - storage.availableBytes.toFloat() / storage.totalBytes.toFloat()).coerceIn(0f, 1f)
    val animatedUsed by animateFloatAsState(
        targetValue = usedFraction,
        animationSpec = tween(650, easing = FastOutSlowInEasing),
        label = "storage_usage_animation"
    )

    Column(
        modifier = Modifier.fillMaxWidth().shikGlass(cornerRadius = 26.dp, elevation = 7.dp).padding(17.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(modifier = Modifier.size(38.dp).clip(CircleShape).background(Color(0xFFE4F1FF)), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Storage, contentDescription = null, tint = ShikColors.RoyalBlue)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(shikString("وضعیت حافظه دستگاه", "Device storage"), style = MaterialTheme.typography.titleMedium, color = ShikColors.TextPrimary)
                Text(
                    text = shikString("فضای قابل استفاده: ${formatBytes(storage.availableBytes)}", "Available: ${formatBytes(storage.availableBytes)}"),
                    style = MaterialTheme.typography.bodySmall,
                    color = ShikColors.TextSecondary
                )
            }
            Text("${(animatedUsed * 100).toInt()}%", color = ShikColors.DeepBlue, style = MaterialTheme.typography.titleMedium)
        }
        Box(modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(Color(0xFFDCE8FA))) {
            Box(
                modifier = Modifier.fillMaxWidth(animatedUsed).height(8.dp).clip(CircleShape)
                    .background(Brush.horizontalGradient(listOf(ShikColors.RoyalBlue, ShikColors.Cyan)))
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(modifier = Modifier.size(38.dp).clip(CircleShape).background(Color(0xFFE4F8FF)), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Wifi, contentDescription = null, tint = ShikColors.RoyalBlue)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(shikString("وضعیت اتصال", "Connection status"), style = MaterialTheme.typography.titleSmall, color = ShikColors.TextPrimary)
                Text(
                    shikString("آماده راه‌اندازی؛ موتور اتصال در فاز ۵ فعال می‌شود.", "Ready to configure; the connection engine arrives in Phase 5."),
                    style = MaterialTheme.typography.bodySmall,
                    color = ShikColors.TextSecondary
                )
            }
            Surface(shape = RoundedCornerShape(50), color = Color(0xFFE7F4FF)) {
                Text(
                    text = shikString("آماده", "Ready"),
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = ShikColors.DeepBlue
                )
            }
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
