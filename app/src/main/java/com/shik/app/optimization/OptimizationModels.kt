package com.shik.app.optimization

enum class OptimizationSection {
    STORAGE,
    PERFORMANCE,
    SECURITY,
    HEALTH,
    APPS
}

data class DuplicateFileEntry(
    val path: String,
    val fileName: String,
    val parentPath: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val keepRecommended: Boolean
)

data class DuplicateGroup(
    val sha256: String,
    val sizeBytes: Long,
    val entries: List<DuplicateFileEntry>
) {
    val reclaimableBytes: Long
        get() = ((entries.size - 1).coerceAtLeast(0)).toLong() * sizeBytes
}

data class ResidualApkFinding(
    val path: String,
    val fileName: String,
    val parentPath: String,
    val packageName: String,
    val appLabel: String,
    val versionName: String,
    val versionCode: Long,
    val sizeBytes: Long,
    val statusReason: String,
    val isAlreadyInstalledSameOrNewer: Boolean
)

data class LargeFileFinding(
    val path: String,
    val fileName: String,
    val parentPath: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val extension: String
)

data class StorageOptimizationReport(
    val totalDeviceBytes: Long,
    val occupiedDeviceBytes: Long,
    val availableDeviceBytes: Long,
    val shikCacheBytes: Long,
    val thirdPartyCacheBytes: Long?,
    val duplicateGroups: List<DuplicateGroup>,
    val residualApks: List<ResidualApkFinding>,
    val largeFiles: List<LargeFileFinding>,
    val hasAllFilesAccess: Boolean,
    val hasUsageAccess: Boolean,
    val scannedFilesCount: Int,
    val scanNote: String? = null
) {
    val duplicateReclaimableBytes: Long
        get() = duplicateGroups.sumOf { it.reclaimableBytes }

    val residualApkReclaimableBytes: Long
        get() = residualApks.sumOf { it.sizeBytes }

    val largeFilesTotalBytes: Long
        get() = largeFiles.sumOf { it.sizeBytes }

    /**
     * Reclaimable estimate counts unique bytes across duplicates, residual APKs, and Shik's own cache
     * (without double counting paths that overlap or speculative deletion of user large files).
     */
    val reclaimableBytes: Long
        get() {
            val duplicatePaths = duplicateGroups.flatMap { group ->
                group.entries.filterNot { it.keepRecommended }.map { it.path }
            }.toSet()
            val uniqueApkBytes = residualApks.filterNot { it.path in duplicatePaths }.sumOf { it.sizeBytes }
            return duplicateReclaimableBytes + uniqueApkBytes + shikCacheBytes
        }
}

data class OptimizationRecommendation(
    val id: String,
    val title: String,
    val detail: String,
    val actionType: RecommendationActionType,
    val targetPackageName: String? = null
)

enum class RecommendationActionType {
    OPEN_OPTIMIZATION_SETTINGS,
    OPEN_USAGE_ACCESS,
    OPEN_APP_SETTINGS,
    INFO_ONLY
}

data class AppActivityFinding(
    val packageName: String,
    val appName: String,
    val category: AppCategoryGroup,
    val lastUsedEpochMs: Long,
    val totalForegroundMs: Long,
    val storageBytes: Long,
    val hasExactStorageStats: Boolean,
    val isCurrentlyRunningVisibleToApp: Boolean,
    val intensityLabel: String,
    val recommendation: String
)

data class PerformanceOptimizationReport(
    val hasUsageAccess: Boolean,
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val isLowMemory: Boolean,
    val ownProcessHeapUsedBytes: Long,
    val ownProcessHeapMaxBytes: Long,
    val thermalStatusLabel: String,
    val isThermalElevated: Boolean,
    val activeOrIntensiveApps: List<AppActivityFinding>,
    val recommendations: List<OptimizationRecommendation>,
    val batterySaverEnabled: Boolean,
    val scopeNote: String
)

enum class SecurityStatusLevel {
    GOOD,
    ATTENTION,
    WARNING
}

data class SuspiciousApkFinding(
    val path: String,
    val fileName: String,
    val parentPath: String,
    val packageName: String?,
    val appLabel: String,
    val sizeBytes: Long,
    val riskScore: Int,
    val reasons: List<String>,
    val highRiskPermissions: List<String>
)

data class RiskyFileFinding(
    val path: String,
    val fileName: String,
    val parentPath: String,
    val sizeBytes: Long,
    val reason: String
)

data class SecurityOptimizationReport(
    val statusLevel: SecurityStatusLevel,
    val securityPatchLevel: String,
    val isDeviceLockSecure: Boolean,
    val scannedApkCount: Int,
    val suspiciousApks: List<SuspiciousApkFinding>,
    val riskyFiles: List<RiskyFileFinding>,
    val scopeDisclaimer: String
)

data class BatteryHealthReport(
    val levelPercent: Int,
    val isCharging: Boolean,
    val chargeSourceLabel: String,
    val statusLabel: String,
    val healthLabel: String,
    val temperatureCelsius: Float?,
    val voltageMillivolts: Int?,
    val technology: String?,
    val chargeCounterMah: Int?,
    val thermalStatusLabel: String
)

data class DeviceHealthReport(
    val battery: BatteryHealthReport,
    val ramTotalBytes: Long,
    val ramAvailableBytes: Long,
    val storageTotalBytes: Long,
    val storageAvailableBytes: Long,
    val androidVersionLabel: String,
    val apiLevel: Int,
    val deviceModelLabel: String,
    val cpuCoreCount: Int,
    val supportedAbis: String
)

enum class AppCategoryGroup {
    ALL,
    MEDIA,
    TOOLS,
    COMMUNICATION,
    GAMES,
    SOCIAL,
    PRODUCTIVITY,
    OTHER
}

data class ManagedAppEntry(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val category: AppCategoryGroup,
    val isSystemApp: Boolean,
    val totalStorageBytes: Long,
    val apkBytes: Long,
    val dataBytes: Long,
    val cacheBytes: Long,
    val hasExactStorageStats: Boolean,
    val lastUsedEpochMs: Long,
    val unusedDays: Int?,
    val isRarelyUsed: Boolean
)

data class AppsManagementReport(
    val hasUsageAccess: Boolean,
    val apps: List<ManagedAppEntry>,
    val rarelyUsedCount: Int,
    val totalMeasuredBytes: Long,
    val scopeNote: String? = null
)

data class FullOptimizationReport(
    val scannedAtEpochMs: Long,
    val scanDurationMs: Long,
    val storage: StorageOptimizationReport,
    val performance: PerformanceOptimizationReport,
    val security: SecurityOptimizationReport,
    val health: DeviceHealthReport,
    val apps: AppsManagementReport
)

data class CleanupOutcome(
    val deletedCount: Int,
    val freedBytes: Long,
    val failedPaths: List<String>
)
