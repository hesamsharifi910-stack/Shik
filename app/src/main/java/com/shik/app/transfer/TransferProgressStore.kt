package com.shik.app.transfer

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Process-local state shared by the foreground transfer service and Compose screens. */
object TransferProgressStore {
    private val mutableState = MutableStateFlow(TransferProgress())
    val state: StateFlow<TransferProgress> = mutableState.asStateFlow()

    fun begin(role: TransferRole, peerName: String, status: TransferStatus, message: String = "") {
        mutableState.value = TransferProgress(
            role = role,
            status = status,
            peerName = peerName,
            message = message
        )
    }

    fun update(transform: (TransferProgress) -> TransferProgress) {
        mutableState.value = transform(mutableState.value).copy(updatedAtMillis = System.currentTimeMillis())
    }

    fun waiting(peerName: String, message: String = "Waiting for a Shik peer…") {
        begin(TransferRole.RECEIVER, peerName, TransferStatus.WAITING, message)
    }

    fun fail(message: String, role: TransferRole? = mutableState.value.role) {
        update { it.copy(role = role, status = TransferStatus.FAILED, message = message, speedBytesPerSecond = 0L, etaSeconds = null) }
    }

    fun cancel(message: String = "Transfer cancelled.") {
        update { it.copy(status = TransferStatus.CANCELLED, message = message, speedBytesPerSecond = 0L, etaSeconds = null) }
    }

    fun complete(message: String, receivedFiles: List<ReceivedFile> = mutableState.value.receivedFiles) {
        update {
            it.copy(
                status = TransferStatus.COMPLETED,
                transferredBytes = it.totalBytes,
                speedBytesPerSecond = 0L,
                etaSeconds = 0L,
                message = message,
                currentFileName = "",
                completedFiles = it.totalFiles,
                receivedFiles = receivedFiles
            )
        }
    }

    fun updateReceivedFile(updatedFile: ReceivedFile) {
        update { current ->
            current.copy(
                receivedFiles = current.receivedFiles.map { existing ->
                    if (existing.contentUri == updatedFile.contentUri) updatedFile else existing
                }
            )
        }
    }

    fun reset() {
        mutableState.value = TransferProgress()
    }
}
