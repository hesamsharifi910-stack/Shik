package com.shik.app.optimization

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DeviceOptimizationScannerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun duplicateDetectionGroupsExactMatchesPreservesOriginalPathsAndIgnoresSameSizeDifferentContent() = runBlocking {
        val docs = tempFolder.newFolder("Documents")
        val downloads = tempFolder.newFolder("Downloads")

        val payload = ByteArray(16_384) { idx -> (idx % 199).toByte() }
        val diffSameSize = ByteArray(16_384) { idx -> ((idx + 7) % 199).toByte() }

        val original = File(docs, "report.pdf").apply {
            writeBytes(payload)
            setLastModified(1_000_000L)
        }
        val duplicate = File(downloads, "report_copy.pdf").apply {
            writeBytes(payload)
            setLastModified(2_000_000L)
        }
        File(downloads, "different_same_size.pdf").writeBytes(diffSameSize)

        val collected = DeviceOptimizationScanner.collectAccessibleFiles(
            roots = listOf(tempFolder.root),
            batterySaverEnabled = false
        )
        val groups = DeviceOptimizationScanner.findDuplicateGroups(collected, batterySaverEnabled = false)

        assertEquals(1, groups.size)
        val group = groups.first()
        assertEquals(2, group.entries.size)
        assertEquals(16_384L, group.reclaimableBytes)

        val kept = group.entries.first { it.keepRecommended }
        val extra = group.entries.first { !it.keepRecommended }
        assertEquals(original.absolutePath, kept.path)
        assertEquals(docs.absolutePath, kept.parentPath)
        assertEquals(duplicate.absolutePath, extra.path)
        assertEquals(downloads.absolutePath, extra.parentPath)

        val outcome = DeviceInspectorRepository.deleteConfirmedFiles(listOf(extra.path))
        assertEquals(1, outcome.deletedCount)
        assertEquals(16_384L, outcome.freedBytes)
        assertTrue(original.exists())
        assertFalse(duplicate.exists())
    }

    @Test
    fun largeFileAndRiskyFileDetectionRespectThresholdAndVerifiableCriteria() {
        val dir = tempFolder.newFolder("ScanTest")
        val largeFile = File(dir, "video.mp4").apply { writeBytes(ByteArray(2048)) }
        val smallFile = File(dir, "notes.txt").apply { writeText("hello") }
        val masquerade = File(dir, "invoice.pdf.apk").apply { writeText("dummy") }
        val script = File(dir, "autorun.sh").apply { writeText("echo test") }

        val files = listOf(largeFile, smallFile, masquerade, script)
        val largeFindings = DeviceOptimizationScanner.findLargeFiles(files, thresholdBytes = 1024L)
        assertEquals(1, largeFindings.size)
        assertEquals(largeFile.absolutePath, largeFindings.first().path)
        assertEquals(dir.absolutePath, largeFindings.first().parentPath)

        val risky = DeviceOptimizationScanner.findRiskyNonApkFiles(files, isPersian = false)
        assertEquals(2, risky.size)
        assertTrue(risky.any { it.fileName == "invoice.pdf.apk" })
        assertTrue(risky.any { it.fileName == "autorun.sh" })
        assertFalse(risky.any { it.fileName == "notes.txt" })
    }
}
