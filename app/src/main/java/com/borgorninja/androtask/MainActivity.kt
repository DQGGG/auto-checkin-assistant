package com.borgorninja.androtask

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.borgorninja.androtask.ui.*
import com.borgorninja.androtask.viewmodel.MacroViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: MacroViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLogger.init(applicationContext)
        AppLogger.i("Main", "App started")
        createNotificationChannel()

        if (Settings.canDrawOverlays(this)) {
            val overlayIntent = Intent(this, FloatingOverlayService::class.java)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O)
                startForegroundService(overlayIntent)
            else startService(overlayIntent)
        }

        setContent {
            AndroTaskTheme {
                val nav = rememberNavController()
                NavHost(nav, startDestination = "home") {
                    composable("home")        { HomeScreen(nav, viewModel) }
                    composable("editor/{id}") { back ->
                        val id = back.arguments?.getString("id")?.toLongOrNull() ?: 0L
                        MacroEditorScreen(nav, id, viewModel)
                    }
                    composable("settings")    { SettingsScreen(nav) }
                    composable("onboarding")  { OnboardingScreen(nav) }
                    composable("logs")        { LogScreen(nav) }
                }
            }
        }
        handleScheduledMacroIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleScheduledMacroIntent(intent)
    }

    private fun handleScheduledMacroIntent(source: Intent?) {
        val macroId = source?.getLongExtra(EXTRA_RUN_MACRO_ID, -1L) ?: -1L
        if (macroId < 0L) return
        source?.removeExtra(EXTRA_RUN_MACRO_ID)
        window.decorView.postDelayed({
            AppLogger.i("Schedule", "Starting scheduled macro from notification: " + macroId)
            viewModel.playMacro(macroId)
        }, 450L)
    }

    private fun createNotificationChannel() {
        val ch = NotificationChannel(
            CHANNEL_ID, "AndroTask Overlay", NotificationManager.IMPORTANCE_LOW
        ).apply { description = "Shown while floating bubble is active" }
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    companion object {
        const val CHANNEL_ID = "androtask_overlay"
        const val EXTRA_RUN_MACRO_ID = "run_macro_id"
    }
}
