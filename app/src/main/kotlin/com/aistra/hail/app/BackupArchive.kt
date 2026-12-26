package com.aistra.hail.app

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal object BackupArchive {
    private const val MAX_ENTRIES = 10_000

    fun extract(input: InputStream, target: File, maxBytes: Long) {
        val root = target.canonicalFile
        val seen = mutableSetOf<String>()
        var entries = 0
        var total = 0L
        ZipInputStream(BufferedInputStream(input)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                require(++entries <= MAX_ENTRIES) { "Too many backup entries" }
                require(entry.name.isNotEmpty()) { "Invalid backup entry" }
                val file = File(root, entry.name).canonicalFile
                require(file.path.startsWith(root.path + File.separator)) { "Invalid backup path" }
                require(seen.add(file.path)) { "Duplicate backup entry" }
                if (entry.isDirectory) {
                    require(file.mkdirs() || file.isDirectory) { "Failed to create backup directory" }
                } else {
                    val parent = file.parentFile
                    require(parent == null || parent.isDirectory || parent.mkdirs()) {
                        "Failed to create backup directory"
                    }
                    file.outputStream().buffered().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val read = zip.read(buffer)
                            if (read < 0) break
                            total += read
                            require(total <= maxBytes) { "Backup is too large" }
                            output.write(buffer, 0, read)
                        }
                    }
                }
                zip.closeEntry()
            }
        }
    }

    fun write(output: OutputStream, root: File, entries: List<String>) {
        ZipOutputStream(BufferedOutputStream(output)).use { zip ->
            entries.forEach { name ->
                val source = File(root, name)
                val entryName = name.replace(File.separatorChar, '/') + if (source.isDirectory) "/" else ""
                zip.putNextEntry(ZipEntry(entryName))
                if (source.isFile) source.inputStream().buffered().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }
}
