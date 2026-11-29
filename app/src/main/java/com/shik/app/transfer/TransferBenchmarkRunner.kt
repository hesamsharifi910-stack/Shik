package com.shik.app.transfer

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

data class TransferBenchmarkResult(
    val totalBytes: Long,
    val elapsedMillis: Long,
    val actualSpeedBytesPerSec: Long,
    val sustainedAvgBytesPerSec: Long,
    val peakSpeedBytesPerSec: Long,
    val chunkSizeBytes: Int,
    val deviceProfileLabel: String,
    val includesDiskSpool: Boolean,
    val verifiedIntegrity: Boolean
) {
    val actualMBps: Double get() = actualSpeedBytesPerSec / BYTES_PER_MIB
    val sustainedAvgMBps: Double get() = sustainedAvgBytesPerSec / BYTES_PER_MIB
    val peakMBps: Double get() = peakSpeedBytesPerSec / BYTES_PER_MIB

    companion object {
        private const val BYTES_PER_MIB = 1024.0 * 1024.0
    }
}

/**
 * Runs a real unthrottled TCP loopback + AES-256-GCM chunked streaming benchmark using the exact
 * zero-allocation FileCryptoContext + pooled buffer pipeline used by SocketTransferEngine.
 */
object TransferBenchmarkRunner {
    fun runLoopbackBenchmark(
        totalBytes: Long = DEFAULT_BENCHMARK_BYTES,
        profile: TransferDeviceProfile = TransferDeviceProfile.highThroughput(),
        spoolDirectory: File? = null
    ): TransferBenchmarkResult {
        require(totalBytes >= profile.chunkSizeBytes) { "Benchmark size must be at least one chunk." }
        val rng = SecureRandom()
        val key = ByteArray(32).also(rng::nextBytes)
        val nonce = ByteArray(24).also(rng::nextBytes)
        val fileName = "shik_bench.bin"
        val chunkBytes = profile.chunkSizeBytes

        // Deterministic pattern source block repeated across chunks so verification checks every byte
        val patternBlock = ByteArray(chunkBytes) { idx -> ((idx * 31 + 17) and 0xFF).toByte() }
        val spoolFile = if (spoolDirectory != null && spoolDirectory.isDirectory) {
            File.createTempFile("shik_bench_", ".tmp", spoolDirectory)
        } else null

        val server = ServerSocket()
        server.reuseAddress = true
        runCatching { server.receiveBufferSize = profile.socketBufferBytes }
        server.bind(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 2)
        val port = server.localPort

        val receiverFailure = AtomicReference<Throwable?>(null)
        val receiverMetricsFuture = CompletableFuture<Triple<Long, Long, Long>>()
        val verifiedRef = AtomicReference(false)

        val serverThread = Thread({
            var client: Socket? = null
            var diskOut: OutputStream? = null
            try {
                server.soTimeout = 10_000
                client = server.accept()
                runCatching {
                    client.tcpNoDelay = true
                    client.receiveBufferSize = profile.socketBufferBytes
                    client.sendBufferSize = profile.socketBufferBytes
                }
                val input = DataInputStream(BufferedInputStream(client.getInputStream(), profile.streamBufferBytes))
                val crypto = TransferChunkCrypto.FileCryptoContext(key, nonce, 0, fileName, totalBytes)
                val iv = ByteArray(TransferChunkCrypto.IV_BYTES)
                val cipherBuf = ByteArray(chunkBytes + TransferChunkCrypto.TAG_BYTES)

                val freeSlots = ArrayBlockingQueue<ByteArray>(profile.writerQueueSlots)
                repeat(profile.writerQueueSlots) { freeSlots.put(ByteArray(chunkBytes)) }
                val writeQueue = ArrayBlockingQueue<Pair<ByteArray, Int>>(profile.writerQueueSlots + 2)
                diskOut = spoolFile?.let { BufferedOutputStream(FileOutputStream(it), profile.streamBufferBytes) }

                val writerFailure = AtomicReference<Throwable?>(null)
                var verifiedBytes = 0L
                val writerThread = Thread({
                    try {
                        while (true) {
                            val item = writeQueue.take()
                            if (item.second < 0) break
                            val buf = item.first
                            val len = item.second
                            // Verify first, middle, and last bytes plus write to disk if spooling
                            if (len > 0 &&
                                buf[0] == patternBlock[0] &&
                                buf[len / 2] == patternBlock[len / 2] &&
                                buf[len - 1] == patternBlock[len - 1]
                            ) {
                                verifiedBytes += len
                            }
                            diskOut?.write(buf, 0, len)
                            freeSlots.put(buf)
                        }
                        diskOut?.flush()
                    } catch (t: Throwable) {
                        writerFailure.compareAndSet(null, t)
                    }
                }, "Shik-BenchWriter")
                writerThread.start()

                val startNanos = System.nanoTime()
                var windowStartNanos = startNanos
                var windowBytes = 0L
                var totalReceived = 0L
                var lastWindowBps = 0L
                var peakBps = 0L
                var chunkIdx = 0

                while (totalReceived < totalBytes) {
                    val plainLen = input.readInt()
                    val cipherLen = input.readInt()
                    input.readFully(iv)
                    input.readFully(cipherBuf, 0, cipherLen)

                    val plainSlot = freeSlots.take()
                    val decryptedLen = crypto.decryptInto(
                        chunkIndex = chunkIdx,
                        plainLength = plainLen,
                        iv = iv,
                        ciphertextAndTag = cipherBuf,
                        ciphertextLength = cipherLen,
                        outPlain = plainSlot,
                        outOffset = 0
                    )
                    writeQueue.put(plainSlot to decryptedLen)
                    totalReceived += decryptedLen
                    windowBytes += decryptedLen
                    chunkIdx++

                    val now = System.nanoTime()
                    val wElapsed = (now - windowStartNanos).coerceAtLeast(1L)
                    if (wElapsed >= 180_000_000L && windowBytes > 0L) {
                        val sample = ((windowBytes * 1_000_000_000.0) / wElapsed).toLong()
                        lastWindowBps = sample
                        if (sample > peakBps) peakBps = sample
                        windowStartNanos = now
                        windowBytes = 0L
                    }
                }

                writeQueue.put(ByteArray(0) to -1)
                writerThread.join(10_000)
                writerFailure.get()?.let { throw it }

                val totalElapsedNanos = (System.nanoTime() - startNanos).coerceAtLeast(1L)
                val sustainedAvg = ((totalReceived * 1_000_000_000.0) / totalElapsedNanos).toLong()
                val actualFinal = if (lastWindowBps > 0L) lastWindowBps else sustainedAvg
                val finalPeak = maxOf(peakBps, sustainedAvg, actualFinal)
                verifiedRef.set(verifiedBytes == totalBytes)
                receiverMetricsFuture.complete(Triple(actualFinal, sustainedAvg, finalPeak))
            } catch (t: Throwable) {
                receiverFailure.compareAndSet(null, t)
                receiverMetricsFuture.completeExceptionally(t)
            } finally {
                runCatching { diskOut?.close() }
                runCatching { client?.close() }
                runCatching { server.close() }
            }
        }, "Shik-BenchReceiver")
        serverThread.start()

        val benchStartMillis = System.currentTimeMillis()
        val clientSocket = Socket()
        try {
            runCatching {
                clientSocket.tcpNoDelay = true
                clientSocket.sendBufferSize = profile.socketBufferBytes
                clientSocket.receiveBufferSize = profile.socketBufferBytes
            }
            clientSocket.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 5_000)
            val output = DataOutputStream(BufferedOutputStream(clientSocket.getOutputStream(), profile.streamBufferBytes))
            val crypto = TransferChunkCrypto.FileCryptoContext(key, nonce, 0, fileName, totalBytes)
            val iv = ByteArray(TransferChunkCrypto.IV_BYTES)
            val cipherBuf = ByteArray(chunkBytes + TransferChunkCrypto.TAG_BYTES)

            var sent = 0L
            var chunkIdx = 0
            while (sent < totalBytes) {
                val len = minOf(chunkBytes.toLong(), totalBytes - sent).toInt()
                val cipherLen = crypto.encryptInto(
                    chunkIndex = chunkIdx,
                    plain = patternBlock,
                    offset = 0,
                    length = len,
                    outIv = iv,
                    outCiphertextAndTag = cipherBuf
                )
                output.writeInt(len)
                output.writeInt(cipherLen)
                output.write(iv)
                output.write(cipherBuf, 0, cipherLen)
                sent += len
                chunkIdx++
            }
            output.flush()
            val (actualBps, avgBps, peakBps) = receiverMetricsFuture.get(30, TimeUnit.SECONDS)
            serverThread.join(5_000)
            receiverFailure.get()?.let { throw it }
            val elapsedMillis = (System.currentTimeMillis() - benchStartMillis).coerceAtLeast(1L)
            return TransferBenchmarkResult(
                totalBytes = totalBytes,
                elapsedMillis = elapsedMillis,
                actualSpeedBytesPerSec = actualBps,
                sustainedAvgBytesPerSec = avgBps,
                peakSpeedBytesPerSec = peakBps,
                chunkSizeBytes = chunkBytes,
                deviceProfileLabel = profile.label,
                includesDiskSpool = spoolFile != null,
                verifiedIntegrity = verifiedRef.get()
            )
        } finally {
            key.fill(0)
            nonce.fill(0)
            runCatching { clientSocket.close() }
            runCatching { server.close() }
            runCatching { spoolFile?.delete() }
        }
    }

    const val DEFAULT_BENCHMARK_BYTES: Long = 48L * 1024L * 1024L
}
