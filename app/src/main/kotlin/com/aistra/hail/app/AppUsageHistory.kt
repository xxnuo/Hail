package com.aistra.hail.app

import android.system.Os
import androidx.room.Room
import androidx.room.RoomDatabase
import com.aistra.hail.HailApp.Companion.app
import com.aistra.hail.utils.HLog
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.Callable
import java.util.concurrent.Executors

object AppUsageHistory {
    enum class Action(val value: String, internal val code: Int) {
        FREEZE("freeze", 0),
        UNFREEZE("unfreeze", 1),
        LAUNCH("launch", 2)
    }

    enum class Method(val value: String, internal val code: Int) {
        MANUAL("manual", 0),
        AUTO("auto", 1),
        NA("n/a", 2)
    }

    data class Event(
        val packageName: String,
        val timestamp: Long,
        val action: Action,
        val method: Method
    ) {
        val frozen: Boolean?
            get() = when (action) {
                Action.FREEZE -> true
                Action.UNFREEZE -> false
                Action.LAUNCH -> null
            }
    }

    data class AppSummary(
        val packageName: String,
        val launches: Long,
        val freezes: Long,
        val unfreezes: Long,
        val manual: Long,
        val auto: Long,
        val lastLaunch: Long?,
        val lastFreeze: Long?,
        val lastUnfreeze: Long?,
        val latestEventId: Long
    )

    data class Totals(
        val total: Long,
        val launches: Long,
        val freezes: Long,
        val unfreezes: Long
    )

    data class Statistics(
        val apps: List<AppSummary>,
        val totals: Totals
    )

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "app-usage-db")
    }
    private val legacyFile get() = File(app.filesDir, "v1/app_usage.jsonl")
    private var database: AppUsageDatabase? = null
    private val dao get() = database().usageDao()
    @Volatile private var legacyMigrated = false

    fun record(
        packageNames: Collection<String>,
        frozen: Boolean,
        method: Method = Method.MANUAL
    ) = record(packageNames, if (frozen) Action.FREEZE else Action.UNFREEZE, method)

    fun recordLaunch(packageName: String) = record(listOf(packageName), Action.LAUNCH, Method.NA)

    private fun record(
        packageNames: Collection<String>,
        action: Action,
        method: Method = Method.MANUAL
    ) {
        if (packageNames.isEmpty()) return
        val normalizedMethod = when {
            action == Action.LAUNCH -> Method.NA
            method == Method.NA -> Method.MANUAL
            else -> method
        }
        val targets = packageNames.toList()
        val timestamp = System.currentTimeMillis()
        executor.execute {
            runCatching {
                migrateLegacyIfNeeded()
                database().runInTransaction {
                    targets.forEach { persist(Event(it, timestamp, action, normalizedMethod)) }
                }
            }.onFailure(HLog::e)
        }
    }

    fun readStatistics(): Statistics = execute(Statistics(emptyList(), Totals(0, 0, 0, 0))) {
        database().runInTransaction(Callable {
            Statistics(
                dao.readSummaries().map {
                    AppSummary(
                        it.packageName, it.launches, it.freezes, it.unfreezes, it.manual, it.auto,
                        it.lastLaunch, it.lastFreeze, it.lastUnfreeze, it.latestEventId
                    )
                },
                dao.readTotals().let { Totals(it.total, it.launches, it.freezes, it.unfreezes) }
            )
        })
    }

    internal fun exportDatabase(target: File): Boolean = executeThrowing {
        checkpoint()
        copyDatabase(app.getDatabasePath(DATABASE_NAME), target)
        true
    }

    internal fun importDatabase(source: File): Boolean = executeThrowing {
        require(source.isFile && source.length() > 0) { "Invalid usage database" }
        checkpoint()

        val target = app.getDatabasePath(DATABASE_NAME)
        val temporary = File(target.parentFile, "$DATABASE_NAME.restore")
        val previous = File(target.parentFile, "$DATABASE_NAME.previous")
        temporary.delete()
        previous.delete()
        if (!source.renameTo(temporary)) copyDatabase(source, temporary)

        database?.close()
        database = null
        legacyMigrated = false
        File("${target.path}-wal").delete()
        File("${target.path}-shm").delete()
        var previousReady = false
        var importedReady = false
        try {
            Os.rename(target.path, previous.path)
            previousReady = true
            Os.rename(temporary.path, target.path)
            importedReady = true
            val imported = openDatabase()
            database = imported
            previous.delete()
            true
        } catch (error: Throwable) {
            database?.close()
            database = null
            if (previousReady && importedReady) {
                target.delete()
                File("${target.path}-wal").delete()
                File("${target.path}-shm").delete()
            }
            if (previousReady && previous.exists()) restoreDatabase(previous, target)
            throw error
        } finally {
            temporary.delete()
        }
    }

    private fun persist(event: Event, appIds: MutableMap<String, Long>? = null) {
        val appId = appIds?.get(event.packageName) ?: dao.findAppId(event.packageName)
            ?: dao.insertApp(UsageAppEntity(packageName = event.packageName)).let { inserted ->
                if (inserted != -1L) inserted else checkNotNull(dao.findAppId(event.packageName))
            }
        appIds?.put(event.packageName, appId)
        val eventId = dao.insertEvent(UsageEventEntity(
            appId = appId,
            timestamp = event.timestamp,
            action = event.action.code,
            method = event.method.code
        ))
        dao.insertSummary(UsageSummaryEntity(appId))
        dao.updateSummary(appId, eventId, event.timestamp, event.action.code, event.method.code)
    }

    private fun migrateLegacyIfNeeded() {
        if (legacyMigrated) return
        val previousResult = dao.getMetadata(LEGACY_MIGRATION_KEY)?.toIntOrNull()
        val invalidLines = previousResult ?: database().runInTransaction(Callable {
            val appIds = mutableMapOf<String, Long>()
            var invalid = 0
            if (legacyFile.exists()) legacyFile.useLines { lines ->
                lines.forEach { line ->
                    if (line.isBlank()) return@forEach
                    parse(line)?.let { persist(it, appIds) } ?: invalid++
                }
            }
            dao.putMetadata(UsageMetadataEntity(LEGACY_MIGRATION_KEY, invalid.toString()))
            invalid
        })
        legacyMigrated = true
        if (invalidLines > 0) HLog.e(IllegalStateException("Ignored $invalidLines invalid usage records"))
        if (legacyFile.exists() && !legacyBackupFile.exists() && !legacyFile.renameTo(legacyBackupFile)) {
            HLog.e(IllegalStateException("Failed to preserve migrated usage records"))
        }
    }

    private val legacyBackupFile get() = File(legacyFile.parentFile, "app_usage.migrated.jsonl")

    private fun <T> execute(default: T, block: () -> T): T = runCatching {
        executeThrowing(block)
    }.onFailure(HLog::e).getOrDefault(default)

    private fun <T> executeThrowing(block: () -> T): T = try {
        executor.submit<T> {
            migrateLegacyIfNeeded()
            block()
        }.get()
    } catch (error: java.util.concurrent.ExecutionException) {
        throw error.cause ?: error
    }

    private fun database(): AppUsageDatabase = database ?: run {
        val target = app.getDatabasePath(DATABASE_NAME)
        val previous = File(target.parentFile, "$DATABASE_NAME.previous")
        if (!target.exists() && previous.exists()) restoreDatabase(previous, target)
        val opened = runCatching { openDatabase() }.getOrElse { error ->
            if (!previous.exists()) throw error
            target.delete()
            File("${target.path}-wal").delete()
            File("${target.path}-shm").delete()
            restoreDatabase(previous, target)
            openDatabase()
        }
        previous.delete()
        opened.also { database = it }
    }

    private fun createDatabase(): AppUsageDatabase = Room.databaseBuilder(
        app, AppUsageDatabase::class.java, DATABASE_NAME
    ).setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING).build()

    private fun openDatabase(): AppUsageDatabase = createDatabase().also {
        try {
            check(it.openHelper.writableDatabase.isDatabaseIntegrityOk) { "Invalid usage database" }
        } catch (error: Throwable) {
            it.close()
            throw error
        }
    }

    private fun checkpoint() {
        database().openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { cursor ->
            check(!cursor.moveToFirst() || cursor.getInt(0) == 0) { "Usage database is busy" }
        }
    }

    private fun copyDatabase(source: File, target: File) {
        target.parentFile?.mkdirs()
        FileInputStream(source).use { input ->
            FileOutputStream(target).use { output ->
                input.copyTo(output)
                output.fd.sync()
            }
        }
    }

    private fun restoreDatabase(previous: File, target: File) {
        runCatching { Os.rename(previous.path, target.path) }.getOrElse {
            copyDatabase(previous, target)
            previous.delete()
        }
    }

    private fun parse(line: String): Event? = runCatching {
        val json = JSONObject(line)
        val action = Action.entries.firstOrNull { it.value == json.optString(KEY_ACTION) }
            ?: when {
                json.has(KEY_FROZEN) -> if (json.getBoolean(KEY_FROZEN)) Action.FREEZE else Action.UNFREEZE
                else -> return null
            }
        Event(
            packageName = json.getString(KEY_PACKAGE),
            timestamp = json.getLong(KEY_TIMESTAMP),
            action = action,
            method = if (action == Action.LAUNCH) Method.NA else {
                val value = json.optString(KEY_METHOD, Method.MANUAL.value)
                Method.entries.firstOrNull { it.value == value && it != Method.NA } ?: Method.MANUAL
            }
        )
    }.getOrNull()

    private const val KEY_PACKAGE = "package"
    private const val KEY_TIMESTAMP = "timestamp"
    private const val KEY_ACTION = "action"
    private const val KEY_FROZEN = "frozen"
    private const val KEY_METHOD = "method"
    private const val DATABASE_NAME = "app_usage.db"
    private const val LEGACY_MIGRATION_KEY = "jsonl_v1"
}
