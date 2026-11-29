package com.shik.app.transfer

import android.app.ActivityManager
import android.content.Context

/**
 * Selects safe, unthrottled buffer and pipeline sizes based on device RAM and CPU cores.
 * High-end devices get 512 KiB chunks, 2 MiB socket buffers, and deeper async disk queues;
 * weaker/low-RAM devices get bounded memory footprints to preserve stability.
 */
data class TransferDeviceProfile(
    val chunkSizeBytes: Int,
    val streamBufferBytes: Int,
    val socketBufferBytes: Int,
    val writerQueueSlots: Int,
    val isLowEndProfile: Boolean
) {
    val label: String
        get() = if (isLowEndProfile) "Balanced (Low-RAM safe)" else "High-Throughput"

    companion object {
        fun detect(context: Context?): TransferDeviceProfile {
            val runtime = Runtime.getRuntime()
            val cores = runtime.availableProcessors()
            val maxHeapMb = runtime.maxMemory() / (1024L * 1024L)
            val isLowRam = context?.let { ctx ->
                runCatching {
                    val am = ctx.getSystemService(ActivityManager::class.java)
                    am?.isLowRamDevice == true
                }.getOrDefault(false)
            } ?: false

            val constrained = isLowRam || cores <= 4 || maxHeapMb <= 256L
            return if (constrained) {
                TransferDeviceProfile(
                    chunkSizeBytes = 262_144,
                    streamBufferBytes = 524_288,
                    socketBufferBytes = 1_048_576,
                    writerQueueSlots = 4,
                    isLowEndProfile = true
                )
            } else {
                TransferDeviceProfile(
                    chunkSizeBytes = TransferChunkCrypto.MAX_CHUNK_BYTES,
                    streamBufferBytes = 1_048_576,
                    socketBufferBytes = 2_097_152,
                    writerQueueSlots = 10,
                    isLowEndProfile = false
                )
            }
        }

        fun highThroughput(): TransferDeviceProfile = TransferDeviceProfile(
            chunkSizeBytes = TransferChunkCrypto.MAX_CHUNK_BYTES,
            streamBufferBytes = 1_048_576,
            socketBufferBytes = 2_097_152,
            writerQueueSlots = 10,
            isLowEndProfile = false
        )
    }
}
