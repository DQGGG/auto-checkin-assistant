package com.dqggg.autocheckinassistant.scheduler

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.room.Room
import com.dqggg.autocheckinassistant.data.AppDatabase
import com.dqggg.autocheckinassistant.data.CheckinRecordEntity
import com.dqggg.autocheckinassistant.scheduler.adapter.CheckinAdapterRegistry

class CheckinWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val database = Room.databaseBuilder(
            applicationContext,
            AppDatabase::class.java,
            "auto-checkin.db"
        ).addMigrations(AppDatabase.MIGRATION_1_2).build()

        return try {
            val enabledPlatforms = database.platformDao().getEnabled()
            for (platform in enabledPlatforms) {
                val result = try {
                    CheckinAdapterRegistry.adapterFor(platform.platformType, applicationContext).execute(platform)
                } catch (error: Exception) {
                    com.dqggg.autocheckinassistant.scheduler.adapter.CheckinAdapterResult(
                        status = "失败",
                        detail = "适配器执行异常：${error.javaClass.simpleName}。未记录账号凭据。"
                    )
                }
                database.checkinRecordDao().insert(
                    CheckinRecordEntity(
                        platformId = platform.id,
                        platformName = platform.name,
                        status = result.status,
                        detail = result.detail
                    )
                )
            }
            Result.success()
        } catch (error: Exception) {
            Result.retry()
        } finally {
            database.close()
        }
    }
}
