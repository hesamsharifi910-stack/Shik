package com.shik.app.transfer

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.ContactsContract
import android.provider.MediaStore
import android.media.MediaScannerConnection
import android.provider.Settings
import android.widget.Toast
import org.json.JSONObject
import androidx.core.content.ContextCompat
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/** Receives files into Downloads/Shik and imports only explicitly transferred VCF contacts. */
object ReceivedDataProcessor {
    data class PendingDownload internal constructor(
        private val context: Context,
        val uri: Uri,
        private val displayName: String
    ) {
        fun outputStream() = context.contentResolver.openOutputStream(uri, "w")
            ?: throw IllegalStateException("Could not create Downloads/Shik/$displayName")

        fun publish(wireType: String, sizeBytes: Long): ReceivedFile {
            val values = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            val updated = context.contentResolver.update(uri, values, null, null)
            check(updated > 0) { "Android could not publish the completed download." }
            val publicDownload = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "Shik/$displayName"
            )
            MediaScannerConnection.scanFile(context, arrayOf(publicDownload.absolutePath), arrayOf(mimeTypeFor(displayName)), null)
            return ReceivedFile(displayName, mimeTypeFor(displayName), uri, wireType, sizeBytes.coerceAtLeast(0L))
        }

        fun abort() {
            runCatching { context.contentResolver.delete(uri, null, null) }
        }

        private fun mimeTypeFor(name: String): String = when {
            name.endsWith(".vcf", true) -> "text/vcard"
            name.endsWith(".apk", true) -> "application/vnd.android.package-archive"
            name.endsWith(".zip", true) -> "application/zip"
            name.endsWith(".json", true) -> "application/json"
            name.endsWith(".pdf", true) -> "application/pdf"
            name.endsWith(".jpg", true) || name.endsWith(".jpeg", true) -> "image/jpeg"
            name.endsWith(".png", true) -> "image/png"
            name.endsWith(".webp", true) -> "image/webp"
            name.endsWith(".gif", true) -> "image/gif"
            name.endsWith(".mp4", true) -> "video/mp4"
            name.endsWith(".mkv", true) -> "video/x-matroska"
            name.endsWith(".webm", true) -> "video/webm"
            name.endsWith(".mp3", true) -> "audio/mpeg"
            name.endsWith(".m4a", true) -> "audio/mp4"
            name.endsWith(".wav", true) -> "audio/wav"
            name.endsWith(".flac", true) -> "audio/flac"
            name.endsWith(".ogg", true) -> "audio/ogg"
            name.endsWith(".txt", true) -> "text/plain"
            else -> context.contentResolver.getType(uri) ?: "application/octet-stream"
        }
    }

    fun openExternalFile(context: Context, file: ReceivedFile): Result<Unit> = runCatching {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(file.contentUri, file.mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, file.displayName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun createPendingDownload(context: Context, displayName: String, mimeType: String): PendingDownload {
        require(displayName.isNotBlank() && displayName.length <= 120)
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, displayName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType.ifBlank { "application/octet-stream" })
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Shik")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Android could not create the Downloads/Shik destination.")
        return PendingDownload(context.applicationContext, uri, displayName)
    }

    fun importContactsIfPermitted(context: Context, file: ReceivedFile): ReceivedFile {
        if (file.wireType != "CONTACT_VCF" && file.wireType != "CONTACT_JSON") return file
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CONTACTS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!granted) {
            return file.copy(contactImportMessage = "Contact file saved to Downloads/Shik. Allow Contacts write access to import it.")
        }
        return runCatching {
            val contacts = context.contentResolver.openInputStream(file.contentUri).use { input ->
                requireNotNull(input) { "Could not open the received contact file." }
                if (file.wireType == "CONTACT_JSON" || file.displayName.endsWith(".json", true)) parseContactJson(input)
                else parseVCard(input)
            }
            val imported = importContacts(context, contacts)
            file.copy(contactImportMessage = "$imported contact(s) imported.")
        }.getOrElse { error ->
            file.copy(contactImportMessage = "Contact file saved, but automatic import failed: ${error.localizedMessage ?: "unknown error"}")
        }
    }

    /** Opens the system unknown-apps settings when needed, then creates a user-confirmed install session. */
    fun installApkOrBundle(context: Context, file: ReceivedFile): Result<Unit> = runCatching {
        require(file.wireType == "APK" || file.wireType == "APK_BUNDLE") { "This received item is not an APK." }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(settingsIntent)
            throw InstallPermissionRequiredException()
        }

        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                if (file.wireType == "APK_BUNDLE" || file.displayName.endsWith(".apks.zip", true)) {
                    context.contentResolver.openInputStream(file.contentUri).use { raw ->
                        requireNotNull(raw) { "Could not open APK bundle." }
                        ZipInputStream(BufferedInputStream(raw)).use { zip ->
                            var apkCount = 0
                            var expandedBytes = 0L
                            val entryNames = HashSet<String>()
                            while (true) {
                                val entry = zip.nextEntry ?: break
                                if (!entry.isDirectory) {
                                    require(entry.name.endsWith(".apk", true)) { "APK bundle contains an unexpected non-APK entry." }
                                    require(apkCount < MAX_APK_SPLITS) { "APK bundle contains too many split packages." }
                                    require(entry.size < 0L || entry.size <= MAX_EXPANDED_APK_BYTES) { "An APK split exceeds the installation limit." }
                                    val entryName = File(entry.name).name
                                    require(entryName.matches(Regex("[A-Za-z0-9_.-]{1,120}\\.apk", RegexOption.IGNORE_CASE))) {
                                        "Invalid APK entry name in bundle."
                                    }
                                    require(entryNames.add(entryName)) { "APK bundle contains duplicate split names." }
                                    session.openWrite(entryName, 0L, entry.size).use { output ->
                                        val buffer = ByteArray(SocketTransferEngine.BUFFER_SIZE)
                                        while (true) {
                                            val count = zip.read(buffer)
                                            if (count < 0) break
                                            expandedBytes += count
                                            require(expandedBytes <= MAX_EXPANDED_APK_BYTES) { "Expanded APK bundle exceeds the installation limit." }
                                            output.write(buffer, 0, count)
                                        }
                                        buffer.fill(0)
                                        session.fsync(output)
                                    }
                                    apkCount++
                                }
                                zip.closeEntry()
                            }
                            require(apkCount > 0) { "No APK files were found in the bundle." }
                        }
                    }
                } else {
                    context.contentResolver.openInputStream(file.contentUri).use { input ->
                        requireNotNull(input) { "Could not open the received APK." }
                        require(file.sizeBytes in 1..MAX_EXPANDED_APK_BYTES) { "APK file size is invalid or exceeds the installation limit." }
                        session.openWrite("base.apk", 0L, file.sizeBytes).use { output ->
                            val copied = copyLimited(input, output, MAX_EXPANDED_APK_BYTES)
                            require(copied == file.sizeBytes) { "Received APK length does not match the verified transfer size." }
                            session.fsync(output)
                        }
                    }
                }
                val callbackIntent = Intent(context, PackageInstallStatusReceiver::class.java)
                    .setAction(PackageInstallStatusReceiver.ACTION_INSTALL_STATUS)
                    .putExtra(PackageInstaller.EXTRA_SESSION_ID, sessionId)
                val pendingIntent = android.app.PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    callbackIntent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_MUTABLE
                )
                session.commit(pendingIntent.intentSender)
            }
        } catch (error: Throwable) {
            runCatching { installer.abandonSession(sessionId) }
            throw error
        }
    }

    private data class ParsedContact(val name: String, val phones: List<String>, val emails: List<String>)

    private fun parseContactJson(input: InputStream): List<ParsedContact> {
        val bytes = readLimited(input, MAX_VCARD_CHARS.toLong())
        val json = try {
            JSONObject(String(bytes, Charsets.UTF_8))
        } finally {
            bytes.fill(0)
        }
        require(json.optString("format") == "shik-contacts-v1") { "Unsupported Shik contacts JSON format." }
        val array = json.getJSONArray("contacts")
        require(array.length() <= MAX_CONTACTS_IMPORT) { "Too many contacts in the JSON file." }
        return (0 until array.length()).mapNotNull { index ->
            val item = array.getJSONObject(index)
            val name = item.optString("displayName").trim()
            if (name.isBlank()) null else {
                val phonesJson = item.optJSONArray("phoneNumbers")
                val emailsJson = item.optJSONArray("emailAddresses")
                val phones = (0 until (phonesJson?.length() ?: 0)).mapNotNull { phonesJson?.optString(it)?.trim()?.takeIf(String::isNotBlank) }
                val emails = (0 until (emailsJson?.length() ?: 0)).mapNotNull { emailsJson?.optString(it)?.trim()?.takeIf(String::isNotBlank) }
                ParsedContact(name, phones.distinct(), emails.distinct())
            }
        }
    }

    private fun readLimited(input: InputStream, maxBytes: Long): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(SocketTransferEngine.BUFFER_SIZE)
        var total = 0L
        try {
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                require(total <= maxBytes) { "Contact export exceeds the import size limit." }
                output.write(buffer, 0, count)
            }
            return output.toByteArray()
        } finally {
            buffer.fill(0)
        }
    }

    private fun copyLimited(input: InputStream, output: java.io.OutputStream, maxBytes: Long): Long {
        val buffer = ByteArray(SocketTransferEngine.BUFFER_SIZE)
        var total = 0L
        try {
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                require(total <= maxBytes) { "APK exceeds the installation size limit." }
                output.write(buffer, 0, count)
            }
            return total
        } finally {
            buffer.fill(0)
        }
    }

    private fun parseVCard(input: InputStream): List<ParsedContact> {
        val bytes = readLimited(input, MAX_VCARD_CHARS.toLong())
        val text = try {
            String(bytes, Charsets.UTF_8)
        } finally {
            bytes.fill(0)
        }
        val result = ArrayList<ParsedContact>()
        var name = ""
        var phones = ArrayList<String>()
        var emails = ArrayList<String>()
        var inside = false
        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trimEnd()
            when {
                line.equals("BEGIN:VCARD", true) -> {
                    inside = true
                    name = ""
                    phones = ArrayList()
                    emails = ArrayList()
                }
                line.equals("END:VCARD", true) && inside -> {
                    if (name.isNotBlank() && result.size < MAX_CONTACTS_IMPORT) {
                        result += ParsedContact(name, phones.distinct(), emails.distinct())
                    }
                    inside = false
                }
                inside && line.startsWith("FN:", true) -> name = unescapeVCard(line.substringAfter(':'))
                inside && line.startsWith("TEL", true) -> line.substringAfter(':', "").takeIf(String::isNotBlank)?.let { phones += unescapeVCard(it) }
                inside && line.startsWith("EMAIL", true) -> line.substringAfter(':', "").takeIf(String::isNotBlank)?.let { emails += unescapeVCard(it) }
            }
        }
        return result
    }

    private fun unescapeVCard(value: String): String = value
        .replace("\\n", "\n", true)
        .replace("\\,", ",")
        .replace("\\;", ";")
        .replace("\\\\", "\\")
        .trim()

    private fun importContacts(context: Context, contacts: List<ParsedContact>): Int {
        if (contacts.isEmpty()) return 0
        var imported = 0
        contacts.chunked(CONTACT_BATCH_SIZE).forEach { batch ->
            val operations = ArrayList<android.content.ContentProviderOperation>()
            batch.forEach { contact ->
                val rawIndex = operations.size
                operations += android.content.ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                    .build()
                operations += android.content.ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawIndex)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, contact.name)
                    .build()
                contact.phones.forEach { phone ->
                    operations += android.content.ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawIndex)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, phone)
                        .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
                        .build()
                }
                contact.emails.forEach { email ->
                    operations += android.content.ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawIndex)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, email)
                        .withValue(ContactsContract.CommonDataKinds.Email.TYPE, ContactsContract.CommonDataKinds.Email.TYPE_HOME)
                        .build()
                }
            }
            context.contentResolver.applyBatch(ContactsContract.AUTHORITY, operations)
            imported += batch.size
        }
        return imported
    }

    class InstallPermissionRequiredException : IllegalStateException("Allow Shik to install apps from this source, then tap Install again.")

    private const val MAX_CONTACTS_IMPORT = 2_000
    private const val MAX_VCARD_CHARS = 5_000_000
    private const val CONTACT_BATCH_SIZE = 20
    private const val MAX_APK_SPLITS = 32
    private const val MAX_EXPANDED_APK_BYTES = 8L * 1024L * 1024L * 1024L
}
