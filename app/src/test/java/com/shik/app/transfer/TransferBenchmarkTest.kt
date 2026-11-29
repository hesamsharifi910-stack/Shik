package com.shik.app.transfer

import java.nio.file.Files
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferBenchmarkTest {
    @Test
    fun loopbackEncryptedStreamingBenchmarkReportsRealSpeedsAndIntegrity() {
        val tempDir = Files.createTempDirectory("shik_bench_test").toFile()
        try {
            val result = TransferBenchmarkRunner.runLoopbackBenchmark(
                totalBytes = 24L * 1024L * 1024L,
                profile = TransferDeviceProfile.highThroughput(),
                spoolDirectory = tempDir
            )
            println(
                "SHIK BENCHMARK (${result.deviceProfileLabel}, chunk=${result.chunkSizeBytes / 1024} KiB): " +
                    "actual=${"%.2f".format(result.actualMBps)} MB/s, " +
                    "sustainedAvg=${"%.2f".format(result.sustainedAvgMBps)} MB/s, " +
                    "peak=${"%.2f".format(result.peakMBps)} MB/s, " +
                    "elapsed=${result.elapsedMillis}ms"
            )
            assertTrue("Expected verified byte integrity", result.verifiedIntegrity)
            assertTrue("Expected positive actual speed", result.actualSpeedBytesPerSec > 0L)
            assertTrue("Expected positive sustained average speed", result.sustainedAvgBytesPerSec > 0L)
            assertTrue("Expected peak >= sustained average", result.peakSpeedBytesPerSec >= result.sustainedAvgBytesPerSec)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
