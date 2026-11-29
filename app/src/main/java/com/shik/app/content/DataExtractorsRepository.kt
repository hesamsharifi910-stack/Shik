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
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Reads content the user has granted Shik access to.
 * Discovers all installed apps (direct base APK), photos, videos, music with cover art,
 * real storage directories/files, and contacts without eager thumbnail decoding.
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
                    val basePath = appInfo.publicSourceDir?.takeIf { it.isNotBlank() }
                        ?: appInfo.sourceDir?.takeIf { it.isNotBlank() }
                        ?: return@runCatching null
                    val primaryApk = File(basePath)
                    if (!primaryApk.isFile || !primaryApk.canRead()) return@runCatching null

                    val apkBytes = primaryApk.length().coerceAtLeast(0L)
                    val appLabel = packageManager.getApplicationLabel(appInfo).toString()
                        .ifBlank { appInfo.packageName }
                    val isPureSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                        (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0

                    ShikContentItem(
                        id = "app:${appInfo.packageName}",
                        name = appLabel,
                        type = ShikContentType.APP,
                        sizeBytes = apkBytes,
                        filePath = basePath,
                        sourcePaths = listOf(basePath),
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
                MediaStore.Images.Media.MIME_TYPE,
                MediaStore.Images.Media.DATA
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
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.DATA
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
            val dataColumn = cursor.getColumnIndex(MediaStore.Video.Media.DATA)
            while (cursor.moveToNext() && result.size < limit) {
                val id = cursor.getLong(idColumn)
                result += ShikContentItem(
                    id = "video:$id",
                    name = cursor.getString(nameColumn).orEmpty(),
                    type = ShikContentType.VIDEO,
                    sizeBytes = cursor.getLong(sizeColumn).coerceAtLeast(0L),
                    uri = ContentUris.withAppendedId(collection, id),
                    filePath = if (dataColumn >= 0) cursor.getString(dataColumn) else null,
                    mimeType = cursor.getString(mimeColumn),
                    dateAddedSeconds = cursor.getLong(dateColumn),
                    durationMillis = cursor.getLong(durationColumn)
                )
            }
        }
        result
    }

    suspend fun loadMusic(hasAudioPermission: Boolean, limit: Int = Int.MAX_VALUE): List<ShikContentItem> =
        withContext(Dispatchers.IO) {
            if (hasAudioPermission) {
                val fromMediaStore = queryAudio(limit)
                if (fromMediaStore.isNotEmpty() || !Environment.isExternalStorageManager()) {
                    return@withContext fromMediaStore
                }
            }
            if (Environment.isExternalStorageManager()) {
                return@withContext scanSharedStorage(limit = limit, musicOnly = true)
            }
            emptyList()
        }

    suspend fun loadFiles(limit: Int = Int.MAX_VALUE): List<ShikContentItem> = withContext(Dispatchers.IO) {
        val combined = LinkedHashMap<String, ShikContentItem>()
        if (Environment.isExternalStorageManager()) {
            scanSharedStorage(limit = limit, musicOnly = false).forEach { item ->
                val key = item.filePath ?: item.id
                combined.putIfAbsent(key, item)
            }
        } else {
            queryDownloads(limit).forEach { item ->
                val key = item.uri?.toString() ?: item.id
                combined.putIfAbsent(key, item)
            }
        }
        combined.values.sortedByDescending { it.dateAddedSeconds ?: 0L }
    }

    suspend fun listDirectory(directoryPath: String): List<DirectoryEntry> = withContext(Dispatchers.IO) {
        val dir = File(directoryPath)
        if (!dir.isDirectory || !dir.canRead()) return@withContext emptyList()
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return@withContext emptyList()

        children.asSequence()
            .filter { child ->
                !child.name.startsWith(".") && child.canRead()
            }
            .map { child ->
                if (child.isDirectory) {
                    val count = runCatching {
                        child.listFiles()?.count { !it.name.startsWith(".") } ?: 0
                    }.getOrDefault(0)
                    DirectoryEntry(
                        id = "dir:${child.absolutePath}",
                        name = child.name,
                        path = child.absolutePath,
                        isDirectory = true,
                        sizeBytes = 0L,
                        lastModifiedSeconds = child.lastModified() / 1000L,
                        childCount = count,
                        contentItem = null
                    )
                } else {
                    val ext = child.extension.lowercase()
                    val path = child.absolutePath
                    val group = fileGroupFor(path, ext)
                    val mime = mimeTypeForExtension(ext)
                    val item = ShikContentItem(
                        id = "file:$path",
                        name = child.name,
                        type = ShikContentType.FILE,
                        sizeBytes = child.length().coerceAtLeast(0L),
                        filePath = path,
                        sourcePaths = listOf(path),
                        mimeType = mime,
                        dateAddedSeconds = child.lastModified() / 1000L,
                        subtitle = child.parentFile?.name.orEmpty(),
                        fileGroup = group
                    )
                    DirectoryEntry(
                        id = item.id,
                        name = child.name,
                        path = path,
                        isDirectory = false,
                        sizeBytes = item.sizeBytes,
                        lastModifiedSeconds = child.lastModified() / 1000L,
                        childCount = 0,
                        contentItem = item
                    )
                }
            }
            .sortedWith(compareBy<DirectoryEntry>({ !it.isDirectory }, { it.name.lowercase() }))
            .toList()
    }

    /**
     * Recursively searches sub-directories beneath [rootDirectoryPath] and returns both matching
     * folders and files together with their relative paths under the current directory.
     */
    suspend fun searchDirectoryRecursive(
        rootDirectoryPath: String,
        query: String,
        maxResults: Int = 400
    ): List<DirectoryEntry> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        val rootDir = File(rootDirectoryPath)
        if (!rootDir.isDirectory || !rootDir.canRead()) return@withContext emptyList()

        val rootAbs = rootDir.absolutePath.trimEnd('/')
        val includeHidden = trimmed.startsWith(".")
        val queue = ArrayDeque<File>()
        val visitedDirs = HashSet<String>()
        val matches = ArrayList<DirectoryEntry>()
        queue.addLast(rootDir)
        var scannedDirs = 0

        while (queue.isNotEmpty() && matches.size < maxResults && scannedDirs < 16_000) {
            coroutineContext.ensureActive()
            val dir = queue.removeFirst()
            val canonical = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
            if (!visitedDirs.add(canonical)) continue
            scannedDirs++

            val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
            for (child in children) {
                if (matches.size >= maxResults) break
                val name = child.name
                if (!includeHidden && name.startsWith(".")) continue
                if (!child.canRead()) continue

                val childAbs = child.absolutePath
                val relFull = childAbs.removePrefix(rootAbs).trimStart('/')
                val relParent = relFull.substringBeforeLast('/', "")
                val nameMatches = name.contains(trimmed, ignoreCase = true) ||
                    relFull.contains(trimmed, ignoreCase = true)

                if (child.isDirectory) {
                    if (nameMatches) {
                        val childCount = runCatching {
                            child.listFiles()?.count { includeHidden || !it.name.startsWith(".") } ?: 0
                        }.getOrDefault(0)
                        matches += DirectoryEntry(
                            id = "dir:$childAbs",
                            name = name,
                            path = childAbs,
                            isDirectory = true,
                            sizeBytes = 0L,
                            lastModifiedSeconds = child.lastModified() / 1000L,
                            childCount = childCount,
                            contentItem = null,
                            relativeSubPath = if (relParent.isEmpty()) "./" else "./$relParent"
                        )
                    }
                    queue.addLast(child)
                } else if (child.isFile && nameMatches) {
                    val ext = child.extension.lowercase()
                    val group = fileGroupFor(childAbs, ext)
                    val mime = mimeTypeForExtension(ext)
                    val item = ShikContentItem(
                        id = "file:$childAbs",
                        name = name,
                        type = ShikContentType.FILE,
                        sizeBytes = child.length().coerceAtLeast(0L),
                        filePath = childAbs,
                        sourcePaths = listOf(childAbs),
                        mimeType = mime,
                        dateAddedSeconds = child.lastModified() / 1000L,
                        subtitle = child.parentFile?.name.orEmpty(),
                        fileGroup = group
                    )
                    matches += DirectoryEntry(
                        id = item.id,
                        name = name,
                        path = childAbs,
                        isDirectory = false,
                        sizeBytes = item.sizeBytes,
                        lastModifiedSeconds = child.lastModified() / 1000L,
                        childCount = 0,
                        contentItem = item,
                        relativeSubPath = if (relParent.isEmpty()) "./" else "./$relParent"
                    )
                }
            }
        }

        matches.sortedWith(
            compareBy<DirectoryEntry>(
                { !it.isDirectory },
                { !it.name.startsWith(trimmed, ignoreCase = true) },
                { it.name.lowercase() }
            )
        )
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
            val dataColumn = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
            while (cursor.moveToNext() && result.size < limit) {
                val id = cursor.getLong(idColumn)
                result += ShikContentItem(
                    id = "${type.name.lowercase()}:$id",
                    name = cursor.getString(nameColumn).orEmpty(),
                    type = type,
                    sizeBytes = cursor.getLong(sizeColumn).coerceAtLeast(0L),
                    uri = ContentUris.withAppendedId(collection, id),
                    filePath = if (dataColumn >= 0) cursor.getString(dataColumn) else null,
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
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA
        )
        context.contentResolver.query(
            collection,
            projection,
            "${MediaStore.Audio.Media.SIZE} > 0",
            null,
            "${MediaStore.Audio.Media.DATE_ADDED} DESC"
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val mimeColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
            val artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumIdColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val dataColumn = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
            while (cursor.moveToNext() && result.size < limit) {
                val id = cursor.getLong(idColumn)
                val artistRaw = cursor.getString(artistColumn).orEmpty()
                val cleanArtist = if (artistRaw == "<unknown>") "" else artistRaw
                result += ShikContentItem(
                    id = "music:$id",
                    name = cursor.getString(nameColumn).orEmpty(),
                    type = ShikContentType.MUSIC,
                    sizeBytes = cursor.getLong(sizeColumn).coerceAtLeast(0L),
                    uri = ContentUris.withAppendedId(collection, id),
                    filePath = if (dataColumn >= 0) cursor.getString(dataColumn) else null,
                    mimeType = cursor.getString(mimeColumn) ?: "audio/mpeg",
                    dateAddedSeconds = cursor.getLong(dateColumn),
                    durationMillis = cursor.getLong(durationColumn),
                    subtitle = cleanArtist,
                    fileGroup = ShikFileGroup.MUSIC,
                    albumId = cursor.getLong(albumIdColumn).takeIf { it > 0L },
                    artist = cleanArtist
                )
            }
        }
        return result
    }

    private fun queryDownloads(limit: Int): List<ShikContentItem> {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val result = ArrayList<ShikContentItem>()
        val projection = arrayOf(
            MediaStore.Downloads._ID,
            MediaStore.Downloads.DISPLAY_NAME,
            MediaStore.Downloads.SIZE,
            MediaStore.Downloads.DATE_ADDED,
            MediaStore.Downloads.MIME_TYPE,
            MediaStore.Downloads.DATA
        )
        runCatching {
            context.contentResolver.query(
                collection,
                projection,
                null,
                null,
                "${MediaStore.Downloads.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
                val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Downloads.SIZE)
                val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DATE_ADDED)
                val mimeColumn = cursor.getColumnIndexOrThrow(MediaStore.Downloads.MIME_TYPE)
                val dataColumn = cursor.getColumnIndex(MediaStore.Downloads.DATA)
                while (cursor.moveToNext() && result.size < limit) {
                    val id = cursor.getLong(idColumn)
                    val name = cursor.getString(nameColumn).orEmpty()
                    val path = if (dataColumn >= 0) cursor.getString(dataColumn) else null
                    result += ShikContentItem(
                        id = "download:$id",
                        name = name,
                        type = ShikContentType.FILE,
                        sizeBytes = cursor.getLong(sizeColumn).coerceAtLeast(0L),
                        uri = ContentUris.withAppendedId(collection, id),
                        filePath = path,
                        mimeType = cursor.getString(mimeColumn) ?: mimeTypeForExtension(name.substringAfterLast('.', "").lowercase()),
                        dateAddedSeconds = cursor.getLong(dateColumn),
                        subtitle = "Downloads",
                        fileGroup = ShikFileGroup.DOWNLOAD
                    )
                }
            }
        }
        return result
    }

    private fun scanSharedStorage(limit: Int, musicOnly: Boolean): List<ShikContentItem> {
        val root = Environment.getExternalStorageDirectory()
        if (!root.isDirectory || !root.canRead()) return emptyList()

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
                if (musicOnly) {
                    if (extension !in MUSIC_EXTENSIONS) continue
                    items += ShikContentItem(
                        id = "music_file:$path",
                        name = child.name,
                        type = ShikContentType.MUSIC,
                        sizeBytes = child.length().coerceAtLeast(0L),
                        filePath = path,
                        sourcePaths = listOf(path),
                        mimeType = mimeTypeForExtension(extension),
                        dateAddedSeconds = child.lastModified() / 1000L,
                        subtitle = child.parentFile?.name.orEmpty(),
                        fileGroup = ShikFileGroup.MUSIC
                    )
                } else {
                    val group = fileGroupFor(path, extension)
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
        }
        return items
    }

    private fun fileGroupFor(path: String, extension: String): ShikFileGroup {
        val inDownloads = path.contains("/Download/", ignoreCase = true) ||
            path.contains("/Downloads/", ignoreCase = true)
        return when {
            inDownloads -> ShikFileGroup.DOWNLOAD
            extension in ARCHIVE_EXTENSIONS -> ShikFileGroup.ARCHIVE
            extension in MUSIC_EXTENSIONS -> ShikFileGroup.MUSIC
            else -> ShikFileGroup.DOCUMENT
        }
    }

    private fun mimeTypeForExtension(extension: String): String = when (extension) {
        "pdf" -> "application/pdf"
        "doc" -> "application/msword"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xls" -> "application/vnd.ms-excel"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "ppt" -> "application/vnd.ms-powerpoint"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "txt", "log", "md", "csv", "json", "xml", "yml", "yaml", "kt", "java", "py", "js", "html", "css", "ini", "conf" -> "text/plain"
        "vcf" -> "text/vcard"
        "zip" -> "application/zip"
        "rar" -> "application/vnd.rar"
        "7z" -> "application/x-7z-compressed"
        "tar" -> "application/x-tar"
        "gz" -> "application/gzip"
        "apk" -> "application/vnd.android.package-archive"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "mp4", "m4v" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "3gp" -> "video/3gpp"
        "mov" -> "video/quicktime"
        "avi" -> "video/x-msvideo"
        "flv" -> "video/x-flv"
        "ts" -> "video/mp2t"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "wav" -> "audio/wav"
        "flac" -> "audio/flac"
        "ogg", "opus" -> "audio/ogg"
        "aac" -> "audio/aac"
        "amr" -> "audio/amr"
        "mid" -> "audio/midi"
        "wma" -> "audio/x-ms-wma"
        else -> "application/octet-stream"
    }

    private companion object {
        val ARCHIVE_EXTENSIONS = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz")
        val MUSIC_EXTENSIONS = setOf("mp3", "m4a", "wav", "flac", "ogg", "aac", "wma", "opus", "amr", "mid", "aiff")
    }
}
