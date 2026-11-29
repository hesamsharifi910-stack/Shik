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
        val first = SenderTransferQueue.pollNextQueued()
        assertNotNull(first)
        assertEquals(items[0].id, first?.id)
        val cancelActive = SenderTransferQueue.cancelItem(items[0].id)
        assertEquals(SenderTransferQueue.CancelResult.ABORTING_ACTIVE, cancelActive)
        assertTrue(first!!.cancelRequested.get())

        // Queue is empty, yet persistent session remains active until explicitly closed
        assertNull(SenderTransferQueue.pollNextQueued())
        assertTrue(SenderTransferQueue.isActiveSession())

        SenderTransferQueue.closeAndCleanup()
        assertFalse(SenderTransferQueue.isActiveSession())
    }

    @Test
    fun awaitNextQueuedWakesOnClose() {
        SenderTransferQueue.initSession(
            nonceBase64 = "nonce-2",
            initialPrepared = emptyList()
        )
        assertTrue(SenderTransferQueue.isActiveSession())
        assertFalse(SenderTransferQueue.hasPendingOutgoing())

        var aborted = false
        val waiterThread = Thread {
            val polled = SenderTransferQueue.awaitNextQueued { aborted }
            assertNull(polled)
        }
        waiterThread.start()
        Thread.sleep(60L)
        aborted = true
        SenderTransferQueue.notifyStateChanged()
        waiterThread.join(1500L)
        assertFalse(waiterThread.isAlive)
    }

    @Test
    fun progressStoreTracksBidirectionalPerItemAndOverallPercentage() {
        TransferProgressStore.begin(
            role = TransferRole.SENDER,
            peerName = "Ali",
            status = TransferStatus.AUTHENTICATING,
            peerProfile = PeerProfileInfo(name = "Ali", presetAvatarId = "emerald")
        )
        TransferProgressStore.connected(
            peerProfile = PeerProfileInfo(name = "Ali", presetAvatarId = "emerald")
        )
        assertEquals(TransferStatus.CONNECTED, TransferProgressStore.state.value.status)
        assertTrue(TransferProgressStore.state.value.isSessionActive)

        val outgoing = TransferItemProgress(
            id = "out-1",
            name = "photo.jpg",
            wireType = "MEDIA",
            totalBytes = 1000L,
            direction = TransferDirection.OUTGOING
        )
        val incoming = TransferItemProgress(
            id = "in-1",
            name = "doc.pdf",
            wireType = "FILE",
            totalBytes = 3000L,
            status = TransferItemStatus.TRANSFERRING,
            direction = TransferDirection.INCOMING
        )
        TransferProgressStore.setItems(listOf(outgoing))
        TransferProgressStore.upsertIncomingItem(incoming)

        TransferProgressStore.markItemTransferring("out-1", "photo.jpg")
        TransferProgressStore.updateItemProgress(
            itemId = "out-1",
            itemTransferredBytes = 500L,
            speedBytesPerSecond = 500L,
            etaSeconds = 7L
        )
        assertEquals(50, TransferProgressStore.state.value.items[0].percent)
        assertEquals(12, TransferProgressStore.state.value.percent)

        TransferProgressStore.markItemCompleted("out-1")
        TransferProgressStore.markItemCompleted("in-1")
        TransferProgressStore.refreshIdleState()
        assertEquals(TransferStatus.CONNECTED, TransferProgressStore.state.value.status)
        assertEquals(100, TransferProgressStore.state.value.percent)
        assertEquals(2, TransferProgressStore.state.value.completedFiles)
        assertEquals(4000L, TransferProgressStore.state.value.transferredBytes)
    }

    @Test
    fun markPeerDisconnectedPreservesCompletedCancelsPendingAndMarksSessionInactive() {
        TransferProgressStore.begin(TransferRole.RECEIVER, "Sender", TransferStatus.AUTHENTICATING)
        TransferProgressStore.connected(PeerProfileInfo(name = "Sender"))
        TransferProgressStore.upsertIncomingItem(
            TransferItemProgress(
                id = "done-1",
                name = "photo.jpg",
                wireType = "MEDIA",
                totalBytes = 1000L,
                transferredBytes = 1000L,
                status = TransferItemStatus.COMPLETED,
                direction = TransferDirection.INCOMING
            )
        )
        TransferProgressStore.upsertIncomingItem(
            TransferItemProgress(
                id = "active-2",
                name = "movie.mp4",
                wireType = "MEDIA",
                totalBytes = 5000L,
                transferredBytes = 1000L,
                status = TransferItemStatus.TRANSFERRING,
                direction = TransferDirection.INCOMING
            )
        )

        TransferProgressStore.markPeerDisconnected("Your friend has disconnected the connection!")
        val current = TransferProgressStore.state.value
        assertTrue(current.peerDisconnected)
        assertFalse(current.isSessionActive)
        assertEquals("Your friend has disconnected the connection!", current.message)
        assertEquals(TransferItemStatus.COMPLETED, current.items[0].status)
        assertEquals(TransferItemStatus.CANCELLED, current.items[1].status)
    }

    @Test
    fun queueFindsEntriesByWireSeq() {
        val items = SenderTransferQueue.initSession(
            nonceBase64 = "nonce-seq",
            initialPrepared = listOf(fakePrepared("first.bin", 512L))
        )
        val entry = SenderTransferQueue.pollNextQueued()!!
        entry.wireSeq = 7
        assertEquals(items[0].id, SenderTransferQueue.findEntryByWireSeq(7)?.id)
        assertNull(SenderTransferQueue.findEntryByWireSeq(99))
    }
}
