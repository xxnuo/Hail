package com.aistra.hail.app

import android.content.SharedPreferences
import android.os.StatFs
import androidx.preference.PreferenceManager
import com.aistra.hail.HailApp.Companion.app
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

object AppBackup {
    fun export(output: OutputStream) {
        withTemporaryDirectory("export") { root ->
            val database = File(root, DATABASE_ENTRY)
            check(AppUsageHistory.exportDatabase(database)) { "Failed to export usage database" }
            copyDirectory(File(app.filesDir, DATA_DIRECTORY), File(root, FILES_ENTRY))
            File(root, MANIFEST_ENTRY).apply {
                parentFile?.mkdirs()
                writeText(JSONObject().put("format", FORMAT).put("version", VERSION).toString())
            }
            File(root, PREFERENCES_ENTRY).writeText(encodePreferences(preferences().all).toString())

            val entries = mutableListOf(MANIFEST_ENTRY, PREFERENCES_ENTRY, FILES_ENTRY)
            File(root, FILES_ENTRY).walkTopDown().drop(1).mapTo(entries) {
                it.relativeTo(root).path
            }
            entries += DATABASE_ENTRY
            BackupArchive.write(output, root, entries)
        }
    }

    fun restore(input: InputStream) {
        withTemporaryDirectory("restore") { root ->
            val available = StatFs(app.cacheDir.path).availableBytes
            val rollbackBytes = directorySize(File(app.filesDir, DATA_DIRECTORY))
            require(available > MIN_FREE_BYTES + rollbackBytes) { "Not enough storage" }
            BackupArchive.extract(input, root, available - MIN_FREE_BYTES - rollbackBytes)
            validate(root)

            withTemporaryDirectory("rollback") { rollback ->
                val oldPreferences = encodePreferences(preferences().all)
                val oldFiles = File(rollback, FILES_ENTRY)
                var filesReplaced = false
                copyDirectory(File(app.filesDir, DATA_DIRECTORY), oldFiles)
                try {
                    replaceDirectory(File(root, FILES_ENTRY), File(app.filesDir, DATA_DIRECTORY))
                    filesReplaced = true
                    applyPreferences(decodePreferences(File(root, PREFERENCES_ENTRY)))
                    check(AppUsageHistory.importDatabase(File(root, DATABASE_ENTRY))) {
                        "Failed to restore usage database"
                    }
                } catch (error: Throwable) {
                    if (filesReplaced) replaceDirectory(oldFiles, File(app.filesDir, DATA_DIRECTORY))
                    applyPreferences(oldPreferences)
                    throw error
                } finally {
                    HailData.reloadFiles()
                    AppStateCache.clear()
                }
            }
        }
    }

    private fun validate(root: File) {
        val manifest = JSONObject(readLimitedText(File(root, MANIFEST_ENTRY), MAX_MANIFEST_BYTES))
        require(manifest.getString("format") == FORMAT && manifest.getInt("version") == VERSION) {
            "Unsupported backup format"
        }
        decodePreferences(File(root, PREFERENCES_ENTRY))
        val files = File(root, FILES_ENTRY)
        require(files.isDirectory) { "Backup data is missing" }
        listOf("apps.json", "tags.json").forEach {
            File(files, it).takeIf(File::exists)?.let { file ->
                require(file.length() <= MAX_DATA_JSON_BYTES) { "Backup data is too large" }
            }
        }
        HailData.validateFiles(files)

        val database = File(root, DATABASE_ENTRY)
        require(database.isFile && database.inputStream().use { input ->
            val header = ByteArray(SQLITE_HEADER.size)
            input.read(header) == header.size && header.contentEquals(SQLITE_HEADER)
        }) { "Invalid usage database" }

        root.walkTopDown().drop(1).forEach {
            val name = it.relativeTo(root).invariantSeparatorsPath
            require(
                name == MANIFEST_ENTRY || name == PREFERENCES_ENTRY || name == "files" ||
                    name == FILES_ENTRY || name.startsWith("$FILES_ENTRY/") ||
                    name == "databases" || name == DATABASE_ENTRY
            ) { "Unsupported backup entry" }
        }
    }

    private fun encodePreferences(values: Map<String, *>): JSONObject = JSONObject().apply {
        values.toSortedMap().forEach { (key, value) ->
            if (value == null) return@forEach
            put(key, JSONObject().apply {
                when (value) {
                    is Boolean -> put("type", "boolean").put("value", value)
                    is Float -> put("type", "float").put("value", value)
                    is Int -> put("type", "int").put("value", value)
                    is Long -> put("type", "long").put("value", value)
                    is String -> put("type", "string").put("value", value)
                    is Set<*> -> {
                        require(value.all { it is String }) { "Unsupported preference type" }
                        put("type", "string_set").put("value", org.json.JSONArray(value.sortedBy { it.toString() }))
                    }
                    else -> error("Unsupported preference type")
                }
            })
        }
    }

    private fun decodePreferences(file: File): JSONObject {
        require(file.isFile) { "Backup settings are missing" }
        return decodePreferences(JSONObject(readLimitedText(file, MAX_PREFERENCES_BYTES)))
    }

    private fun decodePreferences(json: JSONObject): JSONObject = json.apply {
        keys().forEach { key ->
            val item = getJSONObject(key)
            val value = item.get("value")
            when (item.getString("type")) {
                "boolean" -> require(value is Boolean)
                "float" -> require(value is Number && value.toFloat().isFinite())
                "int" -> require(value is Int)
                "long" -> require(value is Int || value is Long)
                "string" -> require(value is String)
                "string_set" -> {
                    require(value is org.json.JSONArray)
                    val array = value
                    repeat(array.length()) { array.getString(it) }
                }
                else -> error("Unsupported preference type")
            }
        }
    }

    private fun applyPreferences(json: JSONObject) {
        val editor = preferences().edit().clear()
        json.keys().forEach { key ->
            val item = json.getJSONObject(key)
            when (item.getString("type")) {
                "boolean" -> editor.putBoolean(key, item.getBoolean("value"))
                "float" -> editor.putFloat(key, item.getDouble("value").toFloat())
                "int" -> editor.putInt(key, item.getInt("value"))
                "long" -> editor.putLong(key, item.getLong("value"))
                "string" -> editor.putString(key, item.getString("value"))
                "string_set" -> item.getJSONArray("value").let { array ->
                    editor.putStringSet(key, MutableList(array.length()) { array.getString(it) }.toSet())
                }
            }
        }
        check(editor.commit()) { "Failed to restore settings" }
    }

    private fun replaceDirectory(source: File, target: File) {
        val incoming = File(target.parentFile, "${target.name}.restore")
        val previous = File(target.parentFile, "${target.name}.previous")
        incoming.deleteRecursively()
        previous.deleteRecursively()
        if (!source.renameTo(incoming)) copyDirectory(source, incoming)
        try {
            if (target.exists() && !target.renameTo(previous)) error("Failed to preserve current data")
            if (!incoming.renameTo(target)) error("Failed to restore data")
            previous.deleteRecursively()
        } catch (error: Throwable) {
            if (!target.exists() && previous.exists()) {
                if (!previous.renameTo(target)) copyDirectory(previous, target)
            }
            incoming.deleteRecursively()
            throw error
        }
    }

    private fun copyDirectory(source: File, target: File) {
        target.mkdirs()
        if (!source.exists()) return
        check(source.copyRecursively(target, overwrite = true)) { "Failed to copy backup data" }
    }

    private fun directorySize(directory: File): Long = if (!directory.exists()) 0L else
        directory.walkTopDown().filter(File::isFile).sumOf(File::length)

    private fun readLimitedText(file: File, maxBytes: Long): String {
        require(file.isFile && file.length() <= maxBytes) { "Backup metadata is too large" }
        return file.readText()
    }

    private fun preferences(): SharedPreferences = PreferenceManager.getDefaultSharedPreferences(app)

    private inline fun <T> withTemporaryDirectory(kind: String, block: (File) -> T): T {
        val directory = File(app.cacheDir, "backup-$kind-${UUID.randomUUID()}").apply { check(mkdirs()) }
        return try {
            block(directory)
        } finally {
            directory.deleteRecursively()
        }
    }

    private const val FORMAT = "hail-backup"
    private const val VERSION = 1
    private const val DATA_DIRECTORY = "v1"
    private const val MANIFEST_ENTRY = "manifest.json"
    private const val PREFERENCES_ENTRY = "preferences.json"
    private const val FILES_ENTRY = "files/v1"
    private const val DATABASE_ENTRY = "databases/app_usage.db"
    private const val MIN_FREE_BYTES = 16L * 1024 * 1024
    private const val MAX_MANIFEST_BYTES = 16L * 1024
    private const val MAX_PREFERENCES_BYTES = 2L * 1024 * 1024
    private const val MAX_DATA_JSON_BYTES = 16L * 1024 * 1024
    private val SQLITE_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
}
