package com.dqggg.autocheckinassistant.scheduler

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.room.Room
import com.dqggg.autocheckinassistant.data.AppDatabase
import com.dqggg.autocheckinassistant.data.CheckinRecordEntity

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
            enabledPlatforms.forEach { platform ->
                database.checkinRecordDao().insert(
                    CheckinRecordEntity(
                        platformId = platform.id,
                        platformName = platform.name,
                        status = "未执行",
                        detail = "调度已触发；实际签到执行器尚未接入，本次未登录或操作平台。"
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
