package com.shik.app.transfer

import android.net.Uri

/** User-visible status for sender and receiver screens. */
enum class TransferStatus {
    IDLE, PREPARING, WAITING, CONNECTING, AUTHENTICATING, CONNECTED, TRANSFERRING,
    PROCESSING, COMPLETED, FAILED, CANCELLED
}

enum class TransferRole { SENDER, RECEIVER }

enum class TransferDirection { OUTGOING, INCOMING }

enum class TransferItemStatus {
    QUEUED, TRANSFERRING, COMPLETED, CANCELLED, FAILED
}

data class PeerProfileInfo(
    val name: String,
    val presetAvatarId: String = "blue",
    val photoBytes: ByteArray? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PeerProfileInfo) return false
        return name == other.name &&
            presetAvatarId == other.presetAvatarId &&
            ((photoBytes == null && other.photoBytes == null) ||
                (photoBytes != null && other.photoBytes != null && photoBytes.contentEquals(other.photoBytes)))
    }

    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + presetAvatarId.hashCode()
        result = 31 * result + (photoBytes?.contentHashCode() ?: 0)
        return result
    }
}

data class ReceivedFile(
    val displayName: String,
    val mimeType: String,
    val contentUri: Uri,
    val wireType: String,
    val sizeBytes: Long = 0L,
    val contactImportMessage: String? = null
)

data class TransferItemProgress(
    val id: String,
    val name: String,
    val wireType: String,
    val totalBytes: Long,
    val transferredBytes: Long = 0L,
    val status: TransferItemStatus = TransferItemStatus.QUEUED,
    val direction: TransferDirection = TransferDirection.OUTGOING,
    val receivedFile: ReceivedFile? = null,
    val wireSeq: Int? = null,
    val localUri: Uri? = null,
    val localPath: String? = null
) {
    val percent: Int
        get() = if (totalBytes <= 0L) {
            if (status == TransferItemStatus.COMPLETED) 100 else 0
        } else ((transferredBytes.coerceAtMost(totalBytes) * 100.0) / totalBytes).toInt().coerceIn(0, 100)
}

data class TransferProgress(
    val role: TransferRole? = null,
    val status: TransferStatus = TransferStatus.IDLE,
    val peerName: String = "",
    val peerProfile: PeerProfileInfo? = null,
    val currentFileName: String = "",
    val completedFiles: Int = 0,
    val totalFiles: Int = 0,
    val completedFileNames: List<String> = emptyList(),
    val items: List<TransferItemProgress> = emptyList(),
    val transferredBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSecond: Long = 0L,
    val averageSpeedBytesPerSecond: Long = 0L,
    val peakSpeedBytesPerSecond: Long = 0L,
    val activeRouteLabel: String = "",
    val measuredLinkMbps: Int = 0,
    val etaSeconds: Long? = null,
    val message: String = "",
    val receivedFiles: List<ReceivedFile> = emptyList(),
    val listeningPort: Int = 0,
    val listeningNonce: String = "",
    val sessionConnectedAtMillis: Long = 0L,
    val peerDisconnected: Boolean = false,
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    val percent: Int
        get() = if (totalBytes <= 0L) {
            if (status == TransferStatus.COMPLETED) 100 else 0
        } else ((transferredBytes.coerceAtMost(totalBytes) * 100.0) / totalBytes).toInt().coerceIn(0, 100)

    val isSessionActive: Boolean
        get() = !peerDisconnected && status in setOf(
            TransferStatus.AUTHENTICATING,
            TransferStatus.CONNECTED,
            TransferStatus.TRANSFERRING,
            TransferStatus.PROCESSING
        )
}

data class WireTransferItem(
    val id: String,
    val name: String,
    val mimeType: String,
    val wireType: String,
    val sizeBytes: Long
)
