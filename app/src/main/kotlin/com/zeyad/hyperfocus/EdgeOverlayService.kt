package com.zeyad.hyperfocus

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors
import kotlin.math.abs

class EdgeOverlayService : Service() {

    companion object {
        const val ACTION_START = "com.zeyad.hyperfocus.ACTION_START"
        const val ACTION_STOP = "com.zeyad.hyperfocus.ACTION_STOP"
        const val ACTION_REFRESH = "com.zeyad.hyperfocus.ACTION_REFRESH"
        const val ACTION_OPEN_DRAWER = "com.zeyad.hyperfocus.ACTION_OPEN_DRAWER"
        const val ACTION_PEEK_HANDLE = "com.zeyad.hyperfocus.ACTION_PEEK_HANDLE"
        private const val CHANNEL_ID = "hyperfocus_edge_channel"
        private const val NOTIF_ID = 2047
        @Volatile
        var isRunning: Boolean = false
    }

    private lateinit var wm: WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    private var handleView: View? = null
    private var handleParams: WindowManager.LayoutParams? = null
    private var drawerRoot: FrameLayout? = null
    private var drawerPanel: LinearLayout? = null
    private var drawerOpen = false
    private var lastSwipeTimestamp = 0L
    private var suppressPollUntil = 0L

    // Live drawer widgets
    private var tvModeBadge: TextView? = null
    private var tvFgPkg: TextView? = null
    private var tvCpuA76: TextView? = null
    private var tvCpuA55: TextView? = null
    private var tvGpuInfo: TextView? = null
    private var tvTempInfo: TextView? = null
    private var tvKernelProof: TextView? = null
    private var tvBoostStatus: TextView? = null
    private var modeButtons = mutableMapOf<String, TextView>()
    private var swBgThrottle: GlassToggle? = null
    private var swGpuTurbo: GlassToggle? = null
    private var swThermalGuard: GlassToggle? = null

    private var latestTelemetry = Telemetry()

    private val hideHandleRunnable = Runnable {
        val prefs = getSharedPreferences("hyperfocus_ui", MODE_PRIVATE)
        val autoHide = prefs.getBoolean("edge_auto_hide", true)
        if (autoHide) {
            handleView?.animate()?.alpha(0f)?.setDuration(260L)?.start()
        }
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!drawerOpen) return
            refreshDrawerTelemetry()
            mainHandler.postDelayed(this, 1600L)
        }
    }

    // Real background engine loop for Auto-Focus & Thermal Guard
    private val engineLoopRunnable = object : Runnable {
        override fun run() {
            if (!isRunning) return
            executor.execute {
                try {
                    RootEngine.evaluateAutoAndThermalTick()
                } catch (_: Throwable) {
                }
            }
            mainHandler.postDelayed(this, 3000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        isRunning = true
        startAsForeground()
        mainHandler.postDelayed(engineLoopRunnable, 2000L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                getSharedPreferences("hyperfocus_ui", MODE_PRIVATE).edit().putBoolean("edge_enabled", false).apply()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_REFRESH -> {
                rebuildHandle()
                return START_STICKY
            }
            ACTION_PEEK_HANDLE -> {
                if (Settings.canDrawOverlays(this)) {
                    ensureHandle()
                    peekHandleTemporarily(3200L)
                }
                return START_STICKY
            }
            ACTION_OPEN_DRAWER -> {
                if (Settings.canDrawOverlays(this)) {
                    ensureHandle()
                    openDrawer()
                }
                return START_STICKY
            }
            else -> {
                if (!Settings.canDrawOverlays(this)) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                ensureHandle()
                return START_STICKY
            }
        }
    }

    private fun startAsForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "HyperFocus Edge Sidebar",
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = "محرك التركيز وشريط السحب الجانبي المخفي فوق الألعاب"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)

        val openAppIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val openDrawerIntent = PendingIntent.getService(
            this, 1,
            Intent(this, EdgeOverlayService::class.java).setAction(ACTION_OPEN_DRAWER),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notif = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("HyperFocus Pro نشط")
            .setContentText("اسحب مرتين متتاليتين من الحافة لفتح لوحة الأداء")
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(Notification.Action.Builder(null, "فتح اللوحة", openDrawerIntent).build())
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun peekHandleTemporarily(durationMs: Long) {
        val v = handleView ?: return
        mainHandler.removeCallbacks(hideHandleRunnable)
        v.animate().alpha(0.92f).setDuration(140L).start()
        mainHandler.postDelayed(hideHandleRunnable, durationMs)
    }

    private fun ensureHandle() {
        if (handleView != null) return
        val prefs = getSharedPreferences("hyperfocus_ui", MODE_PRIVATE)
        val onRight = prefs.getString("edge_side", "right") != "left"
        val autoHide = prefs.getBoolean("edge_auto_hide", true)
        val savedY = prefs.getInt("handle_y", dp(220f))
        val visibleAlpha = prefs.getInt("handle_alpha", 75).coerceIn(35, 100) / 100f

        val pill = View(this).apply {
            background = EdgeHandleDrawable(onRight, modeGlowColor(latestTelemetry.mode))
            alpha = if (autoHide) 0f else visibleAlpha
        }

        val params = WindowManager.LayoutParams(
            dp(18f),
            dp(104f),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = (if (onRight) Gravity.END else Gravity.START) or Gravity.TOP
            x = 0
            y = savedY
        }

        var downRawX = 0f
        var downRawY = 0f
        var startY = 0
        var dragUnlocked = false
        var swipedThisGesture = false
        val swipeThreshold = dpF(22f)

        val longPressDragRunnable = Runnable {
            dragUnlocked = true
            pill.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            mainHandler.removeCallbacks(hideHandleRunnable)
            pill.animate().alpha(0.95f).scaleX(1.35f).scaleY(1.08f).setDuration(110L).start()
            Toast.makeText(this, "اسحب لفوق أو تحت لتغيير مكان الاختصار", Toast.LENGTH_SHORT).show()
        }

        pill.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startY = params.y
                    dragUnlocked = false
                    swipedThisGesture = false
                    mainHandler.postDelayed(longPressDragRunnable, 480L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (dragUnlocked) {
                        val screenH = resources.displayMetrics.heightPixels
                        params.y = (startY + dy.toInt()).coerceIn(dp(64f), screenH - dp(160f))
                        try {
                            wm.updateViewLayout(v, params)
                        } catch (_: Throwable) {
                        }
                        return@setOnTouchListener true
                    }

                    if (abs(dx) > dpF(10f) || abs(dy) > dpF(14f)) {
                        mainHandler.removeCallbacks(longPressDragRunnable)
                    }

                    val inward = if (onRight) -dx else dx
                    if (!swipedThisGesture && inward > swipeThreshold && abs(dx) > abs(dy) * 1.1f) {
                        swipedThisGesture = true
                        val now = SystemClock.elapsedRealtime()
                        if (!autoHide) {
                            // Visible mode: single inward swipe opens directly
                            openDrawer()
                        } else if (now - lastSwipeTimestamp <= 1400L) {
                            // Second consecutive inward swipe -> Open Drawer!
                            lastSwipeTimestamp = 0L
                            mainHandler.removeCallbacks(hideHandleRunnable)
                            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            v.animate().alpha(0f).setDuration(120L).start()
                            openDrawer()
                        } else {
                            // First inward swipe -> Reveal edge pill briefly and wait for 2nd swipe
                            lastSwipeTimestamp = now
                            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            mainHandler.removeCallbacks(hideHandleRunnable)
                            v.animate().alpha(0.90f).scaleX(1.25f).setDuration(100L).withEndAction {
                                v.animate().scaleX(1f).setDuration(100L).start()
                            }.start()
                            mainHandler.postDelayed(hideHandleRunnable, 1450L)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressDragRunnable)
                    v.animate().scaleX(1f).scaleY(1f).setDuration(120L).start()
                    if (dragUnlocked) {
                        prefs.edit().putInt("handle_y", params.y).apply()
                        if (autoHide) {
                            mainHandler.postDelayed(hideHandleRunnable, 1200L)
                        } else {
                            v.animate().alpha(visibleAlpha).setDuration(150L).start()
                        }
                    } else if (!swipedThisGesture && !autoHide) {
                        openDrawer()
                    }
                    true
                }
                else -> false
            }
        }

        try {
            wm.addView(pill, params)
            handleView = pill
            handleParams = params
            if (autoHide) {
                // Brief 2-second peek on first start so user knows where the hidden zone is
                peekHandleTemporarily(2000L)
            }
        } catch (_: Throwable) {
        }
    }

    private fun rebuildHandle() {
        removeHandle()
        if (Settings.canDrawOverlays(this)) {
            ensureHandle()
        }
    }

    private fun removeHandle() {
        mainHandler.removeCallbacks(hideHandleRunnable)
        handleView?.let {
            try {
                wm.removeView(it)
            } catch (_: Throwable) {
            }
        }
        handleView = null
        handleParams = null
    }

    private fun openDrawer() {
        if (drawerOpen) return
        val prefs = getSharedPreferences("hyperfocus_ui", MODE_PRIVATE)
        val onRight = prefs.getString("edge_side", "right") != "left"

        val root = FrameLayout(this).apply {
            setBackgroundColor(0x66020814)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setOnClickListener { closeDrawer() }
        }

        val panelWidth = dp(318f)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = OpticalGlassDrawable(
                cornerRadiusPx = dpF(26f),
                tintColor = 0xDE0A192F.toInt(),
                accentColor = GlassPalette.CYAN,
                strokeWidthPx = dpF(1.3f)
            )
            setPadding(dp(16f), dp(16f), dp(16f), dp(16f))
            isClickable = true
        }

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(this).apply {
            text = "HyperFocus Pro"
            setTextColor(GlassPalette.TEXT_PRIMARY)
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        })
        tvFgPkg = TextView(this).apply {
            text = "جاري قراءة الكيرنل..."
            setTextColor(GlassPalette.TEXT_MUTED)
            textSize = 11f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        titleCol.addView(tvFgPkg)

        tvModeBadge = TextView(this).apply {
            text = "BALANCED"
            setTextColor(GlassPalette.ICE)
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(10f), dp(4f), dp(10f), dp(4f))
            background = OpticalGlassDrawable(dpF(12f), 0x440EA5E9, GlassPalette.CYAN, dpF(1f), active = true)
        }

        val closeBtn = TextView(this).apply {
            text = "✕"
            setTextColor(GlassPalette.TEXT_SECONDARY)
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(dp(10f), dp(4f), dp(10f), dp(4f))
            setOnClickListener { closeDrawer() }
        }

        header.addView(titleCol)
        header.addView(tvModeBadge)
        header.addView(closeBtn)
        content.addView(header)

        // Live telemetry grid
        val gridRow1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12f) }
        }
        val (cardA76, valA76) = buildMiniStatCard("A76 الأداء")
        val (cardA55, valA55) = buildMiniStatCard("A55 الكفاءة")
        tvCpuA76 = valA76
        tvCpuA55 = valA55
        gridRow1.addView(cardA76, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8f) })
        gridRow1.addView(cardA55, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        content.addView(gridRow1)

        val gridRow2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) }
        }
        val (cardGpu, valGpu) = buildMiniStatCard("Mali-G57 GPU")
        val (cardTemp, valTemp) = buildMiniStatCard("الحرارة / البروفايل")
        tvGpuInfo = valGpu
        tvTempInfo = valTemp
        gridRow2.addView(cardGpu, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8f) })
        gridRow2.addView(cardTemp, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        content.addView(gridRow2)

        tvKernelProof = TextView(this).apply {
            text = "uclamp: --  •  BG cap: --  •  GPU Boost: --"
            setTextColor(GlassPalette.CYAN)
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(7f) }
        }
        content.addView(tvKernelProof)

        // One-tap Boost Current App Hero Button
        val boostBtn = TextView(this).apply {
            text = "⚡ تركيز فوري على اللعبة الحالية"
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
            background = OpticalGlassDrawable(dpF(16f), 0x880EA5E9.toInt(), GlassPalette.CYAN, dpF(1.3f), active = true)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10f) }
            setOnClickListener {
                suppressPollUntil = SystemClock.elapsedRealtime() + 2000L
                updateModeHighlight("performance")
                tvModeBadge?.text = "PERFORMANCE"
                tvBoostStatus?.text = "جاري تنفيذ أوامر الكيرنل..."
                executor.execute {
                    val pkg = RootEngine.boostCurrentForegroundNow()
                    mainHandler.post {
                        tvBoostStatus?.text = if (pkg.isNotEmpty()) {
                            "✓ تم رفع A76 + Mali-G57 والتركيز على: $pkg"
                        } else {
                            "✓ تم تفعيل أقصى أداء فعلياً في الكيرنل"
                        }
                        suppressPollUntil = 0L
                        refreshDrawerTelemetry()
                    }
                }
            }
        }
        attachSpringTouch(boostBtn)
        content.addView(boostBtn)

        tvBoostStatus = TextView(this).apply {
            text = ""
            setTextColor(GlassPalette.EMERALD)
            textSize = 11f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4f) }
        }
        content.addView(tvBoostStatus)

        // 4 Modes Selector
        content.addView(TextView(this).apply {
            text = "وضع التشغيل الفعلي"
            setTextColor(GlassPalette.TEXT_SECONDARY)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f); bottomMargin = dp(6f) }
        })

        modeButtons.clear()
        val modesRow1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val modesRow2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) }
        }
        modesRow1.addView(buildModeButton("auto", "تلقائي ذكي", GlassPalette.CYAN), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8f) })
        modesRow1.addView(buildModeButton("performance", "أقصى أداء", GlassPalette.CORAL), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        modesRow2.addView(buildModeButton("balanced", "متوازن", GlassPalette.EMERALD), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8f) })
        modesRow2.addView(buildModeButton("powersave", "توفير طاقة", GlassPalette.AMBER), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        content.addView(modesRow1)
        content.addView(modesRow2)

        // Quick toggles
        val toggleBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = OpticalGlassDrawable(dpF(18f), 0x26102644, GlassPalette.CYAN, dpF(1f))
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12f) }
        }
        val (rBg, tBg) = buildQuickToggleRow("تقييد تطبيقات الخلفية") { checked ->
            suppressPollUntil = SystemClock.elapsedRealtime() + 2000L
            executor.execute {
                RootEngine.setOption("BG_THROTTLE", if (checked) "1" else "0")
                mainHandler.post { suppressPollUntil = 0L; refreshDrawerTelemetry() }
            }
        }
        val (rGpu, tGpu) = buildQuickToggleRow("تسريع Mali-G57 أقصى حد") { checked ->
            suppressPollUntil = SystemClock.elapsedRealtime() + 2000L
            executor.execute {
                RootEngine.setOption("GPU_TURBO_LEVEL", if (checked) "2" else "1")
                mainHandler.post { suppressPollUntil = 0L; refreshDrawerTelemetry() }
            }
        }
        val (rTh, tTh) = buildQuickToggleRow("حماية الحرارة الذكية") { checked ->
            suppressPollUntil = SystemClock.elapsedRealtime() + 2000L
            executor.execute {
                RootEngine.setOption("THERMAL_GUARD", if (checked) "1" else "0")
                mainHandler.post { suppressPollUntil = 0L; refreshDrawerTelemetry() }
            }
        }
        swBgThrottle = tBg
        swGpuTurbo = tGpu
        swThermalGuard = tTh
        toggleBox.addView(rBg)
        toggleBox.addView(rGpu)
        toggleBox.addView(rTh)
        content.addView(toggleBox)

        // Open Full Control Center button
        val fullAppBtn = TextView(this).apply {
            text = "فتح مركز التحكم وقائمة الألعاب ↗"
            setTextColor(GlassPalette.ICE)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(11f), dp(12f), dp(11f))
            background = OpticalGlassDrawable(dpF(14f), 0x33122E52, GlassPalette.SAPPHIRE, dpF(1f))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12f) }
            setOnClickListener {
                closeDrawer()
                val launch = Intent(this@EdgeOverlayService, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                startActivity(launch)
            }
        }
        attachSpringTouch(fullAppBtn)
        content.addView(fullAppBtn)

        scroll.addView(content)
        panel.addView(scroll)

        val panelLp = FrameLayout.LayoutParams(panelWidth, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
            gravity = (if (onRight) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL
            marginStart = dp(12f)
            marginEnd = dp(12f)
            topMargin = dp(24f)
            bottomMargin = dp(24f)
        }
        root.addView(panel, panelLp)

        val overlayParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) WindowManager.LayoutParams.FLAG_BLUR_BEHIND else 0),
            PixelFormat.TRANSLUCENT
        ).apply {
            dimAmount = 0.28f
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                blurBehindRadius = 38
            }
        }

        try {
            wm.addView(root, overlayParams)
            drawerRoot = root
            drawerPanel = panel
            drawerOpen = true

            panel.translationX = if (onRight) dpF(120f) else -dpF(120f)
            panel.alpha = 0f
            panel.animate()
                .translationX(0f)
                .alpha(1f)
                .setDuration(220L)
                .setInterpolator(DecelerateInterpolator())
                .start()

            refreshDrawerTelemetry()
            mainHandler.postDelayed(pollRunnable, 1600L)
        } catch (t: Throwable) {
            Toast.makeText(this, "تعذر فتح اللوحة الجانبية: ${t.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun closeDrawer() {
        if (!drawerOpen) return
        drawerOpen = false
        mainHandler.removeCallbacks(pollRunnable)
        val root = drawerRoot ?: return
        drawerRoot = null
        drawerPanel = null
        try {
            wm.removeView(root)
        } catch (_: Throwable) {
        }
    }

    private fun buildMiniStatCard(label: String): Pair<LinearLayout, TextView> {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = OpticalGlassDrawable(dpF(15f), 0x2E112848, GlassPalette.CYAN, dpF(1f))
            setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
        }
        box.addView(TextView(this).apply {
            text = label
            setTextColor(GlassPalette.TEXT_MUTED)
            textSize = 10.5f
        })
        val valueTv = TextView(this).apply {
            text = "--"
            setTextColor(GlassPalette.TEXT_PRIMARY)
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
        }
        box.addView(valueTv)
        return box to valueTv
    }

    private fun buildModeButton(modeKey: String, label: String, accent: Int): TextView {
        val btn = TextView(this).apply {
            text = label
            setTextColor(GlassPalette.TEXT_PRIMARY)
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(8f), dp(10f), dp(8f), dp(10f))
            background = OpticalGlassDrawable(dpF(14f), 0x26122B4C, accent, dpF(1.1f), active = false)
            tag = accent
            setOnClickListener {
                suppressPollUntil = SystemClock.elapsedRealtime() + 2200L
                updateModeHighlight(modeKey)
                tvModeBadge?.text = modeKey.uppercase()
                tvBoostStatus?.text = "جاري تطبيق وضع $label في الكيرنل..."
                executor.execute {
                    RootEngine.setMode(modeKey)
                    mainHandler.post {
                        tvBoostStatus?.text = "✓ تم تطبيق وضع $label فعلياً"
                        suppressPollUntil = 0L
                        refreshDrawerTelemetry()
                    }
                }
            }
        }
        attachSpringTouch(btn)
        modeButtons[modeKey] = btn
        return btn
    }

    private fun buildQuickToggleRow(title: String, onToggle: (Boolean) -> Unit): Pair<LinearLayout, GlassToggle> {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6f), 0, dp(6f))
        }
        row.addView(TextView(this).apply {
            text = title
            setTextColor(GlassPalette.TEXT_PRIMARY)
            textSize = 12.5f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val toggle = GlassToggle(this, false).apply {
            onCheckedChanged = onToggle
        }
        row.addView(toggle)
        return row to toggle
    }

    private fun updateModeHighlight(activeMode: String) {
        modeButtons.forEach { (key, tv) ->
            val accent = (tv.tag as? Int) ?: GlassPalette.CYAN
            val isActive = key == activeMode
            tv.background = OpticalGlassDrawable(dpF(14f), 0x26122B4C, accent, dpF(1.2f), active = isActive)
            tv.setTextColor(if (isActive) Color.WHITE else GlassPalette.TEXT_SECONDARY)
        }
        val onRight = getSharedPreferences("hyperfocus_ui", MODE_PRIVATE).getString("edge_side", "right") != "left"
        handleView?.background = EdgeHandleDrawable(onRight, modeGlowColor(activeMode))
    }

    private fun refreshDrawerTelemetry() {
        executor.execute {
            val t = RootEngine.fetchTelemetry()
            latestTelemetry = t
            mainHandler.post {
                if (!drawerOpen) return@post
                if (SystemClock.elapsedRealtime() < suppressPollUntil) return@post

                tvModeBadge?.text = t.mode.uppercase()
                tvFgPkg?.text = when {
                    !t.rootGranted -> "مطلوب صلاحية Root في KernelSU Next"
                    t.fgPkg.isNotEmpty() -> "الواجهة: ${t.fgPkg}"
                    else -> "محرك الكيرنل المباشر نشط"
                }
                tvCpuA76?.text = "${t.p6CurKHz / 1000} / ${t.p6MaxKHz / 1000} MHz"
                tvCpuA55?.text = "${t.p0CurKHz / 1000} / ${t.p0MaxKHz / 1000} MHz"
                tvGpuInfo?.text = if (t.gpuCurKHz > 0) {
                    "${t.gpuCurKHz / 1000} MHz • ${t.gpuLoad}%"
                } else {
                    "حمل ${t.gpuLoad}% • L${t.gpuLevel}"
                }
                val tempC = t.tempDc / 10.0
                tvTempInfo?.text = String.format("%.1f°C • %s", tempC, t.activeProfile)
                tvTempInfo?.setTextColor(
                    when {
                        t.tempDc >= t.thermalLimitDc -> GlassPalette.CORAL
                        t.tempDc >= 400 -> GlassPalette.AMBER
                        else -> GlassPalette.EMERALD
                    }
                )
                val gpuTag = if (t.gpuBoostOn) "ON" else "OFF"
                tvKernelProof?.text = "uclamp: ${t.uclampMin} • BG: ${t.bgUclampMax} • A76 min: ${t.p6MinKHz / 1000}MHz • GPU Boost: $gpuTag"
                updateModeHighlight(t.mode)
                swBgThrottle?.setChecked(t.bgThrottle, notify = false)
                swGpuTurbo?.setChecked(t.gpuLevel >= 2, notify = false)
                swThermalGuard?.setChecked(t.thermalGuard, notify = false)
            }
        }
    }

    private fun modeGlowColor(mode: String): Int = when (mode) {
        "performance" -> GlassPalette.CORAL
        "balanced" -> GlassPalette.EMERALD
        "powersave" -> GlassPalette.AMBER
        else -> GlassPalette.CYAN
    }

    override fun onDestroy() {
        isRunning = false
        mainHandler.removeCallbacks(engineLoopRunnable)
        closeDrawer()
        removeHandle()
        executor.shutdownNow()
        super.onDestroy()
    }
}
