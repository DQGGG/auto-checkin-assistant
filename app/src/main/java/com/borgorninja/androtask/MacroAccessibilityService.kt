package com.borgorninja.androtask

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.borgorninja.androtask.data.MacroStep
import com.borgorninja.androtask.data.StepType
import kotlinx.coroutines.*
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.resume

class MacroAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile var instance: MacroAccessibilityService? = null
            private set
        @Volatile var isRecording: Boolean = false
        val recordedSteps = CopyOnWriteArrayList<MacroStep>()
        @Volatile var isPlaying: Boolean = false
        @Volatile var currentStepNumber: Int = 0
        @Volatile var currentStepTotal: Int = 0
        @Volatile var currentStepDescription: String = ""
    }

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastRecordedAt: Long = 0L
    @Volatile private var lastMatchedConditionText: String? = null

    override fun onServiceConnected() {
        instance = this
        AppLogger.i("A11y", "无障碍服务已连接")
    }
    override fun onInterrupt() { AppLogger.w("A11y", "Service interrupted") }
    override fun onDestroy() {
        instance = null; releaseWakeLock(); scope.cancel()
        AppLogger.i("A11y", "Service destroyed")
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) { if (isRecording) AppLogger.w("Capture", "收到空无障碍事件"); return }
        if (!isRecording || isPlaying) return
        if (event.eventType != AccessibilityEvent.TYPE_VIEW_CLICKED &&
            event.eventType != AccessibilityEvent.TYPE_VIEW_LONG_CLICKED &&
            event.eventType != AccessibilityEvent.TYPE_VIEW_SCROLLED &&
            event.eventType != AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) return
        val targetPackage = getSharedPreferences("automation_prefs", Context.MODE_PRIVATE)
            .getString("selected_target_package", null).orEmpty()
        val eventPackage = event.packageName?.toString().orEmpty()
        if (targetPackage.isBlank()) { AppLogger.w("Capture", "事件未处理：尚未选择目标应用"); return }
        if (eventPackage != targetPackage) { AppLogger.d("Capture", "忽略其他应用事件：$eventPackage；目标：$targetPackage"); return }
        AppLogger.d("Capture", "收到目标应用事件 type=${event.eventType} package=$eventPackage")
        val sourceNode = event.source ?: run { AppLogger.w("Capture", "目标应用事件没有 source 节点，无法读取控件"); return }
        var actionNode: AccessibilityNodeInfo? = null
        try {
            // Capture completed text-field values for replay, but never store password fields.
            if (event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
                if (sourceNode.isPassword || !sourceNode.isEditable) return
                val value = sourceNode.text?.toString().orEmpty()
                val viewId = sourceNode.viewIdResourceName.orEmpty()
                val className = sourceNode.className?.toString().orEmpty()
                val bounds = android.graphics.Rect()
                sourceNode.getBoundsInScreen(bounds)
                val centerX = bounds.centerX().toFloat()
                val centerY = bounds.centerY().toFloat()
                val now = System.currentTimeMillis()
                val previous = recordedSteps.lastOrNull()
                val sameField = previous?.type == StepType.TYPE_TEXT &&
                    previous.targetPackage == targetPackage &&
                    previous.viewId == viewId &&
                    previous.className == className &&
                    kotlin.math.abs(previous.x - centerX) < 8f &&
                    kotlin.math.abs(previous.y - centerY) < 8f
                if (sameField) {
                    recordedSteps[recordedSteps.lastIndex] = previous!!.copy(text = value)
                } else {
                    recordedSteps.add(MacroStep(
                        macroId = 0, stepIndex = recordedSteps.size,
                        type = StepType.TYPE_TEXT, text = value,
                        x = centerX, y = centerY,
                        targetPackage = targetPackage, viewId = viewId,
                        className = className
                    ))
                }
                lastRecordedAt = now
                AppLogger.i("Record", "Captured text input (" + value.length + " characters); password fields excluded")
                return
            }
            var candidate: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(sourceNode)
            val isScrollEvent = event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED
            var ancestorDepth = 0
            while (candidate != null && ancestorDepth < 8) {
                val current = candidate!!
                val actionable = if (isScrollEvent) current.isScrollable else current.isClickable
                if (actionable) break
                val parent = current.parent
                current.recycle()
                candidate = parent
                ancestorDepth++
            }
            actionNode = candidate
            AppLogger.d("Capture", "已搜索可操作控件，祖先层级=$ancestorDepth")
            val node = actionNode ?: return
            val validActionNode = if (isScrollEvent) node.isScrollable else node.isClickable
            if (!validActionNode) {
                AppLogger.w("Record", "Ignored event: no actionable accessibility ancestor")
                return
            }
            val bounds = android.graphics.Rect()
            node.getBoundsInScreen(bounds)
            fun hasSelector(candidate: AccessibilityNodeInfo): Boolean =
                !candidate.viewIdResourceName.isNullOrBlank() ||
                    !candidate.text.isNullOrBlank() ||
                    !candidate.contentDescription.isNullOrBlank()
            fun findDescendantSelector(parent: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
                if (depth <= 0) return null
                for (index in 0 until parent.childCount) {
                    val child = parent.getChild(index) ?: continue
                    val found = try {
                        if (hasSelector(child)) AccessibilityNodeInfo.obtain(child)
                        else findDescendantSelector(child, depth - 1)
                    } finally {
                        child.recycle()
                    }
                    if (found != null) return found
                }
                return null
            }
            // Clickable containers often have no label themselves; their visible "我的"
            // text is exposed by a child node. Save that child selector and resolve its
            // clickable ancestor again during playback.
            val descendantSelector = if (hasSelector(node)) null else findDescendantSelector(node, 5)
            val selectorNode = descendantSelector ?: node
            try {
                val nodeText = selectorNode.text?.toString().orEmpty()
                val description = selectorNode.contentDescription?.toString().orEmpty()
                val viewId = selectorNode.viewIdResourceName.orEmpty()
                val className = selectorNode.className?.toString().orEmpty()
                if (viewId.isBlank() && nodeText.isBlank() && description.isBlank()) {
                    AppLogger.w("Capture", "点击事件未记录：可点击容器及其子控件均没有 resourceId、文本或描述")
                    return
                }
                val now = System.currentTimeMillis()
                recordedSteps.add(MacroStep(
                    macroId = 0, stepIndex = recordedSteps.size,
                    type = when (event.eventType) {
                        AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> StepType.LONG_PRESS
                        AccessibilityEvent.TYPE_VIEW_SCROLLED -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && event.scrollDeltaY < 0) StepType.SCROLL_UP else StepType.SCROLL_DOWN
                        else -> StepType.TAP
                    },
                    x = bounds.centerX().toFloat(), y = bounds.centerY().toFloat(),
                    delayBefore = if (recordedSteps.isEmpty()) 0L else (now - lastRecordedAt).coerceIn(0L, 60000L),
                    targetPackage = targetPackage, viewId = viewId, nodeText = nodeText,
                    contentDescription = description, className = className
                ))
                lastRecordedAt = now
                AppLogger.i("Record", "已捕获语义操作 type=${event.eventType} 控件=" + (viewId.ifBlank { nodeText.ifBlank { description } }) + "；当前步骤数=${recordedSteps.size}")
                FloatingOverlayService.instance?.refreshStatusNotification()
            } finally {
                descendantSelector?.recycle()
            }
        } catch (e: Exception) {
            AppLogger.e("Capture", "无障碍事件捕获异常：${e.javaClass.simpleName}: ${e.message}")
        } finally {
            actionNode?.recycle()
            sourceNode.recycle()
        }
    }

    // ── Playback ──────────────────────────────────────────────────────────────
    fun playSteps(
        steps: List<MacroStep>,
        loopCount: Int,
        loopDelay: Long,
        speedMultiplier: Float = 1f,
        recordedWidth: Int    = 0,
        recordedHeight: Int   = 0,
        startFromIndex: Int   = 0
    ) {
        if (steps.isEmpty()) {
            AppLogger.w("Play", "playSteps called with empty list — nothing to do")
            return
        }
        if (isPlaying) {
            AppLogger.w("Play", "Playback request ignored: another macro is already running")
            return
        }
        isPlaying = true
        lastMatchedConditionText = null
        currentStepNumber = 0
        currentStepTotal = steps.size
        currentStepDescription = "正在准备任务"
        FloatingOverlayService.instance?.refreshStatusNotification()
        if (steps.any { it.targetPackage == "com.dahua.leapmotor" }) {
            AppLogger.i("CheckIn", "本次零跑签到任务已启动，正在核验当前页面状态")
        }
        scope.launch {
            acquireWakeLock()
            var playbackCompleted = false
            AppLogger.i("Play", "Playback started — ${steps.size} steps, loops=$loopCount, speed=${speedMultiplier}x")
            try {
                val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val (sw, sh) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val b = wm.currentWindowMetrics.bounds
                    Pair(b.width().toFloat(), b.height().toFloat())
                } else {
                    @Suppress("DEPRECATION")
                    val dm = DisplayMetrics().also { wm.defaultDisplay.getRealMetrics(it) }
                    Pair(dm.widthPixels.toFloat(), dm.heightPixels.toFloat())
                }
                val scaleX = if (recordedWidth  > 0) sw / recordedWidth  else 1f
                val scaleY = if (recordedHeight > 0) sh / recordedHeight else 1f
                AppLogger.d("Play", "Screen ${sw.toInt()}x${sh.toInt()}  recorded ${recordedWidth}x${recordedHeight}  scale=(${scaleX},${scaleY})")

                val ordered = steps.sortedBy { it.stepIndex }.drop(startFromIndex)
                val loops   = if (loopCount <= 0) 1 else loopCount

                repeat(loops) { iter ->
                    AppLogger.d("Play", "Loop ${iter+1}/$loops")
                    for ((i, step) in ordered.withIndex()) {
                        if (!isPlaying) {
                            AppLogger.i("Play", "Playback stopped at step ${i+1}")
                            return@launch
                        }
                        currentStepNumber = i + 1
                        currentStepDescription = describeStep(step)
                        FloatingOverlayService.instance?.refreshStatusNotification()
                        val delayMs = step.delayBefore.coerceAtLeast(0L)
                        if (delayMs > 0) { AppLogger.d("Play", "Delay ${delayMs}ms"); delay(delayMs) }
                        if (!isPlaying) {
                            AppLogger.i("Play", "Playback stopped before step ${step.stepIndex + 1}")
                            return@launch
                        }
                        dispatchStep(step, scaleX, scaleY, speedMultiplier)
                        if (!isPlaying) {
                            AppLogger.w("Play", "Playback aborted after step ${step.stepIndex + 1}; an action failed or playback was stopped")
                            return@launch
                        }
                    }
                    if (iter < loops - 1 && loopDelay > 0) delay(loopDelay)
                }
                playbackCompleted = true
                AppLogger.i("Play", "Playback finished normally")
            } catch (e: Exception) {
                AppLogger.e("Play", "Playback exception: ${e.javaClass.simpleName}: ${e.message}")
            } finally {
                isPlaying = false
                currentStepDescription = if (playbackCompleted) "任务执行结束" else "任务已停止或中断"
                currentStepNumber = 0
                currentStepTotal = 0
                FloatingOverlayService.instance?.refreshStatusNotification()
                releaseWakeLock()
            }
        }
    }

    private fun describeStep(step: MacroStep): String {
        val target = step.nodeText.ifBlank { step.contentDescription }.ifBlank { step.viewId }
        return when (step.type) {
            StepType.WAIT -> if (target.isNotBlank()) "等待页面出现「$target」" else "等待指定时间"
            StepType.TAP -> if (target.isNotBlank()) "点击「$target」" else "执行点击操作"
            StepType.LONG_PRESS -> if (target.isNotBlank()) "长按「$target」" else "执行长按操作"
            StepType.SWIPE -> "执行滑动操作"
            StepType.SCROLL_UP -> "向上滚动页面"
            StepType.SCROLL_DOWN -> "向下滚动页面"
            StepType.PINCH -> "执行缩放手势"
            StepType.TYPE_TEXT -> "填写文本（不显示输入内容）"
            StepType.BACK -> "返回上一页"
            StepType.HOME -> "返回手机桌面"
            StepType.RECENTS -> "打开最近任务"
            StepType.NOTIFICATIONS -> "打开通知栏"
            StepType.VOLUME_UP -> "调高音量"
            StepType.VOLUME_DOWN -> "调低音量"
        }
    }
    fun stopPlayback() {
        isPlaying = false
        FloatingOverlayService.instance?.refreshStatusNotification()
        AppLogger.i("Play", "stopPlayback() called")
    }
    fun replayStep(step: MacroStep) { scope.launch { dispatchStep(step, 1f, 1f, 1f) } }

    // ── Gesture dispatch ──────────────────────────────────────────────────────
    private suspend fun dispatchStep(step: MacroStep, sx: Float, sy: Float, sp: Float) {
        val dur   = (step.duration / sp).toLong().coerceAtLeast(50L)
        val x     = step.x  * sx; val y  = step.y  * sy
        val x2    = step.x2 * sx; val y2 = step.y2 * sy

        AppLogger.d("Dispatch", "${step.type}  (${x.toInt()},${y.toInt()})" +
            (if (step.type==StepType.SWIPE||step.type==StepType.PINCH) "→(${x2.toInt()},${y2.toInt()})" else "") +
            "  dur=${dur}ms  scale=(${sx},${sy})")

        when (step.type) {
            StepType.WAIT -> {
                if (step.targetPackage.isNotBlank() && step.nodeText.isNotBlank()) {
                    val found = waitForSemanticText(step.targetPackage, step.nodeText, step.duration.coerceIn(1000L, 60000L))
                    if (found == null) {
                        AppLogger.e("Play", "Safe pause at step ${step.stepIndex + 1}: timed out waiting for text [${step.nodeText}]")
                        if (step.targetPackage == "com.dahua.leapmotor" &&
                            (step.nodeText.contains("签到成功") || step.nodeText.contains("已签到"))) {
                            AppLogger.e("CheckIn", "签到结果无法确认：未检测到「签到成功」或「已签到」明确提示，已安全停止")
                        } else if (step.targetPackage == "com.dahua.leapmotor") {
                            AppLogger.e("CheckIn", "无法确认零跑签到页面状态，已安全停止；未推断签到成功")
                        }
                        isPlaying = false
                    } else {
                        lastMatchedConditionText = found
                        if (step.targetPackage == "com.dahua.leapmotor" &&
                            (found == "签到成功" || found == "已签到")) {
                            AppLogger.i("CheckIn", "零跑签到结果：检测到明确状态「${found}」")
                        } else {
                            AppLogger.i("CheckIn", "页面条件已满足：${found}")
                        }
                    }
                } else {
                    AppLogger.d("Dispatch","Wait ${dur}ms")
                    delay(dur)
                }
            }

            StepType.TAP, StepType.LONG_PRESS -> {
                if (step.type == StepType.TAP && step.nodeText == "立即签到" &&
                    lastMatchedConditionText in setOf("已签到", "签到成功")) {
                    AppLogger.i("CheckIn", "已检测到明确的已签到状态，跳过重复签到点击")
                    return
                }
                if (step.targetPackage.isNotBlank()) {
                    val result = performSemanticAction(step)
                    if (result != "success") {
                        AppLogger.e("Play", "Safe pause at step " + (step.stepIndex + 1) + ": " + result)
                        isPlaying = false
                    } else if (step.type == StepType.TAP &&
                        step.targetPackage == "com.dahua.leapmotor" &&
                        step.nodeText == "立即签到") {
                        AppLogger.i("CheckIn", "已点击「立即签到」，正在等待明确的签到结果提示")
                    }
                    delay(100)
                    return
                }
                val realDur = if (step.type == StepType.LONG_PRESS) maxOf(dur, 600L) else dur
                val path = Path().apply { moveTo(x, y) }
                val result = dispatchGestureAwait(
                    GestureDescription.Builder()
                        .addStroke(GestureDescription.StrokeDescription(path, 0, realDur)).build()
                )
                AppLogger.d("Dispatch", "→ ${step.type} result=$result")
                if (result != "completed") {
                    AppLogger.e("Play", "Gesture failed at step ${step.stepIndex + 1}: $result")
                    isPlaying = false
                }
                delay(80)
            }

            StepType.SWIPE, StepType.PINCH,
            StepType.SCROLL_UP, StepType.SCROLL_DOWN -> {
                if (step.targetPackage.isNotBlank()) {
                    val result = performSemanticAction(step)
                    if (result != "success") {
                        AppLogger.e("Play", "Safe pause at step " + (step.stepIndex + 1) + ": " + result)
                        isPlaying = false
                    }
                    delay(100)
                    return
                }
                val path = Path().apply { moveTo(x, y); lineTo(x2, y2) }
                val result = dispatchGestureAwait(
                    GestureDescription.Builder()
                        .addStroke(GestureDescription.StrokeDescription(path, 0, dur)).build()
                )
                AppLogger.d("Dispatch", "→ SWIPE result=$result")
                if (result != "completed") {
                    AppLogger.e("Play", "Gesture failed at step ${step.stepIndex + 1}: $result")
                    isPlaying = false
                }
                delay(50)
            }

            StepType.BACK -> {
                val ok = performGlobalAction(GLOBAL_ACTION_BACK)
                AppLogger.d("Dispatch","BACK ok=$ok"); delay(200)
            }
            StepType.HOME -> {
                val ok = performGlobalAction(GLOBAL_ACTION_HOME)
                AppLogger.d("Dispatch","HOME ok=$ok"); delay(300)
            }
            StepType.RECENTS -> {
                val ok = performGlobalAction(GLOBAL_ACTION_RECENTS)
                AppLogger.d("Dispatch","RECENTS ok=$ok"); delay(300)
            }
            StepType.NOTIFICATIONS -> {
                val ok = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
                AppLogger.d("Dispatch","NOTIFICATIONS ok=$ok"); delay(300)
            }

            StepType.VOLUME_UP, StepType.VOLUME_DOWN -> {
                val am  = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val dir = if (step.type==StepType.VOLUME_UP) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
                am.adjustVolume(dir, AudioManager.FLAG_SHOW_UI)
                AppLogger.d("Dispatch","VOLUME ${step.type}"); delay(100)
            }

            StepType.TYPE_TEXT -> {
                val root = rootInActiveWindow
                if (root == null) {
                    AppLogger.e("Play", "Safe pause: no active window for text input")
                    isPlaying = false
                    return
                }
                try {
                    if (step.targetPackage.isNotBlank() &&
                        root.packageName?.toString() != step.targetPackage) {
                        AppLogger.e("Play", "Safe pause: refusing to type outside target app")
                        isPlaying = false
                        return
                    }
                    val node = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                    if (node != null) {
                        try {
                            if (node.isPassword) {
                                AppLogger.e("Play", "Safe pause: refusing to replay text into a password field")
                                isPlaying = false
                                return
                            }
                            val args = Bundle().apply {
                                putString(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, step.text)
                            }
                            val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                            AppLogger.d("Dispatch", "TYPE_TEXT ok=$ok; characters=${step.text.length}; content omitted")
                            if (!ok) isPlaying = false
                        } finally {
                            node.recycle()
                        }
                    } else {
                        AppLogger.e("Play", "Safe pause: no focused input node found")
                        isPlaying = false
                    }
                } finally {
                    root.recycle()
                }
                delay(150)
            }
        }
    }

    private suspend fun waitForSemanticText(targetPackage: String, alternatives: String, timeoutMs: Long): String? {
        val candidates = alternatives.split("|").map { it.trim() }.filter { it.isNotBlank() }.toSet()
        if (candidates.isEmpty()) return null
        val deadline = System.currentTimeMillis() + timeoutMs
        while (isPlaying && System.currentTimeMillis() < deadline) {
            val root = rootInActiveWindow
            if (root != null) {
                try {
                    if (root.packageName?.toString() != targetPackage) {
                        delay(250)
                        continue
                    }
                    fun findText(node: AccessibilityNodeInfo): String? {
                        val text = node.text?.toString().orEmpty()
                        if (text in candidates) return text
                        val description = node.contentDescription?.toString().orEmpty()
                        if (description in candidates) return description
                        for (index in 0 until node.childCount) {
                            val child = node.getChild(index) ?: continue
                            val found = try { findText(child) } finally { child.recycle() }
                            if (found != null) return found
                        }
                        return null
                    }
                    val found = findText(root)
                    if (found != null) return found
                } finally {
                    root.recycle()
                }
            }
            delay(250)
        }
        return null
    }

    private fun performSemanticAction(step: MacroStep): String {
        val root = rootInActiveWindow ?: return "no active accessibility window"
        try {
            if (root.packageName?.toString() != step.targetPackage) return "target app is not foreground"
            val matches = mutableListOf<AccessibilityNodeInfo>()
            val matchKeys = mutableSetOf<String>()
            val scrollAction = step.type == StepType.SCROLL_UP || step.type == StepType.SCROLL_DOWN
            fun isActionable(node: AccessibilityNodeInfo): Boolean =
                if (scrollAction) node.isScrollable else node.isClickable
            fun selectorMatches(node: AccessibilityNodeInfo): Boolean {
                val idMatch = step.viewId.isNotBlank() && node.viewIdResourceName == step.viewId
                val textCandidates = step.nodeText.split("|").map { it.trim() }.filter { it.isNotBlank() }
                val descriptionCandidates = step.contentDescription.split("|").map { it.trim() }.filter { it.isNotBlank() }
                val textMatch = textCandidates.any { node.text?.toString() == it }
                val descriptionMatch = descriptionCandidates.any { node.contentDescription?.toString() == it }
                return idMatch || textMatch || descriptionMatch
            }
            fun addActionableAncestor(selector: AccessibilityNodeInfo) {
                var current: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(selector)
                var depth = 0
                while (current != null && depth <= 8) {
                    val candidate = current
                    if (isActionable(candidate)) {
                        val bounds = android.graphics.Rect()
                        candidate.getBoundsInScreen(bounds)
                        val key = bounds.flattenToString() + "|" +
                            candidate.className?.toString().orEmpty() + "|" +
                            candidate.viewIdResourceName.orEmpty()
                        if (matchKeys.add(key)) matches.add(AccessibilityNodeInfo.obtain(candidate))
                        candidate.recycle()
                        return
                    }
                    val parent = candidate.parent
                    candidate.recycle()
                    current = parent
                    depth++
                }
            }
            fun collect(node: AccessibilityNodeInfo) {
                val classMatches = step.className.isBlank() ||
                    node.className?.toString() == step.className
                if (classMatches && selectorMatches(node)) addActionableAncestor(node)
                for (index in 0 until node.childCount) {
                    val child = node.getChild(index) ?: continue
                    try { collect(child) } finally { child.recycle() }
                }
            }
            collect(root)
            try {
                if (matches.isEmpty()) return "control not found (including clickable ancestor)"
                if (matches.size != 1) return "ambiguous control match (" + matches.size + ")"
                val action = when (step.type) {
                    StepType.LONG_PRESS -> AccessibilityNodeInfo.ACTION_LONG_CLICK
                    StepType.SCROLL_UP -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                    StepType.SCROLL_DOWN -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    else -> AccessibilityNodeInfo.ACTION_CLICK
                }
                return if (matches[0].performAction(action)) "success" else "accessibility action rejected"
            } finally {
                matches.forEach { it.recycle() }
            }
        } finally {
            root.recycle()
        }
    }

    /**
     * Dispatches a gesture and waits for the result callback.
     * Returns a string describing the outcome for logging.
     * Timeout of 3s prevents hanging on OEM devices where the callback never fires.
     */
    private suspend fun dispatchGestureAwait(gesture: GestureDescription): String {
        val result = withTimeoutOrNull(3_000L) {
            suspendCancellableCoroutine { cont ->
                val dispatched = dispatchGesture(gesture, object : GestureResultCallback() {
                    override fun onCompleted(g: GestureDescription?) {
                        if (cont.isActive) cont.resume("completed")
                    }
                    override fun onCancelled(g: GestureDescription?) {
                        if (cont.isActive) cont.resume("cancelled")
                    }
                }, null)
                if (!dispatched && cont.isActive) {
                    AppLogger.w("Dispatch", "dispatchGesture() returned false — service may not be ready")
                    cont.resume("dispatch_returned_false")
                }
            }
        } ?: "timeout_3s"
        if (result != "completed")
            AppLogger.w("Dispatch", "Gesture not completed: $result")
        return result
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AndroTask::Playback")
                .apply { acquire(30 * 60 * 1000L) }
            AppLogger.d("Play", "Wake lock acquired")
        } catch (e: Exception) {
            AppLogger.w("Play", "Wake lock failed: ${e.message}")
        }
    }

    private fun releaseWakeLock() {
        try { wakeLock?.takeIf { it.isHeld }?.release(); AppLogger.d("Play","Wake lock released") }
        catch (e: Exception) { AppLogger.w("Play","Wake lock release failed: ${e.message}") }
        wakeLock = null
    }
}
