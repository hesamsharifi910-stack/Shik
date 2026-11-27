package com.shik.app.transfer

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Process-local state shared by the foreground transfer service and Compose screens. */
object TransferProgressStore {
    private val mutableState = MutableStateFlow(TransferProgress())
    val state: StateFlow<TransferProgress> = mutableState.asStateFlow()

    fun begin(
        role: TransferRole,
        peerName: String,
        status: TransferStatus,
        message: String = "",
        peerProfile: PeerProfileInfo? = null
    ) {
        mutableState.value = TransferProgress(
            role = role,
            status = status,
            peerName = peerName,
            peerProfile = peerProfile ?: PeerProfileInfo(name = peerName.ifBlank { "Shik" }),
            message = message
        )
    }

    fun update(transform: (TransferProgress) -> TransferProgress) {
        mutableState.value = transform(mutableState.value).copy(updatedAtMillis = System.currentTimeMillis())
    }

    fun waiting(
        peerName: String,
        listeningPort: Int = 0,
        listeningNonce: String = "",
        message: String = "Waiting for a Shik peer…"
    ) {
        mutableState.value = TransferProgress(
            role = TransferRole.RECEIVER,
            status = TransferStatus.WAITING,
            peerName = peerName,
            message = message,
            listeningPort = listeningPort,
            listeningNonce = listeningNonce
        )
    }

    fun setPeerProfile(profile: PeerProfileInfo) {
        update {
            it.copy(
                peerName = profile.name,
                peerProfile = profile
            )
        }
    }

    fun setItems(items: List<TransferItemProgress>) {
        update { current ->
            val activeTotalBytes = items
                .filter { it.status != TransferItemStatus.CANCELLED && it.status != TransferItemStatus.FAILED }
                .sumOf { it.totalBytes.coerceAtLeast(0L) }
            val activeCount = items.count { it.status != TransferItemStatus.CANCELLED }
            current.copy(
                items = items,
                totalFiles = activeCount,
                totalBytes = activeTotalBytes
            )
        }
    }

    fun appendItems(newItems: List<TransferItemProgress>) {
        if (newItems.isEmpty()) return
        update { current ->
            val combined = current.items + newItems
            val addedBytes = newItems.sumOf { it.totalBytes.coerceAtLeast(0L) }
            current.copy(
                items = combined,
                totalFiles = current.totalFiles + newItems.size,
                totalBytes = current.totalBytes + addedBytes
            )
        }
    }

    fun upsertIncomingItem(item: TransferItemProgress) {
        update { current ->
            val exists = current.items.any { it.id == item.id }
            val nextItems = if (exists) {
                current.items.map { if (it.id == item.id) item else it }
            } else {
                current.items + item
            }
            val addedBytes = if (exists) 0L else item.totalBytes.coerceAtLeast(0L)
            current.copy(
                items = nextItems,
                totalFiles = nextItems.count { it.status != TransferItemStatus.CANCELLED },
                totalBytes = current.totalBytes + addedBytes,
                currentFileName = item.name,
                status = TransferStatus.TRANSFERRING
            )
        }
    }

    fun markItemTransferring(itemId: String, itemName: String) {
        update { current ->
            val nextItems = current.items.map {
                if (it.id == itemId) it.copy(status = TransferItemStatus.TRANSFERRING) else it
            }
            current.copy(
                items = nextItems,
                status = TransferStatus.TRANSFERRING,
                currentFileName = itemName
            )
        }
    }

    fun updateItemProgress(
        itemId: String,
        itemTransferredBytes: Long,
        overallTransferredBytes: Long,
        speedBytesPerSecond: Long,
        etaSeconds: Long?
    ) {
        update { current ->
            val nextItems = current.items.map { item ->
                if (item.id == itemId) {
                    item.copy(transferredBytes = itemTransferredBytes.coerceAtMost(item.totalBytes))
                } else item
            }
            current.copy(
                items = nextItems,
                transferredBytes = overallTransferredBytes,
                speedBytesPerSecond = speedBytesPerSecond,
                etaSeconds = etaSeconds
            )
        }
    }

    fun markItemCompleted(itemId: String, receivedFile: ReceivedFile? = null) {
        update { current ->
            var completedName: String? = null
            val nextItems = current.items.map { item ->
                if (item.id == itemId) {
                    completedName = item.name
                    item.copy(
                        transferredBytes = item.totalBytes,
                        status = TransferItemStatus.COMPLETED,
                        receivedFile = receivedFile ?: item.receivedFile
                    )
                } else item
            }
            val completedCount = nextItems.count { it.status == TransferItemStatus.COMPLETED }
            val nextNames = if (completedName != null && completedName !in current.completedFileNames) {
                current.completedFileNames + completedName!!
            } else current.completedFileNames
            val nextReceived = if (receivedFile != null && current.receivedFiles.none { it.contentUri == receivedFile.contentUri }) {
                current.receivedFiles + receivedFile
            } else current.receivedFiles
            val activeTransferred = nextItems
                .filter { it.status != TransferItemStatus.CANCELLED && it.status != TransferItemStatus.FAILED }
                .sumOf { it.transferredBytes.coerceAtLeast(0L) }
            current.copy(
                items = nextItems,
                completedFiles = completedCount,
                completedFileNames = nextNames,
                receivedFiles = nextReceived,
                transferredBytes = maxOf(current.transferredBytes, activeTransferred).coerceAtMost(current.totalBytes)
            )
        }
    }

    fun markItemCancelled(itemId: String) {
        update { current ->
            var deductedTotal = 0L
            var deductedTransferred = 0L
            val nextItems = current.items.map { item ->
                if (item.id == itemId && item.status != TransferItemStatus.COMPLETED && item.status != TransferItemStatus.CANCELLED) {
                    deductedTotal = item.totalBytes.coerceAtLeast(0L)
                    deductedTransferred = item.transferredBytes.coerceAtLeast(0L)
                    item.copy(status = TransferItemStatus.CANCELLED)
                } else item
            }
            val activeTotal = nextItems.count { it.status != TransferItemStatus.CANCELLED }
            current.copy(
                items = nextItems,
                totalFiles = activeTotal,
                totalBytes = (current.totalBytes - deductedTotal).coerceAtLeast(0L),
                transferredBytes = (current.transferredBytes - deductedTransferred).coerceAtLeast(0L)
            )
        }
    }

    fun fail(message: String, role: TransferRole? = mutableState.value.role) {
        update { current ->
            val nextItems = current.items.map { item ->
                if (item.status == TransferItemStatus.TRANSFERRING) item.copy(status = TransferItemStatus.FAILED) else item
            }
            current.copy(
                role = role,
                status = TransferStatus.FAILED,
                items = nextItems,
                message = message,
                speedBytesPerSecond = 0L,
                etaSeconds = null
            )
        }
    }

    fun cancel(message: String = "Transfer cancelled.") {
        update { current ->
            val nextItems = current.items.map { item ->
                if (item.status == TransferItemStatus.QUEUED || item.status == TransferItemStatus.TRANSFERRING) {
                    item.copy(status = TransferItemStatus.CANCELLED)
                } else item
            }
            current.copy(
                status = TransferStatus.CANCELLED,
                items = nextItems,
                message = message,
                speedBytesPerSecond = 0L,
                etaSeconds = null
            )
        }
    }

    fun complete(message: String, receivedFiles: List<ReceivedFile> = mutableState.value.receivedFiles) {
        update { current ->
            val nextItems = current.items.map { item ->
                if (item.status == TransferItemStatus.COMPLETED) {
                    val matched = receivedFiles.firstOrNull {
                        item.receivedFile?.contentUri == it.contentUri || it.displayName == item.name
                    }
                    if (matched != null) item.copy(receivedFile = matched) else item
                } else item
            }
            val completedCount = nextItems.count { it.status == TransferItemStatus.COMPLETED }
            current.copy(
                status = TransferStatus.COMPLETED,
                items = nextItems,
                transferredBytes = current.totalBytes,
                speedBytesPerSecond = 0L,
                etaSeconds = 0L,
                message = message,
                currentFileName = "",
                completedFiles = completedCount,
                receivedFiles = receivedFiles
            )
        }
    }

    fun updateReceivedFile(updatedFile: ReceivedFile) {
        update { current ->
            current.copy(
                receivedFiles = current.receivedFiles.map { existing ->
                    if (existing.contentUri == updatedFile.contentUri) updatedFile else existing
                },
                items = current.items.map { item ->
                    if (item.receivedFile?.contentUri == updatedFile.contentUri) {
                        item.copy(receivedFile = updatedFile)
                    } else item
                }
            )
        }
    }

    fun reset() {
        mutableState.value = TransferProgress()
    }
}
