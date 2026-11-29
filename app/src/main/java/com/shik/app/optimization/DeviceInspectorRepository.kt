package com.shik.app.optimization

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStats
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.Process
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.Settings
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object DeviceInspectorRepository {

    fun hasUsageAccess(context: Context): Boolean {
        return runCatching {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
            mode == AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)
    }

    suspend fun runFullDeviceScan(
        context: Context,
        largeFileThresholdMb: Int,
        batterySaverEnabled: Boolean,
        isPersian: Boolean,
        onStageUpdate: (String) -> Unit = {}
    ): FullOptimizationReport = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()

        val (rawStorage, securityFiles) = DeviceOptimizationScanner.scanStorageAndFiles(
            context = context,
            largeFileThresholdMb = largeFileThresholdMb,
            batterySaverEnabled = batterySaverEnabled,
            isPersian = isPersian,
            onStageUpdate = onStageUpdate
        )

        onStageUpdate(
            if (isPersian) "در حال بررسی سلامت باتری و سخت‌افزار…" else "Reading battery & hardware health…"
        )
        val healthReport = inspectDeviceHealth(context, isPersian)

        onStageUpdate(
            if (isPersian) "در حال تحلیل برنامه‌ها و کارایی…" else "Inspecting apps, storage stats & performance…"
        )
        val appsReport = inspectInstalledApps(context, isPersian)

        val thirdPartyCacheTotal = if (appsReport.hasUsageAccess) {
            appsReport.apps
                .filter { it.packageName != context.packageName && it.hasExactStorageStats }
                .sumOf { it.cacheBytes }
        } else {
            null
        }

        val storageReport = rawStorage.copy(thirdPartyCacheBytes = thirdPartyCacheTotal)
        val performanceReport = inspectPerformance(
            context = context,
            appsReport = appsReport,
            healthReport = healthReport,
            batterySaverEnabled = batterySaverEnabled,
            isPersian = isPersian
        )
        val securityReport = buildSecurityReport(context, securityFiles, isPersian)

        val durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        FullOptimizationReport(
            scannedAtEpochMs = System.currentTimeMillis(),
            scanDurationMs = durationMs,
            storage = storageReport,
            performance = performanceReport,
            security = securityReport,
            health = healthReport,
            apps = appsReport
        )
    }

    fun inspectDeviceHealth(context: Context, isPersian: Boolean): DeviceHealthReport {
        val batteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager

        val rawLevel = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val rawScale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val computedPct = if (rawLevel >= 0 && rawScale > 0) {
            ((rawLevel * 100f) / rawScale).toInt().coerceIn(0, 100)
        } else {
            batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.coerceIn(0, 100) ?: -1
        }

        val statusInt = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            ?: BatteryManager.BATTERY_STATUS_UNKNOWN
        val isCharging = statusInt == BatteryManager.BATTERY_STATUS_CHARGING ||
            statusInt == BatteryManager.BATTERY_STATUS_FULL

        val statusLabel = when (statusInt) {
            BatteryManager.BATTERY_STATUS_CHARGING -> if (isPersian) "در حال شارژ" else "Charging"
            BatteryManager.BATTERY_STATUS_FULL -> if (isPersian) "شارژ کامل" else "Full"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> if (isPersian) "در حال مصرف" else "Discharging"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> if (isPersian) "متصل بدون شارژ" else "Not charging"
            else -> if (isPersian) "نامشخص" else "Unknown"
        }

        val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val chargeSource = when {
            (plugged and BatteryManager.BATTERY_PLUGGED_AC) != 0 -> if (isPersian) "شارژر برقی (AC)" else "AC Adapter"
            (plugged and BatteryManager.BATTERY_PLUGGED_USB) != 0 -> "USB"
            (plugged and BatteryManager.BATTERY_PLUGGED_WIRELESS) != 0 -> if (isPersian) "شارژر بی‌سیم" else "Wireless"
            else -> if (isPersian) "باتری" else "Battery"
        }

        val healthInt = batteryIntent?.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)
            ?: BatteryManager.BATTERY_HEALTH_UNKNOWN
        val healthLabel = when (healthInt) {
            BatteryManager.BATTERY_HEALTH_GOOD -> if (isPersian) "سالم" else "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> if (isPersian) "داغ شدن بیش از حد" else "Overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> if (isPersian) "ضعیف / فرسوده" else "Degraded"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> if (isPersian) "ولتاژ بالا" else "Over-voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> if (isPersian) "سرد" else "Cold"
            else -> if (isPersian) "گزارش نشده" else "Not reported"
        }

        val rawTempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        val tempC = if (rawTempTenths in 1..1500) rawTempTenths / 10f else null
        val rawVoltage = batteryIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: -1
        val voltageMv = rawVoltage.takeIf { it > 0 }
        val tech = batteryIntent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)?.takeIf { it.isNotBlank() }

        val chargeCounterMicroAh = runCatching {
            batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) ?: Int.MIN_VALUE
        }.getOrDefault(Int.MIN_VALUE)
        val chargeCounterMah = if (chargeCounterMicroAh > 0) chargeCounterMicroAh / 1000 else null

        val thermalStatus = runCatching { powerManager?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE }
            .getOrDefault(PowerManager.THERMAL_STATUS_NONE)
        val thermalLabel = thermalStatusLabel(thermalStatus, isPersian)

        val memInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memInfo)

        val stat = runCatching { StatFs(Environment.getDataDirectory().absolutePath) }.getOrNull()
        val storageTotal = stat?.totalBytes?.coerceAtLeast(1L) ?: 1L
        val storageAvail = stat?.availableBytes?.coerceAtLeast(0L) ?: 0L

        return DeviceHealthReport(
            battery = BatteryHealthReport(
                levelPercent = computedPct,
                isCharging = isCharging,
                chargeSourceLabel = chargeSource,
                statusLabel = statusLabel,
                healthLabel = healthLabel,
                temperatureCelsius = tempC,
                voltageMillivolts = voltageMv,
                technology = tech,
                chargeCounterMah = chargeCounterMah,
                thermalStatusLabel = thermalLabel
            ),
            ramTotalBytes = memInfo.totalMem.coerceAtLeast(0L),
            ramAvailableBytes = memInfo.availMem.coerceAtLeast(0L),
            storageTotalBytes = storageTotal,
            storageAvailableBytes = storageAvail,
            androidVersionLabel = "Android ${Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT}",
            apiLevel = Build.VERSION.SDK_INT,
            deviceModelLabel = listOf(Build.MANUFACTURER, Build.MODEL)
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(" "),
            cpuCoreCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
            supportedAbis = Build.SUPPORTED_ABIS.take(2).joinToString(", ").ifBlank { "-" }
        )
    }

    fun inspectInstalledApps(context: Context, isPersian: Boolean): AppsManagementReport {
        val pm = context.packageManager
        val hasUsage = hasUsageAccess(context)
        val usageStatsByPkg = if (hasUsage) queryRecentUsageMap(context) else emptyMap()
        val storageStatsManager = if (hasUsage) {
            runCatching { context.getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager }.getOrNull()
        } else {
            null
        }
        val userHandle = Process.myUserHandle()
        val nowMs = System.currentTimeMillis()

        val installed = runCatching {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
        }.getOrDefault(emptyList())

        val entries = ArrayList<ManagedAppEntry>(installed.size)
        for (appInfo in installed) {
            val isPureSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0

            val label = runCatching { pm.getApplicationLabel(appInfo).toString() }
                .getOrNull()?.takeIf { it.isNotBlank() } ?: appInfo.packageName
            val pkgInfo = runCatching {
                pm.getPackageInfo(appInfo.packageName, PackageManager.PackageInfoFlags.of(0L))
            }.getOrNull()
            val versionName = pkgInfo?.versionName ?: "-"
            val firstInstallMs = pkgInfo?.firstInstallTime ?: 0L

            val apkFileSize = appInfo.publicSourceDir?.let { File(it) }
                ?.takeIf { it.isFile }?.length()?.coerceAtLeast(0L) ?: 0L

            var exactStats = false
            var apkBytes = apkFileSize
            var dataBytes = 0L
            var cacheBytes = 0L
            if (storageStatsManager != null) {
                runCatching {
                    val stats = storageStatsManager.queryStatsForPackage(
                        StorageManager.UUID_DEFAULT,
                        appInfo.packageName,
                        userHandle
                    )
                    apkBytes = stats.appBytes.coerceAtLeast(0L)
                    dataBytes = stats.dataBytes.coerceAtLeast(0L)
                    cacheBytes = stats.cacheBytes.coerceAtLeast(0L)
                    exactStats = true
                }
            }
            val totalBytes = apkBytes + dataBytes + cacheBytes

            val usage = usageStatsByPkg[appInfo.packageName]
            val lastUsed = usage?.lastTimeUsed?.takeIf { it > 0L } ?: 0L
            val unusedDays: Int? = if (hasUsage) {
                when {
                    lastUsed > 0L -> TimeUnit.MILLISECONDS.toDays((nowMs - lastUsed).coerceAtLeast(0L)).toInt()
                    firstInstallMs > 0L -> TimeUnit.MILLISECONDS.toDays((nowMs - firstInstallMs).coerceAtLeast(0L)).toInt()
                    else -> null
                }
            } else {
                null
            }
            val isRarelyUsed = !isPureSystem && hasUsage && unusedDays != null && unusedDays >= 30

            entries += ManagedAppEntry(
                packageName = appInfo.packageName,
                appName = label,
                versionName = versionName,
                category = mapAppCategory(appInfo.category),
                isSystemApp = isPureSystem,
                totalStorageBytes = totalBytes,
                apkBytes = apkBytes,
                dataBytes = dataBytes,
                cacheBytes = cacheBytes,
                hasExactStorageStats = exactStats,
                lastUsedEpochMs = lastUsed,
                unusedDays = unusedDays,
                isRarelyUsed = isRarelyUsed
            )
        }

        val sorted = entries.sortedWith(
            compareBy<ManagedAppEntry>({ it.isSystemApp }, { -it.totalStorageBytes }, { it.appName.lowercase() })
        )
        val rarelyCount = sorted.count { it.isRarelyUsed }
        val totalMeasured = sorted.sumOf { it.totalStorageBytes }

        val note = if (!hasUsage) {
            if (isPersian) {
                "دسترسی Usage Access غیرفعال است؛ حجم واقعی دیتای سایر برنامه‌ها و وضعیت استفاده اخیر نیازمند فعال‌سازی اختیاری در تنظیمات سیستم است."
            } else {
                "Usage Access is off; displaying APK footprints without app data/cache or usage history until enabled in System Settings."
            }
        } else {
            null
        }

        return AppsManagementReport(
            hasUsageAccess = hasUsage,
            apps = sorted,
            rarelyUsedCount = rarelyCount,
            totalMeasuredBytes = totalMeasured,
            scopeNote = note
        )
    }

    fun inspectPerformance(
        context: Context,
        appsReport: AppsManagementReport,
        healthReport: DeviceHealthReport,
        batterySaverEnabled: Boolean,
        isPersian: Boolean
    ): PerformanceOptimizationReport {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memInfo)

        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val thermalStatus = runCatching { powerManager?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE }
            .getOrDefault(PowerManager.THERMAL_STATUS_NONE)
        val isThermalElevated = thermalStatus >= PowerManager.THERMAL_STATUS_MODERATE

        val runtime = Runtime.getRuntime()
        val ownHeapUsed = (runtime.totalMemory() - runtime.freeMemory()).coerceAtLeast(0L)
        val ownHeapMax = runtime.maxMemory().coerceAtLeast(ownHeapUsed)

        val visibleRunningPkgs = runCatching {
            activityManager?.runningAppProcesses?.flatMap { it.pkgList?.toList().orEmpty() }?.toSet()
        }.getOrNull().orEmpty()

        val usageMap = if (appsReport.hasUsageAccess) queryRecentUsageMap(context) else emptyMap()
        val nowMs = System.currentTimeMillis()
        val dayMs = TimeUnit.DAYS.toMillis(1)

        val activeOrHeavy = appsReport.apps
            .asSequence()
            .filter { !it.isSystemApp || it.packageName in visibleRunningPkgs }
            .mapNotNull { app ->
                val usage = usageMap[app.packageName]
                val fgMs = usage?.totalTimeInForeground ?: 0L
                val lastUsed = usage?.lastTimeUsed ?: 0L
                val activeRecently = lastUsed > 0L && (nowMs - lastUsed) <= dayMs
                val runningVisible = app.packageName in visibleRunningPkgs
                val heavyStorage = app.totalStorageBytes >= 300L * 1024L * 1024L
                if (!runningVisible && !activeRecently && fgMs < 15 * 60_000L && !heavyStorage) {
                    return@mapNotNull null
                }
                val intensityLabel = when {
                    runningVisible && fgMs >= 60 * 60_000L ->
                        if (isPersian) "فعال + پرمصرف" else "Active & high usage"
                    fgMs >= 90 * 60_000L ->
                        if (isPersian) "استفاده سنگین ۳۰ روزه" else "Heavy 30d foreground"
                    activeRecently ->
                        if (isPersian) "فعالیت اخیر در ۲۴ ساعت" else "Active in last 24h"
                    runningVisible ->
                        if (isPersian) "فرایند در حال اجرا" else "Running process"
                    else ->
                        if (isPersian) "فضای اشغالی بالا" else "Large storage footprint"
                }
                val advice = when {
                    app.cacheBytes >= 100L * 1024L * 1024L ->
                        if (isPersian) "بررسی و پاک‌سازی کش از تنظیمات برنامه" else "Review & clear cache in App Info"
                    fgMs >= 90 * 60_000L ->
                        if (isPersian) "محدودسازی فعالیت پس‌زمینه در تنظیمات سیستم" else "Restrict background battery in System App Info"
                    else ->
                        if (isPersian) "بررسی دسترسی پس‌زمینه برنامه" else "Review background activity in App Info"
                }
                AppActivityFinding(
                    packageName = app.packageName,
                    appName = app.appName,
                    category = app.category,
                    lastUsedEpochMs = lastUsed,
                    totalForegroundMs = fgMs,
                    storageBytes = app.totalStorageBytes,
                    hasExactStorageStats = app.hasExactStorageStats,
                    isCurrentlyRunningVisibleToApp = runningVisible,
                    intensityLabel = intensityLabel,
                    recommendation = advice
                )
            }
            .sortedWith(
                compareByDescending<AppActivityFinding> { it.isCurrentlyRunningVisibleToApp }
                    .thenByDescending { it.totalForegroundMs }
                    .thenByDescending { it.storageBytes }
            )
            .take(35)
            .toList()

        val recommendations = buildList {
            if (!batterySaverEnabled) {
                add(
                    OptimizationRecommendation(
                        id = "rec_battery_saver",
                        title = if (isPersian) "فعال‌سازی حالت صرفه‌جویی باتری شیک" else "Enable Shik Battery Saver Mode",
                        detail = if (isPersian) {
                            "انیمیشن‌های رابط کاربری را کاهش می‌دهد و تعداد اسکن‌های پس‌زمینه فایل‌ها را کمتر می‌کند."
                        } else {
                            "Reduces UI animations and lowers background file-system scanning frequency."
                        },
                        actionType = RecommendationActionType.OPEN_OPTIMIZATION_SETTINGS
                    )
                )
            }
            if (!appsReport.hasUsageAccess) {
                add(
                    OptimizationRecommendation(
                        id = "rec_usage_access",
                        title = if (isPersian) "فعال‌سازی دسترسی Usage Access برای تحلیل دقیق" else "Grant Usage Access for real activity insights",
                        detail = if (isPersian) {
                            "اندروید بدون این دسترسی اجازه مشاهده آمار اجرای سایر برنامه‌ها را نمی‌دهد."
                        } else {
                            "Android restricts viewing other apps' activity and storage breakdown unless Usage Access is turned on."
                        },
                        actionType = RecommendationActionType.OPEN_USAGE_ACCESS
                    )
                )
            }
            if (memInfo.lowMemory || (memInfo.totalMem > 0 && memInfo.availMem.toFloat() / memInfo.totalMem < 0.18f)) {
                val topApp = activeOrHeavy.firstOrNull { it.packageName != context.packageName }
                add(
                    OptimizationRecommendation(
                        id = "rec_low_ram",
                        title = if (isPersian) "حافظه رم آزاد پایین است" else "Available RAM is running low",
                        detail = if (isPersian) {
                            "به‌جای بستن اجباری غیرایمن، برنامه‌های پرمصرف غیرضروری را از صفحه تنظیمات سیستم مدیریت کنید."
                        } else {
                            "Manage heavy unused apps safely via Android App Info instead of unsafe forced process killing."
                        },
                        actionType = if (topApp != null) RecommendationActionType.OPEN_APP_SETTINGS else RecommendationActionType.INFO_ONLY,
                        targetPackageName = topApp?.packageName
                    )
                )
            }
            if (isThermalElevated) {
                add(
                    OptimizationRecommendation(
                        id = "rec_thermal",
                        title = if (isPersian) "دمای پردازشی دستگاه بالاست" else "Device thermal load is elevated",
                        detail = if (isPersian) {
                            "حالت صرفه‌جویی باتری را روشن کنید و برنامه‌های سنگین اخیر را متوقف نمایید."
                        } else {
                            "Turn on Battery Saver and pause intensive foreground tasks to cool down."
                        },
                        actionType = RecommendationActionType.OPEN_OPTIMIZATION_SETTINGS
                    )
                )
            }
        }

        val scopeNote = if (appsReport.hasUsageAccess) {
            if (isPersian) {
                "توجه: اندروید ۱۳ به بالا اجازه مشاهده همه فرایندهای پس‌زمینه سایر برنامه‌ها را نمی‌دهد؛ فهرست زیر بر اساس داده‌های معتبر UsageStats و ActivityManager تهیه شده است."
            } else {
                "Note: Android 13+ isolates third-party background processes; entries below use real UsageStats activity and Android's visible process APIs without forcing system kills."
            }
        } else {
            if (isPersian) {
                "در اندروید ۱۳+ بدون Usage Access فقط فرایند خود برنامه قابل مشاهده است. برای تحلیل واقعی برنامه‌های پرمصرف، دسترسی اختیاری Usage Access را فعال کنید."
            } else {
                "Without Usage Access, Android 13+ only exposes Shik's own process. Grant optional Usage Access to inspect recent & intensive apps."
            }
        }

        return PerformanceOptimizationReport(
            hasUsageAccess = appsReport.hasUsageAccess,
            totalRamBytes = healthReport.ramTotalBytes,
            availableRamBytes = healthReport.ramAvailableBytes,
            isLowMemory = memInfo.lowMemory,
            ownProcessHeapUsedBytes = ownHeapUsed,
            ownProcessHeapMaxBytes = ownHeapMax,
            thermalStatusLabel = healthReport.battery.thermalStatusLabel,
            isThermalElevated = isThermalElevated,
            activeOrIntensiveApps = activeOrHeavy,
            recommendations = recommendations,
            batterySaverEnabled = batterySaverEnabled,
            scopeNote = scopeNote
        )
    }

    fun buildSecurityReport(
        context: Context,
        payload: DeviceOptimizationScanner.SecurityScanFilesPayload,
        isPersian: Boolean
    ): SecurityOptimizationReport {
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isLockSecure = runCatching { keyguard?.isDeviceSecure ?: false }.getOrDefault(false)
        val patch = Build.VERSION.SECURITY_PATCH.orEmpty().ifBlank { "-" }

        val highSeverityApks = payload.suspiciousApks.count { it.riskScore >= 50 }
        val statusLevel = when {
            highSeverityApks > 0 || payload.riskyFiles.isNotEmpty() -> SecurityStatusLevel.WARNING
            payload.suspiciousApks.isNotEmpty() || !isLockSecure -> SecurityStatusLevel.ATTENTION
            else -> SecurityStatusLevel.GOOD
        }

        val disclaimer = if (isPersian) {
            "این بررسی بر پایه معیارهای قابل راستی‌آزمایی فایل‌های APK در دسترس (امضای دیجیتال، دیباگ، تطابق امضا و دسترسی‌های حساس) و فایل‌های اجرایی مشکوک است و جایگزین آنتی‌ویروس سیستم‌عامل نیست."
        } else {
            "Checks accessible APKs (certificates, debug flags, high-risk permissions) and unexpected executables using verifiable local rules—this is not a full-scale real-time antivirus scan."
        }

        return SecurityOptimizationReport(
            statusLevel = statusLevel,
            securityPatchLevel = patch,
            isDeviceLockSecure = isLockSecure,
            scannedApkCount = payload.scannedApkCount,
            suspiciousApks = payload.suspiciousApks,
            riskyFiles = payload.riskyFiles,
            scopeDisclaimer = disclaimer
        )
    }

    suspend fun clearShikOwnCache(context: Context): Long = withContext(Dispatchers.IO) {
        var freed = 0L
        val dirs = listOfNotNull(context.cacheDir, context.codeCacheDir, context.externalCacheDir)
        for (dir in dirs) {
            freed += deleteDirectoryContents(dir)
        }
        freed
    }

    suspend fun deleteConfirmedFiles(paths: Collection<String>): CleanupOutcome = withContext(Dispatchers.IO) {
        var deleted = 0
        var freed = 0L
        val failed = ArrayList<String>()
        for (path in paths.distinct()) {
            val file = File(path)
            if (!file.exists()) continue
            val size = if (file.isFile) file.length().coerceAtLeast(0L) else 0L
            val ok = runCatching { file.delete() }.getOrDefault(false)
            if (ok) {
                deleted++
                freed += size
            } else {
                failed += path
            }
        }
        CleanupOutcome(deletedCount = deleted, freedBytes = freed, failedPaths = failed)
    }

    fun openUsageAccessSettings(context: Context) {
        val packageSpecific = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(packageSpecific) }
            .onFailure {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
    }

    fun openAllFilesSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
    }

    fun openAppDetailsSettings(context: Context, packageName: String) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$packageName")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun openAppUninstall(context: Context, packageName: String) {
        val intent = Intent(
            Intent.ACTION_DELETE,
            Uri.parse("package:$packageName")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure { openAppDetailsSettings(context, packageName) }
    }

    fun openSystemStorageSettings(context: Context) {
        val intent = Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    private fun deleteDirectoryContents(dir: File): Long {
        if (!dir.exists() || !dir.isDirectory) return 0L
        var freed = 0L
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return 0L
        for (child in children) {
            if (child.isDirectory) {
                freed += deleteDirectoryContents(child)
                runCatching { child.delete() }
            } else if (child.isFile) {
                val len = child.length().coerceAtLeast(0L)
                if (runCatching { child.delete() }.getOrDefault(false)) {
                    freed += len
                }
            }
        }
        return freed
    }

    private fun queryRecentUsageMap(context: Context): Map<String, UsageStats> {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return emptyMap()
        val endMs = System.currentTimeMillis()
        val startMs = endMs - TimeUnit.DAYS.toMillis(30)
        return runCatching {
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_MONTHLY, startMs, endMs).orEmpty()
            val merged = LinkedHashMap<String, UsageStats>()
            for (item in stats) {
                val prev = merged[item.packageName]
                if (prev == null || item.lastTimeUsed > prev.lastTimeUsed) {
                    merged[item.packageName] = item
                }
            }
            merged
        }.getOrDefault(emptyMap())
    }

    private fun mapAppCategory(category: Int): AppCategoryGroup {
        return when (category) {
            ApplicationInfo.CATEGORY_GAME -> AppCategoryGroup.GAMES
            ApplicationInfo.CATEGORY_AUDIO,
            ApplicationInfo.CATEGORY_VIDEO,
            ApplicationInfo.CATEGORY_IMAGE -> AppCategoryGroup.MEDIA
            ApplicationInfo.CATEGORY_SOCIAL -> AppCategoryGroup.SOCIAL
            ApplicationInfo.CATEGORY_PRODUCTIVITY -> AppCategoryGroup.PRODUCTIVITY
            ApplicationInfo.CATEGORY_MAPS,
            ApplicationInfo.CATEGORY_NEWS -> AppCategoryGroup.COMMUNICATION
            else -> AppCategoryGroup.OTHER
        }
    }

    private fun thermalStatusLabel(status: Int, isPersian: Boolean): String {
        return when (status) {
            PowerManager.THERMAL_STATUS_NONE -> if (isPersian) "عادی" else "Normal"
            PowerManager.THERMAL_STATUS_LIGHT -> if (isPersian) "گرم ملایم" else "Light"
            PowerManager.THERMAL_STATUS_MODERATE -> if (isPersian) "نسبتاً داغ" else "Moderate"
            PowerManager.THERMAL_STATUS_SEVERE -> if (isPersian) "داغ" else "Severe"
            PowerManager.THERMAL_STATUS_CRITICAL,
            PowerManager.THERMAL_STATUS_EMERGENCY,
            PowerManager.THERMAL_STATUS_SHUTDOWN -> if (isPersian) "بحرانی" else "Critical"
            else -> if (isPersian) "عادی" else "Normal"
        }
    }
}
