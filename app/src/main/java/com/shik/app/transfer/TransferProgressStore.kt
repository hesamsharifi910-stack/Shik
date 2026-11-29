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
        peerProfile: PeerProfileInfo? = null,
        activeRouteLabel: String = "",
        measuredLinkMbps: Int = 0
    ) {
        mutableState.value = TransferProgress(
            role = role,
            status = status,
            peerName = peerName,
            peerProfile = peerProfile ?: PeerProfileInfo(name = peerName.ifBlank { "Shik" }),
            activeRouteLabel = activeRouteLabel,
            measuredLinkMbps = measuredLinkMbps,
            message = message
        )
    }

    fun update(transform: (TransferProgress) -> TransferProgress) {
        synchronized(this) {
            mutableState.value = transform(mutableState.value).copy(updatedAtMillis = System.currentTimeMillis())
        }
    }

    fun waiting(
        peerName: String,
        listeningPort: Int = 0,
        listeningNonce: String = "",
        message: String = "Waiting for a Shik peer…",
        activeRouteLabel: String = "",
        measuredLinkMbps: Int = 0
    ) {
        synchronized(this) {
            mutableState.value = TransferProgress(
                role = TransferRole.RECEIVER,
                status = TransferStatus.WAITING,
                peerName = peerName,
                message = message,
                listeningPort = listeningPort,
                listeningNonce = listeningNonce,
                activeRouteLabel = activeRouteLabel,
                measuredLinkMbps = measuredLinkMbps
            )
        }
    }

    fun setPeerProfile(profile: PeerProfileInfo) {
        update {
            it.copy(
                peerName = profile.name,
                peerProfile = profile
            )
        }
    }

    fun connected(peerProfile: PeerProfileInfo, message: String = "") {
        update { current ->
            val hasActive = current.items.any {
                it.status == TransferItemStatus.QUEUED || it.status == TransferItemStatus.TRANSFERRING
            }
            current.copy(
                peerName = peerProfile.name,
                peerProfile = peerProfile,
                status = if (hasActive) TransferStatus.TRANSFERRING else TransferStatus.CONNECTED,
                peerDisconnected = false,
                sessionConnectedAtMillis = if (current.sessionConnectedAtMillis > 0L) current.sessionConnectedAtMillis else System.currentTimeMillis(),
                message = message.ifBlank { "Connected to ${peerProfile.name}" }
            )
        }
    }

    fun setItems(items: List<TransferItemProgress>) {
        update { current ->
            recomputeAggregates(current.copy(items = items))
        }
    }

    fun appendItems(newItems: List<TransferItemProgress>) {
        if (newItems.isEmpty()) return
        update { current ->
            val nextStatus = if (current.status == TransferStatus.CONNECTED || current.status == TransferStatus.COMPLETED) {
                TransferStatus.TRANSFERRING
            } else current.status
            recomputeAggregates(
                current.copy(
                    items = current.items + newItems,
                    status = nextStatus,
                    message = "Sending ${newItems.first().name}"
                )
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
            recomputeAggregates(
                current.copy(
                    items = nextItems,
                    currentFileName = item.name,
                    status = TransferStatus.TRANSFERRING,
                    message = "Receiving ${item.name}"
                )
            )
        }
    }

    fun markItemTransferring(itemId: String, itemName: String) {
        update { current ->
            val nextItems = current.items.map {
                if (it.id == itemId) it.copy(status = TransferItemStatus.TRANSFERRING) else it
            }
            recomputeAggregates(
                current.copy(
                    items = nextItems,
                    status = TransferStatus.TRANSFERRING,
                    currentFileName = itemName
                )
            )
        }
    }

    fun updateItemProgress(
        itemId: String,
        itemTransferredBytes: Long,
        overallTransferredBytes: Long? = null,
        speedBytesPerSecond: Long,
        averageSpeedBytesPerSecond: Long? = null,
        peakSpeedBytesPerSecond: Long? = null,
        etaSeconds: Long?,
        currentFileName: String? = null,
        status: TransferStatus? = null
    ) {
        update { current ->
            val nextItems = current.items.map { item ->
                if (item.id == itemId) {
                    item.copy(transferredBytes = itemTransferredBytes.coerceAtMost(item.totalBytes))
                } else item
            }
            val recomputed = recomputeAggregates(current.copy(items = nextItems))
            recomputed.copy(
                status = status ?: recomputed.status,
                currentFileName = currentFileName ?: recomputed.currentFileName,
                transferredBytes = overallTransferredBytes ?: recomputed.transferredBytes,
                speedBytesPerSecond = speedBytesPerSecond,
                averageSpeedBytesPerSecond = averageSpeedBytesPerSecond ?: recomputed.averageSpeedBytesPerSecond,
                peakSpeedBytesPerSecond = maxOf(
                    recomputed.peakSpeedBytesPerSecond,
                    peakSpeedBytesPerSecond ?: speedBytesPerSecond
                ),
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
            val nextNames = if (completedName != null && completedName !in current.completedFileNames) {
                current.completedFileNames + completedName!!
            } else current.completedFileNames
            val nextReceived = if (receivedFile != null && current.receivedFiles.none { it.contentUri == receivedFile.contentUri }) {
                current.receivedFiles + receivedFile
            } else current.receivedFiles
            recomputeAggregates(
                current.copy(
                    items = nextItems,
                    completedFileNames = nextNames,
                    receivedFiles = nextReceived
                )
            )
        }
    }

    fun markItemCancelled(itemId: String) {
        update { current ->
            val nextItems = current.items.map { item ->
                if (item.id == itemId && item.status != TransferItemStatus.COMPLETED && item.status != TransferItemStatus.CANCELLED) {
                    item.copy(status = TransferItemStatus.CANCELLED)
                } else item
            }
            recomputeAggregates(current.copy(items = nextItems))
        }
    }

    fun refreshIdleState(
        idleMessage: String? = null,
        averageSpeedBytesPerSecond: Long? = null,
        peakSpeedBytesPerSecond: Long? = null
    ) {
        update { current ->
            if (current.peerDisconnected ||
                current.status in setOf(TransferStatus.FAILED, TransferStatus.CANCELLED, TransferStatus.IDLE)
            ) {
                return@update current
            }
            val hasPending = current.items.any {
                it.status == TransferItemStatus.QUEUED || it.status == TransferItemStatus.TRANSFERRING
            }
            if (hasPending) {
                current
            } else {
                val recomputed = recomputeAggregates(current)
                recomputed.copy(
                    status = TransferStatus.CONNECTED,
                    currentFileName = "",
                    speedBytesPerSecond = 0L,
                    averageSpeedBytesPerSecond = averageSpeedBytesPerSecond ?: recomputed.averageSpeedBytesPerSecond,
                    peakSpeedBytesPerSecond = maxOf(
                        recomputed.peakSpeedBytesPerSecond,
                        peakSpeedBytesPerSecond ?: 0L
                    ),
                    etaSeconds = null,
                    message = idleMessage ?: "Connected to ${current.peerName.ifBlank { "Shik" }}"
                )
            }
        }
    }

    fun markPeerDisconnected(message: String = "Your friend has disconnected the connection!") {
        update { current ->
            val nextItems = current.items.map { item ->
                if (item.status == TransferItemStatus.QUEUED || item.status == TransferItemStatus.TRANSFERRING) {
                    item.copy(status = TransferItemStatus.CANCELLED)
                } else item
            }
            val recomputed = recomputeAggregates(current.copy(items = nextItems))
            recomputed.copy(
                status = TransferStatus.CANCELLED,
                peerDisconnected = true,
                currentFileName = "",
                message = message,
                speedBytesPerSecond = 0L,
                etaSeconds = null
            )
        }
    }

    fun fail(message: String, role: TransferRole? = mutableState.value.role) {
        update { current ->
            if (current.peerDisconnected) return@update current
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

    fun cancel(message: String = "Connection closed.") {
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
            val recomputed = recomputeAggregates(current.copy(items = nextItems))
            recomputed.copy(
                status = TransferStatus.COMPLETED,
                transferredBytes = recomputed.totalBytes,
                speedBytesPerSecond = 0L,
                etaSeconds = 0L,
                message = message,
                currentFileName = "",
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
        synchronized(this) {
            mutableState.value = TransferProgress()
        }
    }

    private fun recomputeAggregates(progress: TransferProgress): TransferProgress {
        val activeItems = progress.items.filter {
            it.status != TransferItemStatus.CANCELLED && it.status != TransferItemStatus.FAILED
        }
        val activeTotalBytes = activeItems.sumOf { it.totalBytes.coerceAtLeast(0L) }
        val activeTransferredBytes = activeItems.sumOf {
            if (it.status == TransferItemStatus.COMPLETED) it.totalBytes.coerceAtLeast(0L)
            else it.transferredBytes.coerceIn(0L, it.totalBytes.coerceAtLeast(0L))
        }
        val completedCount = progress.items.count { it.status == TransferItemStatus.COMPLETED }
        val activeCount = progress.items.count { it.status != TransferItemStatus.CANCELLED }
        return progress.copy(
            totalFiles = activeCount,
            completedFiles = completedCount,
            totalBytes = activeTotalBytes,
            transferredBytes = activeTransferredBytes
        )
    }
}
