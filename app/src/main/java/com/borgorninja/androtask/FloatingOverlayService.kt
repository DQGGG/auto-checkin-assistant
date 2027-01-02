package com.borgorninja.androtask

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.*
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.*
import android.widget.TextView
import android.graphics.drawable.GradientDrawable
import androidx.core.app.NotificationCompat
import com.borgorninja.androtask.data.MacroStep
import com.borgorninja.androtask.data.StepType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.abs
import kotlin.math.hypot

class FloatingOverlayService : Service() {

    private lateinit var wm: WindowManager
    private var bubbleView:      View? = null
    private var statusPanelView: TextView? = null
    private var statusPanelLp: WindowManager.LayoutParams? = null
    private var overlayView:     View? = null
    private var coordPickerView: View? = null
    private var isRecording = false
    private val statusHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val statusRefresh = object : Runnable {
        override fun run() {
            bubbleView?.invalidate()
            refreshStatusPanel()
            statusHandler.postDelayed(this, 500L)
        }
    }

    // Touch tracking
    private var downRawX  = 0f; private var downRawY  = 0f
    private var lastRawX  = 0f; private var lastRawY  = 0f   // updated on every MOVE
    private var downTime  = 0L
    private var totalPathLen = 0f   // accumulated distance across all MOVE events

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        AppLogger.i("Overlay", "Service created")
        val notif = buildNotif()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
        if (Settings.canDrawOverlays(this)) showBubble()
        else AppLogger.w("Overlay", "Draw-over-apps permission not granted — bubble not shown")
        statusHandler.post(statusRefresh)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.getStringExtra(CMD)) {
            CMD_START       -> startRecording()
            CMD_STOP        -> stopRecordingAndHide()
            CMD_TOGGLE      -> when { MacroAccessibilityService.isPlaying -> MacroAccessibilityService.instance?.stopPlayback(); isRecording -> stopRecordingAndHide(); else -> startRecording() }
            CMD_DISMISS     -> { AppLogger.i("Overlay", "Dismissed by user"); stopRecordingAndHide(); stopSelf() }
            CMD_PICK_START  -> showCoordPicker(intent.getStringExtra(EXTRA_PICK_FIELD) ?: FIELD_XY)
            CMD_PICK_CANCEL -> hideCoordPicker()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        statusHandler.removeCallbacks(statusRefresh)
        MacroAccessibilityService.isRecording = false
        removeStatusPanel(); removeBubble(); removeOverlay(); hideCoordPicker()
        if (instance === this) instance = null
        AppLogger.i("Overlay", "Service destroyed")
        super.onDestroy()
    }

    // ── Notification ──────────────────────────────────────────────────────────
    private fun buildNotif(): Notification {
        val togglePi  = pi(0, CMD_TOGGLE)
        val dismissPi = pi(1, CMD_DISMISS)
        val builder   = NotificationCompat.Builder(this, MainActivity.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(when { isRecording -> "正在录制操作"; MacroAccessibilityService.isPlaying -> "自动任务运行中"; else -> "自动签到助手已就绪" })
            .setContentText(
                when {
                    isRecording -> "已记录 ${MacroAccessibilityService.recordedSteps.size} 项，点击悬浮球停止录制"
                    MacroAccessibilityService.isPlaying -> "第 ${MacroAccessibilityService.currentStepNumber}/${MacroAccessibilityService.currentStepTotal} 步：${MacroAccessibilityService.currentStepDescription}"
                    else -> "悬浮控制球已启用，点击开始录制"
                }
            )
            .setContentIntent(togglePi)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_delete, "Dismiss bubble", dismissPi)
        if (isRecording)
            builder.addAction(android.R.drawable.ic_media_pause, "Stop recording", pi(2, CMD_STOP))
        return builder.build()
    }

    private fun pi(req: Int, cmd: String) = PendingIntent.getService(
        this, req,
        Intent(this, FloatingOverlayService::class.java).putExtra(CMD, cmd),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun refreshStatusNotification() {
        if (!::wm.isInitialized) return
        runCatching {
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                .notify(NOTIF_ID, buildNotif())
        }.onFailure { AppLogger.w("Overlay", "Notification refresh failed: ${it.message}") }
    }

    private fun refreshNotif() = refreshStatusNotification()

    // ── Bubble ────────────────────────────────────────────────────────────────
    private fun showBubble() {
        if (bubbleView != null) return
        val px = (68 * resources.displayMetrics.density).toInt()
        val lp = baseLp(px, px).apply { gravity = Gravity.TOP or Gravity.START; x = 16; y = 320 }
        val v  = BubbleView(this)
        setupDrag(v, lp) { if (MacroAccessibilityService.isPlaying) MacroAccessibilityService.instance?.stopPlayback() else if (isRecording) stopRecordingAndHide() else startRecording() }
        wm.addView(v, lp); bubbleView = v
        showStatusPanel()
    }

    private fun showStatusPanel() {
        if (statusPanelView != null) return
        val density = resources.displayMetrics.density
        val panel = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.WHITE)
            setPadding((10 * density).toInt(), (8 * density).toInt(), (10 * density).toInt(), (8 * density).toInt())
            background = GradientDrawable().apply {
                setColor(Color.argb(225, 25, 30, 38))
                cornerRadius = 12f * density
                setStroke((1 * density).toInt(), Color.argb(150, 255, 255, 255))
            }
            visibility = View.GONE
        }
        val lp = baseLp((238 * density).toInt(), WindowManager.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.START
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            x = (92 * density).toInt()
            y = (320 * density).toInt()
        }
        wm.addView(panel, lp)
        statusPanelView = panel
        statusPanelLp = lp
    }

    private fun refreshStatusPanel() {
        val panel = statusPanelView ?: return
        val bubble = bubbleView ?: return
        val bubbleLp = bubble.layoutParams as? WindowManager.LayoutParams ?: return
        val playing = MacroAccessibilityService.isPlaying
        val recording = isRecording
        if (!playing && !recording) {
            panel.visibility = View.GONE
            return
        }
        val density = resources.displayMetrics.density
        panel.text = if (playing) {
            "第 ${MacroAccessibilityService.currentStepNumber}/${MacroAccessibilityService.currentStepTotal} 步\n${MacroAccessibilityService.currentStepDescription}"
        } else {
            "正在录制操作\n已记录 ${MacroAccessibilityService.recordedSteps.size} 项"
        }
        panel.visibility = View.VISIBLE
        val lp = statusPanelLp ?: return
        val panelWidth = (238 * density).toInt()
        val screenWidth = resources.displayMetrics.widthPixels
        val bubbleWidth = bubble.width.takeIf { it > 0 } ?: (68 * density).toInt()
        val rightX = bubbleLp.x + bubbleWidth + (8 * density).toInt()
        lp.x = if (rightX + panelWidth < screenWidth) rightX else (bubbleLp.x - panelWidth - (8 * density).toInt()).coerceAtLeast(0)
        lp.y = bubbleLp.y.coerceAtLeast(0)
        runCatching { wm.updateViewLayout(panel, lp) }
    }

    private fun removeStatusPanel() {
        statusPanelView?.let { runCatching { wm.removeView(it) } }
        statusPanelView = null
        statusPanelLp = null
    }
    private fun removeBubble() {
        bubbleView?.let { runCatching { wm.removeView(it) }; bubbleView = null }
    }

    private fun bringBubbleToFront() {
        val old = bubbleView ?: return
        val oldLp = old.layoutParams as WindowManager.LayoutParams
        runCatching { wm.removeView(old) }; bubbleView = null
        val px = (68 * resources.displayMetrics.density).toInt()
        val lp = baseLp(px, px).apply { gravity = oldLp.gravity; x = oldLp.x; y = oldLp.y }
        val v  = BubbleView(this)
        setupDrag(v, lp) { if (MacroAccessibilityService.isPlaying) MacroAccessibilityService.instance?.stopPlayback() else if (isRecording) stopRecordingAndHide() else startRecording() }
        wm.addView(v, lp); bubbleView = v
    }

    // ── Recording ─────────────────────────────────────────────────────────────
    private fun startRecording() {
        if (isRecording || MacroAccessibilityService.isPlaying) return
        isRecording = true
        MacroAccessibilityService.isRecording = true
        MacroAccessibilityService.recordedSteps.clear()
        AppLogger.i("Record", "Recording started — passive accessibility capture")
        bubbleView?.invalidate()
        refreshNotif()
        // Do not install a full-screen touch overlay: it would intercept the target app's input.
        bringBubbleToFront()
    }

    private fun stopRecordingAndHide() {
        isRecording = false
        MacroAccessibilityService.isRecording = false
        removeOverlay(); hideCoordPicker()
        bringBubbleToFront()
        AppLogger.i("Record", "Recording stopped — ${MacroAccessibilityService.recordedSteps.size} steps captured")
        refreshNotif()
    }

    // ── Capture overlay ───────────────────────────────────────────────────────
    private fun showOverlay() {
        if (overlayView != null) return
        val v = object : View(this) {
            private val tint   = Paint().apply { color = Color.argb(18, 220, 0, 0) }
            private val border = Paint().apply {
                color = Color.argb(130, 220, 0, 0); style = Paint.Style.STROKE; strokeWidth = 6f
            }
            private val info   = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(180, 255, 255, 255); textSize = 38f; textAlign = Paint.Align.CENTER
                setShadowLayer(4f, 2f, 2f, Color.BLACK)
            }
            override fun onDraw(c: Canvas) {
                c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), tint)
                c.drawRect(3f, 3f, width - 3f, height - 3f, border)
                val cnt = MacroAccessibilityService.recordedSteps.size
                c.drawText(
                    if (cnt == 0) "Recording — perform your gestures"
                    else "Recording — $cnt step${if (cnt == 1) "" else "s"} captured",
                    width / 2f, height * 0.08f, info
                )
            }
            override fun onTouchEvent(ev: MotionEvent): Boolean {
                handleRecordTouch(ev); invalidate(); return true
            }
        }
        val lp = baseLp(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            // FLAG_LAYOUT_IN_SCREEN: overlay starts at true (0,0) — matches dispatchGesture coords
            flags = flags or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
        wm.addView(v, lp); overlayView = v
        AppLogger.d("Overlay", "Capture overlay added (LAYOUT_IN_SCREEN)")
    }

    private fun removeOverlay() {
        overlayView?.let { runCatching { wm.removeView(it) }; overlayView = null }
    }

    /**
     * Gesture capture — fixed:
     * 1. Uses rawX/rawY (screen-absolute) so recorded coords match dispatchGesture coords.
     * 2. Tracks ACTION_MOVE so swipe endpoint is always accurate even for fast gestures.
     * 3. Handles ACTION_CANCEL (fired for navigation-gesture-area swipes on Android 10+).
     * 4. Does NOT call replayStep — that caused an infinite tap-spam loop because the
     *    injected gesture was delivered back to this overlay (it's the topmost window).
     *    Gestures are recorded and replayed later via MacroAccessibilityService.playSteps().
     */
    private fun handleRecordTouch(ev: MotionEvent) {
        when (ev.actionMasked) {

            MotionEvent.ACTION_DOWN -> {
                downRawX    = ev.rawX; downRawY = ev.rawY
                lastRawX    = ev.rawX; lastRawY = ev.rawY
                totalPathLen = 0f
                downTime    = System.currentTimeMillis()
                AppLogger.d("Record", "DOWN  raw=(${ev.rawX.toInt()}, ${ev.rawY.toInt()})")
            }

            MotionEvent.ACTION_MOVE -> {
                // Accumulate total travel distance — detects swipes even if finger ends near start
                totalPathLen += hypot(ev.rawX - lastRawX, ev.rawY - lastRawY)
                lastRawX = ev.rawX; lastRawY = ev.rawY
            }

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                val endX = lastRawX;  val endY = lastRawY   // last known position
                val dur  = (System.currentTimeMillis() - downTime).coerceIn(50L, 10_000L)
                // dx/dy from true start to true end (for direction)
                val dx   = endX - downRawX; val dy = endY - downRawY
                val directDist = hypot(dx, dy)

                // Use total path length to detect swipe (catches circular/wavy gestures too)
                val isSwipe = totalPathLen > 40f

                val idx  = MacroAccessibilityService.recordedSteps.size
                val step = when {
                    isSwipe -> {
                        AppLogger.i("Record",
                            "SWIPE  (${downRawX.toInt()},${downRawY.toInt()})→" +
                            "(${endX.toInt()},${endY.toInt()})  path=${totalPathLen.toInt()}px  " +
                            "direct=${directDist.toInt()}px  dur=${dur}ms  " +
                            "ev=${if(ev.actionMasked==MotionEvent.ACTION_CANCEL)"CANCEL" else "UP"}")
                        MacroStep(
                            macroId = 0, stepIndex = idx, type = StepType.SWIPE,
                            x = downRawX, y = downRawY,
                            x2 = endX,    y2 = endY,
                            duration = dur.coerceIn(100L, 3_000L)
                        )
                    }
                    dur >= 500L -> {
                        AppLogger.i("Record",
                            "LONG_PRESS  (${downRawX.toInt()},${downRawY.toInt()})  dur=${dur}ms")
                        MacroStep(
                            macroId = 0, stepIndex = idx, type = StepType.LONG_PRESS,
                            x = downRawX, y = downRawY,
                            duration = dur.coerceIn(600L, 5_000L)
                        )
                    }
                    else -> {
                        AppLogger.i("Record",
                            "TAP  (${downRawX.toInt()},${downRawY.toInt()})  dur=${dur}ms")
                        MacroStep(
                            macroId = 0, stepIndex = idx, type = StepType.TAP,
                            x = downRawX, y = downRawY, duration = 100L
                        )
                    }
                }
                MacroAccessibilityService.recordedSteps.add(step)
                refreshNotif()

                // Reset accumulators
                totalPathLen = 0f
            }
        }
    }

    // ── Coord picker ──────────────────────────────────────────────────────────
    private fun showCoordPicker(field: String) {
        if (coordPickerView != null) return
        val dm = resources.displayMetrics
        var pickX = dm.widthPixels / 2f; var pickY = dm.heightPixels / 2f
        var lastRX = 0f; var lastRY = 0f

        val view = object : View(this) {
            val bg      = Paint().apply { color = Color.argb(80,0,0,0) }
            val grid    = Paint().apply { color = Color.argb(30,255,255,255); strokeWidth=1f }
            val cross   = Paint().apply { color = Color.argb(200,0,200,255); strokeWidth=2f }
            val dot     = Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.argb(60,0,200,255) }
            val dotEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color=Color.argb(255,0,200,255);style=Paint.Style.STROKE;strokeWidth=3f }
            val lbl     = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color=Color.WHITE;textSize=44f;textAlign=Paint.Align.CENTER
                setShadowLayer(4f,2f,2f,Color.BLACK) }
            val btn     = Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.argb(220,30,30,30) }
            val btnSet  = Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.argb(220,0,140,200) }
            val btnTxt  = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color=Color.WHITE;textSize=40f;textAlign=Paint.Align.CENTER
                setShadowLayer(3f,1f,1f,Color.BLACK) }

            override fun onDraw(c: Canvas) {
                val w=width.toFloat();val h=height.toFloat()
                c.drawRect(0f,0f,w,h,bg)
                var gx=0f;while(gx<w){c.drawLine(gx,0f,gx,h,grid);gx+=100f}
                var gy=0f;while(gy<h){c.drawLine(0f,gy,w,gy,grid);gy+=100f}
                c.drawLine(pickX,0f,pickX,h,cross);c.drawLine(0f,pickY,w,pickY,cross)
                c.drawCircle(pickX,pickY,36f,dot);c.drawCircle(pickX,pickY,36f,dotEdge)
                val ly=if(pickY>h*0.8f)pickY-55f else pickY+70f
                c.drawText("(${pickX.toInt()}, ${pickY.toInt()})",pickX,ly,lbl)
                val bw=260f;val bh=90f;val m=36f;val by=h-bh-m
                c.drawRoundRect(m,by,m+bw,by+bh,18f,18f,btn)
                c.drawText("Cancel",m+bw/2,by+bh*0.65f,btnTxt)
                val sx=w-m-bw
                c.drawRoundRect(sx,by,sx+bw,by+bh,18f,18f,btnSet)
                c.drawText("Set",sx+bw/2,by+bh*0.65f,btnTxt)
            }
            override fun onTouchEvent(ev: MotionEvent): Boolean {
                val w=width.toFloat();val h=height.toFloat()
                val bw=260f;val bh=90f;val m=36f;val by=h-bh-m
                when(ev.action){
                    MotionEvent.ACTION_DOWN->{lastRX=ev.rawX;lastRY=ev.rawY}
                    MotionEvent.ACTION_MOVE->{
                        pickX=(pickX+ev.rawX-lastRX).coerceIn(0f,w)
                        pickY=(pickY+ev.rawY-lastRY).coerceIn(0f,h)
                        lastRX=ev.rawX;lastRY=ev.rawY;invalidate()
                    }
                    MotionEvent.ACTION_UP->{
                        val tx=ev.x;val ty=ev.y
                        if(tx in m..(m+bw)&&ty in by..(by+bh)){coordPickResult.value=null;hideCoordPicker()}
                        val sx=w-m-bw
                        if(tx in sx..(sx+bw)&&ty in by..(by+bh)){
                            coordPickResult.value=Pair(field,Pair(pickX,pickY));hideCoordPicker()
                        }
                    }
                };return true
            }
        }
        val lp = baseLp(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            flags = flags or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
        wm.addView(view, lp); coordPickerView = view
        bringBubbleToFront()
    }

    private fun hideCoordPicker() {
        coordPickerView?.let { runCatching { wm.removeView(it) }; coordPickerView = null }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────
    private fun setupDrag(view: View, lp: WindowManager.LayoutParams, onClick: () -> Unit) {
        var sx=0f;var sy=0f;var drag=false
        view.setOnTouchListener { _,ev ->
            when(ev.action){
                MotionEvent.ACTION_DOWN->{sx=ev.rawX;sy=ev.rawY;drag=false;true}
                MotionEvent.ACTION_MOVE->{
                    if(!drag&&hypot(ev.rawX-sx,ev.rawY-sy)>12f)drag=true
                    if(drag){lp.x+=(ev.rawX-sx).toInt();lp.y+=(ev.rawY-sy).toInt()
                        wm.updateViewLayout(view,lp);sx=ev.rawX;sy=ev.rawY}
                    true
                }
                MotionEvent.ACTION_UP->{if(!drag)onClick();true}
                else->false
            }
        }
    }

    private fun baseLp(w: Int, h: Int) = WindowManager.LayoutParams(
        w, h,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT
    )

    private inner class BubbleView(ctx: Context) : View(ctx) {
        private val fill   = Paint(Paint.ANTI_ALIAS_FLAG)
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color=Color.WHITE;style=Paint.Style.STROKE;strokeWidth=4f }
        private val txt    = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color=Color.WHITE;textAlign=Paint.Align.CENTER
            textSize=28f;typeface=Typeface.DEFAULT_BOLD }
        override fun onDraw(c: Canvas) {
            val cx=width/2f;val cy=height/2f;val r=minOf(cx,cy)-4f
            val playing = MacroAccessibilityService.isPlaying
            fill.color=when { playing -> Color.argb(235,25,105,190); isRecording -> Color.argb(230,210,45,45); else -> Color.argb(230,33,150,83) }
            c.drawCircle(cx,cy,r,fill);c.drawCircle(cx,cy,r,stroke)
            val cnt=MacroAccessibilityService.recordedSteps.size
            val mainText = if (playing) "▶" else if(isRecording&&cnt>0) "$cnt" else if(isRecording) "●" else "⏺"
            c.drawText(mainText,cx,cy+if(playing)2f else 10f,txt)
            if (playing) {
                val progress = Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.WHITE; textAlign=Paint.Align.CENTER; textSize=15f }
                c.drawText("${MacroAccessibilityService.currentStepNumber}/${MacroAccessibilityService.currentStepTotal}",cx,cy+25f,progress)
            }
        }
    }

    companion object {
        @Volatile var instance: FloatingOverlayService? = null
            private set
        private const val NOTIF_ID       = 1337
        const val CMD                    = "command"
        const val CMD_START              = "start_record"
        const val CMD_STOP               = "stop_record"
        const val CMD_TOGGLE             = "toggle"
        const val CMD_DISMISS            = "dismiss"
        const val CMD_PICK_START         = "pick_start"
        const val CMD_PICK_CANCEL        = "pick_cancel"
        const val EXTRA_PICK_FIELD       = "pick_field"
        const val FIELD_XY               = "xy"
        const val FIELD_XY2              = "xy2"
        val coordPickResult = MutableStateFlow<Pair<String, Pair<Float,Float>>?>(null)
    }
}
