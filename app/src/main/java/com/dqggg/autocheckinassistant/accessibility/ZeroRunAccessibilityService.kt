package com.dqggg.autocheckinassistant.accessibility

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject

/** User-controlled semantic recorder/replayer restricted to the Leapmotor app. */
class ZeroRunAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var replayBusy = false

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        if (e.packageName?.toString() != TARGET_PACKAGE) return
        val prefs = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        when (prefs.getString(KEY_MODE, MODE_IDLE)) {
            MODE_RECORD -> if (e.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) recordClick(e)
            MODE_REPLAY -> if (!replayBusy) {
                replayBusy = true
                handler.postDelayed({ performNextRecordedClick() }, 650)
            }
        }
    }

    private fun recordClick(event: AccessibilityEvent) {
        val source = event.source ?: return
        val viewId = source.viewIdResourceName.orEmpty()
        val text = source.text?.toString().orEmpty().take(160)
        val description = source.contentDescription?.toString().orEmpty().take(160)
        if (viewId.isBlank() && text.isBlank() && description.isBlank()) {
            source.recycle()
            return
        }
        val prefs = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        val steps = try { JSONArray(prefs.getString(KEY_STEPS, "[]")) } catch (_: Exception) { JSONArray() }
        steps.put(JSONObject().apply { put("viewId", viewId); put("text", text); put("description", description) })
        prefs.edit().putString(KEY_STEPS, steps.toString()).putInt(KEY_STEP_COUNT, steps.length()).apply()
        source.recycle()
    }

    private fun performNextRecordedClick() {
        val prefs = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        val steps = try { JSONArray(prefs.getString(KEY_STEPS, "[]")) } catch (_: Exception) { JSONArray() }
        val cursor = prefs.getInt(KEY_CURSOR, 0)
        if (cursor >= steps.length()) {
            prefs.edit().putString(KEY_MODE, MODE_IDLE)
                .putString(KEY_RESULT, "回放步骤已执行完毕；请人工确认零跑 App 是否显示签到成功。").apply()
            replayBusy = false
            return
        }
        val step = steps.optJSONObject(cursor)
        val root = rootInActiveWindow
        if (step == null || root == null) { stopReplay("当前页面无法读取，回放已暂停。"); return }
        val target = findMatchingNode(root, step)
        if (target == null || !target.isClickable) {
            target?.recycle()
            root.recycle()
            stopReplay("第 ${cursor + 1} 步未找到匹配的可点击控件，已安全暂停；没有尝试坐标点击。")
            return
        }
        val clicked = target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        target.recycle()
        root.recycle()
        if (!clicked) { stopReplay("第 ${cursor + 1} 步控件拒绝点击，已暂停。"); return }
        prefs.edit().putInt(KEY_CURSOR, cursor + 1).apply()
        handler.postDelayed({ performNextRecordedClick() }, 900)
    }

    private fun findMatchingNode(root: AccessibilityNodeInfo, step: JSONObject): AccessibilityNodeInfo? {
        val wantedId = step.optString("viewId")
        val wantedText = step.optString("text")
        val wantedDescription = step.optString("description")
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val idMatch = wantedId.isNotBlank() && node.viewIdResourceName == wantedId
            val textMatch = wantedText.isNotBlank() && node.text?.toString() == wantedText
            val descriptionMatch = wantedDescription.isNotBlank() && node.contentDescription?.toString() == wantedDescription
            if (node.isEnabled && node.isClickable && (idMatch || textMatch || descriptionMatch)) {
                queue.forEach { it.recycle() }
                return node
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
            if (node !== root) node.recycle()
        }
        return null
    }

    private fun stopReplay(message: String) {
        getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
            .putString(KEY_MODE, MODE_IDLE).putString(KEY_RESULT, message).apply()
        replayBusy = false
    }

    override fun onInterrupt() { stopReplay("无障碍服务被系统中断。") }

    companion object {
        const val TARGET_PACKAGE = "com.dahua.leapmotor"
        const val PREFERENCES = "zero_run_accessibility"
        const val KEY_LAST_SEEN = "last_foreground_seen_at"
        const val KEY_EVER_SEEN = "target_app_seen"
        const val KEY_MODE = "workflow_mode"
        const val KEY_STEPS = "workflow_steps"
        const val KEY_STEP_COUNT = "workflow_step_count"
        const val KEY_CURSOR = "workflow_cursor"
        const val KEY_RESULT = "workflow_result"
        const val MODE_IDLE = "idle"
        const val MODE_RECORD = "record"
        const val MODE_REPLAY = "replay"
    }
}
