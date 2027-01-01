package com.borgorninja.androtask.viewmodel

import android.app.Application
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.borgorninja.androtask.MacroAccessibilityService
import com.borgorninja.androtask.MacroAlarmReceiver
import com.borgorninja.androtask.AppLogger
import com.borgorninja.androtask.data.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class MacroViewModel(app: Application) : AndroidViewModel(app) {

    private val db   = AppDatabase.getDatabase(app)
    private val repo = MacroRepository(db.macroDao())

    // ── Exposed state ─────────────────────────────────────────────────────────
    val macros: StateFlow<List<Macro>> = repo.allMacros
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val macrosWithSteps: StateFlow<List<MacroWithSteps>> = repo.allMacrosWithSteps
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val triggers: StateFlow<List<ScheduledTrigger>> = repo.allTriggers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _currentMacro = MutableStateFlow<MacroWithSteps?>(null)
    val currentMacro: StateFlow<MacroWithSteps?> = _currentMacro

    // ── Macro CRUD ────────────────────────────────────────────────────────────
    fun loadMacro(id: Long) {
        viewModelScope.launch {
            _currentMacro.value = if (id == 0L) null else repo.getMacroWithSteps(id)
        }
    }

    fun saveMacro(
        name: String, description: String,
        loopCount: Int, loopDelay: Long,
        speedMultiplier: Float,
        steps: List<MacroStep>,
        macroId: Long = 0L,
        onDone: (Long) -> Unit = {}
    ) {
        viewModelScope.launch {
            // Fix #1: deprecated defaultDisplay.getRealMetrics
            val wm = getApplication<Application>().getSystemService(WindowManager::class.java)
            val (w, h) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val b = wm.currentWindowMetrics.bounds
                Pair(b.width(), b.height())
            } else {
                @Suppress("DEPRECATION")
                val dm = DisplayMetrics().also { wm.defaultDisplay.getRealMetrics(it) }
                Pair(dm.widthPixels, dm.heightPixels)
            }

            val macro = Macro(
                id              = macroId,
                name            = name,
                description     = description,
                loopCount       = loopCount,
                loopDelay       = loopDelay,
                speedMultiplier = speedMultiplier,
                recordedWidth   = w,
                recordedHeight  = h
            )
            val id = if (macroId == 0L) repo.saveMacro(macro, steps)
                     else { repo.updateMacro(macro, steps); macroId }
            onDone(id)
        }
    }

    fun deleteMacro(id: Long) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val triggers = repo.getTriggersListForMacro(id)
            triggers.forEach { MacroAlarmReceiver.cancel(app, it.id, it.macroId) }
            repo.deleteTriggersForMacro(id)
            repo.deleteMacro(id)
            AppLogger.i("Schedule", "Deleted macro and cancelled " + triggers.size + " schedules: " + id)
        }
    }

    // Keep Android alarms in sync with the macro's enabled state.
    fun setMacroEnabled(id: Long, enabled: Boolean) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val triggers = repo.getTriggersListForMacro(id)
            if (enabled) {
                triggers.forEach { t ->
                    MacroAlarmReceiver.schedule(app, t.id, t.macroId, t.hourOfDay, t.minute, t.repeatDays)
                }
            } else {
                triggers.forEach { t -> MacroAlarmReceiver.cancel(app, t.id, t.macroId) }
            }
            repo.setMacroEnabled(id, enabled)
            AppLogger.i("Schedule", if (enabled) "Re-armed schedules for macro " + id else "Cancelled schedules for disabled macro " + id)
        }
    }

    /**
     * Creates the known Zero Run check-in flow using accessibility text conditions.
     * The flow pauses safely if the expected page or confirmation text is not found.
     */
    fun createZeroRunTemplate(onDone: (Long) -> Unit = {}) {
        viewModelScope.launch {
            val existing = macrosWithSteps.value.firstOrNull { it.macro.name == "零跑自动签到" }
            val target = "com.dahua.leapmotor"
            // Only explicit sign-in states count as evidence. "赚能量" may be a
            // persistent navigation label and must never be treated as success.
            val steps = listOf(
                MacroStep(macroId = 0, stepIndex = 0, type = StepType.WAIT,
                    duration = 20000L, targetPackage = target, nodeText = "我的"),
                MacroStep(macroId = 0, stepIndex = 1, type = StepType.TAP,
                    targetPackage = target, nodeText = "我的"),
                MacroStep(macroId = 0, stepIndex = 2, type = StepType.WAIT,
                    duration = 20000L, targetPackage = target,
                    nodeText = "立即签到|已签到|签到成功"),
                MacroStep(macroId = 0, stepIndex = 3, type = StepType.TAP,
                    targetPackage = target, nodeText = "立即签到"),
                MacroStep(macroId = 0, stepIndex = 4, type = StepType.WAIT,
                    duration = 30000L, targetPackage = target,
                    nodeText = "签到成功|已签到"),
                MacroStep(macroId = 0, stepIndex = 5, type = StepType.BACK)
            )
            val id = if (existing == null) {
                repo.saveMacro(
                    Macro(name = "零跑自动签到", description = "进入我的页面；仅以明确的签到成功或已签到提示确认结果"),
                    steps
                )
            } else {
                repo.updateMacro(
                    existing.macro.copy(description = "进入我的页面；仅以明确的签到成功或已签到提示确认结果"),
                    steps
                )
                existing.macro.id
            }
            AppLogger.i("CheckIn", "零跑自动签到流程已更新：不再将「赚能量」作为成功依据")
            onDone(id)
        }
    }

    // ── Playback ──────────────────────────────────────────────────────────────
    fun playMacro(macroId: Long, startFromStep: Int = 0) {
        viewModelScope.launch {
            val mws = repo.getMacroWithSteps(macroId) ?: return@launch
            if (!mws.macro.isEnabled) {
                AppLogger.w("Play", "Skipped disabled macro: " + mws.macro.name)
                return@launch
            }
            var svc: MacroAccessibilityService? = null
            for (attempt in 0 until 30) {
                svc = MacroAccessibilityService.instance
                if (svc != null) break
                kotlinx.coroutines.delay(300)
            }
            val service = svc
            if (service == null) {
                AppLogger.e("Play", "Accessibility service is not connected; playback cancelled")
                return@launch
            }
            val targetPackage = mws.steps.firstOrNull { it.targetPackage.isNotBlank() }?.targetPackage
            val appContext = getApplication<Application>()
            if (android.provider.Settings.canDrawOverlays(appContext)) {
                try {
                    val overlayIntent = android.content.Intent(appContext, com.borgorninja.androtask.FloatingOverlayService::class.java)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) appContext.startForegroundService(overlayIntent)
                    else appContext.startService(overlayIntent)
                } catch (e: Exception) {
                    AppLogger.w("Play", "Unable to start floating status control: " + e.message)
                }
            }
            if (targetPackage != null) {
                val launchIntent = appContext.packageManager.getLaunchIntentForPackage(targetPackage)
                if (launchIntent == null) {
                    AppLogger.e("Play", "Target app is not installed: " + targetPackage)
                    return@launch
                }
                try {
                    launchIntent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    appContext.startActivity(launchIntent)
                } catch (e: Exception) {
                    AppLogger.e("Play", "Unable to launch target app: " + e.message)
                    return@launch
                }
                var foreground = false
                for (attempt in 0 until 20) {
                    kotlinx.coroutines.delay(300)
                    val root = service.rootInActiveWindow
                    val isTargetForeground = try {
                        root?.packageName?.toString() == targetPackage
                    } finally {
                        root?.recycle()
                    }
                    if (isTargetForeground) {
                        foreground = true
                        break
                    }
                }
                if (!foreground) {
                    AppLogger.e("Play", "Safe pause: target app did not become foreground: " + targetPackage)
                    return@launch
                }
            }
            service.playSteps(
                steps           = mws.steps,
                loopCount       = mws.macro.loopCount,
                loopDelay       = mws.macro.loopDelay,
                speedMultiplier = mws.macro.speedMultiplier,
                recordedWidth   = mws.macro.recordedWidth,
                recordedHeight  = mws.macro.recordedHeight,
                startFromIndex  = startFromStep
            )
        }
    }

    // ── Scheduling ────────────────────────────────────────────────────────────
    fun addTrigger(t: ScheduledTrigger, onDone: (Long) -> Unit = {}) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val id = repo.addTrigger(t)
            MacroAlarmReceiver.schedule(app, id, t.macroId, t.hourOfDay, t.minute, t.repeatDays)
            AppLogger.i("Schedule", "Scheduled trigger saved for macro " + t.macroId)
            onDone(id)
        }
    }
    fun removeTrigger(trigger: ScheduledTrigger) {
        viewModelScope.launch {
            MacroAlarmReceiver.cancel(getApplication<Application>(), trigger.id, trigger.macroId)
            repo.removeTrigger(trigger.id)
            AppLogger.i("Schedule", "Scheduled trigger cancelled: " + trigger.id)
        }
    }
    fun getTriggersForMacro(id: Long): Flow<List<ScheduledTrigger>> =
        repo.getTriggersForMacro(id)

    // ── Export / Import ───────────────────────────────────────────────────────
    fun exportMacroJson(id: Long, cb: (String) -> Unit) {
        viewModelScope.launch {
            val mws = repo.getMacroWithSteps(id) ?: return@launch
            cb(repo.exportToJson(mws.macro, mws.steps))
        }
    }
    fun exportAllJson(cb: (String) -> Unit) {
        viewModelScope.launch { cb(repo.exportAllToJson(macrosWithSteps.value)) }
    }
    fun importJson(json: String, cb: (Int) -> Unit) {
        viewModelScope.launch {
            val n = try { repo.importAllFromJson(json) }
                    catch (_: Exception) {
                        try { repo.importFromJson(json); 1 }
                        catch (_: Exception) { 0 }
                    }
            cb(n)
        }
    }
}
