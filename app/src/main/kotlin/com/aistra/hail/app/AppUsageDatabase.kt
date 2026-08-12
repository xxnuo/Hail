package com.aistra.hail.app

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase

@Entity(
    tableName = "usage_apps",
    indices = [Index(value = ["package_name"], unique = true)]
)
data class UsageAppEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "package_name") val packageName: String
)

@Entity(
    tableName = "usage_events",
    foreignKeys = [ForeignKey(
        entity = UsageAppEntity::class,
        parentColumns = ["id"],
        childColumns = ["app_id"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index(value = ["app_id", "timestamp_ms"])]
)
data class UsageEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "app_id") val appId: Long,
    @ColumnInfo(name = "timestamp_ms") val timestamp: Long,
    val action: Int,
    val method: Int
)

@Entity(
    tableName = "usage_summaries",
    foreignKeys = [ForeignKey(
        entity = UsageAppEntity::class,
        parentColumns = ["id"],
        childColumns = ["app_id"],
        onDelete = ForeignKey.CASCADE
    )]
)
data class UsageSummaryEntity(
    @PrimaryKey @ColumnInfo(name = "app_id") val appId: Long,
    @ColumnInfo(name = "launch_count") val launchCount: Long = 0,
    @ColumnInfo(name = "manual_freeze_count") val manualFreezeCount: Long = 0,
    @ColumnInfo(name = "auto_freeze_count") val autoFreezeCount: Long = 0,
    @ColumnInfo(name = "manual_unfreeze_count") val manualUnfreezeCount: Long = 0,
    @ColumnInfo(name = "auto_unfreeze_count") val autoUnfreezeCount: Long = 0,
    @ColumnInfo(name = "last_launch_ms") val lastLaunch: Long? = null,
    @ColumnInfo(name = "last_freeze_ms") val lastFreeze: Long? = null,
    @ColumnInfo(name = "last_unfreeze_ms") val lastUnfreeze: Long? = null,
    @ColumnInfo(name = "latest_event_id") val latestEventId: Long = 0
)

@Entity(tableName = "usage_metadata")
data class UsageMetadataEntity(
    @PrimaryKey val key: String,
    val value: String
)

data class UsageSummaryRow(
    @ColumnInfo(name = "package_name") val packageName: String,
    val launches: Long,
    val freezes: Long,
    val unfreezes: Long,
    val manual: Long,
    val auto: Long,
    @ColumnInfo(name = "last_launch_ms") val lastLaunch: Long?,
    @ColumnInfo(name = "last_freeze_ms") val lastFreeze: Long?,
    @ColumnInfo(name = "last_unfreeze_ms") val lastUnfreeze: Long?,
    @ColumnInfo(name = "latest_event_id") val latestEventId: Long
)

data class UsageTotalsRow(
    val total: Long,
    val launches: Long,
    val freezes: Long,
    val unfreezes: Long
)

@Dao
interface AppUsageDao {
    @Query("SELECT id FROM usage_apps WHERE package_name = :packageName")
    fun findAppId(packageName: String): Long?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertApp(app: UsageAppEntity): Long

    @Insert
    fun insertEvent(event: UsageEventEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertSummary(summary: UsageSummaryEntity)

    @Query(
        """
        UPDATE usage_summaries SET
            launch_count = launch_count + CASE WHEN :action = 2 THEN 1 ELSE 0 END,
            manual_freeze_count = manual_freeze_count +
                CASE WHEN :action = 0 AND :method = 0 THEN 1 ELSE 0 END,
            auto_freeze_count = auto_freeze_count +
                CASE WHEN :action = 0 AND :method = 1 THEN 1 ELSE 0 END,
            manual_unfreeze_count = manual_unfreeze_count +
                CASE WHEN :action = 1 AND :method = 0 THEN 1 ELSE 0 END,
            auto_unfreeze_count = auto_unfreeze_count +
                CASE WHEN :action = 1 AND :method = 1 THEN 1 ELSE 0 END,
            last_launch_ms = CASE
                WHEN :action = 2 AND (last_launch_ms IS NULL OR last_launch_ms < :timestamp)
                THEN :timestamp ELSE last_launch_ms END,
            last_freeze_ms = CASE
                WHEN :action = 0 AND (last_freeze_ms IS NULL OR last_freeze_ms < :timestamp)
                THEN :timestamp ELSE last_freeze_ms END,
            last_unfreeze_ms = CASE
                WHEN :action = 1 AND (last_unfreeze_ms IS NULL OR last_unfreeze_ms < :timestamp)
                THEN :timestamp ELSE last_unfreeze_ms END,
            latest_event_id = :eventId
        WHERE app_id = :appId
        """
    )
    fun updateSummary(appId: Long, eventId: Long, timestamp: Long, action: Int, method: Int)

    @Query(
        """
        SELECT a.package_name,
            s.launch_count AS launches,
            s.manual_freeze_count + s.auto_freeze_count AS freezes,
            s.manual_unfreeze_count + s.auto_unfreeze_count AS unfreezes,
            s.manual_freeze_count + s.manual_unfreeze_count AS manual,
            s.auto_freeze_count + s.auto_unfreeze_count AS auto,
            s.last_launch_ms, s.last_freeze_ms, s.last_unfreeze_ms, s.latest_event_id
        FROM usage_summaries s
        JOIN usage_apps a ON a.id = s.app_id
        ORDER BY s.latest_event_id DESC
        """
    )
    fun readSummaries(): List<UsageSummaryRow>

    @Query(
        """
        SELECT COALESCE(SUM(launch_count + manual_freeze_count + auto_freeze_count +
            manual_unfreeze_count + auto_unfreeze_count), 0) AS total,
            COALESCE(SUM(launch_count), 0) AS launches,
            COALESCE(SUM(manual_freeze_count + auto_freeze_count), 0) AS freezes,
            COALESCE(SUM(manual_unfreeze_count + auto_unfreeze_count), 0) AS unfreezes
        FROM usage_summaries
        """
    )
    fun readTotals(): UsageTotalsRow

    @Query("SELECT value FROM usage_metadata WHERE `key` = :key")
    fun getMetadata(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun putMetadata(metadata: UsageMetadataEntity)
}

@Database(
    entities = [
        UsageAppEntity::class,
        UsageEventEntity::class,
        UsageSummaryEntity::class,
        UsageMetadataEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class AppUsageDatabase : RoomDatabase() {
    abstract fun usageDao(): AppUsageDao
}
