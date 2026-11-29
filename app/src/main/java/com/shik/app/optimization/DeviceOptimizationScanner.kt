package com.shik.app.optimization

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Performs verifiable on-device storage, duplicate-file, APK, and security file scans.
 * Cooperates with Battery Saver mode by pacing batch I/O and yielding between file chunks.
 */
object DeviceOptimizationScanner {

    data class ScannedStorageArtifacts(
        val scannedFilesCount: Int,
        val duplicateGroups: List<DuplicateGroup>,
        val residualApks: List<ResidualApkFinding>,
        val largeFiles: List<LargeFileFinding>,
        val suspiciousApks: List<SuspiciousApkFinding>,
        val riskyFiles: List<RiskyFileFinding>,
        val scannedApkCount: Int
    )

    suspend fun scanStorageAndFiles(
        context: Context,
        largeFileThresholdMb: Int,
        batterySaverEnabled: Boolean,
        isPersian: Boolean,
        onStageUpdate: (String) -> Unit = {}
    ): Pair<StorageOptimizationReport, SecurityScanFilesPayload> = withContext(Dispatchers.IO) {
        val hasAllFilesAccess = Environment.isExternalStorageManager()
        val largeThresholdBytes = largeFileThresholdMb.coerceAtLeast(25).toLong() * 1024L * 1024L

        val roots = buildList {
            if (hasAllFilesAccess) {
                add(Environment.getExternalStorageDirectory())
            } else {
                add(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath))
                add(context.filesDir)
                context.getExternalFilesDir(null)?.let { add(it) }
            }
        }.filter { it.isDirectory && it.canRead() }.distinctBy { it.absolutePath }

        onStageUpdate(
            if (isPersian) "در حال پیمایش فایل‌های در دسترس…" else "Scanning accessible files…"
        )
        val collectedFiles = collectAccessibleFiles(
            roots = roots,
            fallbackMediaStoreFiles = if (!hasAllFilesAccess) queryAccessibleMediaFiles(context) else emptyList(),
            batterySaverEnabled = batterySaverEnabled
        )

        onStageUpdate(
            if (isPersian) "در حال شناسایی فایل‌های تکراری…" else "Checking byte-identical duplicates…"
        )
        val duplicateGroups = findDuplicateGroups(
            files = collectedFiles,
            batterySaverEnabled = batterySaverEnabled
        )

        onStageUpdate(
            if (isPersian) "در حال بررسی فایل‌های حجیم و نصبی…" else "Inspecting large files & APKs…"
        )
        val largeFiles = findLargeFiles(
            files = collectedFiles,
            thresholdBytes = largeThresholdBytes
        )

        val apkInspector = AndroidApkInspector(context, isPersian)
        val apkFiles = collectedFiles.filter { it.extension.equals("apk", ignoreCase = true) }
        val residualApks = ArrayList<ResidualApkFinding>()
        val suspiciousApks = ArrayList<SuspiciousApkFinding>()

        for ((index, apkFile) in apkFiles.withIndex()) {
            coroutineContext.ensureActive()
            if (batterySaverEnabled && index > 0 && index % 8 == 0) delay(12L)
            val inspection = apkInspector.inspectApk(apkFile)
            inspection.residual?.let { residualApks += it }
            inspection.suspicious?.let { suspiciousApks += it }
        }

        val riskyFiles = findRiskyNonApkFiles(collectedFiles, isPersian)

        val stat = runCatching { StatFs(Environment.getDataDirectory().absolutePath) }.getOrNull()
        val totalBytes = stat?.totalBytes?.coerceAtLeast(1L) ?: 1L
        val availableBytes = stat?.availableBytes?.coerceAtLeast(0L) ?: 0L
        val occupiedBytes = (totalBytes - availableBytes).coerceAtLeast(0L)

        val shikCacheBytes = directorySizeBytes(context.cacheDir) +
            directorySizeBytes(context.codeCacheDir) +
            (context.externalCacheDir?.let { directorySizeBytes(it) } ?: 0L)

        val scanNote = if (!hasAllFilesAccess) {
            if (isPersian) {
                "دسترسی همه فایل‌ها فعال نیست؛ اسکن به فایل‌های دانلودها و فضای داخلی شیک محدود شده است."
            } else {
                "All-files access is disabled; storage scan covers Downloads, MediaStore entries, and Shik storage."
            }
        } else {
            null
        }

        val storageReport = StorageOptimizationReport(
            totalDeviceBytes = totalBytes,
            occupiedDeviceBytes = occupiedBytes,
            availableDeviceBytes = availableBytes,
            shikCacheBytes = shikCacheBytes,
            thirdPartyCacheBytes = null,
            duplicateGroups = duplicateGroups,
            residualApks = residualApks.sortedByDescending { it.sizeBytes },
            largeFiles = largeFiles,
            hasAllFilesAccess = hasAllFilesAccess,
            hasUsageAccess = DeviceInspectorRepository.hasUsageAccess(context),
            scannedFilesCount = collectedFiles.size,
            scanNote = scanNote
        )

        val securityPayload = SecurityScanFilesPayload(
            scannedApkCount = apkFiles.size,
            suspiciousApks = suspiciousApks.sortedByDescending { it.riskScore },
            riskyFiles = riskyFiles.sortedByDescending { it.sizeBytes }
        )

        storageReport to securityPayload
    }

    data class SecurityScanFilesPayload(
        val scannedApkCount: Int,
        val suspiciousApks: List<SuspiciousApkFinding>,
        val riskyFiles: List<RiskyFileFinding>
    )

    suspend fun collectAccessibleFiles(
        roots: List<File>,
        fallbackMediaStoreFiles: List<File> = emptyList(),
        batterySaverEnabled: Boolean = false,
        maxFiles: Int = 25_000,
        maxDirs: Int = 12_000
    ): List<File> {
        val results = LinkedHashMap<String, File>()
        val queue = ArrayDeque<File>()
        val visitedDirs = HashSet<String>()
        roots.forEach { if (it.isDirectory && it.canRead()) queue.addLast(it) }
        val externalRootPath = runCatching { Environment.getExternalStorageDirectory()?.absolutePath }.getOrNull()
        var dirCount = 0

        while (queue.isNotEmpty() && results.size < maxFiles && dirCount < maxDirs) {
            coroutineContext.ensureActive()
            val dir = queue.removeFirst()
            val canonical = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
            if (!visitedDirs.add(canonical)) continue
            dirCount++
            if (batterySaverEnabled && dirCount % 40 == 0) {
                delay(10L)
            }

            val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
            for (child in children) {
                if (results.size >= maxFiles) break
                val name = child.name
                if (child.isDirectory) {
                    if (name == "." || name == "..") continue
                    // Skip Android/data and Android/obb protected folders on Android 11+
                    if (name.equals("Android", ignoreCase = true) &&
                        externalRootPath != null &&
                        dir.absolutePath.equals(externalRootPath, ignoreCase = true)
                    ) {
                        continue
                    }
                    if (!name.startsWith(".") && child.canRead()) {
                        queue.addLast(child)
                    }
                } else if (child.isFile && child.canRead()) {
                    results.putIfAbsent(child.absolutePath, child)
                }
            }
        }

        fallbackMediaStoreFiles.forEach { file ->
            if (file.isFile && file.canRead() && results.size < maxFiles) {
                results.putIfAbsent(file.absolutePath, file)
            }
        }

        return results.values.toList()
    }

    /**
     * Exact duplicate detection using 3-stage filtering:
     * 1) Exact byte size grouping (> 0 bytes)
     * 2) Fast partial head+tail fingerprint to discard mismatches with minimal disk I/O
     * 3) Streaming SHA-256 verification across the full file
     */
    suspend fun findDuplicateGroups(
        files: List<File>,
        batterySaverEnabled: Boolean = false
    ): List<DuplicateGroup> {
        val bySize = HashMap<Long, MutableList<File>>()
        for (file in files) {
            if (!file.isFile || !file.canRead()) continue
            val len = file.length()
            if (len <= 0L) continue
            bySize.getOrPut(len) { ArrayList(2) }.add(file)
        }

        val groups = ArrayList<DuplicateGroup>()
        var hashedCount = 0

        for ((size, candidates) in bySize) {
            if (candidates.size < 2) continue
            coroutineContext.ensureActive()

            // Stage 2: head+tail partial digest
            val byPartial = HashMap<String, MutableList<File>>()
            for (file in candidates) {
                val partial = runCatching { computePartialDigest(file, size) }.getOrNull() ?: continue
                byPartial.getOrPut(partial) { ArrayList(2) }.add(file)
            }

            // Stage 3: full streaming SHA-256 only for partial matches
            for (partialGroup in byPartial.values) {
                if (partialGroup.size < 2) continue
                val bySha = HashMap<String, MutableList<File>>()
                for (file in partialGroup) {
                    coroutineContext.ensureActive()
                    val sha = runCatching { computeFullSha256(file) }.getOrNull() ?: continue
                    hashedCount++
                    if (batterySaverEnabled && hashedCount % 12 == 0) {
                        delay(12L)
                    }
                    bySha.getOrPut(sha) { ArrayList(2) }.add(file)
                }

                for ((sha, exactFiles) in bySha) {
                    if (exactFiles.size < 2) continue
                    // Sort so the oldest / primary copy is first and recommended to keep
                    val sorted = exactFiles.sortedWith(
                        compareBy<File>({ it.lastModified() }, { it.absolutePath.length }, { it.absolutePath })
                    )
                    val entries = sorted.mapIndexed { idx, f ->
                        DuplicateFileEntry(
                            path = f.absolutePath,
                            fileName = f.name,
                            parentPath = f.parentFile?.absolutePath ?: "/",
                            sizeBytes = size,
                            lastModifiedMs = f.lastModified(),
                            keepRecommended = idx == 0
                        )
                    }
                    groups += DuplicateGroup(
                        sha256 = sha,
                        sizeBytes = size,
                        entries = entries
                    )
                }
            }
        }

        return groups.sortedByDescending { it.reclaimableBytes }
    }

    fun findLargeFiles(
        files: List<File>,
        thresholdBytes: Long
    ): List<LargeFileFinding> {
        return files.asSequence()
            .filter { it.isFile && it.length() >= thresholdBytes }
            .sortedByDescending { it.length() }
            .take(150)
            .map { file ->
                LargeFileFinding(
                    path = file.absolutePath,
                    fileName = file.name,
                    parentPath = file.parentFile?.absolutePath ?: "/",
                    sizeBytes = file.length(),
                    lastModifiedMs = file.lastModified(),
                    extension = file.extension.lowercase()
                )
            }
            .toList()
    }

    fun findRiskyNonApkFiles(files: List<File>, isPersian: Boolean): List<RiskyFileFinding> {
        val executableExtensions = setOf("exe", "bat", "cmd", "vbs", "ps1", "sh", "dex", "jar", "scr", "msi")
        val findings = ArrayList<RiskyFileFinding>()
        for (file in files) {
            if (!file.isFile) continue
            val nameLower = file.name.lowercase()
            val ext = file.extension.lowercase()
            val reason = when {
                DOUBLE_EXTENSION_REGEX.containsMatchIn(nameLower) ->
                    if (isPersian) "نام‌گذاری مشکوک با پسوند دوگانه" else "Double-extension masquerading filename"
                ext in executableExtensions ->
                    if (isPersian) "فایل اجرایی/اسکریپتی ناشناخته (.$ext)" else "Executable or script payload (.$ext)"
                file.name.startsWith(".") && file.length() > 1024L * 1024L ->
                    if (isPersian) "فایل پنهان با حجم غیرعادی" else "Hidden file with unusually large footprint"
                else -> null
            }
            if (reason != null) {
                findings += RiskyFileFinding(
                    path = file.absolutePath,
                    fileName = file.name,
                    parentPath = file.parentFile?.absolutePath ?: "/",
                    sizeBytes = file.length().coerceAtLeast(0L),
                    reason = reason
                )
            }
        }
        return findings.take(100)
    }

    fun directorySizeBytes(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        if (dir.isFile) return dir.length().coerceAtLeast(0L)
        var total = 0L
        val stack = ArrayDeque<File>()
        stack.addLast(dir)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            val children = runCatching { current.listFiles() }.getOrNull() ?: continue
            for (child in children) {
                if (child.isDirectory) stack.addLast(child)
                else if (child.isFile) total += child.length().coerceAtLeast(0L)
            }
        }
        return total
    }

    private fun computePartialDigest(file: File, size: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val sampleSize = 4096
        val buf = ByteArray(sampleSize)
        RandomAccessFile(file, "r").use { raf ->
            val firstRead = raf.read(buf, 0, minOf(sampleSize.toLong(), size).toInt())
            if (firstRead > 0) digest.update(buf, 0, firstRead)
            if (size > sampleSize) {
                val tailOffset = (size - sampleSize).coerceAtLeast(0L)
                raf.seek(tailOffset)
                val tailRead = raf.read(buf, 0, sampleSize)
                if (tailRead > 0) digest.update(buf, 0, tailRead)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun computeFullSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(65_536)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun queryAccessibleMediaFiles(context: Context): List<File> {
        val files = ArrayList<File>()
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(MediaStore.Files.FileColumns.DATA)
        runCatching {
            context.contentResolver.query(
                uri,
                projection,
                "${MediaStore.Files.FileColumns.SIZE} > 0",
                null,
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val dataCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                if (dataCol < 0) return@use
                while (cursor.moveToNext() && files.size < 4000) {
                    val path = cursor.getString(dataCol) ?: continue
                    val f = File(path)
                    if (f.isFile && f.canRead()) files += f
                }
            }
        }
        return files
    }

    private class AndroidApkInspector(
        private val context: Context,
        private val isPersian: Boolean
    ) {
        private val pm = context.packageManager

        data class ApkResult(
            val residual: ResidualApkFinding?,
            val suspicious: SuspiciousApkFinding?
        )

        fun inspectApk(file: File): ApkResult {
            val size = file.length().coerceAtLeast(0L)
            val parent = file.parentFile?.absolutePath ?: "/"
            val flags = (PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNING_CERTIFICATES).toLong()
            val archiveInfo: PackageInfo? = runCatching {
                pm.getPackageArchiveInfo(file.absolutePath, PackageManager.PackageInfoFlags.of(flags))
            }.getOrNull()

            if (archiveInfo == null) {
                val suspicious = SuspiciousApkFinding(
                    path = file.absolutePath,
                    fileName = file.name,
                    parentPath = parent,
                    packageName = null,
                    appLabel = file.nameWithoutExtension,
                    sizeBytes = size,
                    riskScore = 75,
                    reasons = listOf(
                        if (isPersian) "فایل APK خراب یا غیرقابل‌خواندن است" else "Corrupted or unparseable APK package"
                    ),
                    highRiskPermissions = emptyList()
                )
                val residual = ResidualApkFinding(
                    path = file.absolutePath,
                    fileName = file.name,
                    parentPath = parent,
                    packageName = "unknown",
                    appLabel = file.nameWithoutExtension,
                    versionName = "-",
                    versionCode = 0L,
                    sizeBytes = size,
                    statusReason = if (isPersian) "نصبی ناقص / غیرمعتبر" else "Corrupt or incomplete APK",
                    isAlreadyInstalledSameOrNewer = false
                )
                return ApkResult(residual, suspicious)
            }

            archiveInfo.applicationInfo?.apply {
                sourceDir = file.absolutePath
                publicSourceDir = file.absolutePath
            }
            val pkgName = archiveInfo.packageName.orEmpty()
            val appLabel = archiveInfo.applicationInfo?.let {
                runCatching { pm.getApplicationLabel(it).toString() }.getOrNull()
            }?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
            val archiveVersionCode = archiveInfo.longVersionCode
            val archiveVersionName = archiveInfo.versionName ?: archiveVersionCode.toString()

            val installedInfo: PackageInfo? = runCatching {
                pm.getPackageInfo(
                    pkgName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                )
            }.getOrNull()

            // Residual / unused check
            val residualReason: String?
            val sameOrNewerInstalled: Boolean
            if (installedInfo != null) {
                val installedCode = installedInfo.longVersionCode
                if (installedCode >= archiveVersionCode) {
                    sameOrNewerInstalled = true
                    residualReason = if (isPersian) {
                        "قبلاً با نسخه ${installedInfo.versionName ?: installedCode} نصب شده است"
                    } else {
                        "Already installed (v${installedInfo.versionName ?: installedCode})"
                    }
                } else {
                    sameOrNewerInstalled = false
                    residualReason = if (isPersian) {
                        "بسته نصب نسخه جدیدتر ($archiveVersionName)"
                    } else {
                        "Update installer ($archiveVersionName)"
                    }
                }
            } else {
                sameOrNewerInstalled = false
                residualReason = if (isPersian) {
                    "فایل نصبی نصب‌نشده در حافظه"
                } else {
                    "Uninstalled residual APK installer"
                }
            }

            val residual = ResidualApkFinding(
                path = file.absolutePath,
                fileName = file.name,
                parentPath = parent,
                packageName = pkgName,
                appLabel = appLabel,
                versionName = archiveVersionName,
                versionCode = archiveVersionCode,
                sizeBytes = size,
                statusReason = residualReason,
                isAlreadyInstalledSameOrNewer = sameOrNewerInstalled
            )

            // Verifiable Security Risk Analysis
            val reasons = ArrayList<String>()
            var score = 0

            val archiveSignatures = archiveInfo.signingInfo?.apkContentsSigners
            if (archiveSignatures == null || archiveSignatures.isEmpty()) {
                score += 45
                reasons += if (isPersian) "فاقد امضای معتبر دیجیتال" else "Missing valid digital signing certificate"
            }

            val isDebuggable = (archiveInfo.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_DEBUGGABLE != 0
            if (isDebuggable) {
                score += 30
                reasons += if (isPersian) "بیلد دیباگ (Debuggable)؛ مناسب نصب عادی نیست" else "Debuggable build flag enabled"
            }

            if (installedInfo != null && archiveSignatures != null && archiveSignatures.isNotEmpty()) {
                val installedSignatures = installedInfo.signingInfo?.apkContentsSigners
                if (installedSignatures != null && installedSignatures.isNotEmpty()) {
                    val archiveSet = archiveSignatures.map { it.toCharsString() }.toSet()
                    val installedSet = installedSignatures.map { it.toCharsString() }.toSet()
                    if (archiveSet.intersect(installedSet).isEmpty()) {
                        score += 50
                        reasons += if (isPersian) "عدم تطابق امضا با نسخه نصب‌شده روی دستگاه" else "Signing certificate mismatch with installed app"
                    }
                }
            }

            val requestedPerms = archiveInfo.requestedPermissions?.toSet().orEmpty()
            val riskyPermsFound = HIGH_RISK_PERMISSIONS.filter { it in requestedPerms }
            if (riskyPermsFound.size >= 2) {
                score += 25 + (riskyPermsFound.size - 2) * 10
                reasons += if (isPersian) {
                    "درخواست چند دسترسی حساس (${riskyPermsFound.size} مورد)"
                } else {
                    "Requests multiple sensitive permissions (${riskyPermsFound.size})"
                }
            } else if ("android.permission.BIND_ACCESSIBILITY_SERVICE" in riskyPermsFound &&
                "android.permission.REQUEST_INSTALL_PACKAGES" in riskyPermsFound
            ) {
                score += 40
                reasons += if (isPersian) "ترکیب دسترسی Accessibility و نصب برنامه" else "Combines Accessibility Service & Package Install permissions"
            }

            val suspicious = if (score >= 25) {
                SuspiciousApkFinding(
                    path = file.absolutePath,
                    fileName = file.name,
                    parentPath = parent,
                    packageName = pkgName,
                    appLabel = appLabel,
                    sizeBytes = size,
                    riskScore = score.coerceAtMost(100),
                    reasons = reasons,
                    highRiskPermissions = riskyPermsFound.map { it.substringAfterLast('.') }
                )
            } else {
                null
            }

            return ApkResult(residual, suspicious)
        }
    }

    private val DOUBLE_EXTENSION_REGEX = Regex("""\.(pdf|jpg|jpeg|png|mp3|mp4|doc|docx|txt|zip)\.(apk|exe|bat|sh|vbs|scr)$""")

    private val HIGH_RISK_PERMISSIONS = listOf(
        "android.permission.BIND_ACCESSIBILITY_SERVICE",
        "android.permission.REQUEST_INSTALL_PACKAGES",
        "android.permission.SYSTEM_ALERT_WINDOW",
        "android.permission.READ_SMS",
        "android.permission.RECEIVE_SMS",
        "android.permission.READ_CALL_LOG",
        "android.permission.READ_CONTACTS",
        "android.permission.MANAGE_EXTERNAL_STORAGE"
    )
}
