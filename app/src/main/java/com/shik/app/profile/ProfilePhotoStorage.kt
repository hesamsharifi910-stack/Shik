package com.shik.app.profile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Size
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Stores picked personal profile photos inside app-private storage so they survive
 * app restarts and reboots without depending on transient Photo Picker URI grants.
 */
object ProfilePhotoStorage {
    private const val PROFILE_DIR = "profile_photos"
    private const val MAX_STORED_DIMENSION = 720
    private const val MAX_PEER_AVATAR_DIMENSION = 192
    private const val MAX_PEER_AVATAR_BYTES = 48 * 1024

    suspend fun persistPickedPhoto(context: Context, sourceUri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.filesDir, PROFILE_DIR).apply { mkdirs() }
            val bitmap = decodeScaledBitmap(context, sourceUri, MAX_STORED_DIMENSION)
                ?: return@withContext null
            try {
                // Remove older saved avatar files so storage stays bounded and Coil reloads cleanly.
                dir.listFiles()?.forEach { oldFile ->
                    if (oldFile.name.startsWith("avatar_")) oldFile.delete()
                }
                val dest = File(dir, "avatar_${System.currentTimeMillis()}.jpg")
                FileOutputStream(dest).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
                    out.fd.sync()
                }
                Uri.fromFile(dest).toString()
            } finally {
                bitmap.recycle()
            }
        }.getOrNull()
    }

    suspend fun deleteSavedPhoto(context: Context, currentUri: String?) = withContext(Dispatchers.IO) {
        runCatching {
            if (!currentUri.isNullOrBlank()) {
                val parsed = Uri.parse(currentUri)
                if (parsed.scheme == "file") {
                    parsed.path?.let { File(it) }?.takeIf { it.exists() }?.delete()
                }
            }
            File(context.filesDir, PROFILE_DIR).listFiles()?.forEach { it.delete() }
        }
    }

    fun encodePeerThumbnail(context: Context, photoUri: String?): ByteArray? {
        if (photoUri.isNullOrBlank()) return null
        return runCatching {
            val uri = Uri.parse(photoUri)
            val bitmap = decodeScaledBitmap(context, uri, MAX_PEER_AVATAR_DIMENSION) ?: return null
            try {
                for (quality in intArrayOf(82, 68, 52, 36)) {
                    val out = ByteArrayOutputStream()
                    bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
                    val bytes = out.toByteArray()
                    if (bytes.size <= MAX_PEER_AVATAR_BYTES) return bytes
                }
                null
            } finally {
                bitmap.recycle()
            }
        }.getOrNull()
    }

    private fun decodeScaledBitmap(context: Context, uri: Uri, maxDimension: Int): Bitmap? {
        val source = if (uri.scheme == "file") {
            val path = uri.path ?: return null
            val file = File(path)
            if (!file.isFile) return null
            ImageDecoder.createSource(file)
        } else {
            ImageDecoder.createSource(context.contentResolver, uri)
        }
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val srcSize: Size = info.size
            val largest = max(srcSize.width, srcSize.height)
            if (largest > maxDimension && largest > 0) {
                val scale = maxDimension.toFloat() / largest.toFloat()
                decoder.setTargetSize(
                    (srcSize.width * scale).roundToInt().coerceAtLeast(1),
                    (srcSize.height * scale).roundToInt().coerceAtLeast(1)
                )
            }
        }
    }
}
