package com.dqggg.autocheckinassistant.accessibility

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.os.Handler
import android.os.Looper
import android.content.SharedPreferences
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject

/** User-controlled semantic recorder/replayer restricted to the Leapmotor app. */
class ZeroRunAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var replayBusy = false
    private var overlayView: LinearLayout? = null
    private var overlayStatus: TextView? = null
    private var dragX = 0
    private var dragY = 0
    private val modeListener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (key == KEY_MODE && prefs.getString(KEY_MODE, MODE_IDLE) == MODE_IDLE) {
            handler.post { handler.removeCallbacksAndMessages(null); replayBusy = false; hideOverlay() }
        }
    }

    override fun onCreate() {
        super.onCreate()
        getSharedPreferences(PREFERENCES, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(modeListener)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        if (e.packageName?.toString() != TARGET_PACKAGE) return
        val prefs = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        // Keep a local timestamp so the manual check can verify that the target app really reached foreground.
        prefs.edit().putLong(KEY_LAST_SEEN, System.currentTimeMillis()).putBoolean(KEY_EVER_SEEN, true).apply()
        val mode = prefs.getString(KEY_MODE, MODE_IDLE)
        if (mode == MODE_IDLE) hideOverlay() else showOrUpdateOverlay(mode ?: MODE_IDLE)
        when (mode) {
            MODE_RECORD -> if (e.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) recordClick(e)
            MODE_REPLAY -> if (!replayBusy) {
                replayBusy = true
                handler.postDelayed({ performNextRecordedClick() }, 650)
            }
        }
    }

    private fun recordClick(event: AccessibilityEvent) {
        val source = event.source ?: return
        try {
            // Click events can expose a text child instead of the actual clickable control.
            var candidate: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(source)
            while (candidate != null && !candidate.isClickable) {
                val parent = candidate.parent
                candidate.recycle()
                candidate = parent
            }
            val target = candidate ?: return
            val viewId = target.viewIdResourceName.orEmpty()
            val text = target.text?.toString().orEmpty().take(160)
            val description = target.contentDescription?.toString().orEmpty().take(160)
            if ((viewId.isBlank() && text.isBlank() && description.isBlank()) || isSensitiveAction(viewId, text, description)) { target.recycle(); return }
            val prefs = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
            val steps = try { JSONArray(prefs.getString(KEY_STEPS, "[]")) } catch (_: Exception) { JSONArray() }
            val selector = JSONObject().apply { put("viewId", viewId); put("text", text); put("description", description) }
            val previous = steps.optJSONObject(steps.length() - 1)
            if (previous == null || previous.toString() != selector.toString()) {
                steps.put(selector)
                prefs.edit().putString(KEY_STEPS, steps.toString()).putInt(KEY_STEP_COUNT, steps.length()).apply()
                updateOverlayText("正在录制 · 已记录 " + steps.length() + " 步")
            }
            target.recycle()
        } finally { source.recycle() }
    }

    private fun isSensitiveAction(viewId: String, text: String, description: String): Boolean {
        val value = "$viewId $text $description".lowercase()
        val blocked = listOf(
            "车辆", "车控", "空调", "解锁", "上锁", "车窗", "后备箱", "寻车",
            "启动", "远程控制", "充电", "支付", "付款", "充值", "订单", "银行卡",
            "密码", "验证码", "删除", "注销", "退出登录"
        )
        return blocked.any { value.contains(it) }
    }

    private fun performNextRecordedClick() {
        val prefs = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        // Re-check the user-controlled mode before every queued step so a stop cannot be followed by another click.
        if (prefs.getString(KEY_MODE, MODE_IDLE) != MODE_REPLAY) {
            handler.removeCallbacksAndMessages(null)
            replayBusy = false
            hideOverlay()
            return
        }
        val steps = try { JSONArray(prefs.getString(KEY_STEPS, "[]")) } catch (_: Exception) { JSONArray() }
        val cursor = prefs.getInt(KEY_CURSOR, 0)
        if (cursor >= steps.length()) {
            prefs.edit().putString(KEY_MODE, MODE_IDLE)
                .putString(KEY_RESULT, "回放步骤已执行完毕；请人工确认零跑 App 是否显示签到成功。").apply()
            replayBusy = false
            hideOverlay()
            return
        }
        val step = steps.optJSONObject(cursor)
        if (step == null || isSensitiveAction(
                step.optString("viewId"), step.optString("text"), step.optString("description")
            )) {
            stopReplay("第 ${cursor + 1} 步涉及受保护操作或步骤无效，已安全暂停。")
            return
        }
        val root = rootInActiveWindow
        if (root == null) { stopReplay("当前页面无法读取，回放已暂停。"); return }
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
        updateOverlayText("正在回放 · ${cursor + 1}/${steps.length()}")
        handler.postDelayed({ performNextRecordedClick() }, 900)
    }

    private fun findMatchingNode(root: AccessibilityNodeInfo, step: JSONObject): AccessibilityNodeInfo? {
        val wantedId = step.optString("viewId")
        val wantedText = step.optString("text")
        val wantedDescription = step.optString("description")
        val matches = mutableListOf<AccessibilityNodeInfo>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(AccessibilityNodeInfo.obtain(root))
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val idMatch = wantedId.isNotBlank() && node.viewIdResourceName == wantedId
            val textMatch = wantedId.isBlank() && wantedText.isNotBlank() && node.text?.toString() == wantedText
            val descriptionMatch = wantedId.isBlank() && wantedDescription.isNotBlank() && node.contentDescription?.toString() == wantedDescription
            if (node.isEnabled && node.isClickable && (idMatch || textMatch || descriptionMatch)) {
                matches.add(node)
            } else {
                for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
                node.recycle()
            }
        }
        // Ambiguous selectors must never trigger a guessed click.
        if (matches.size != 1) {
            matches.forEach { it.recycle() }
            return null
        }
        return matches.single()
    }

    private fun stopReplay(message: String) {
        getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
            .putString(KEY_MODE, MODE_IDLE).putString(KEY_RESULT, message).apply()
        handler.removeCallbacksAndMessages(null)
        replayBusy = false
        hideOverlay()
    }

    override fun onInterrupt() { stopReplay("无障碍服务被系统中断。") }

    override fun onDestroy() { getSharedPreferences(PREFERENCES, MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(modeListener); handler.removeCallbacksAndMessages(null); replayBusy = false; hideOverlay(); super.onDestroy() }


    private fun showOrUpdateOverlay(mode: String) {
        if (!android.provider.Settings.canDrawOverlays(this)) return
        val prefs = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        val total = prefs.getInt(KEY_STEP_COUNT, 0)
        val cursor = prefs.getInt(KEY_CURSOR, 0)
        val label = if (mode == MODE_RECORD) "正在录制 · 已记录 $total 步" else "正在回放 · ${minOf(cursor + 1, maxOf(total, 1))}/$total"
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        if (overlayView != null) { updateOverlayText(label); return }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(18, 12, 14, 12)
            background = GradientDrawable().apply { setColor(Color.rgb(25, 48, 48)); cornerRadius = 48f; setStroke(2, Color.rgb(70, 150, 130)) }
        }
        val status = TextView(this).apply { text = label; setTextColor(Color.WHITE); textSize = 13f; setPadding(0, 0, 14, 0) }
        val stop = TextView(this).apply {
            text = "停止"; setTextColor(Color.WHITE); textSize = 13f; setPadding(12, 5, 12, 5)
            background = GradientDrawable().apply { setColor(Color.rgb(183, 104, 55)); cornerRadius = 28f }
            setOnClickListener {
                prefs.edit().putString(KEY_MODE, MODE_IDLE).putString(KEY_RESULT, "已通过悬浮窗手动停止。").apply()
                handler.removeCallbacksAndMessages(null)
                replayBusy = false
                hideOverlay()
            }
        }
        container.addView(status); container.addView(stop)
        val params = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.END; x = 18; y = 180 }
        status.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> { dragX = event.rawX.toInt() - params.x; dragY = event.rawY.toInt() - params.y; true }
                MotionEvent.ACTION_MOVE -> { params.x = (event.rawX.toInt() - dragX).coerceAtLeast(0); params.y = (event.rawY.toInt() - dragY).coerceAtLeast(0); try { wm.updateViewLayout(container, params) } catch (_: Exception) {}; true }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }
        try { wm.addView(container, params); overlayView = container; overlayStatus = status } catch (_: Exception) { }
    }

    private fun updateOverlayText(value: String) { handler.post { overlayStatus?.text = value } }

    private fun hideOverlay() {
        val view = overlayView ?: return
        try { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(view) } catch (_: Exception) { }
        overlayView = null; overlayStatus = null
    }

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
