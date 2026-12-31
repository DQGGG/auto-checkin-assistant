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

@Dao
interface PlatformDao {
    @Query("SELECT * FROM platforms ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<PlatformEntity>>

    @Insert
    suspend fun insert(platform: PlatformEntity)

    @Update
    suspend fun update(platform: PlatformEntity)

    @Delete
    suspend fun delete(platform: PlatformEntity)
}

@Database(entities = [PlatformEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun platformDao(): PlatformDao
}
