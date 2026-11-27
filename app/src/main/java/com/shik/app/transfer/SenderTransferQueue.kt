package com.shik.app.transfer

import android.content.Context
import com.shik.app.content.ShikContentItem
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Thread-safe live queue for an active sender transfer session.
 * Supports appending newly selected items mid-transfer and cancelling queued or active items.
 */
object SenderTransferQueue {
    data class Entry(
        val id: String,
        val prepared: PreparedTransferItem,
        var status: TransferItemStatus = TransferItemStatus.QUEUED,
        val cancelRequested: AtomicBoolean = AtomicBoolean(false)
    )

    enum class CancelResult {
        CANCELLED_QUEUED,
        ABORTING_ACTIVE,
        NOT_FOUND
    }

    private val lock = Any()
    private val entries = ArrayList<Entry>()
    private var activeNonce: String? = null
    private var sessionClosed: Boolean = true

    fun initSession(nonceBase64: String, initialPrepared: List<PreparedTransferItem>): List<TransferItemProgress> {
        synchronized(lock) {
            cleanupLocked()
            activeNonce = nonceBase64
            sessionClosed = false
            val progressItems = ArrayList<TransferItemProgress>(initialPrepared.size)
            initialPrepared.forEach { prepared ->
                val id = UUID.randomUUID().toString()
                entries += Entry(id = id, prepared = prepared)
                progressItems += TransferItemProgress(
                    id = id,
                    name = prepared.name,
                    wireType = prepared.wireType,
                    totalBytes = prepared.sizeBytes,
                    status = TransferItemStatus.QUEUED
                )
            }
            return progressItems
        }
    }

    fun isActiveSession(): Boolean = synchronized(lock) { !sessionClosed && activeNonce != null }

    fun appendItems(context: Context, selectedItems: List<ShikContentItem>): Result<List<TransferItemProgress>> {
        if (selectedItems.isEmpty()) return Result.success(emptyList())
        val prepared = runCatching { TransferSourceFactory.prepare(context.applicationContext, selectedItems) }
            .getOrElse { return Result.failure(it) }
        synchronized(lock) {
            if (sessionClosed) {
                prepared.forEach { runCatching { it.cleanup() } }
                return Result.failure(IllegalStateException("Transfer session has already finished."))
            }
            val currentTotalCount = entries.count { it.status != TransferItemStatus.CANCELLED }
            if (currentTotalCount + prepared.size > MAX_SESSION_ITEMS) {
                prepared.forEach { runCatching { it.cleanup() } }
                return Result.failure(IllegalArgumentException("Cannot exceed $MAX_SESSION_ITEMS items in one transfer session."))
            }
            val currentTotalBytes = entries
                .filter { it.status != TransferItemStatus.CANCELLED }
                .sumOf { it.prepared.sizeBytes }
            val addedBytes = prepared.sumOf { it.sizeBytes }
            if (currentTotalBytes + addedBytes > MAX_SESSION_BYTES) {
                prepared.forEach { runCatching { it.cleanup() } }
                return Result.failure(IllegalArgumentException("Adding these items exceeds Shik's 32 GB session limit."))
            }
            val appendedProgress = ArrayList<TransferItemProgress>(prepared.size)
            prepared.forEach { item ->
                val id = UUID.randomUUID().toString()
                entries += Entry(id = id, prepared = item)
                appendedProgress += TransferItemProgress(
                    id = id,
                    name = item.name,
                    wireType = item.wireType,
                    totalBytes = item.sizeBytes,
                    status = TransferItemStatus.QUEUED
                )
            }
            TransferProgressStore.appendItems(appendedProgress)
            return Result.success(appendedProgress)
        }
    }

    fun pollNextQueuedOrClose(): Entry? {
        synchronized(lock) {
            val next = entries.firstOrNull { it.status == TransferItemStatus.QUEUED && !it.cancelRequested.get() }
            if (next != null) {
                next.status = TransferItemStatus.TRANSFERRING
                return next
            }
            sessionClosed = true
            return null
        }
    }

    fun markCompleted(entry: Entry) {
        synchronized(lock) {
            if (entry.status == TransferItemStatus.TRANSFERRING) {
                entry.status = TransferItemStatus.COMPLETED
            }
        }
        runCatching { entry.prepared.cleanup() }
    }

    fun markCancelledAfterAbort(entry: Entry) {
        synchronized(lock) {
            entry.status = TransferItemStatus.CANCELLED
        }
        runCatching { entry.prepared.cleanup() }
    }

    fun cancelItem(itemId: String): CancelResult {
        var queuedCleanup: PreparedTransferItem? = null
        val result = synchronized(lock) {
            val entry = entries.firstOrNull { it.id == itemId } ?: return CancelResult.NOT_FOUND
            when (entry.status) {
                TransferItemStatus.QUEUED -> {
                    entry.cancelRequested.set(true)
                    entry.status = TransferItemStatus.CANCELLED
                    queuedCleanup = entry.prepared
                    CancelResult.CANCELLED_QUEUED
                }
                TransferItemStatus.TRANSFERRING -> {
                    entry.cancelRequested.set(true)
                    CancelResult.ABORTING_ACTIVE
                }
                else -> CancelResult.NOT_FOUND
            }
        }
        queuedCleanup?.let { runCatching { it.cleanup() } }
        if (result == CancelResult.CANCELLED_QUEUED) {
            TransferProgressStore.markItemCancelled(itemId)
        }
        return result
    }

    fun currentTotalBytes(): Long = synchronized(lock) {
        entries.filter { it.status != TransferItemStatus.CANCELLED }.sumOf { it.prepared.sizeBytes }
    }

    fun activeItemCount(): Int = synchronized(lock) {
        entries.count { it.status != TransferItemStatus.CANCELLED }
    }

    fun closeAndCleanup() {
        synchronized(lock) {
            sessionClosed = true
            activeNonce = null
            cleanupLocked()
        }
    }

    private fun cleanupLocked() {
        entries.forEach { entry -> runCatching { entry.prepared.cleanup() } }
        entries.clear()
    }

    private const val MAX_SESSION_ITEMS = 500
    private const val MAX_SESSION_BYTES = 32L * 1024L * 1024L * 1024L
}
