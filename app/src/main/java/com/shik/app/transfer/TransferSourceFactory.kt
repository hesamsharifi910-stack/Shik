package com.shik.app.transfer

import android.content.Context
import android.net.Uri
import com.shik.app.content.ContactExportSerializer
import com.shik.app.content.ShikContentItem
import com.shik.app.content.ShikContentType
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID

/** Converts the in-memory picker selection into stable, reopenable streams for the TCP engine. */
data class PreparedTransferItem(
    val name: String,
    val mimeType: String,
    val wireType: String,
    val sizeBytes: Long,
    val openStream: () -> InputStream,
    val cleanup: () -> Unit = {},
    val sourceUri: Uri? = null,
    val sourcePath: String? = null
)

object TransferSourceFactory {
    private const val MAX_ITEMS = 500
    private const val MAX_ITEM_BYTES = 8L * 1024L * 1024L * 1024L

    fun prepare(context: Context, selectedItems: List<ShikContentItem>): List<PreparedTransferItem> {
        require(selectedItems.isNotEmpty()) { "No content was selected." }
        require(selectedItems.size <= MAX_ITEMS) { "Too many items selected. Maximum is $MAX_ITEMS." }

        val prepared = ArrayList<PreparedTransferItem>(selectedItems.size)
        val createdTempFiles = ArrayList<File>()
        try {
            val contacts = selectedItems.filter { it.type == ShikContentType.CONTACT }
            if (contacts.isNotEmpty()) {
                val records = contacts.mapNotNull { it.contact }
                require(records.size == contacts.size) { "One or more selected contacts could not be prepared." }
                val vcf = ContactExportSerializer.toVCard(records).toByteArray(Charsets.UTF_8)
                val file = File(context.cacheDir, "shik_contacts_${UUID.randomUUID()}.vcf")
                createdTempFiles += file
                file.writeBytes(vcf)
                vcf.fill(0)
                prepared += PreparedTransferItem(
                    name = "Shik_Contacts.vcf",
                    mimeType = "text/vcard",
                    wireType = "CONTACT_VCF",
                    sizeBytes = file.length(),
                    openStream = { FileInputStream(file) },
                    cleanup = { file.delete() }
                )
            }

            selectedItems.filterNot { it.type == ShikContentType.CONTACT }.forEach { item ->
                prepared += prepareOne(context, item, createdTempFiles)
            }
            require(prepared.isNotEmpty()) { "The selected items contain no transferable data." }
            require(prepared.all { it.sizeBytes in 0..MAX_ITEM_BYTES }) { "A selected item exceeds the 8 GB per-file transfer limit." }
            return prepared
        } catch (error: Throwable) {
            prepared.forEach { runCatching { it.cleanup() } }
            createdTempFiles.forEach { runCatching { it.delete() } }
            throw error
        }
    }

    private fun prepareOne(context: Context, item: ShikContentItem, createdTempFiles: MutableList<File>): PreparedTransferItem {
        if (item.type == ShikContentType.APP) {
            val basePath = item.filePath ?: item.sourcePaths.firstOrNull()
            require(!basePath.isNullOrBlank()) { "APK source is unavailable for ${item.name}." }
            val file = File(basePath)
            require(file.isFile && file.canRead()) { "The base APK file cannot be read for ${item.name}." }
            require(file.length() <= MAX_ITEM_BYTES) { "The selected app package exceeds the per-item transfer limit." }
            val apkName = if (item.name.endsWith(".apk", ignoreCase = true)) item.name else "${item.name}.apk"
            return PreparedTransferItem(
                name = safeFileName(apkName),
                mimeType = "application/vnd.android.package-archive",
                wireType = "APK",
                sizeBytes = file.length(),
                openStream = { FileInputStream(file) },
                sourcePath = basePath
            )
        }

        val sourceFile = item.filePath?.let(::File)?.takeIf { it.isFile && it.canRead() }
        if (sourceFile != null) {
            return PreparedTransferItem(
                name = safeFileName(item.name),
                mimeType = item.mimeType ?: "application/octet-stream",
                wireType = when (item.type) {
                    ShikContentType.PHOTO, ShikContentType.VIDEO, ShikContentType.MUSIC -> "MEDIA"
                    else -> "FILE"
                },
                sizeBytes = sourceFile.length(),
                openStream = { FileInputStream(sourceFile) },
                sourceUri = item.uri,
                sourcePath = sourceFile.absolutePath
            )
        }

        val uri = item.uri ?: throw IllegalArgumentException("No readable source exists for ${item.name}.")
        val descriptorSize = getUriSize(context, uri)
        val size = when {
            descriptorSize >= 0L -> descriptorSize
            item.sizeBytes > 0L -> item.sizeBytes
            else -> -1L
        }
        if (size >= 0L) {
            return PreparedTransferItem(
                name = safeFileName(item.name),
                mimeType = item.mimeType ?: "application/octet-stream",
                wireType = if (item.type in setOf(ShikContentType.PHOTO, ShikContentType.VIDEO, ShikContentType.MUSIC)) "MEDIA" else "FILE",
                sizeBytes = size,
                openStream = { context.contentResolver.openInputStream(uri) ?: throw IllegalStateException("Could not open $uri") },
                sourceUri = uri
            )
        }

        // Some document providers report unknown length. Spool such streams to a bounded cache file.
        val spool = File(context.cacheDir, "shik_spool_${UUID.randomUUID()}.bin")
        createdTempFiles += spool
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Could not open ${item.name}." }
            FileOutputStream(spool).use { output -> copyWithLimit(input, output, MAX_ITEM_BYTES) }
        }
        return PreparedTransferItem(
            name = safeFileName(item.name),
            mimeType = item.mimeType ?: "application/octet-stream",
            wireType = if (item.type in setOf(ShikContentType.PHOTO, ShikContentType.VIDEO, ShikContentType.MUSIC)) "MEDIA" else "FILE",
            sizeBytes = spool.length(),
            openStream = { FileInputStream(spool) },
            cleanup = { spool.delete() },
            sourceUri = uri
        )
    }

    private fun getUriSize(context: Context, uri: Uri): Long = runCatching {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
    }.getOrNull() ?: -1L

    private fun copyWithLimit(input: InputStream, output: FileOutputStream, maxBytes: Long) {
        val buffer = ByteArray(262_144)
        try {
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                require(total <= maxBytes) { "Selected content is larger than the allowed limit." }
                output.write(buffer, 0, count)
            }
            output.flush()
        } finally {
            buffer.fill(0)
        }
    }

    private fun safeFileName(value: String): String {
        val cleaned = value.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").trim().take(120)
        return cleaned.ifBlank { "Shik_File" }
    }
}
