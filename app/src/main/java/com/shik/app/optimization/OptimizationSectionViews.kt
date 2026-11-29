package com.shik.app.optimization

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.BatteryFull
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Cached
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GppGood
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.TipsAndUpdates
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.shik.app.R
import com.shik.app.content.AppIconRef
import com.shik.app.content.formatByteSize
import com.shik.app.ui.locale.shikString
import com.shik.app.ui.theme.ShikColors
import com.shik.app.ui.theme.shikGlass
import java.util.Locale

@Composable
internal fun StorageManagementTab(
    report: StorageOptimizationReport?,
    selectedPaths: Map<String, Boolean>,
    onTogglePath: (String) -> Unit,
    onSelectAllDuplicatesKeepOne: () -> Unit,
    onCleanResidualApksClick: () -> Unit,
    onClearShikCacheClick: () -> Unit,
    onOpenSystemStorageClick: () -> Unit,
    onOpenAppSettings: (String) -> Unit,
    onGrantAllFilesClick: () -> Unit,
    packageName: String
) {
    if (report == null) {
        OptimizationEmptySectionPrompt()
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionInfoCard(
                title = shikString("وضعیت فضای اشغالی و قابل آزادسازی", "Occupied vs. Reclaimable Space"),
                icon = Icons.Outlined.Storage
            ) {
                val occupiedFraction = (report.occupiedDeviceBytes.toFloat() / report.totalDeviceBytes.coerceAtLeast(1L))
                    .coerceIn(0f, 1f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        shikString(
                            "اشغال‌شده: ${formatByteSize(report.occupiedDeviceBytes)}",
                            "Occupied: ${formatByteSize(report.occupiedDeviceBytes)}"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = ShikColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        shikString(
                            "قابل آزادسازی: ${formatByteSize(report.reclaimableBytes)}",
                            "Reclaimable: ${formatByteSize(report.reclaimableBytes)}"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = ShikColors.RoyalBlue,
                        fontWeight = FontWeight.Bold
                    )
                }
                LinearProgressIndicator(
                    progress = { occupiedFraction },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                    color = ShikColors.RoyalBlue,
                    trackColor = ShikColors.TrackColor
                )
                Text(
                    shikString(
                        "فضای آزاد: ${formatByteSize(report.availableDeviceBytes)} از ${formatByteSize(report.totalDeviceBytes)} • ${report.scannedFilesCount} فایل بررسی شد",
                        "Available: ${formatByteSize(report.availableDeviceBytes)} of ${formatByteSize(report.totalDeviceBytes)} • ${report.scannedFilesCount} files scanned"
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = ShikColors.TextSecondary
                )
                report.scanNote?.let { note ->
                    Spacer(Modifier.height(4.dp))
                    PermissionNoticeStrip(
                        text = note,
                        buttonText = shikString("دسترسی فایل‌ها", "All-files access"),
                        onAction = onGrantAllFilesClick
                    )
                }
            }
        }

        val allStorageClean = report.scannedFilesCount > 0 &&
            report.duplicateGroups.isEmpty() &&
            report.residualApks.isEmpty() &&
            report.largeFiles.isEmpty()
        if (allStorageClean) {
            item {
                CleanStateIllustrationBanner(
                    drawableRes = R.drawable.img_storage_clean_state,
                    title = shikString("حافظه شما مرتب و تمیز است", "Storage looks clean — no issues found"),
                    subtitle = shikString(
                        "${report.scannedFilesCount} فایل بررسی شد؛ هیچ فایل تکراری، APK باقیمانده یا فایل حجیم اضافه‌ای یافت نشد.",
                        "Inspected ${report.scannedFilesCount} files with zero duplicates, residual APKs, or oversized clutter detected."
                    ),
                    tag = "opt_storage_clean_banner"
                )
            }
        }

        // Cache Review Section
        item {
            SectionInfoCard(
                title = shikString("بررسی حافظه پنهان (Cache)", "App Cache Review"),
                icon = Icons.Outlined.Cached
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            shikString("کش داخلی برنامه شیک", "Shik internal cache"),
                            style = MaterialTheme.typography.titleSmall,
                            color = ShikColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            formatByteSize(report.shikCacheBytes),
                            style = MaterialTheme.typography.bodySmall,
                            color = ShikColors.RoyalBlue,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Button(
                        onClick = onClearShikCacheClick,
                        enabled = report.shikCacheBytes > 0L,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("opt_clear_shik_cache_button")
                    ) {
                        Text(shikString("پاک‌سازی کش شیک", "Clear Shik Cache"))
                    }
                }
                HorizontalDivider(color = ShikColors.DividerColor, modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    text = if (report.thirdPartyCacheBytes != null) {
                        shikString(
                            "کش سایر برنامه‌ها: ${formatByteSize(report.thirdPartyCacheBytes)} (اندروید پاک‌سازی مستقیم کش سایر برنامه‌ها را فقط از صفحه اطلاعات هر برنامه یا تنظیمات حافظه سیستم مجاز می‌داند.)",
                            "Other apps' cache: ${formatByteSize(report.thirdPartyCacheBytes)}. Android permits clearing third-party caches only via System Storage or each app's App Info screen."
                        )
                    } else {
                        shikString(
                            "پاک‌سازی کش سایر برنامه‌ها در اندروید ۱۳+ از طریق صفحه تنظیمات سیستم انجام می‌شود.",
                            "Clearing other apps' cache on Android 13+ is managed safely via Android System Storage or App Info."
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = ShikColors.TextSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onOpenSystemStorageClick,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(shikString("تنظیمات حافظه سیستم", "System Storage"))
                    }
                    OutlinedButton(
                        onClick = { onOpenAppSettings(packageName) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(shikString("اطلاعات شیک", "Shik App Info"))
                    }
                }
            }
        }

        // Duplicate Files Section
        item {
            SectionInfoCard(
                title = shikString(
                    "فایل‌های تکراری (${report.duplicateGroups.size} گروه)",
                    "Duplicate Files (${report.duplicateGroups.size} groups)"
                ),
                icon = Icons.Outlined.ContentCopy
            ) {
                if (report.duplicateGroups.isEmpty()) {
                    SubSectionCleanNotice(
                        drawableRes = R.drawable.img_storage_clean_state,
                        message = shikString("فایل تکراری در مسیرهای اسکن‌شده پیدا نشد.", "No byte-identical duplicate files found.")
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            shikString(
                                "قابل آزادسازی با نگه داشتن ۱ نسخه: ${formatByteSize(report.duplicateReclaimableBytes)}",
                                "Reclaimable keeping 1 copy: ${formatByteSize(report.duplicateReclaimableBytes)}"
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = ShikColors.RoyalBlue,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onSelectAllDuplicatesKeepOne,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("opt_select_duplicates_button")
                        ) {
                            Text(shikString("انتخاب نسخه‌های اضافی", "Select extras"))
                        }
                    }
                }
            }
        }

        items(report.duplicateGroups, key = { it.sha256 }) { group ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .shikGlass(cornerRadius = 18.dp, elevation = 3.dp)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    shikString(
                        "${group.entries.size} نسخه همسان • هر فایل ${formatByteSize(group.sizeBytes)}",
                        "${group.entries.size} identical copies • ${formatByteSize(group.sizeBytes)} each"
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = ShikColors.RoyalBlue,
                    fontWeight = FontWeight.Bold
                )
                group.entries.forEach { entry ->
                    val checked = selectedPaths[entry.path] == true
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onTogglePath(entry.path) }
                            .padding(vertical = 4.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { onTogglePath(entry.path) }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    entry.fileName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = ShikColors.TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (entry.keepRecommended) {
                                    SmallBadge(
                                        label = shikString("نسخه اصلی", "Original"),
                                        bg = ShikColors.SuccessTint,
                                        fg = ShikColors.SuccessGreen
                                    )
                                }
                            }
                            Text(
                                text = entry.parentPath,
                                style = MaterialTheme.typography.labelSmall,
                                color = ShikColors.TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Residual / Unused APKs
        item {
            SectionInfoCard(
                title = shikString(
                    "فایل‌های APK باقیمانده (${report.residualApks.size})",
                    "Residual / Unused APKs (${report.residualApks.size})"
                ),
                icon = Icons.Outlined.Android
            ) {
                if (report.residualApks.isEmpty()) {
                    SubSectionCleanNotice(
                        drawableRes = R.drawable.img_storage_clean_state,
                        message = shikString("فایل نصبی بلااستفاده‌ای یافت نشد.", "No residual APK installers detected.")
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            shikString(
                                "حجم کل بسته‌های APK: ${formatByteSize(report.residualApkReclaimableBytes)}",
                                "Total APK size: ${formatByteSize(report.residualApkReclaimableBytes)}"
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = ShikColors.TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onCleanResidualApksClick,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("opt_clean_residual_apks_button")
                        ) {
                            Text(
                                shikString("پاک‌سازی APKها", "Clean APKs"),
                                color = ShikColors.DangerRed,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        items(report.residualApks, key = { it.path }) { apk ->
            SelectableCleanupFileRow(
                title = "${apk.appLabel} (${apk.versionName})",
                subtitle = "${apk.statusReason}\n${apk.parentPath}",
                sizeBytes = apk.sizeBytes,
                checked = selectedPaths[apk.path] == true,
                onToggle = { onTogglePath(apk.path) },
                badgeText = if (apk.isAlreadyInstalledSameOrNewer) shikString("نصب‌شده", "Installed") else "APK",
                badgeBg = if (apk.isAlreadyInstalledSameOrNewer) ShikColors.SurfaceTint else ShikColors.WarningTint,
                badgeFg = if (apk.isAlreadyInstalledSameOrNewer) ShikColors.RoyalBlue else ShikColors.WarningText
            )
        }

        // Large Unnecessary Files
        item {
            SectionInfoCard(
                title = shikString(
                    "فایل‌های حجیم (${report.largeFiles.size})",
                    "Large Files (${report.largeFiles.size})"
                ),
                icon = Icons.Outlined.InsertDriveFile
            ) {
                if (report.largeFiles.isEmpty()) {
                    SubSectionCleanNotice(
                        drawableRes = R.drawable.img_storage_clean_state,
                        message = shikString("فایل حجیمی بالاتر از آستانه تنظیم‌شده پیدا نشد.", "No files exceed the configured large-file threshold.")
                    )
                } else {
                    Text(
                        shikString(
                            "پیش از حذف هر فایل بزرگ، مسیر و اهمیت آن را بررسی کنید.",
                            "Review each large file's path before selecting it for deletion."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = ShikColors.TextSecondary
                    )
                }
            }
        }

        items(report.largeFiles, key = { it.path }) { large ->
            SelectableCleanupFileRow(
                title = large.fileName,
                subtitle = large.parentPath,
                sizeBytes = large.sizeBytes,
                checked = selectedPaths[large.path] == true,
                onToggle = { onTogglePath(large.path) },
                badgeText = large.extension.ifBlank { "FILE" }.uppercase(Locale.US),
                badgeBg = ShikColors.SurfaceTint,
                badgeFg = ShikColors.DeepBlue
            )
        }

        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
internal fun PerformanceEnhancementTab(
    report: PerformanceOptimizationReport?,
    onOpenSettingsSheet: () -> Unit,
    onGrantUsageAccess: () -> Unit,
    onOpenAppSettings: (String) -> Unit
) {
    if (report == null) {
        OptimizationEmptySectionPrompt()
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionInfoCard(
                title = shikString("وضعیت حافظه و کارایی لحظه‌ای", "Live Memory & Runtime Status"),
                icon = Icons.Outlined.Memory
            ) {
                val ramUsed = (report.totalRamBytes - report.availableRamBytes).coerceAtLeast(0L)
                val ramFraction = if (report.totalRamBytes > 0) ramUsed.toFloat() / report.totalRamBytes else 0f
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        shikString(
                            "رم آزاد: ${formatByteSize(report.availableRamBytes)}",
                            "Free RAM: ${formatByteSize(report.availableRamBytes)}"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = ShikColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        shikString("دما: ${report.thermalStatusLabel}", "Thermal: ${report.thermalStatusLabel}"),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (report.isThermalElevated) ShikColors.DangerRed else ShikColors.RoyalBlue,
                        fontWeight = FontWeight.Bold
                    )
                }
                LinearProgressIndicator(
                    progress = { ramFraction.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                    color = if (report.isLowMemory) ShikColors.DangerRed else ShikColors.RoyalBlue,
                    trackColor = ShikColors.TrackColor
                )
                Text(
                    shikString(
                        "رم کل: ${formatByteSize(report.totalRamBytes)} • حافظه شیک: ${formatByteSize(report.ownProcessHeapUsedBytes)}",
                        "Total RAM: ${formatByteSize(report.totalRamBytes)} • Shik heap: ${formatByteSize(report.ownProcessHeapUsedBytes)}"
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = ShikColors.TextSecondary
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    report.scopeNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = ShikColors.TextSecondary
                )
                if (!report.hasUsageAccess) {
                    PermissionNoticeStrip(
                        text = shikString("برای شناسایی دقیق برنامه‌های پرمصرف و پس‌زمینه، دسترسی Usage Access را فعال کنید.", "Enable Usage Access to inspect active & resource-intensive apps."),
                        buttonText = shikString("باز کردن تنظیمات", "Enable"),
                        onAction = onGrantUsageAccess
                    )
                }
            }
        }

        item {
            SectionInfoCard(
                title = shikString("پیشنهادهای بهینه‌سازی (غیرتهاجمی)", "Optimization Suggestions"),
                icon = Icons.Outlined.TipsAndUpdates
            ) {
                if (report.recommendations.isEmpty()) {
                    Text(
                        shikString("وضعیت مصرف و کارایی در تعادل خوبی است.", "No urgent performance adjustments needed right now."),
                        style = MaterialTheme.typography.bodySmall,
                        color = ShikColors.SuccessGreen,
                        fontWeight = FontWeight.Medium
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        report.recommendations.forEach { rec ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = ShikColors.SurfaceTint,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        SmallBadge(
                                            label = shikString("پیشنهاد", "Suggestion"),
                                            bg = ShikColors.RoyalBlue.copy(alpha = 0.14f),
                                            fg = ShikColors.RoyalBlue
                                        )
                                        Text(
                                            rec.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = ShikColors.TextPrimary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    Text(
                                        rec.detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ShikColors.TextSecondary
                                    )
                                    when (rec.actionType) {
                                        RecommendationActionType.OPEN_OPTIMIZATION_SETTINGS -> {
                                            OutlinedButton(
                                                onClick = onOpenSettingsSheet,
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) {
                                                Text(shikString("تنظیمات صرفه‌جویی باتری", "Optimization Settings"))
                                            }
                                        }
                                        RecommendationActionType.OPEN_USAGE_ACCESS -> {
                                            OutlinedButton(
                                                onClick = onGrantUsageAccess,
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) {
                                                Text(shikString("دسترسی آمار استفاده", "Usage Access Settings"))
                                            }
                                        }
                                        RecommendationActionType.OPEN_APP_SETTINGS -> {
                                            rec.targetPackageName?.let { pkg ->
                                                OutlinedButton(
                                                    onClick = { onOpenAppSettings(pkg) },
                                                    modifier = Modifier.heightIn(min = 48.dp)
                                                ) {
                                                    Text(shikString("مدیریت برنامه در سیستم", "Open App Settings"))
                                                }
                                            }
                                        }
                                        RecommendationActionType.INFO_ONLY -> Unit
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                shikString(
                    "برنامه‌های فعال یا پرمصرف (${report.activeOrIntensiveApps.size})",
                    "Active / Resource-Intensive Apps (${report.activeOrIntensiveApps.size})"
                ),
                style = MaterialTheme.typography.titleSmall,
                color = ShikColors.DeepBlue,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        if (report.activeOrIntensiveApps.isEmpty()) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().shikGlass(18.dp, 2.dp).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        shikString("برنامه پرمصرفی در محدوده دسترسی فعلی گزارش نشد.", "No heavy active apps reported within current access."),
                        style = MaterialTheme.typography.bodySmall,
                        color = ShikColors.TextSecondary
                    )
                }
            }
        } else {
            items(report.activeOrIntensiveApps, key = { it.packageName }) { app ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shikGlass(cornerRadius = 18.dp, elevation = 3.dp)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        InstalledAppIconBadge(
                            packageName = app.packageName,
                            contentDescription = app.appName,
                            size = 38.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                app.appName,
                                style = MaterialTheme.typography.titleSmall,
                                color = ShikColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                app.packageName,
                                style = MaterialTheme.typography.labelSmall,
                                color = ShikColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        SmallBadge(
                            label = app.intensityLabel,
                            bg = if (app.isCurrentlyRunningVisibleToApp) ShikColors.SuccessTint else ShikColors.SurfaceTint,
                            fg = if (app.isCurrentlyRunningVisibleToApp) ShikColors.SuccessGreen else ShikColors.RoyalBlue
                        )
                    }
                    val fgMinutes = app.totalForegroundMs / 60_000L
                    Text(
                        text = buildString {
                            if (fgMinutes > 0) {
                                append(if (app.hasExactStorageStats) "${fgMinutes}m foreground • " else "${fgMinutes}m foreground • ")
                            }
                            append(formatByteSize(app.storageBytes))
                            append(" • ")
                            append(app.recommendation)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = ShikColors.TextSecondary
                    )
                    OutlinedButton(
                        onClick = { onOpenAppSettings(app.packageName) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Outlined.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(shikString("تنظیمات برنامه در سیستم", "System App Settings"))
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
internal fun DeviceSecurityTab(
    report: SecurityOptimizationReport?,
    selectedPaths: Map<String, Boolean>,
    onTogglePath: (String) -> Unit
) {
    if (report == null) {
        OptimizationEmptySectionPrompt()
        return
    }

    val (statusTitle, statusIcon, statusColor, statusBg) = when (report.statusLevel) {
        SecurityStatusLevel.GOOD -> Quadruple(
            shikString("وضعیت بررسی فایل‌ها مناسب است", "Local Verification Passed"),
            Icons.Outlined.GppGood,
            ShikColors.SuccessGreen,
            ShikColors.SuccessTint
        )
        SecurityStatusLevel.ATTENTION -> Quadruple(
            shikString("نیازمند توجه شما", "Attention Recommended"),
            Icons.Outlined.GppMaybe,
            ShikColors.WarningText,
            ShikColors.WarningTint
        )
        SecurityStatusLevel.WARNING -> Quadruple(
            shikString("موارد مشکوک پیدا شد", "Suspicious Items Detected"),
            Icons.Outlined.WarningAmber,
            ShikColors.DangerRed,
            ShikColors.DangerTint
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionInfoCard(
                title = shikString("وضعیت امنیتی محلی دستگاه", "Device Verification Status"),
                icon = Icons.Outlined.Security
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = statusBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(statusIcon, contentDescription = null, tint = statusColor, modifier = Modifier.size(28.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(statusTitle, style = MaterialTheme.typography.titleSmall, color = statusColor, fontWeight = FontWeight.Bold)
                            Text(
                                shikString(
                                    "تعداد APK بررسی‌شده: ${report.scannedApkCount} • وصله امنیتی: ${report.securityPatchLevel}",
                                    "APKs inspected: ${report.scannedApkCount} • Security patch: ${report.securityPatchLevel}"
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = ShikColors.TextPrimary
                            )
                            Text(
                                shikString(
                                    "قفل ایمن صفحه: ${if (report.isDeviceLockSecure) "فعال" else "غیرفعال"}",
                                    "Screen lock protection: ${if (report.isDeviceLockSecure) "Enabled" else "Not set"}"
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = ShikColors.TextSecondary
                            )
                        }
                    }
                }
                Text(
                    report.scopeDisclaimer,
                    style = MaterialTheme.typography.bodySmall,
                    color = ShikColors.TextSecondary
                )
            }
        }

        if (report.suspiciousApks.isEmpty() && report.riskyFiles.isEmpty()) {
            item {
                CleanStateIllustrationBanner(
                    drawableRes = R.drawable.img_security_clean_state,
                    title = shikString("مورد مشکوکی پیدا نشد", "No security issues found"),
                    subtitle = shikString(
                        "همه فایل‌ها و بسته‌های APK در دسترس بدون نشانه مشکوک بررسی شدند.",
                        "All accessible files and APK signatures passed local verification checks."
                    ),
                    tag = "opt_security_clean_banner"
                )
            }
        }

        item {
            Text(
                shikString(
                    "بسته‌های APK مشکوک (${report.suspiciousApks.size})",
                    "Suspicious APK Packages (${report.suspiciousApks.size})"
                ),
                style = MaterialTheme.typography.titleSmall,
                color = ShikColors.DeepBlue,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        if (report.suspiciousApks.isEmpty()) {
            item {
                Column(modifier = Modifier.fillMaxWidth().shikGlass(18.dp, 2.dp).padding(14.dp)) {
                    SubSectionCleanNotice(
                        drawableRes = R.drawable.img_security_clean_state,
                        message = shikString("فایل APK مشکوکی بر اساس امضا و دسترسی‌ها یافت نشد.", "No APK packages failed certificate or permission verification.")
                    )
                }
            }
        } else {
            items(report.suspiciousApks, key = { it.path }) { apk ->
                SelectableCleanupFileRow(
                    title = "${apk.appLabel} (${apk.fileName})",
                    subtitle = "${apk.reasons.joinToString(" • ")}\n${apk.parentPath}",
                    sizeBytes = apk.sizeBytes,
                    checked = selectedPaths[apk.path] == true,
                    onToggle = { onTogglePath(apk.path) },
                    badgeText = shikString("ریسک ${apk.riskScore}%", "Risk ${apk.riskScore}%"),
                    badgeBg = ShikColors.DangerTint,
                    badgeFg = ShikColors.DangerRed
                )
            }
        }

        item {
            Text(
                shikString(
                    "فایل‌های ناشناخته یا پرریسک (${report.riskyFiles.size})",
                    "Unknown or High-Risk Files (${report.riskyFiles.size})"
                ),
                style = MaterialTheme.typography.titleSmall,
                color = ShikColors.DeepBlue,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        if (report.riskyFiles.isEmpty()) {
            item {
                Column(modifier = Modifier.fillMaxWidth().shikGlass(18.dp, 2.dp).padding(14.dp)) {
                    SubSectionCleanNotice(
                        drawableRes = R.drawable.img_security_clean_state,
                        message = shikString("فایل اجرایی ناشناخته یا پسوند دوگانه یافت نشد.", "No unexpected executables or double-extension files found.")
                    )
                }
            }
        } else {
            items(report.riskyFiles, key = { it.path }) { risky ->
                SelectableCleanupFileRow(
                    title = risky.fileName,
                    subtitle = "${risky.reason}\n${risky.parentPath}",
                    sizeBytes = risky.sizeBytes,
                    checked = selectedPaths[risky.path] == true,
                    onToggle = { onTogglePath(risky.path) },
                    badgeText = shikString("بررسی شود", "Review"),
                    badgeBg = ShikColors.WarningTint,
                    badgeFg = ShikColors.WarningText
                )
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
internal fun DeviceHealthTab(
    report: DeviceHealthReport?
) {
    if (report == null) {
        OptimizationEmptySectionPrompt()
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            val b = report.battery
            SectionInfoCard(
                title = shikString("سلامت و وضعیت باتری", "Battery Telemetry & Health"),
                icon = if (b.isCharging) Icons.Outlined.BatteryChargingFull else Icons.Outlined.BatteryFull
            ) {
                HealthMetricRow(
                    label = shikString("میزان شارژ", "Charge level"),
                    value = if (b.levelPercent >= 0) "${b.levelPercent}% (${b.statusLabel})" else b.statusLabel
                )
                HealthMetricRow(
                    label = shikString("منبع تغذیه", "Power source"),
                    value = b.chargeSourceLabel
                )
                HealthMetricRow(
                    label = shikString("سلامت گزارش‌شده باتری", "Battery health"),
                    value = b.healthLabel
                )
                HealthMetricRow(
                    label = shikString("دمای باتری", "Battery temperature"),
                    value = b.temperatureCelsius?.let { String.format(Locale.US, "%.1f °C", it) }
                        ?: shikString("توسط دستگاه گزارش نشده", "Not supported / reported")
                )
                HealthMetricRow(
                    label = shikString("وضعیت حرارتی سیستم", "System thermal status"),
                    value = b.thermalStatusLabel
                )
                b.voltageMillivolts?.let { mv ->
                    HealthMetricRow(
                        label = shikString("ولتاژ", "Voltage"),
                        value = "$mv mV"
                    )
                }
                b.chargeCounterMah?.let { mah ->
                    HealthMetricRow(
                        label = shikString("ظرفیت باقیمانده فعلی", "Charge counter"),
                        value = "$mah mAh"
                    )
                }
                b.technology?.let { tech ->
                    HealthMetricRow(
                        label = shikString("فناوری سلول", "Technology"),
                        value = tech
                    )
                }
            }
        }

        item {
            SectionInfoCard(
                title = shikString("سخت‌افزار و حافظه", "Hardware & Storage Status"),
                icon = Icons.Outlined.Devices
            ) {
                HealthMetricRow(
                    label = shikString("مدل دستگاه", "Device model"),
                    value = report.deviceModelLabel
                )
                HealthMetricRow(
                    label = shikString("سیستم‌عامل", "Android version"),
                    value = "${report.androidVersionLabel} (API ${report.apiLevel})"
                )
                HealthMetricRow(
                    label = shikString("پردازنده و معماری", "CPU cores / ABI"),
                    value = "${report.cpuCoreCount} cores • ${report.supportedAbis}"
                )
                HealthMetricRow(
                    label = shikString("حافظه رم (آزاد / کل)", "RAM (free / total)"),
                    value = "${formatByteSize(report.ramAvailableBytes)} / ${formatByteSize(report.ramTotalBytes)}"
                )
                val usedStorage = (report.storageTotalBytes - report.storageAvailableBytes).coerceAtLeast(0L)
                HealthMetricRow(
                    label = shikString("حافظه داخلی (آزاد / اشغالی)", "Internal storage (free / used)"),
                    value = "${formatByteSize(report.storageAvailableBytes)} / ${formatByteSize(usedStorage)}"
                )
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
internal fun AppManagementTab(
    report: AppsManagementReport?,
    onGrantUsageAccess: () -> Unit,
    onOpenAppSettings: (String) -> Unit,
    onUninstallApp: (String) -> Unit
) {
    if (report == null) {
        OptimizationEmptySectionPrompt()
        return
    }

    var selectedCategory by remember { mutableStateOf(AppCategoryGroup.ALL) }
    var onlyRarelyUsed by remember { mutableStateOf(false) }
    var includeSystemApps by remember { mutableStateOf(false) }

    val filteredApps = remember(report.apps, selectedCategory, onlyRarelyUsed, includeSystemApps) {
        report.apps.filter { app ->
            (includeSystemApps || !app.isSystemApp) &&
                (selectedCategory == AppCategoryGroup.ALL || app.category == selectedCategory) &&
                (!onlyRarelyUsed || app.isRarelyUsed)
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            SectionInfoCard(
                title = shikString("مدیریت و دسته‌بندی برنامه‌ها", "Installed Apps & Storage"),
                icon = Icons.Outlined.Apps
            ) {
                Text(
                    shikString(
                        "کل برنامه‌ها: ${report.apps.count { !it.isSystemApp }} کاربری • کم‌استفاده (+۳۰ روز): ${if (report.hasUsageAccess) report.rarelyUsedCount else "نیازمند دسترسی"}",
                        "User apps: ${report.apps.count { !it.isSystemApp }} • Rarely used (30d+): ${if (report.hasUsageAccess) report.rarelyUsedCount else "Needs Usage Access"}"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = ShikColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                report.scopeNote?.let { note ->
                    PermissionNoticeStrip(
                        text = note,
                        buttonText = shikString("فعال‌سازی آمار", "Usage Access"),
                        onAction = onGrantUsageAccess
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = onlyRarelyUsed,
                        onClick = { onlyRarelyUsed = !onlyRarelyUsed },
                        label = { Text(shikString("کم‌استفاده", "Rarely used")) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ShikColors.WarningTint)
                    )
                    FilterChip(
                        selected = includeSystemApps,
                        onClick = { includeSystemApps = !includeSystemApps },
                        label = { Text(shikString("سیستمی", "System apps")) }
                    )
                    AppCategoryGroup.entries.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(categoryLabel(cat)) }
                        )
                    }
                }
            }
        }

        if (filteredApps.isEmpty()) {
            item {
                Column(modifier = Modifier.fillMaxWidth().shikGlass(18.dp, 2.dp).padding(16.dp)) {
                    Text(
                        shikString("برنامه‌ای مطابق فیلتر انتخابی یافت نشد.", "No installed apps match the selected filter."),
                        style = MaterialTheme.typography.bodySmall,
                        color = ShikColors.TextSecondary
                    )
                }
            }
        } else {
            items(filteredApps, key = { it.packageName }) { app ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shikGlass(cornerRadius = 18.dp, elevation = 3.dp)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        InstalledAppIconBadge(
                            packageName = app.packageName,
                            contentDescription = app.appName,
                            size = 44.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                app.appName,
                                style = MaterialTheme.typography.titleSmall,
                                color = ShikColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${app.packageName} • v${app.versionName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = ShikColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                formatByteSize(app.totalStorageBytes),
                                style = MaterialTheme.typography.labelLarge,
                                color = ShikColors.RoyalBlue,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                if (app.hasExactStorageStats) {
                                    shikString("فضای واقعی", "Total size")
                                } else {
                                    shikString("حجم APK", "APK size")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = ShikColors.TextSecondary
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SmallBadge(
                            label = categoryLabel(app.category),
                            bg = ShikColors.SurfaceTint,
                            fg = ShikColors.DeepBlue
                        )
                        if (app.isRarelyUsed) {
                            SmallBadge(
                                label = shikString("${app.unusedDays ?: 30}+ روز بلااستفاده", "Unused ${app.unusedDays ?: 30}d+"),
                                bg = ShikColors.WarningTint,
                                fg = ShikColors.WarningText
                            )
                        }
                        if (app.hasExactStorageStats && app.cacheBytes > 0L) {
                            SmallBadge(
                                label = shikString("کش: ${formatByteSize(app.cacheBytes)}", "Cache: ${formatByteSize(app.cacheBytes)}"),
                                bg = ShikColors.SurfaceMuted,
                                fg = ShikColors.TextSecondary
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onOpenAppSettings(app.packageName) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) {
                            Text(shikString("اطلاعات برنامه", "App Info"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (!app.isSystemApp) {
                            OutlinedButton(
                                onClick = { onUninstallApp(app.packageName) },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = ShikColors.DangerRed),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text(shikString("حذف سیستم", "Uninstall"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun SelectableCleanupFileRow(
    title: String,
    subtitle: String,
    sizeBytes: Long,
    checked: Boolean,
    onToggle: () -> Unit,
    badgeText: String,
    badgeBg: Color,
    badgeFg: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .shikGlass(cornerRadius = 18.dp, elevation = 3.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Checkbox(checked = checked, onCheckedChange = { onToggle() })
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = ShikColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                SmallBadge(label = badgeText, bg = badgeBg, fg = badgeFg)
            }
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = ShikColors.TextSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            formatByteSize(sizeBytes),
            style = MaterialTheme.typography.labelMedium,
            color = ShikColors.RoyalBlue,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun SectionInfoCard(
    title: String,
    icon: ImageVector,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shikGlass(cornerRadius = 22.dp, elevation = 4.dp)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(ShikColors.SurfaceTint),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = ShikColors.RoyalBlue, modifier = Modifier.size(18.dp))
            }
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = ShikColors.DeepBlue,
                fontWeight = FontWeight.Bold
            )
        }
        content()
    }
}

@Composable
internal fun PermissionNoticeStrip(
    text: String,
    buttonText: String,
    onAction: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ShikColors.WarningTint,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text,
                style = MaterialTheme.typography.labelSmall,
                color = ShikColors.WarningText,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onAction, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(buttonText, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun HealthMetricRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = ShikColors.TextSecondary,
            modifier = Modifier.weight(1f)
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            color = ShikColors.TextPrimary,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun SmallBadge(label: String, bg: Color, fg: Color) {
    Surface(shape = RoundedCornerShape(50), color = bg) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun OptimizationEmptySectionPrompt() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp)
            .shikGlass(22.dp, 4.dp)
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = ShikColors.RoyalBlue, modifier = Modifier.size(36.dp))
        Text(
            shikString("برای مشاهده اطلاعات واقعی، اسکن جامع دستگاه را اجرا کنید.", "Run a Full Device Scan to inspect real metrics."),
            style = MaterialTheme.typography.bodyMedium,
            color = ShikColors.TextSecondary
        )
    }
}

@Composable
private fun categoryLabel(category: AppCategoryGroup): String {
    return when (category) {
        AppCategoryGroup.ALL -> shikString("همه", "All")
        AppCategoryGroup.MEDIA -> shikString("رسانه", "Media")
        AppCategoryGroup.TOOLS -> shikString("ابزار", "Tools")
        AppCategoryGroup.COMMUNICATION -> shikString("ارتباطی", "Comm")
        AppCategoryGroup.GAMES -> shikString("بازی", "Games")
        AppCategoryGroup.SOCIAL -> shikString("اجتماعی", "Social")
        AppCategoryGroup.PRODUCTIVITY -> shikString("بهره‌وری", "Work")
        AppCategoryGroup.OTHER -> shikString("سایر", "Other")
    }
}

@Composable
private fun CleanStateIllustrationBanner(
    drawableRes: Int,
    title: String,
    subtitle: String,
    tag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .shikGlass(cornerRadius = 22.dp, elevation = 4.dp)
            .padding(14.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = ShikColors.SurfaceTint,
            modifier = Modifier.size(72.dp)
        ) {
            Image(
                painter = painterResource(id = drawableRes),
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = ShikColors.SuccessGreen,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = ShikColors.TextSecondary
            )
        }
    }
}

@Composable
private fun SubSectionCleanNotice(
    drawableRes: Int,
    message: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Image(
            painter = painterResource(id = drawableRes),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(ShikColors.SurfaceTint)
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = ShikColors.TextSecondary,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun InstalledAppIconBadge(
    packageName: String,
    contentDescription: String,
    size: Dp = 44.dp
) {
    val context = LocalContext.current
    val iconRequest = remember(packageName) {
        ImageRequest.Builder(context)
            .data(AppIconRef(packageName))
            .size(96, 96)
            .memoryCacheKey("app_icon:$packageName")
            .crossfade(false)
            .build()
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(ShikColors.IceBackground),
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = iconRequest,
            contentDescription = contentDescription,
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp),
            contentScale = ContentScale.Fit
        )
    }
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
