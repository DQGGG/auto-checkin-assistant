package com.borgorninja.androtask

import android.app.Application

class AutoCheckinApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLogger.init(this)
        AppLogger.i("Application", "应用进程已启动")
    }
}
