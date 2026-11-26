package com.shik.app.transfer

import android.net.Uri

/** User-visible status for sender and receiver screens. */
enum class TransferStatus {
    IDLE, PREPARING, WAITING, CONNECTING, AUTHENTICATING, TRANSFERRING,
    PROCESSING, COMPLETED, FAILED, CANCELLED
}

enum class TransferRole { SENDER, RECEIVER }

data class ReceivedFile(
    val displayName: String,
    val mimeType: String,
    val contentUri: Uri,
    val wireType: String,
    val sizeBytes: Long = 0L,
    val contactImportMessage: String? = null
)

data class TransferProgress(
    val role: TransferRole? = null,
    val status: TransferStatus = TransferStatus.IDLE,
    val peerName: String = "",
    val currentFileName: String = "",
    val completedFiles: Int = 0,
    val totalFiles: Int = 0,
    val completedFileNames: List<String> = emptyList(),
    val transferredBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSecond: Long = 0L,
    val etaSeconds: Long? = null,
    val message: String = "",
    val receivedFiles: List<ReceivedFile> = emptyList(),
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    val percent: Int
        get() = if (totalBytes <= 0L) {
            if (status == TransferStatus.COMPLETED) 100 else 0
        } else ((transferredBytes.coerceAtMost(totalBytes) * 100.0) / totalBytes).toInt().coerceIn(0, 100)
}

data class WireTransferItem(
    val name: String,
    val mimeType: String,
    val wireType: String,
    val sizeBytes: Long
)
