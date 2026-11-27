package com.shik.app.content

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Environment
import android.provider.ContactsContract
import android.provider.MediaStore
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads content the user has granted Shik access to.
 * Discovers all installed apps (user-installed + optional system packages) using
 * PackageManager without eager icon bitmap decoding so large lists load instantaneously.
 */
class DataExtractorsRepository(private val context: Context) {

    suspend fun loadInstalledApps(): List<ShikContentItem> = withContext(Dispatchers.IO) {
        val packageManager = context.packageManager
        val installedByPackage = LinkedHashMap<String, ApplicationInfo>()

        runCatching {
            packageManager.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
        }.getOrDefault(emptyList()).forEach { appInfo ->
            installedByPackage[appInfo.packageName] = appInfo
        }

        // Also merge launcher-resolvable entries (flag 0L instead of MATCH_DEFAULT_ONLY) so nothing is missed.
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        runCatching {
            packageManager.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
        }.getOrDefault(emptyList()).forEach { resolveInfo ->
            val appInfo = resolveInfo.activityInfo?.applicationInfo ?: return@forEach
            installedByPackage.putIfAbsent(appInfo.packageName, appInfo)
        }

        installedByPackage.values.asSequence()
            .filterNot { it.packageName == context.packageName }
            .mapNotNull { appInfo ->
                runCatching {
                    val apkPaths = buildList<String> {
                        appInfo.publicSourceDir?.takeIf { it.isNotBlank() }?.let(::add)
                        appInfo.splitPublicSourceDirs?.forEach { split ->
                            if (!split.isNullOrBlank()) add(split)
                        }
                    }.distinct()
                    if (apkPaths.isEmpty()) return@runCatching null

                    val primaryApk = File(apkPaths.first())
                    if (!primaryApk.canRead()) return@runCatching null

                    val apkBytes = apkPaths.sumOf { path -> runCatching { File(path).length() }.getOrDefault(0L) }
                    val appLabel = packageManager.getApplicationLabel(appInfo).toString()
                        .ifBlank { appInfo.packageName }
                    val isPureSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                        (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0

                    ShikContentItem(
                        id = "app:${appInfo.packageName}",
                        name = appLabel,
                        type = ShikContentType.APP,
                        sizeBytes = apkBytes,
                        filePath = apkPaths.firstOrNull(),
                        sourcePaths = apkPaths,
                        mimeType = "application/vnd.android.package-archive",
                        subtitle = appInfo.packageName,
                        packageName = appInfo.packageName,
                        isSystemApp = isPureSystem
                    )
                }.getOrNull()
            }
            .sortedWith(compareBy<ShikContentItem>({ it.isSystemApp }, { it.name.lowercase() }))
            .toList()
    }

    suspend fun loadPhotos(limit: Int = Int.MAX_VALUE): List<ShikContentItem> = withContext(Dispatchers.IO) {
        queryMedia(
            collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection = arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.SIZE,
                MediaStore.Images.Media.DATE_ADDED,
                MediaStore.Images.Media.MIME_TYPE
            ),
            type = ShikContentType.PHOTO,
            limit = limit
        )
    }

    suspend fun loadVideos(limit: Int = Int.MAX_VALUE): List<ShikContentItem> = withContext(Dispatchers.IO) {
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.MIME_TYPE,
            MediaStore.Video.Media.DURATION
        )
        val result = ArrayList<ShikContentItem>()
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        context.contentResolver.query(
            collection,
            projection,
            null,
            null,
            "${MediaStore.Video.Media.DATE_ADDED} DESC"
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
            val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
            val mimeColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
            val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
            while (cursor.moveToNext() && result.size < limit) {
                val id = cursor.getLong(idColumn)
                result += ShikContentItem(
                    id = "video:$id",
                    name = cursor.getString(nameColumn).orEmpty(),
                    type = ShikContentType.VIDEO,
                    sizeBytes = cursor.getLong(sizeColumn).coerceAtLeast(0L),
                    uri = ContentUris.withAppendedId(collection, id),
                    mimeType = cursor.getString(mimeColumn),
                    dateAddedSeconds = cursor.getLong(dateColumn),
                    durationMillis = cursor.getLong(durationColumn)
                )
            }
        }
        result
    }

    suspend fun loadFiles(limit: Int = Int.MAX_VALUE, includeAudio: Boolean): List<ShikContentItem> = withContext(Dispatchers.IO) {
        val combined = LinkedHashMap<String, ShikContentItem>()

        // With all-files access, one filesystem scan covers audio and avoids duplicate MediaStore rows.
        // Without it, audio remains available through MediaStore when READ_MEDIA_AUDIO was granted.
        if (Environment.isExternalStorageManager()) {
            scanSharedStorage(limit = limit).forEach { item ->
                val key = item.filePath ?: item.id
                combined.putIfAbsent(key, item)
            }
        } else if (includeAudio) {
            queryAudio(limit = limit).forEach { item ->
                val key = item.uri?.toString() ?: item.id
                combined[key] = item
            }
        }

        combined.values.sortedByDescending { it.dateAddedSeconds ?: 0L }
    }

    suspend fun loadContacts(limit: Int = Int.MAX_VALUE): List<ShikContentItem> = withContext(Dispatchers.IO) {
        val contactsById = LinkedHashMap<Long, String>()
        context.contentResolver.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(
                ContactsContract.Contacts._ID,
                ContactsContract.Contacts.DISPLAY_NAME_PRIMARY
            ),
            null,
            null,
            "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} COLLATE NOCASE ASC"
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(ContactsContract.Contacts._ID)
            val nameColumn = cursor.getColumnIndexOrThrow(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
            while (cursor.moveToNext() && contactsById.size < limit) {
                val id = cursor.getLong(idColumn)
                val name = cursor.getString(nameColumn).orEmpty().ifBlank { "Unnamed contact" }
                contactsById[id] = name
            }
        }

        val phones = HashMap<Long, MutableList<String>>()
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            ),
            null,
            null,
            null
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
            val numberColumn = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColumn)
                if (id in contactsById) {
                    val number = cursor.getString(numberColumn).orEmpty().trim()
                    if (number.isNotBlank()) phones.getOrPut(id) { mutableListOf() }.add(number)
                }
            }
        }

        val emails = HashMap<Long, MutableList<String>>()
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Email.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Email.CONTACT_ID,
                ContactsContract.CommonDataKinds.Email.ADDRESS
            ),
            null,
            null,
            null
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Email.CONTACT_ID)
            val emailColumn = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Email.ADDRESS)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColumn)
                if (id in contactsById) {
                    val email = cursor.getString(emailColumn).orEmpty().trim()
                    if (email.isNotBlank()) emails.getOrPut(id) { mutableListOf() }.add(email)
                }
            }
        }

        contactsById.map { (id, name) ->
            val phoneList = phones[id].orEmpty().distinct()
            val emailList = emails[id].orEmpty().distinct()
            val contact = ShikContactRecord(
                id = id,
                displayName = name,
                phoneNumbers = phoneList,
                emailAddresses = emailList
            )
            // Fast approximate vCard byte size; exact UTF-8 payload size is measured during transfer preparation.
            val estimatedBytes = 72L + name.length * 2L +
                phoneList.sumOf { it.length.toLong() + 18L } +
                emailList.sumOf { it.length.toLong() + 18L }
            ShikContentItem(
                id = "contact:$id",
                name = name,
                type = ShikContentType.CONTACT,
                sizeBytes = estimatedBytes,
                mimeType = "text/vcard",
                subtitle = phoneList.firstOrNull().orEmpty(),
                contact = contact
            )
        }
    }

    private fun queryMedia(
        collection: android.net.Uri,
        projection: Array<String>,
        type: ShikContentType,
        limit: Int
    ): List<ShikContentItem> {
        val result = ArrayList<ShikContentItem>()
        context.contentResolver.query(
            collection,
            projection,
            null,
            null,
            "${MediaStore.MediaColumns.DATE_ADDED} DESC"
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
            val mimeColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            while (cursor.moveToNext() && result.size < limit) {
                val id = cursor.getLong(idColumn)
                result += ShikContentItem(
                    id = "${type.name.lowercase()}:$id",
                    name = cursor.getString(nameColumn).orEmpty(),
                    type = type,
                    sizeBytes = cursor.getLong(sizeColumn).coerceAtLeast(0L),
                    uri = ContentUris.withAppendedId(collection, id),
                    mimeType = cursor.getString(mimeColumn),
                    dateAddedSeconds = cursor.getLong(dateColumn)
                )
            }
        }
        return result
    }

    private fun queryAudio(limit: Int): List<ShikContentItem> {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val result = ArrayList<ShikContentItem>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.ARTIST
        )
        context.contentResolver.query(
            collection,
            projection,
            "${MediaStore.Audio.Media.IS_MUSIC} != 0",
            null,
            "${MediaStore.Audio.Media.DATE_ADDED} DESC"
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val mimeColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
            val artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            while (cursor.moveToNext() && result.size < limit) {
                val id = cursor.getLong(idColumn)
                result += ShikContentItem(
                    id = "audio:$id",
                    name = cursor.getString(nameColumn).orEmpty(),
                    type = ShikContentType.FILE,
                    sizeBytes = cursor.getLong(sizeColumn).coerceAtLeast(0L),
                    uri = ContentUris.withAppendedId(collection, id),
                    mimeType = cursor.getString(mimeColumn) ?: "audio/*",
                    dateAddedSeconds = cursor.getLong(dateColumn),
                    subtitle = cursor.getString(artistColumn).orEmpty(),
                    fileGroup = ShikFileGroup.MUSIC
                )
            }
        }
        return result
    }

    private fun scanSharedStorage(limit: Int): List<ShikContentItem> {
        val root = Environment.getExternalStorageDirectory()
        if (!root.isDirectory || !root.canRead()) return emptyList()

        val acceptedExtensions = DOCUMENT_EXTENSIONS + ARCHIVE_EXTENSIONS + MUSIC_EXTENSIONS
        val stack = ArrayDeque<File>()
        val visitedPaths = HashSet<String>()
        stack.add(root)
        val items = ArrayList<ShikContentItem>()
        var visitedDirectories = 0

        while (stack.isNotEmpty() && items.size < limit && visitedDirectories < 24000) {
            val directory = stack.removeLast()
            val canonicalPath = runCatching { directory.canonicalPath }.getOrDefault(directory.absolutePath)
            if (!visitedPaths.add(canonicalPath)) continue
            visitedDirectories++
            val children = runCatching { directory.listFiles() }.getOrNull() ?: continue
            for (child in children) {
                if (items.size >= limit) break
                val name = child.name
                if (name.startsWith(".")) continue
                if (child.isDirectory) {
                    if (name.equals("Android", ignoreCase = true)) continue
                    if (child.canRead()) stack.add(child)
                    continue
                }
                if (!child.isFile || !child.canRead()) continue

                val extension = child.extension.lowercase()
                val path = child.absolutePath
                val inDownloads = path.contains("/Download/", ignoreCase = true) ||
                    path.contains("/Downloads/", ignoreCase = true)
                if (extension !in acceptedExtensions && !inDownloads) continue

                val group = when {
                    inDownloads -> ShikFileGroup.DOWNLOAD
                    extension in ARCHIVE_EXTENSIONS -> ShikFileGroup.ARCHIVE
                    extension in MUSIC_EXTENSIONS -> ShikFileGroup.MUSIC
                    else -> ShikFileGroup.DOCUMENT
                }
                items += ShikContentItem(
                    id = "file:$path",
                    name = child.name,
                    type = ShikContentType.FILE,
                    sizeBytes = child.length().coerceAtLeast(0L),
                    filePath = path,
                    sourcePaths = listOf(path),
                    mimeType = mimeTypeForExtension(extension),
                    dateAddedSeconds = child.lastModified() / 1000L,
                    subtitle = child.parentFile?.name.orEmpty(),
                    fileGroup = group
                )
            }
        }
        return items
    }

    private fun mimeTypeForExtension(extension: String): String = when (extension) {
        "pdf" -> "application/pdf"
        "doc" -> "application/msword"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xls" -> "application/vnd.ms-excel"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "ppt" -> "application/vnd.ms-powerpoint"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "txt" -> "text/plain"
        "zip" -> "application/zip"
        "rar" -> "application/vnd.rar"
        "7z" -> "application/x-7z-compressed"
        "tar" -> "application/x-tar"
        "gz" -> "application/gzip"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "wav" -> "audio/wav"
        "flac" -> "audio/flac"
        "ogg" -> "audio/ogg"
        else -> "application/octet-stream"
    }

    private companion object {
        val DOCUMENT_EXTENSIONS = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "rtf", "odt", "ods", "odp", "csv")
        val ARCHIVE_EXTENSIONS = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz")
        val MUSIC_EXTENSIONS = setOf("mp3", "m4a", "wav", "flac", "ogg", "aac", "wma")
    }
}
