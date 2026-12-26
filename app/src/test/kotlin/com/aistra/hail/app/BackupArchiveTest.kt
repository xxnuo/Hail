package com.aistra.hail.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupArchiveTest {
    @Test
    fun roundTripsFilesAndRejectsPathTraversal() {
        val temp = Files.createTempDirectory("hail-backup-test").toFile()
        try {
            val source = temp.resolve("source").apply { mkdirs() }
            source.resolve("manifest.json").writeText("manifest")
            source.resolve("files/v1").mkdirs()
            source.resolve("files/v1/apps.json").writeText("apps")

            val archive = ByteArrayOutputStream().also {
                BackupArchive.write(
                    it, source, listOf("manifest.json", "files/v1", "files/v1/apps.json")
                )
            }.toByteArray()
            val restored = temp.resolve("restored").apply { mkdirs() }
            BackupArchive.extract(ByteArrayInputStream(archive), restored, 1024)
            assertEquals("manifest", restored.resolve("manifest.json").readText())
            assertEquals("apps", restored.resolve("files/v1/apps.json").readText())

            val malicious = ByteArrayOutputStream().also { output ->
                ZipOutputStream(output).use {
                    it.putNextEntry(ZipEntry("../outside"))
                    it.write(byteArrayOf(1))
                    it.closeEntry()
                }
            }.toByteArray()
            assertThrows(IllegalArgumentException::class.java) {
                BackupArchive.extract(ByteArrayInputStream(malicious), restored, 1024)
            }
            assertFalse(temp.resolve("outside").exists())
        } finally {
            temp.deleteRecursively()
        }
    }
}
