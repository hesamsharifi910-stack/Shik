package com.shik.app.optimization

import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.shik.app.content.formatByteSize
import com.shik.app.data.ShikUserProfile
import com.shik.app.data.UserPreferencesRepository
import com.shik.app.ui.locale.shikString
import com.shik.app.ui.theme.ShikColors
import com.shik.app.ui.theme.shikGlass
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DeviceOptimizationScreen(
    profile: ShikUserProfile,
    repository: UserPreferencesRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val isPersian = profile.language == "fa"

    var selectedSection by remember { mutableStateOf(OptimizationSection.STORAGE) }
    var isScanning by remember { mutableStateOf(false) }
    var scanStageText by remember { mutableStateOf("") }
    var fullReport by remember { mutableStateOf<FullOptimizationReport?>(null) }

    var hasUsageAccess by remember { mutableStateOf(DeviceInspectorRepository.hasUsageAccess(context)) }
    var hasAllFilesAccess by remember { mutableStateOf(Environment.isExternalStorageManager()) }

    var showSettingsDialog by remember { mutableStateOf(false) }
    var showFinalReportDialog by remember { mutableStateOf(false) }
    var pendingConfirmation by remember { mutableStateOf<OptimizationPendingConfirmation?>(null) }
    var cleanupBusy by remember { mutableStateOf(false) }

    val selectedPaths = remember { mutableStateMapOf<String, Boolean>() }

    fun triggerFullScan(openReportOnFinish: Boolean) {
        if (isScanning) return
        isScanning = true
        scanStageText = if (isPersian) "شروع بررسی جامع دستگاه…" else "Starting comprehensive device scan…"
        scope.launch {
            val result = runCatching {
                DeviceInspectorRepository.runFullDeviceScan(
                    context = context.applicationContext,
                    largeFileThresholdMb = profile.largeFileThresholdMb,
                    batterySaverEnabled = profile.batterySaverEnabled,
                    isPersian = isPersian,
                    onStageUpdate = { stage -> scanStageText = stage }
                )
            }
            isScanning = false
            scanStageText = ""
            result.onSuccess { report ->
                fullReport = report
                selectedPaths.clear()
                repository.recordOptimizationScan(
                    reclaimableBytes = report.storage.reclaimableBytes,
                    timestampMs = report.scannedAtEpochMs
                )
                if (openReportOnFinish) {
                    showFinalReportDialog = true
                }
            }.onFailure { err ->
                Toast.makeText(
                    context,
                    err.localizedMessage ?: if (isPersian) "خطا در اسکن دستگاه." else "Device scan failed.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    // Refresh permission state cleanly when returning from Android System Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val newUsage = DeviceInspectorRepository.hasUsageAccess(context)
                val newAllFiles = Environment.isExternalStorageManager()
                val permissionChanged = newUsage != hasUsageAccess || newAllFiles != hasAllFilesAccess
                hasUsageAccess = newUsage
                hasAllFilesAccess = newAllFiles
                if (permissionChanged && !isScanning && !profile.batterySaverEnabled) {
                    triggerFullScan(openReportOnFinish = false)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Perform an initial scan automatically when Battery Saver is off; when Battery Saver is on,
    // collect lightweight device health + app list without background file traversal until user initiates full scan.
    LaunchedEffect(Unit) {
        if (!profile.batterySaverEnabled) {
            triggerFullScan(openReportOnFinish = false)
        } else {
            val lightReport = withContext(Dispatchers.IO) {
                val health = DeviceInspectorRepository.inspectDeviceHealth(context, isPersian)
                val apps = DeviceInspectorRepository.inspectInstalledApps(context, isPersian)
                val perf = DeviceInspectorRepository.inspectPerformance(
                    context = context,
                    appsReport = apps,
                    healthReport = health,
                    batterySaverEnabled = true,
                    isPersian = isPersian
                )
                val security = DeviceInspectorRepository.buildSecurityReport(
                    context = context,
                    payload = DeviceOptimizationScanner.SecurityScanFilesPayload(0, emptyList(), emptyList()),
                    isPersian = isPersian
                )
                val shikCache = DeviceOptimizationScanner.directorySizeBytes(context.cacheDir) +
                    DeviceOptimizationScanner.directorySizeBytes(context.codeCacheDir) +
                    (context.externalCacheDir?.let { DeviceOptimizationScanner.directorySizeBytes(it) } ?: 0L)
                val storage = StorageOptimizationReport(
                    totalDeviceBytes = health.storageTotalBytes,
                    occupiedDeviceBytes = (health.storageTotalBytes - health.storageAvailableBytes).coerceAtLeast(0L),
                    availableDeviceBytes = health.storageAvailableBytes,
                    shikCacheBytes = shikCache,
                    thirdPartyCacheBytes = null,
                    duplicateGroups = emptyList(),
                    residualApks = emptyList(),
                    largeFiles = emptyList(),
                    hasAllFilesAccess = hasAllFilesAccess,
                    hasUsageAccess = hasUsageAccess,
                    scannedFilesCount = 0,
                    scanNote = if (isPersian) {
                        "حالت صرفه‌جویی باتری فعال است؛ اسکن فایل‌های پس‌زمینه برای حفظ شارژ متوقف شده و با دکمه اسکن جامع اجرا می‌شود."
                    } else {
                        "Battery Saver is active; automatic storage file scanning is paused. Tap Full Device Scan when ready."
                    }
                )
                FullOptimizationReport(
                    scannedAtEpochMs = System.currentTimeMillis(),
                    scanDurationMs = 1L,
                    storage = storage,
                    performance = perf,
                    security = security,
                    health = health,
                    apps = apps
                )
            }
            fullReport = lightReport
        }
    }

    BackHandler(enabled = !showSettingsDialog && !showFinalReportDialog && pendingConfirmation == null) {
        onBack()
    }

    val selectedCount = selectedPaths.count { it.value }
    val selectedTotalBytes = remember(selectedPaths.toMap(), fullReport) {
        selectedPaths.entries.sumOf { (path, checked) ->
            if (!checked) 0L else runCatching { File(path).length().coerceAtLeast(0L) }.getOrDefault(0L)
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(ShikColors.IceBackground)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(48.dp).testTag("optimization_back_button")
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = shikString("بازگشت", "Back"),
                        tint = ShikColors.DeepBlue
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        shikString("بهینه‌سازی دستگاه", "Device Optimization"),
                        style = MaterialTheme.typography.titleLarge,
                        color = ShikColors.DeepBlue,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (profile.batterySaverEnabled) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Outlined.BatterySaver,
                                contentDescription = null,
                                tint = ShikColors.SuccessGreen,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                shikString("صرفه‌جویی باتری فعال", "Battery Saver Active"),
                                style = MaterialTheme.typography.labelSmall,
                                color = ShikColors.SuccessGreen,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                IconButton(
                    onClick = { showSettingsDialog = true },
                    modifier = Modifier.size(48.dp).testTag("optimization_settings_button")
                ) {
                    Icon(
                        Icons.Outlined.Settings,
                        contentDescription = shikString("تنظیمات بهینه‌سازی و صرفه‌جویی باتری", "Optimization & Battery Saver Settings"),
                        tint = ShikColors.DeepBlue
                    )
                }
            }

            // Summary + Full Scan Header Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .shikGlass(cornerRadius = 22.dp, elevation = 5.dp)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val report = fullReport
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (report != null) {
                                shikString(
                                    "قابل آزادسازی: ${formatByteSize(report.storage.reclaimableBytes)}",
                                    "Reclaimable: ${formatByteSize(report.storage.reclaimableBytes)}"
                                )
                            } else {
                                shikString("آماده اسکن جامع", "Ready for comprehensive scan")
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = ShikColors.RoyalBlue,
                            fontWeight = FontWeight.Bold
                        )
                        if (report != null) {
                            Text(
                                shikString(
                                    "اشغالی: ${formatByteSize(report.storage.occupiedDeviceBytes)} • باتری: ${report.health.battery.levelPercent}%",
                                    "Used: ${formatByteSize(report.storage.occupiedDeviceBytes)} • Battery: ${report.health.battery.levelPercent}%"
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = ShikColors.TextSecondary
                            )
                        }
                    }

                    if (report != null && !isScanning && report.storage.scannedFilesCount > 0) {
                        OutlinedButton(
                            onClick = { showFinalReportDialog = true },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("optimization_view_report_button")
                        ) {
                            Icon(Icons.Outlined.Assessment, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text(shikString("گزارش", "Report"))
                        }
                    }
                }

                if (isScanning) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                        color = ShikColors.RoyalBlue,
                        trackColor = ShikColors.TrackColor
                    )
                    Text(
                        scanStageText.ifBlank { shikString("در حال اسکن…", "Scanning…") },
                        style = MaterialTheme.typography.labelSmall,
                        color = ShikColors.RoyalBlue
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { triggerFullScan(openReportOnFinish = true) },
                        enabled = !isScanning,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("optimization_full_scan_button")
                    ) {
                        if (isScanning) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                        } else {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.size(8.dp))
                        Text(
                            shikString("اسکن جامع دستگاه", "Full Device Scan"),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (!hasUsageAccess) {
                    PermissionNoticeStrip(
                        text = shikString(
                            "دسترسی Usage Access خاموش است؛ برای حجم دقیق هر برنامه و شناسایی برنامه‌های کم‌استفاده آن را فعال کنید.",
                            "Usage Access is off; turn it on optionally for exact per-app storage sizes & rarely-used insights."
                        ),
                        buttonText = shikString("تنظیمات", "Grant"),
                        onAction = { DeviceInspectorRepository.openUsageAccessSettings(context) }
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // 5-Pillar Horizontal Section Selector
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OptimizationSection.entries.forEach { section ->
                    val label = when (section) {
                        OptimizationSection.STORAGE -> shikString("حافظه", "Storage")
                        OptimizationSection.PERFORMANCE -> shikString("کارایی", "Performance")
                        OptimizationSection.SECURITY -> shikString("امنیت", "Security")
                        OptimizationSection.HEALTH -> shikString("سلامت دستگاه", "Health")
                        OptimizationSection.APPS -> shikString("برنامه‌ها", "Apps")
                    }
                    FilterChip(
                        selected = selectedSection == section,
                        onClick = { selectedSection = section },
                        label = { Text(label, fontWeight = FontWeight.SemiBold) },
                        modifier = Modifier.testTag("opt_tab_${section.name.lowercase()}")
                    )
                }
            }

            // Active Tab Content
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                val report = fullReport
                when (selectedSection) {
                    OptimizationSection.STORAGE -> StorageManagementTab(
                        report = report?.storage,
                        selectedPaths = selectedPaths,
                        onTogglePath = { path ->
                            val current = selectedPaths[path] == true
                            if (current) selectedPaths.remove(path) else selectedPaths[path] = true
                        },
                        onSelectAllDuplicatesKeepOne = {
                            report?.storage?.duplicateGroups?.forEach { group ->
                                group.entries.forEach { entry ->
                                    if (entry.keepRecommended) {
                                        selectedPaths.remove(entry.path)
                                    } else {
                                        selectedPaths[entry.path] = true
                                    }
                                }
                            }
                        },
                        onCleanResidualApksClick = {
                            val apks = report?.storage?.residualApks.orEmpty()
                            if (apks.isNotEmpty()) {
                                val paths = apks.map { it.path }
                                val totalBytes = apks.sumOf { it.sizeBytes }
                                pendingConfirmation = OptimizationPendingConfirmation(
                                    title = if (isPersian) "تأیید حذف فایل‌های APK باقیمانده" else "Confirm Residual APK Removal",
                                    message = if (isPersian) {
                                        "آیا مطمئن هستید که می‌خواهید فایل‌های نصبی APK شناسایی‌شده را حذف کنید؟ برنامه‌های نصب‌شده از این بسته‌ها حذف نمی‌شوند."
                                    } else {
                                        "Delete these residual APK installer files? Installed apps on your device will remain intact."
                                    },
                                    confirmLabel = if (isPersian) "حذف APKها" else "Delete APKs",
                                    cancelLabel = if (isPersian) "انصراف" else "Cancel",
                                    impactSummary = if (isPersian) {
                                        "${paths.size} فایل APK • ${formatByteSize(totalBytes)} قابل آزادسازی"
                                    } else {
                                        "${paths.size} APK file(s) • ${formatByteSize(totalBytes)} reclaimable"
                                    },
                                    affectedPaths = paths,
                                    isDestructive = true,
                                    testTag = "opt_residual_apk_confirm_dialog",
                                    action = OptimizationConfirmationAction.DeleteFiles(paths)
                                )
                            }
                        },
                        onClearShikCacheClick = {
                            val cacheBytes = report?.storage?.shikCacheBytes ?: 0L
                            pendingConfirmation = OptimizationPendingConfirmation(
                                title = if (isPersian) "تأیید پاک‌سازی کش شیک" else "Confirm Cache Cleanup",
                                message = if (isPersian) {
                                    "حافظه موقت داخلی برنامه شیک پاک می‌شود و هیچ فایل شخصی یا تاریخچه انتقالی حذف نخواهد شد."
                                } else {
                                    "Clears Shik's temporary cache files without touching your personal files or transfer history."
                                },
                                confirmLabel = if (isPersian) "پاک‌سازی کش" else "Clear Cache",
                                cancelLabel = if (isPersian) "انصراف" else "Cancel",
                                impactSummary = if (isPersian) {
                                    "کش داخلی شیک: ${formatByteSize(cacheBytes)}"
                                } else {
                                    "Shik cache: ${formatByteSize(cacheBytes)}"
                                },
                                isDestructive = false,
                                testTag = "opt_clear_cache_confirm_dialog",
                                action = OptimizationConfirmationAction.ClearShikCache
                            )
                        },
                        onOpenSystemStorageClick = { DeviceInspectorRepository.openSystemStorageSettings(context) },
                        onOpenAppSettings = { pkg -> DeviceInspectorRepository.openAppDetailsSettings(context, pkg) },
                        onGrantAllFilesClick = { DeviceInspectorRepository.openAllFilesSettings(context) },
                        packageName = context.packageName
                    )

                    OptimizationSection.PERFORMANCE -> PerformanceEnhancementTab(
                        report = report?.performance,
                        onOpenSettingsSheet = { showSettingsDialog = true },
                        onGrantUsageAccess = { DeviceInspectorRepository.openUsageAccessSettings(context) },
                        onOpenAppSettings = { pkg -> DeviceInspectorRepository.openAppDetailsSettings(context, pkg) }
                    )

                    OptimizationSection.SECURITY -> DeviceSecurityTab(
                        report = report?.security,
                        selectedPaths = selectedPaths,
                        onTogglePath = { path ->
                            val current = selectedPaths[path] == true
                            if (current) selectedPaths.remove(path) else selectedPaths[path] = true
                        }
                    )

                    OptimizationSection.HEALTH -> DeviceHealthTab(
                        report = report?.health
                    )

                    OptimizationSection.APPS -> AppManagementTab(
                        report = report?.apps,
                        onGrantUsageAccess = { DeviceInspectorRepository.openUsageAccessSettings(context) },
                        onOpenAppSettings = { pkg -> DeviceInspectorRepository.openAppDetailsSettings(context, pkg) },
                        onUninstallApp = { pkg -> DeviceInspectorRepository.openAppUninstall(context, pkg) }
                    )
                }
            }
        }

        // Bottom Confirmed Cleanup Action Bar when files are selected
        if (selectedCount > 0) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                shape = RoundedCornerShape(22.dp),
                color = ShikColors.SurfaceCard,
                shadowElevation = 10.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            shikString("$selectedCount مورد انتخاب شده", "$selectedCount selected"),
                            style = MaterialTheme.typography.titleSmall,
                            color = ShikColors.TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            formatByteSize(selectedTotalBytes),
                            style = MaterialTheme.typography.labelSmall,
                            color = ShikColors.DangerRed,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    TextButton(
                        onClick = { selectedPaths.clear() },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(shikString("لغو", "Clear"))
                    }
                    Button(
                        onClick = {
                            val targetPaths = selectedPaths.filterValues { it }.keys.toList()
                            if (targetPaths.isNotEmpty()) {
                                pendingConfirmation = OptimizationPendingConfirmation(
                                    title = if (isPersian) "تأیید حذف فایل‌های انتخاب‌شده" else "Confirm File Removal",
                                    message = if (isPersian) {
                                        "آیا مطمئن هستید که می‌خواهید فایل‌های انتخاب‌شده را برای همیشه حذف کنید؟ این عملیات قابل بازگشت نیست."
                                    } else {
                                        "Are you sure you want to permanently delete the selected files? This action cannot be undone."
                                    },
                                    confirmLabel = if (isPersian) "حذف دائمی" else "Delete Permanently",
                                    cancelLabel = if (isPersian) "انصراف" else "Cancel",
                                    impactSummary = if (isPersian) {
                                        "${targetPaths.size} فایل • ${formatByteSize(selectedTotalBytes)}"
                                    } else {
                                        "${targetPaths.size} file(s) • ${formatByteSize(selectedTotalBytes)}"
                                    },
                                    affectedPaths = targetPaths,
                                    isDestructive = true,
                                    testTag = "opt_delete_confirm_dialog",
                                    action = OptimizationConfirmationAction.DeleteFiles(targetPaths)
                                )
                            }
                        },
                        enabled = !cleanupBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = ShikColors.DangerRed),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("opt_clean_selected_button")
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(shikString("حذف انتخاب‌ها", "Clean Selected"))
                    }
                }
            }
        }
    }

    // Optimization Settings & Battery Saver Menu
    if (showSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            modifier = Modifier.testTag("optimization_settings_dialog"),
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.Settings, contentDescription = null, tint = ShikColors.RoyalBlue)
                    Text(
                        shikString("تنظیمات بهینه‌سازی", "Optimization Settings"),
                        fontWeight = FontWeight.Bold,
                        color = ShikColors.DeepBlue
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = ShikColors.SurfaceTint,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Outlined.BatterySaver, contentDescription = null, tint = ShikColors.RoyalBlue)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    shikString("حالت صرفه‌جویی باتری", "Battery Saver Mode"),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = ShikColors.TextPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    shikString(
                                        "انیمیشن‌های رابط را کاهش می‌دهد و تعداد و سرعت اسکن پس‌زمینه فایل‌ها را کمتر می‌کند.",
                                        "Reduces UI animations and lowers background file-system scanning frequency."
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ShikColors.TextSecondary
                                )
                            }
                            Switch(
                                checked = profile.batterySaverEnabled,
                                onCheckedChange = { enabled ->
                                    scope.launch { repository.updateBatterySaver(enabled) }
                                },
                                modifier = Modifier.testTag("optimization_battery_saver_switch")
                            )
                        }
                    }

                    HorizontalDivider(color = ShikColors.DividerColor)

                    Text(
                        shikString("حداقل حجم فایل‌های حجیم", "Large File Threshold"),
                        style = MaterialTheme.typography.labelLarge,
                        color = ShikColors.DeepBlue,
                        fontWeight = FontWeight.Bold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(50, 100, 250).forEach { thresholdMb ->
                            FilterChip(
                                selected = profile.largeFileThresholdMb == thresholdMb,
                                onClick = {
                                    scope.launch { repository.updateLargeFileThresholdMb(thresholdMb) }
                                },
                                label = { Text("$thresholdMb MB") }
                            )
                        }
                    }

                    HorizontalDivider(color = ShikColors.DividerColor)

                    Text(
                        shikString("دسترسی‌های اختیاری سیستم", "Optional System Permissions"),
                        style = MaterialTheme.typography.labelLarge,
                        color = ShikColors.DeepBlue,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(shikString("آمار استفاده برنامه‌ها", "Usage Access"), style = MaterialTheme.typography.bodyMedium, color = ShikColors.TextPrimary)
                            Text(
                                if (hasUsageAccess) shikString("فعال", "Granted") else shikString("غیرفعال", "Not granted"),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (hasUsageAccess) ShikColors.SuccessGreen else ShikColors.TextSecondary
                            )
                        }
                        TextButton(onClick = { DeviceInspectorRepository.openUsageAccessSettings(context) }) {
                            Text(shikString("تنظیمات", "Open"))
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(shikString("مدیریت همه فایل‌ها", "All Files Access"), style = MaterialTheme.typography.bodyMedium, color = ShikColors.TextPrimary)
                            Text(
                                if (hasAllFilesAccess) shikString("فعال", "Granted") else shikString("غیرفعال", "Not granted"),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (hasAllFilesAccess) ShikColors.SuccessGreen else ShikColors.TextSecondary
                            )
                        }
                        TextButton(onClick = { DeviceInspectorRepository.openAllFilesSettings(context) }) {
                            Text(shikString("تنظیمات", "Open"))
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showSettingsDialog = false }) {
                    Text(shikString("بستن", "Done"))
                }
            }
        )
    }

    // Generic Confirmation Modal for Residual/Duplicate/Large File Deletion & Cache Cleanup
    OptimizationConfirmationModal(
        pending = pendingConfirmation,
        busy = cleanupBusy,
        onDismiss = { pendingConfirmation = null },
        onConfirm = { confirmed ->
            cleanupBusy = true
            scope.launch {
                when (val action = confirmed.action) {
                    is OptimizationConfirmationAction.DeleteFiles -> {
                        val outcome = DeviceInspectorRepository.deleteConfirmedFiles(action.paths)
                        cleanupBusy = false
                        pendingConfirmation = null
                        action.paths.forEach { selectedPaths.remove(it) }
                        Toast.makeText(
                            context,
                            if (isPersian) {
                                "${outcome.deletedCount} فایل حذف و ${formatByteSize(outcome.freedBytes)} آزاد شد."
                            } else {
                                "Deleted ${outcome.deletedCount} file(s), freed ${formatByteSize(outcome.freedBytes)}."
                            },
                            Toast.LENGTH_SHORT
                        ).show()
                        triggerFullScan(openReportOnFinish = false)
                    }
                    OptimizationConfirmationAction.ClearShikCache -> {
                        val freed = DeviceInspectorRepository.clearShikOwnCache(context)
                        cleanupBusy = false
                        pendingConfirmation = null
                        Toast.makeText(
                            context,
                            if (isPersian) "${formatByteSize(freed)} کش پاک شد." else "Cleared ${formatByteSize(freed)} of cache.",
                            Toast.LENGTH_SHORT
                        ).show()
                        triggerFullScan(openReportOnFinish = false)
                    }
                }
            }
        }
    )

    // Final Scan Report Summary Dialog
    val completedReport = fullReport
    if (showFinalReportDialog && completedReport != null) {
        AlertDialog(
            onDismissRequest = { showFinalReportDialog = false },
            modifier = Modifier.testTag("opt_final_report_dialog"),
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = ShikColors.SuccessGreen)
                    Text(
                        shikString("گزارش نهایی اسکن دستگاه", "Final Device Scan Report"),
                        fontWeight = FontWeight.Bold,
                        color = ShikColors.DeepBlue
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ReportLine(
                        shikString("فضای قابل آزادسازی", "Reclaimable storage"),
                        formatByteSize(completedReport.storage.reclaimableBytes)
                    )
                    ReportLine(
                        shikString("گروه‌های فایل تکراری", "Duplicate groups"),
                        "${completedReport.storage.duplicateGroups.size}"
                    )
                    ReportLine(
                        shikString("فایل‌های APK باقیمانده", "Residual APKs"),
                        "${completedReport.storage.residualApks.size}"
                    )
                    ReportLine(
                        shikString("فایل‌های حجیم", "Large files"),
                        "${completedReport.storage.largeFiles.size}"
                    )
                    ReportLine(
                        shikString("وضعیت بررسی امنیتی", "Verification status"),
                        when (completedReport.security.statusLevel) {
                            SecurityStatusLevel.GOOD -> shikString("مناسب", "Good")
                            SecurityStatusLevel.ATTENTION -> shikString("نیازمند توجه", "Attention")
                            SecurityStatusLevel.WARNING -> shikString("مورد مشکوک یافت شد", "Warning")
                        }
                    )
                    ReportLine(
                        shikString("باتری و حرارت", "Battery / Thermal"),
                        "${completedReport.health.battery.levelPercent}% • ${completedReport.health.battery.thermalStatusLabel}"
                    )
                    ReportLine(
                        shikString("برنامه‌های کم‌استفاده", "Rarely used apps"),
                        if (completedReport.apps.hasUsageAccess) {
                            "${completedReport.apps.rarelyUsedCount}"
                        } else {
                            shikString("نیازمند Usage Access", "Needs Usage Access")
                        }
                    )
                    ReportLine(
                        shikString("مدت زمان اسکن", "Scan duration"),
                        "${completedReport.scanDurationMs} ms"
                    )
                }
            },
            confirmButton = {
                Button(onClick = { showFinalReportDialog = false }) {
                    Text(shikString("تأیید", "Got it"))
                }
            }
        )
    }
}

@Composable
private fun ReportLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = ShikColors.TextSecondary)
        Text(value, style = MaterialTheme.typography.labelLarge, color = ShikColors.DeepBlue, fontWeight = FontWeight.Bold)
    }
}
