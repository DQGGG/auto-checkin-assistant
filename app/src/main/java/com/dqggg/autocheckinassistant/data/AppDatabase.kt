package com.dqggg.autocheckinassistant.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "platforms")
data class PlatformEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val platformType: String,
    val entryUrl: String,
    val enabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "checkin_records")
data class CheckinRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val platformId: Long,
    val platformName: String,
    val status: String,
    val detail: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface PlatformDao {
    @Query("SELECT * FROM platforms ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<PlatformEntity>>

    @Query("SELECT * FROM platforms WHERE enabled = 1 ORDER BY createdAt DESC")
    suspend fun getEnabled(): List<PlatformEntity>

    @Insert
    suspend fun insert(platform: PlatformEntity)

    @Update
    suspend fun update(platform: PlatformEntity)

    @Delete
    suspend fun delete(platform: PlatformEntity)
}

@Dao
interface CheckinRecordDao {
    @Query("SELECT * FROM checkin_records ORDER BY createdAt DESC LIMIT 200")
    fun observeRecent(): Flow<List<CheckinRecordEntity>>

    @Insert
    suspend fun insert(record: CheckinRecordEntity)
}

@Database(entities = [PlatformEntity::class, CheckinRecordEntity::class], version = 2, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun platformDao(): PlatformDao
    abstract fun checkinRecordDao(): CheckinRecordDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS checkin_records (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, platformId INTEGER NOT NULL, platformName TEXT NOT NULL, status TEXT NOT NULL, detail TEXT NOT NULL, createdAt INTEGER NOT NULL)"
                )
            }
        }
    }
}
