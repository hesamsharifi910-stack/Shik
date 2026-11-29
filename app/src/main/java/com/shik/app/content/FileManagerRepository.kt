package com.shik.app.content

import android.content.Context
import android.net.Uri
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ZipArchiveEntryInfo(
    val name: String,
    val sizeBytes: Long,
    val isDirectory: Boolean
)

/** File operations for Shik's dedicated File Manager and built-in ZIP / Text editors. */
object FileManagerRepository {

    fun createDirectory(parentDir: File, folderName: String): Result<File> = runCatching {
        val cleanName = sanitizeName(folderName)
        require(parentDir.exists() && parentDir.isDirectory) { "Parent folder does not exist." }
        val target = File(parentDir, cleanName)
        require(!target.exists()) { "A file or folder named \"$cleanName\" already exists." }
        check(target.mkdirs()) { "Could not create folder \"$cleanName\"." }
        target
    }

    fun createFile(
        parentDir: File,
        fileNameInput: String,
        extensionInput: String = "txt"
    ): Result<File> = runCatching {
        require(parentDir.exists() && parentDir.isDirectory && parentDir.canWrite()) {
            "Parent folder is not writable."
        }
        val cleanBase = sanitizeName(fileNameInput)
        val cleanExt = sanitizeExtension(extensionInput)
        val finalName = when {
            cleanExt.isEmpty() -> cleanBase
            cleanBase.endsWith(".$cleanExt", ignoreCase = true) -> cleanBase
            else -> "$cleanBase.$cleanExt"
        }.take(180)
        val target = File(parentDir, finalName)
        require(!target.exists()) { "A file or folder named \"$finalName\" already exists." }

        if (cleanExt.equals("zip", ignoreCase = true) || finalName.endsWith(".zip", ignoreCase = true)) {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(target))).use { }
        } else {
            check(target.createNewFile()) { "Could not create file \"$finalName\"." }
        }
        target
    }

    fun deletePaths(targets: List<File>): Result<Int> = runCatching {
        var deletedCount = 0
        targets.forEach { target ->
            if (target.exists()) {
                check(target.deleteRecursively()) { "Could not delete ${target.name}." }
                deletedCount++
            }
        }
        deletedCount
    }

    fun copyOrMovePaths(
        sources: List<File>,
        destinationDir: File,
        isMove: Boolean
    ): Result<List<File>> = runCatching {
        require(destinationDir.exists() && destinationDir.isDirectory && destinationDir.canWrite()) {
            "Destination folder is not writable."
        }
        val destCanonical = destinationDir.canonicalPath
        val createdTargets = ArrayList<File>(sources.size)

        sources.forEach { source ->
            require(source.exists()) { "${source.name} no longer exists." }
            val srcCanonical = source.canonicalPath
            if (source.isDirectory && (destCanonical == srcCanonical || destCanonical.startsWith(srcCanonical + File.separator))) {
                throw IllegalArgumentException("Cannot ${if (isMove) "move" else "copy"} folder \"${source.name}\" into itself.")
            }
            if (isMove && source.parentFile?.canonicalPath == destCanonical) {
                createdTargets += source
                return@forEach
            }

            val target = resolveNonConflictingTarget(destinationDir, source.name)
            if (isMove && source.renameTo(target)) {
                createdTargets += target
            } else {
                copyRecursive(source, target)
                if (isMove) {
                    check(source.deleteRecursively()) { "Copied ${source.name}, but could not remove original." }
                }
                createdTargets += target
            }
        }
        createdTargets
    }

    fun zipPaths(
        sources: List<File>,
        destinationDir: File,
        archiveNameInput: String,
        extensionInput: String = "zip"
    ): Result<File> = runCatching {
        require(sources.isNotEmpty()) { "Select at least one file or folder to zip." }
        require(destinationDir.exists() && destinationDir.isDirectory && destinationDir.canWrite()) {
            "Destination folder is not writable."
        }
        val cleanExt = sanitizeExtension(extensionInput).ifBlank { "zip" }
        val rawStem = archiveNameInput
            .let { if (it.endsWith(".$cleanExt", ignoreCase = true)) it.dropLast(cleanExt.length + 1) else it }
            .ifBlank { "Shik_Archive" }
        val base = sanitizeName(rawStem)
        val finalZip = resolveNonConflictingTarget(destinationDir, "$base.$cleanExt")
        val tempZip = File(destinationDir, ".shik_zip_${System.nanoTime()}.tmp")

        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(tempZip))).use { zos ->
                val usedNames = HashSet<String>()
                sources.forEach { source ->
                    if (source.exists() && source.canonicalPath != finalZip.canonicalPath && source.canonicalPath != tempZip.canonicalPath) {
                        addToZip(zos, source, source.name, usedNames, finalZip.canonicalPath, tempZip.canonicalPath)
                    }
                }
            }
            if (!tempZip.renameTo(finalZip)) {
                tempZip.copyTo(finalZip, overwrite = true)
                tempZip.delete()
            }
            finalZip
        } catch (t: Throwable) {
            runCatching { tempZip.delete() }
            throw t
        }
    }

    fun listZipEntries(openStream: () -> InputStream): Result<List<ZipArchiveEntryInfo>> = runCatching {
        val entries = ArrayList<ZipArchiveEntryInfo>()
        openStream().use { raw ->
            ZipInputStream(BufferedInputStream(raw)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    entries += ZipArchiveEntryInfo(
                        name = entry.name,
                        sizeBytes = entry.size.coerceAtLeast(0L),
                        isDirectory = entry.isDirectory
                    )
                    zis.closeEntry()
                }
            }
        }
        entries
    }

    fun extractZip(
        openStream: () -> InputStream,
        destinationDir: File,
        selectedEntryNames: Set<String>? = null
    ): Result<Int> = runCatching {
        if (!destinationDir.exists()) check(destinationDir.mkdirs()) { "Could not create extraction folder." }
        require(destinationDir.isDirectory && destinationDir.canWrite()) { "Extraction folder is not writable." }

        val destRootCanonical = destinationDir.canonicalPath
        var extracted = 0
        openStream().use { raw ->
            ZipInputStream(BufferedInputStream(raw)).use { zis ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val include = selectedEntryNames == null || entry.name in selectedEntryNames
                    if (include) {
                        val outFile = File(destinationDir, entry.name)
                        val outCanonical = outFile.canonicalPath
                        require(outCanonical == destRootCanonical || outCanonical.startsWith(destRootCanonical + File.separator)) {
                            "Blocked unsafe archive entry path: ${entry.name}"
                        }
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { fos ->
                                while (true) {
                                    val count = zis.read(buffer)
                                    if (count < 0) break
                                    fos.write(buffer, 0, count)
                                }
                            }
                            extracted++
                        }
                    }
                    zis.closeEntry()
                }
            }
        }
        extracted
    }

    fun editZipArchive(
        context: Context,
        item: ShikContentItem,
        deleteEntryNames: Set<String>,
        addFiles: List<File>
    ): Result<Unit> = runCatching {
        val tempOut = File(context.cacheDir, "shik_edit_${System.nanoTime()}.zip")
        try {
            val openInput: () -> InputStream = {
                item.filePath?.let { FileInputStream(File(it)) }
                    ?: item.uri?.let { context.contentResolver.openInputStream(it) }
                    ?: throw IllegalStateException("Cannot read archive.")
            }

            ZipOutputStream(BufferedOutputStream(FileOutputStream(tempOut))).use { zos ->
                val writtenNames = HashSet<String>()
                val buffer = ByteArray(64 * 1024)
                openInput().use { raw ->
                    ZipInputStream(BufferedInputStream(raw)).use { zis ->
                        while (true) {
                            val entry = zis.nextEntry ?: break
                            val normalized = entry.name.trimStart('/')
                            if (normalized.isNotBlank() && entry.name !in deleteEntryNames && normalized !in deleteEntryNames) {
                                if (writtenNames.add(normalized)) {
                                    zos.putNextEntry(ZipEntry(normalized))
                                    if (!entry.isDirectory) {
                                        while (true) {
                                            val count = zis.read(buffer)
                                            if (count < 0) break
                                            zos.write(buffer, 0, count)
                                        }
                                    }
                                    zos.closeEntry()
                                }
                            }
                            zis.closeEntry()
                        }
                    }
                }
                addFiles.forEach { file ->
                    if (file.exists() && file.canRead()) {
                        addToZip(zos, file, file.name, writtenNames, tempOut.canonicalPath, item.filePath)
                    }
                }
            }

            writeTempFileBackToItem(context, item, tempOut)
        } finally {
            runCatching { tempOut.delete() }
        }
    }

    fun writeTextToItem(context: Context, item: ShikContentItem, content: String): Result<Unit> = runCatching {
        val bytes = content.toByteArray(Charsets.UTF_8)
        val path = item.filePath
        if (!path.isNullOrBlank()) {
            val target = File(path)
            val parent = target.parentFile ?: throw IllegalStateException("Invalid file parent.")
            val temp = File(parent, ".shik_txt_${System.nanoTime()}.tmp")
            try {
                FileOutputStream(temp).use { fos ->
                    fos.write(bytes)
                    fos.fd.sync()
                }
                if (!temp.renameTo(target)) {
                    FileOutputStream(target, false).use { fos ->
                        fos.write(bytes)
                        fos.fd.sync()
                    }
                    temp.delete()
                }
            } catch (t: Throwable) {
                runCatching { temp.delete() }
                throw t
            }
            return@runCatching
        }

        val uri: Uri = item.uri ?: throw IllegalStateException("No writable target for ${item.name}.")
        val stream = context.contentResolver.openOutputStream(uri, "wt")
            ?: context.contentResolver.openOutputStream(uri, "w")
            ?: throw IllegalStateException("This file location is read-only.")
        stream.use { it.write(bytes) }
    }

    fun writeTempFileBackToItem(context: Context, item: ShikContentItem, tempFile: File) {
        val path = item.filePath
        if (!path.isNullOrBlank()) {
            val target = File(path)
            val parent = target.parentFile ?: throw IllegalStateException("Invalid file parent.")
            val staging = File(parent, ".shik_stage_${System.nanoTime()}.tmp")
            try {
                tempFile.copyTo(staging, overwrite = true)
                if (!staging.renameTo(target)) {
                    tempFile.copyTo(target, overwrite = true)
                    staging.delete()
                }
            } finally {
                runCatching { staging.delete() }
            }
            return
        }
        val uri = item.uri ?: throw IllegalStateException("No writable destination for ${item.name}.")
        val out = context.contentResolver.openOutputStream(uri, "wt")
            ?: context.contentResolver.openOutputStream(uri, "w")
            ?: throw IllegalStateException("This file location is read-only.")
        out.use { output ->
            FileInputStream(tempFile).use { input ->
                input.copyTo(output)
            }
        }
    }

    private fun copyRecursive(source: File, target: File) {
        if (source.isDirectory) {
            check(target.exists() || target.mkdirs()) { "Could not create folder ${target.name}." }
            source.listFiles()?.forEach { child ->
                copyRecursive(child, File(target, child.name))
            }
        } else {
            target.parentFile?.mkdirs()
            FileInputStream(source).use { input ->
                FileOutputStream(target).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                    output.fd.sync()
                }
            }
        }
    }

    private fun addToZip(
        zos: ZipOutputStream,
        source: File,
        entryName: String,
        usedNames: MutableSet<String>,
        excludeCanonicalA: String?,
        excludeCanonicalB: String?
    ) {
        val canon = source.canonicalPath
        if (canon == excludeCanonicalA || canon == excludeCanonicalB) return
        if (source.isDirectory) {
            val dirEntryName = if (entryName.endsWith("/")) entryName else "$entryName/"
            val children = source.listFiles().orEmpty()
            if (children.isEmpty()) {
                if (usedNames.add(dirEntryName)) {
                    zos.putNextEntry(ZipEntry(dirEntryName))
                    zos.closeEntry()
                }
            } else {
                children.forEach { child ->
                    addToZip(zos, child, "$dirEntryName${child.name}", usedNames, excludeCanonicalA, excludeCanonicalB)
                }
            }
        } else if (source.isFile && source.canRead()) {
            var uniqueName = entryName
            if (!usedNames.add(uniqueName)) {
                val stem = entryName.substringBeforeLast('.', entryName)
                val ext = entryName.substringAfterLast('.', "")
                var idx = 1
                while (true) {
                    uniqueName = if (ext.isEmpty()) "${stem}_$idx" else "${stem}_$idx.$ext"
                    if (usedNames.add(uniqueName)) break
                    idx++
                }
            }
            zos.putNextEntry(ZipEntry(uniqueName))
            FileInputStream(source).use { input ->
                input.copyTo(zos, bufferSize = 64 * 1024)
            }
            zos.closeEntry()
        }
    }

    private fun resolveNonConflictingTarget(directory: File, desiredName: String): File {
        var candidate = File(directory, desiredName)
        if (!candidate.exists()) return candidate
        val isDotFile = desiredName.startsWith(".") && desiredName.indexOf('.', 1) < 0
        val dotIndex = if (isDotFile) -1 else desiredName.lastIndexOf('.')
        val stem = if (dotIndex > 0) desiredName.substring(0, dotIndex) else desiredName
        val ext = if (dotIndex > 0) desiredName.substring(dotIndex) else ""
        var counter = 1
        while (candidate.exists()) {
            candidate = File(directory, "$stem ($counter)$ext")
            counter++
        }
        return candidate
    }

    private fun sanitizeName(raw: String): String {
        val cleaned = raw.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").trim().take(120)
        require(cleaned.isNotBlank() && cleaned != "." && cleaned != "..") {
            "Enter a valid name."
        }
        return cleaned
    }

    private fun sanitizeExtension(raw: String): String =
        raw.trim()
            .trimStart('.')
            .replace(Regex("[\\\\/:*?\"<>|\\s\\u0000-\\u001F]"), "")
            .take(24)
}
