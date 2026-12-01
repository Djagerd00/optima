package com.optima.optimizer.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "metric_samples", indices = [Index("timestamp")])
data class MetricSampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val batteryLevel: Int,
    val isCharging: Boolean,
    val batteryTempC: Float?,
    val voltageMv: Int?,
    val currentMa: Int?,
    val ramUsedFraction: Float,
    val ramAvailableBytes: Long,
    val storageFreeBytes: Long,
    val storageTotalBytes: Long,
    val cpuFreqLoad: Float?,
    val thermalStatus: Int,
    val cpuTempC: Float?,
)

@Entity(tableName = "scan_records", indices = [Index("timestamp")])
data class ScanRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val durationMs: Long,
    val filesIndexed: Int,
    val reclaimableBytes: Long,
    val largeFilesBytes: Long,
    val duplicatesBytes: Long,
    val oldDownloadsBytes: Long,
    val tempBytes: Long,
    val healthScore: Int?,
    val accessLevel: Int,
)

@Entity(tableName = "cleanup_records", indices = [Index("timestamp")])
data class CleanupRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val itemsCount: Int,
    val freedBytes: Long,
    val method: Int,
    val source: String,
)

@Entity(tableName = "favorite_games")
data class FavoriteGameEntity(
    @PrimaryKey val packageName: String,
    val addedAt: Long,
)

@Entity(tableName = "game_sessions", indices = [Index("startTime")])
data class GameSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val startTime: Long,
    val endTime: Long,
    val maxTempC: Float?,
    val avgTempC: Float?,
    val startBattery: Int,
    val endBattery: Int,
)

@Dao
interface MetricsDao {
    @Insert
    suspend fun insert(sample: MetricSampleEntity)

    @Query("SELECT * FROM metric_samples WHERE timestamp >= :since ORDER BY timestamp ASC")
    fun observeSince(since: Long): Flow<List<MetricSampleEntity>>

    @Query("SELECT * FROM metric_samples WHERE timestamp BETWEEN :from AND :to ORDER BY timestamp ASC")
    suspend fun between(from: Long, to: Long): List<MetricSampleEntity>

    @Query("SELECT MAX(timestamp) FROM metric_samples")
    suspend fun lastTimestamp(): Long?

    @Query("DELETE FROM metric_samples WHERE timestamp < :before")
    suspend fun deleteOlderThan(before: Long)

    @Query("DELETE FROM metric_samples")
    suspend fun clear()
}

@Dao
interface ScanDao {
    @Insert
    suspend fun insert(record: ScanRecordEntity)

    @Query("SELECT * FROM scan_records ORDER BY timestamp DESC LIMIT :limit")
    fun observe(limit: Int): Flow<List<ScanRecordEntity>>

    @Query("SELECT * FROM scan_records WHERE timestamp BETWEEN :from AND :to ORDER BY timestamp ASC")
    suspend fun between(from: Long, to: Long): List<ScanRecordEntity>

    @Query("SELECT * FROM scan_records ORDER BY timestamp DESC LIMIT 1")
    suspend fun last(): ScanRecordEntity?

    @Query("DELETE FROM scan_records WHERE timestamp < :before")
    suspend fun deleteOlderThan(before: Long)

    @Query("DELETE FROM scan_records")
    suspend fun clear()
}

@Dao
interface CleanupDao {
    @Insert
    suspend fun insert(record: CleanupRecordEntity)

    @Query("SELECT * FROM cleanup_records ORDER BY timestamp DESC LIMIT :limit")
    fun observe(limit: Int): Flow<List<CleanupRecordEntity>>

    @Query("SELECT * FROM cleanup_records WHERE timestamp BETWEEN :from AND :to ORDER BY timestamp ASC")
    suspend fun between(from: Long, to: Long): List<CleanupRecordEntity>

    @Query("DELETE FROM cleanup_records WHERE timestamp < :before")
    suspend fun deleteOlderThan(before: Long)

    @Query("DELETE FROM cleanup_records")
    suspend fun clear()
}

@Dao
interface GameDao {
    @Query("SELECT packageName FROM favorite_games ORDER BY addedAt ASC")
    fun observeFavorites(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFavorites(items: List<FavoriteGameEntity>)

    @Query("DELETE FROM favorite_games WHERE packageName = :packageName")
    suspend fun deleteFavorite(packageName: String)

    @Insert
    suspend fun insertSession(session: GameSessionEntity)

    @Query("SELECT * FROM game_sessions ORDER BY startTime DESC LIMIT :limit")
    fun observeSessions(limit: Int): Flow<List<GameSessionEntity>>

    @Query("SELECT * FROM game_sessions WHERE startTime BETWEEN :from AND :to ORDER BY startTime ASC")
    suspend fun sessionsBetween(from: Long, to: Long): List<GameSessionEntity>

    @Query("DELETE FROM game_sessions")
    suspend fun clearSessions()
}

@Database(
    entities = [
        MetricSampleEntity::class,
        ScanRecordEntity::class,
        CleanupRecordEntity::class,
        FavoriteGameEntity::class,
        GameSessionEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class OptimaDatabase : RoomDatabase() {
    abstract fun metricsDao(): MetricsDao
    abstract fun scanDao(): ScanDao
    abstract fun cleanupDao(): CleanupDao
    abstract fun gameDao(): GameDao

    companion object {
        fun create(context: Context): OptimaDatabase =
            Room.databaseBuilder(context, OptimaDatabase::class.java, "optima.db")
                .fallbackToDestructiveMigration()
                .build()
    }
}
