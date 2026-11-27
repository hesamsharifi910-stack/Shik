package com.shik.app.transfer

import java.io.ByteArrayInputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferQueueAndProgressTest {
    @After
    fun tearDown() {
        SenderTransferQueue.closeAndCleanup()
        TransferProgressStore.reset()
    }

    private fun fakePrepared(name: String, sizeBytes: Long): PreparedTransferItem =
        PreparedTransferItem(
            name = name,
            mimeType = "application/octet-stream",
            wireType = "FILE",
            sizeBytes = sizeBytes,
            openStream = { ByteArrayInputStream(ByteArray(0)) },
            cleanup = {}
        )

    @Test
    fun queueSupportsPollingAndItemCancellation() {
        val items = SenderTransferQueue.initSession(
            nonceBase64 = "nonce-1",
            initialPrepared = listOf(fakePrepared("a.bin", 1000L), fakePrepared("b.bin", 2000L))
        )
        TransferProgressStore.begin(TransferRole.SENDER, "Receiver", TransferStatus.TRANSFERRING)
        TransferProgressStore.setItems(items)

        assertEquals(2, SenderTransferQueue.activeItemCount())
        assertEquals(3000L, SenderTransferQueue.currentTotalBytes())

        // Cancel second queued item before polling it
        val cancelQueued = SenderTransferQueue.cancelItem(items[1].id)
        assertEquals(SenderTransferQueue.CancelResult.CANCELLED_QUEUED, cancelQueued)
        assertEquals(1, SenderTransferQueue.activeItemCount())
        assertEquals(1000L, SenderTransferQueue.currentTotalBytes())
        assertEquals(TransferItemStatus.CANCELLED, TransferProgressStore.state.value.items[1].status)

        // Poll first item and request active abort
        val first = SenderTransferQueue.pollNextQueuedOrClose()
        assertNotNull(first)
        assertEquals(items[0].id, first?.id)
        val cancelActive = SenderTransferQueue.cancelItem(items[0].id)
        assertEquals(SenderTransferQueue.CancelResult.ABORTING_ACTIVE, cancelActive)
        assertTrue(first!!.cancelRequested.get())

        // Queue is now empty -> pollNextQueuedOrClose atomically closes session
        assertNull(SenderTransferQueue.pollNextQueuedOrClose())
        assertFalse(SenderTransferQueue.isActiveSession())
    }

    @Test
    fun progressStoreTracksPerItemAndOverallPercentage() {
        TransferProgressStore.begin(
            role = TransferRole.SENDER,
            peerName = "Ali",
            status = TransferStatus.TRANSFERRING,
            peerProfile = PeerProfileInfo(name = "Ali", presetAvatarId = "emerald")
        )
        val item1 = TransferItemProgress("1", "photo.jpg", "MEDIA", totalBytes = 1000L)
        val item2 = TransferItemProgress("2", "doc.pdf", "FILE", totalBytes = 3000L)
        TransferProgressStore.setItems(listOf(item1, item2))

        TransferProgressStore.markItemTransferring("1", "photo.jpg")
        TransferProgressStore.updateItemProgress("1", itemTransferredBytes = 500L, overallTransferredBytes = 500L, speedBytesPerSecond = 500L, etaSeconds = 7L)
        assertEquals(50, TransferProgressStore.state.value.items[0].percent)
        assertEquals(12, TransferProgressStore.state.value.percent)

        TransferProgressStore.markItemCompleted("1")
        assertEquals(100, TransferProgressStore.state.value.items[0].percent)
        assertEquals(1, TransferProgressStore.state.value.completedFiles)
        assertEquals(1000L, TransferProgressStore.state.value.transferredBytes)
    }
}
