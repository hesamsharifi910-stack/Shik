package com.shik.app.content

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileManagerRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun createDirectoryCopyMoveAndDeleteWorkCorrectly() {
        val root = tempFolder.newFolder("storage")
        val srcDir = FileManagerRepository.createDirectory(root, "Docs").getOrThrow()
        assertTrue(srcDir.exists() && srcDir.isDirectory)

        val note = File(srcDir, "readme.md").apply { writeText("# Hello Shik") }
        val targetDir = FileManagerRepository.createDirectory(root, "Archive").getOrThrow()

        // Copy file into Archive
        val copied = FileManagerRepository.copyOrMovePaths(listOf(note), targetDir, isMove = false).getOrThrow()
        assertEquals(1, copied.size)
        assertTrue(note.exists())
        assertTrue(copied[0].exists())
        assertEquals("# Hello Shik", copied[0].readText())

        // Copying again resolves conflict without overwriting
        val copiedAgain = FileManagerRepository.copyOrMovePaths(listOf(note), targetDir, isMove = false).getOrThrow()
        assertEquals("readme (1).md", copiedAgain[0].name)

        // Move folder into itself must fail cleanly
        val selfMove = FileManagerRepository.copyOrMovePaths(listOf(srcDir), srcDir, isMove = true)
        assertTrue(selfMove.isFailure)

        // Move original file into Archive and verify source removal
        val movedDir = FileManagerRepository.createDirectory(root, "Moved").getOrThrow()
        FileManagerRepository.copyOrMovePaths(listOf(note), movedDir, isMove = true).getOrThrow()
        assertFalse(note.exists())
        assertTrue(File(movedDir, "readme.md").exists())

        // Delete copied folder
        val deleted = FileManagerRepository.deletePaths(listOf(targetDir)).getOrThrow()
        assertEquals(1, deleted)
        assertFalse(targetDir.exists())
    }

    @Test
    fun zipPathsListsAndExtractsFilesSafely() {
        val root = tempFolder.newFolder("zip_work")
        val sub = File(root, "notes").apply { mkdirs() }
        File(sub, "one.txt").writeText("alpha")
        File(root, "two.md").writeText("beta")

        val zipFile = FileManagerRepository.zipPaths(
            sources = listOf(sub, File(root, "two.md")),
            destinationDir = root,
            archiveNameInput = "bundle"
        ).getOrThrow()
        assertTrue(zipFile.exists())
        assertEquals("bundle.zip", zipFile.name)

        val entries = FileManagerRepository.listZipEntries { FileInputStream(zipFile) }.getOrThrow()
        val names = entries.map { it.name }.toSet()
        assertTrue("notes/one.txt" in names)
        assertTrue("two.md" in names)

        val extractDir = File(root, "out")
        val count = FileManagerRepository.extractZip({ FileInputStream(zipFile) }, extractDir).getOrThrow()
        assertEquals(2, count)
        assertEquals("alpha", File(extractDir, "notes/one.txt").readText())
        assertEquals("beta", File(extractDir, "two.md").readText())
    }

    @Test
    fun extractZipBlocksPathTraversalEntries() {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("../../evil.txt"))
            zos.write("bad".toByteArray())
            zos.closeEntry()
        }
        val destDir = tempFolder.newFolder("safe_dest")
        val result = FileManagerRepository.extractZip(
            openStream = { ByteArrayInputStream(baos.toByteArray()) },
            destinationDir = destDir
        )
        assertTrue(result.isFailure)
        assertFalse(File(destDir.parentFile?.parentFile, "evil.txt").exists())
    }

    @Test
    fun createFileSupportsCustomExtensionsAndAvoidsDuplicates() {
        val root = tempFolder.newFolder("create_files")

        val txtFile = FileManagerRepository.createFile(root, "notes", "txt").getOrThrow()
        assertEquals("notes.txt", txtFile.name)
        assertTrue(txtFile.exists() && txtFile.isFile)

        // Leading dot and matching suffix should not double-append extension
        val mdFile = FileManagerRepository.createFile(root, "readme.md", ".md").getOrThrow()
        assertEquals("readme.md", mdFile.name)
        assertTrue(mdFile.exists())

        // Creating an empty .zip creates a readable ZIP container
        val emptyZip = FileManagerRepository.createFile(root, "empty_pack", "zip").getOrThrow()
        assertEquals("empty_pack.zip", emptyZip.name)
        val entries = FileManagerRepository.listZipEntries { FileInputStream(emptyZip) }.getOrThrow()
        assertTrue(entries.isEmpty())

        // Duplicate filename returns failure cleanly
        val duplicate = FileManagerRepository.createFile(root, "notes", "txt")
        assertTrue(duplicate.isFailure)

        // Packing selected items with a custom extension works like zip
        val packed = FileManagerRepository.zipPaths(
            sources = listOf(txtFile, mdFile),
            destinationDir = root,
            archiveNameInput = "bundle",
            extensionInput = "cbz"
        ).getOrThrow()
        assertEquals("bundle.cbz", packed.name)
        val packedEntries = FileManagerRepository.listZipEntries { FileInputStream(packed) }.getOrThrow()
        assertEquals(setOf("notes.txt", "readme.md"), packedEntries.map { it.name }.toSet())
    }
}
