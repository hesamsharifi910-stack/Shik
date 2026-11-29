package com.shik.app.content

import android.net.Uri

/** Lightweight Coil cache keys for lazy, cached app icons and audio cover art. */
data class AppIconRef(val packageName: String)

data class AudioCoverRef(
    val uri: Uri?,
    val filePath: String? = null,
    val albumId: Long? = null
)

/** The six content classes exposed by the Shik picker. */
enum class ShikContentType {
    APP, PHOTO, VIDEO, MUSIC, FILE, CONTACT
}

enum class ShikFileGroup(val key: String) {
    DOCUMENT("documents"), ARCHIVE("archives"), MUSIC("music"), DOWNLOAD("downloads")
}

data class ShikContactRecord(
    val id: Long,
    val displayName: String,
    val phoneNumbers: List<String> = emptyList(),
    val emailAddresses: List<String> = emptyList()
)

data class ShikContentItem(
    /** Stable key used by LazyColumn/LazyVerticalGrid and selection state. */
    val id: String,
    val name: String,
    val type: ShikContentType,
    val sizeBytes: Long,
    val uri: Uri? = null,
    val filePath: String? = null,
    val sourcePaths: List<String> = emptyList(),
    val mimeType: String? = null,
    val dateAddedSeconds: Long? = null,
    val durationMillis: Long? = null,
    val subtitle: String = "",
    val fileGroup: ShikFileGroup? = null,
    val packageName: String? = null,
    val isSystemApp: Boolean = false,
    val albumId: Long? = null,
    val artist: String = "",
    val contact: ShikContactRecord? = null
)

/** Folder or file node inside the directory-browsing Files manager. */
data class DirectoryEntry(
    val id: String,
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedSeconds: Long,
    val childCount: Int = 0,
    val contentItem: ShikContentItem? = null,
    val relativeSubPath: String = ""
)

fun formatByteSize(bytes: Long): String {
    if (bytes < 0L) return "—"
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unitIndex = 0
    while (value >= 1024.0 && unitIndex < units.lastIndex) {
        value /= 1024.0
        unitIndex++
    }
    return if (unitIndex == 0) "${value.toLong()} ${units[unitIndex]}"
    else String.format(java.util.Locale.US, "%.1f %s", value, units[unitIndex])
}

fun formatDuration(durationMillis: Long?): String {
    if (durationMillis == null || durationMillis < 0L) return ""
    val totalSeconds = durationMillis / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) String.format(java.util.Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    else String.format(java.util.Locale.US, "%d:%02d", minutes, seconds)
}
