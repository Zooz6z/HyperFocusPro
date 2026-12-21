package com.zeyad.hyperfocus

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    private lateinit var tvRootPill: TextView
    private lateinit var tvModulePill: TextView
    private lateinit var tvOverlayStatus: TextView
    private lateinit var btnOverlayPerm: TextView
    private lateinit var btnToggleSidebar: TextView
    private lateinit var btnSideRight: TextView
    private lateinit var btnSideLeft: TextView
    private val opacityButtons = mutableMapOf<Int, TextView>()

    private lateinit var tvA76Val: TextView
    private lateinit var tvA55Val: TextView
    private lateinit var tvGpuVal: TextView
    private lateinit var tvTempVal: TextView
    private lateinit var tvFocusMeta: TextView

    private val modeCards = mutableMapOf<String, LinearLayout>()
    private lateinit var swBgThrottle: GlassToggle
    private lateinit var swGameMode: GlassToggle
    private lateinit var swThermalGuard: GlassToggle
    private val thermalLimitBtns = mutableMapOf<Int, TextView>()
    private val gpuLevelBtns = mutableMapOf<Int, TextView>()

    private lateinit var appsContainer: LinearLayout
    private lateinit var searchInput: EditText
    private var allApps: List<Triple<String, String, Boolean>> = emptyList()

    private val refreshRunnable = object : Runnable {
        override fun run() {
            refreshTelemetry()
            mainHandler.postDelayed(this, 2200L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = GlassPalette.BG_DEEP

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
            }
        }

        val versionLabel = try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, 0)
            }
            "v${info.versionName ?: "2.0"}"
        } catch (_: Throwable) {
            "v2.0"
        }

        val rootFrame = FrameLayout(this).apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        rootFrame.addView(
            AmbientBackdropView(this),
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(42f), dp(16f), dp(36f))
        }

        // Top Header
        body.addView(buildHeroHeader(versionLabel))

        // Side-Swipe Floating Edge Handle Control Card
        body.addView(buildEdgeSidebarCard())

        // Live Telemetry Card
        body.addView(buildTelemetryCard())

        // 4 Performance Modes Card
        body.addView(buildModesCard())

        // Advanced Engine Options Card
        body.addView(buildEngineOptionsCard())

        // Priority Games & Apps Picker Card
        body.addView(buildPriorityAppsCard())

        // Footer
        body.addView(TextView(this).apply {
            text = "HyperFocus Pro $versionLabel  •  Helio G100-Ultra  •  github.com/ZeyadSaberDev"
            setTextColor(GlassPalette.TEXT_MUTED)
            textSize = 11.5f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(18f) }
        })

        scroll.addView(body)
        rootFrame.addView(scroll)
        setContentView(rootFrame)

        updateSidebarPrefsUi()
        loadPriorityApps()
    }

    override fun onResume() {
        super.onResume()
        updateSidebarPrefsUi()
        refreshTelemetry()
        mainHandler.postDelayed(refreshRunnable, 2200L)
    }

    override fun onPause() {
        mainHandler.removeCallbacks(refreshRunnable)
        super.onPause()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun buildHeroHeader(versionLabel: String): LinearLayout {
        val card = makeGlassCard()
        val topRow = LinearLayout(this).apply {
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
            textSize = 23f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        })
        titleCol.addView(TextView(this).apply {
            text = "توجيه المعالج وكارت الشاشة + اختصار السحب الجانبي"
            setTextColor(GlassPalette.TEXT_SECONDARY)
            textSize = 12.5f
        })
        val verBadge = TextView(this).apply {
            text = versionLabel
            setTextColor(GlassPalette.ICE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(11f), dp(5f), dp(11f), dp(5f))
            background = OpticalGlassDrawable(dpF(14f), 0x440EA5E9, GlassPalette.CYAN, dpF(1.1f), active = true)
        }
        topRow.addView(titleCol)
        topRow.addView(verBadge)
        card.addView(topRow)

        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12f) }
        }
        tvRootPill = makeStatusPill("جاري فحص الروت...", GlassPalette.CYAN)
        tvModulePill = makeStatusPill("جاري فحص الموديول...", GlassPalette.SAPPHIRE)
        statusRow.addView(tvRootPill, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8f) })
        statusRow.addView(tvModulePill, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(statusRow)
        return card
    }

    private fun buildEdgeSidebarCard(): LinearLayout {
        val card = makeGlassCard(topMarginDp = 14f)
        card.addView(sectionTitle("الاختصار الجانبي العائم (Side-Swipe)"))
        tvOverlayStatus = TextView(this).apply {
            text = "اسحب الشريط الزجاجي من طرف الشاشة فوق أي لعبة لفتح لوحة التحكم"
            setTextColor(GlassPalette.TEXT_SECONDARY)
            textSize = 12.5f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4f) }
        }
        card.addView(tvOverlayStatus)

        btnOverlayPerm = TextView(this).apply {
            text = "منح إذن الظهور فوق التطبيقات (Display over other apps)"
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(11f), dp(12f), dp(11f))
            background = OpticalGlassDrawable(dpF(15f), 0x77F59E0B, GlassPalette.AMBER, dpF(1.2f), active = true)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10f) }
            setOnClickListener {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            }
        }
        attachSpringTouch(btnOverlayPerm)
        card.addView(btnOverlayPerm)

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10f) }
        }
        btnToggleSidebar = TextView(this).apply {
            text = "تشغيل الاختصار الجانبي"
            setTextColor(Color.WHITE)
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
            background = OpticalGlassDrawable(dpF(16f), 0x660EA5E9, GlassPalette.CYAN, dpF(1.2f), active = true)
            setOnClickListener { toggleSidebarService() }
        }
        attachSpringTouch(btnToggleSidebar)

        val btnTestDrawer = TextView(this).apply {
            text = "افتح اللوحة الآن"
            setTextColor(GlassPalette.ICE)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
            background = OpticalGlassDrawable(dpF(16f), 0x33122E52, GlassPalette.SAPPHIRE, dpF(1.1f))
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "فعّل إذن الظهور فوق التطبيقات الأول", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                startForegroundService(Intent(this@MainActivity, EdgeOverlayService::class.java).setAction(EdgeOverlayService.ACTION_OPEN_DRAWER))
            }
        }
        attachSpringTouch(btnTestDrawer)

        actionRow.addView(btnToggleSidebar, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.25f).apply { marginEnd = dp(8f) })
        actionRow.addView(btnTestDrawer, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.9f))
        card.addView(actionRow)

        // Edge Side Selector
        card.addView(subLabel("مكان شريط السحب"))
        val sideRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnSideRight = makeChipButton("الجانب الأيمن") { saveEdgePref("edge_side", "right") }
        btnSideLeft = makeChipButton("الجانب الأيسر") { saveEdgePref("edge_side", "left") }
        sideRow.addView(btnSideRight, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8f) })
        sideRow.addView(btnSideLeft, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(sideRow)

        // Handle Opacity Selector
        card.addView(subLabel("شفافية الشريط فوق الألعاب"))
        val alphaRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(45 to "خفيف 45%", 72 to "متوسط 72%", 95 to "واضح 95%").forEachIndexed { idx, (pct, title) ->
            val btn = makeChipButton(title) { saveEdgeAlpha(pct) }
            opacityButtons[pct] = btn
            alphaRow.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx < 2) marginEnd = dp(8f)
            })
        }
        card.addView(alphaRow)
        return card
    }

    private fun buildTelemetryCard(): LinearLayout {
        val card = makeGlassCard(topMarginDp = 14f)
        card.addView(sectionTitle("قراءة العتاد المباشرة (Helio G100-Ultra)"))

        val r1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10f) }
        }
        val (cA76, vA76) = makeStatTile("أنوية A76 الكبيرة")
        val (cA55, vA55) = makeStatTile("أنوية A55 الكفاءة")
        tvA76Val = vA76
        tvA55Val = vA55
        r1.addView(cA76, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8f) })
        r1.addView(cA55, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(r1)

        val r2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) }
        }
        val (cGpu, vGpu) = makeStatTile("معالج الرسوميات Mali-G57")
        val (cTemp, vTemp) = makeStatTile("حرارة البطارية")
        tvGpuVal = vGpu
        tvTempVal = vTemp
        r2.addView(cGpu, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8f) })
        r2.addView(cTemp, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(r2)

        tvFocusMeta = TextView(this).apply {
            text = "uclamp.min: --  •  البروفايل النشط: --"
            setTextColor(GlassPalette.TEXT_MUTED)
            textSize = 11.5f
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) }
        }
        card.addView(tvFocusMeta)
        return card
    }

    private fun buildModesCard(): LinearLayout {
        val card = makeGlassCard(topMarginDp = 14f)
        card.addView(sectionTitle("أوضاع التوجيه والأداء"))

        val r1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10f) }
        }
        val r2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) }
        }
        r1.addView(makeModeCard("auto", "تلقائي ذكي", "يرفع الأداء تلقائياً مع الألعاب المختارة", GlassPalette.CYAN), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8f) })
        r1.addView(makeModeCard("performance", "أقصى أداء", "تركيز كامل للـ CPU و Mali-G57 و FPSGO", GlassPalette.CORAL), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        r2.addView(makeModeCard("balanced", "متوازن", "سلاسة 120Hz بدون استهلاك بطارية زائد", GlassPalette.EMERALD), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8f) })
        r2.addView(makeModeCard("powersave", "توفير طاقة", "خفض السقف الحراري واستهلاك البطارية", GlassPalette.AMBER), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(r1)
        card.addView(r2)
        return card
    }

    private fun buildEngineOptionsCard(): LinearLayout {
        val card = makeGlassCard(topMarginDp = 14f)
        card.addView(sectionTitle("ضبط محرك التركيز والحرارة"))

        val (rowBg, tBg) = makeToggleRow("تقييد الخلفية وقت اللعب", "يقلل حصة تطبيقات الخلفية لصالح التطبيق المفتوح") { checked ->
            executor.execute { RootEngine.setOption("BG_THROTTLE", if (checked) "1" else "0") }
        }
        val (rowGm, tGm) = makeToggleRow("Android Game Mode", "تفعيل وضع الأداء المدمج للنظام للتطبيقات المختارة") { checked ->
            executor.execute { RootEngine.setOption("GAME_MODE_API", if (checked) "1" else "0") }
        }
        val (rowTh, tTh) = makeToggleRow("حماية الحرارة الذكية", "يهدّي الترددات تدريجياً لو الحرارة عدّت الحد المختار") { checked ->
            executor.execute { RootEngine.setOption("THERMAL_GUARD", if (checked) "1" else "0") }
        }
        swBgThrottle = tBg
        swGameMode = tGm
        swThermalGuard = tTh
        card.addView(rowBg)
        card.addView(rowGm)
        card.addView(rowTh)

        card.addView(subLabel("حد الحماية الحرارية"))
        val thRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(410 to "41°C هادي", 430 to "43°C متوازن", 450 to "45°C أقصى").forEachIndexed { idx, (dc, label) ->
            val btn = makeChipButton(label) {
                executor.execute {
                    RootEngine.setOption("THERMAL_LIMIT_DC", dc.toString())
                    mainHandler.post { refreshTelemetry() }
                }
            }
            thermalLimitBtns[dc] = btn
            thRow.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx < 2) marginEnd = dp(8f)
            })
        }
        card.addView(thRow)

        card.addView(subLabel("مستوى تسريع كارت الشاشة (Mali-G57)"))
        val gpuRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(1 to "متوسط (Level 1)", 2 to "أقصى تسريع (Level 2)").forEachIndexed { idx, (lvl, label) ->
            val btn = makeChipButton(label) {
                executor.execute {
                    RootEngine.setOption("GPU_TURBO_LEVEL", lvl.toString())
                    mainHandler.post { refreshTelemetry() }
                }
            }
            gpuLevelBtns[lvl] = btn
            gpuRow.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx == 0) marginEnd = dp(8f)
            })
        }
        card.addView(gpuRow)
        return card
    }

    private fun buildPriorityAppsCard(): LinearLayout {
        val card = makeGlassCard(topMarginDp = 14f)
        card.addView(sectionTitle("الألعاب والتطبيقات ذات الأولوية"))
        card.addView(TextView(this).apply {
            text = "أي لعبة أو تطبيق تفعّله هنا هيأخد أولوية كاملة تلقائياً أول ما تفتحه"
            setTextColor(GlassPalette.TEXT_SECONDARY)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4f) }
        })

        searchInput = EditText(this).apply {
            hint = "ابحث باسم اللعبة أو الحزمة..."
            setHintTextColor(GlassPalette.TEXT_MUTED)
            setTextColor(GlassPalette.TEXT_PRIMARY)
            textSize = 13.5f
            setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
            background = OpticalGlassDrawable(dpF(14f), 0x330A1B33, GlassPalette.CYAN, dpF(1f))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10f)
                bottomMargin = dp(8f)
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    renderAppsList(s?.toString() ?: "")
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        card.addView(searchInput)

        appsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        appsContainer.addView(TextView(this).apply {
            text = "جاري تحميل التطبيقات المثبتة..."
            setTextColor(GlassPalette.TEXT_MUTED)
            textSize = 12.5f
            setPadding(0, dp(8f), 0, dp(8f))
        })
        card.addView(appsContainer)
        return card
    }

    private fun toggleSidebarService() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "اسمح للتطبيق بالظهور فوق التطبيقات الأول", Toast.LENGTH_SHORT).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val prefs = getSharedPreferences("hyperfocus_ui", MODE_PRIVATE)
        if (EdgeOverlayService.isRunning) {
            prefs.edit().putBoolean("edge_enabled", false).apply()
            startService(Intent(this, EdgeOverlayService::class.java).setAction(EdgeOverlayService.ACTION_STOP))
            mainHandler.postDelayed({ updateSidebarPrefsUi() }, 250L)
        } else {
            prefs.edit().putBoolean("edge_enabled", true).apply()
            startForegroundService(Intent(this, EdgeOverlayService::class.java).setAction(EdgeOverlayService.ACTION_START))
            mainHandler.postDelayed({ updateSidebarPrefsUi() }, 250L)
        }
    }

    private fun saveEdgePref(key: String, value: String) {
        getSharedPreferences("hyperfocus_ui", MODE_PRIVATE).edit().putString(key, value).apply()
        updateSidebarPrefsUi()
        if (EdgeOverlayService.isRunning) {
            startForegroundService(Intent(this, EdgeOverlayService::class.java).setAction(EdgeOverlayService.ACTION_REFRESH))
        }
    }

    private fun saveEdgeAlpha(pct: Int) {
        getSharedPreferences("hyperfocus_ui", MODE_PRIVATE).edit().putInt("handle_alpha", pct).apply()
        updateSidebarPrefsUi()
        if (EdgeOverlayService.isRunning) {
            startForegroundService(Intent(this, EdgeOverlayService::class.java).setAction(EdgeOverlayService.ACTION_REFRESH))
        }
    }

    private fun updateSidebarPrefsUi() {
        val hasPerm = Settings.canDrawOverlays(this)
        btnOverlayPerm.visibility = if (hasPerm) View.GONE else View.VISIBLE
        val running = EdgeOverlayService.isRunning
        btnToggleSidebar.text = if (running) "إيقاف الاختصار الجانبي" else "تشغيل الاختصار الجانبي"
        btnToggleSidebar.background = OpticalGlassDrawable(
            dpF(16f),
            if (running) 0x55FB7185 else 0x660EA5E9,
            if (running) GlassPalette.CORAL else GlassPalette.CYAN,
            dpF(1.2f),
            active = true
        )

        val prefs = getSharedPreferences("hyperfocus_ui", MODE_PRIVATE)
        val side = prefs.getString("edge_side", "right")
        val alphaPct = prefs.getInt("handle_alpha", 72)
        styleChip(btnSideRight, side != "left", GlassPalette.CYAN)
        styleChip(btnSideLeft, side == "left", GlassPalette.CYAN)
        opacityButtons.forEach { (pct, tv) -> styleChip(tv, pct == alphaPct, GlassPalette.SAPPHIRE) }
    }

    private fun refreshTelemetry() {
        executor.execute {
            val t = RootEngine.fetchTelemetry()
            mainHandler.post {
                tvRootPill.text = if (t.rootGranted) "✓ Root متصل" else "✕ مطلوب Root"
                tvRootPill.background = OpticalGlassDrawable(
                    dpF(12f), 0x33122B4C,
                    if (t.rootGranted) GlassPalette.EMERALD else GlassPalette.CORAL,
                    dpF(1f), active = true
                )
                tvModulePill.text = if (t.moduleInstalled) "✓ موديول G100 شغال" else "⚡ وضع الروت المباشر"
                tvModulePill.background = OpticalGlassDrawable(
                    dpF(12f), 0x33122B4C,
                    if (t.moduleInstalled) GlassPalette.CYAN else GlassPalette.AMBER,
                    dpF(1f), active = true
                )

                tvA76Val.text = "${t.p6CurKHz / 1000} / ${t.p6MaxKHz / 1000} MHz"
                tvA55Val.text = "${t.p0CurKHz / 1000} / ${t.p0MaxKHz / 1000} MHz"
                tvGpuVal.text = if (t.gpuCurKHz > 0) "${t.gpuCurKHz / 1000} MHz (${t.gpuLoad}%)" else "حمل ${t.gpuLoad}% • L${t.gpuLevel}"
                tvTempVal.text = String.format("%.1f°C", t.tempDc / 10.0)
                tvTempVal.setTextColor(
                    when {
                        t.tempDc >= 430 -> GlassPalette.CORAL
                        t.tempDc >= 400 -> GlassPalette.AMBER
                        else -> GlassPalette.EMERALD
                    }
                )
                tvFocusMeta.text = "uclamp.min: ${t.uclampMin}%  •  البروفايل: ${t.activeProfile}  •  الواجهة: ${t.fgPkg.ifEmpty { "النظام" }}"

                modeCards.forEach { (modeKey, card) ->
                    val accent = (card.tag as? Int) ?: GlassPalette.CYAN
                    card.background = OpticalGlassDrawable(dpF(16f), 0x26122B4C, accent, dpF(1.2f), active = (modeKey == t.mode))
                }
                swBgThrottle.setChecked(t.bgThrottle, notify = false)
                swGameMode.setChecked(t.gameMode, notify = false)
                swThermalGuard.setChecked(t.thermalGuard, notify = false)
                thermalLimitBtns.forEach { (dc, tv) -> styleChip(tv, dc == t.thermalLimitDc, GlassPalette.AMBER) }
                gpuLevelBtns.forEach { (lvl, tv) -> styleChip(tv, lvl == t.gpuLevel, GlassPalette.CYAN) }
            }
        }
    }

    private fun loadPriorityApps() {
        executor.execute {
            val raw = RootEngine.listFocusApps()
            val pm = packageManager
            val mapped = raw.map { (pkg, enabled) ->
                val label = try {
                    val ai = pm.getApplicationInfo(pkg, 0)
                    pm.getApplicationLabel(ai).toString()
                } catch (_: Throwable) {
                    pkg.substringAfterLast('.')
                }
                Triple(label, pkg, enabled)
            }
            allApps = mapped
            mainHandler.post { renderAppsList(searchInput.text?.toString() ?: "") }
        }
    }

    private fun renderAppsList(query: String) {
        appsContainer.removeAllViews()
        val q = query.trim().lowercase()
        val filtered = if (q.isEmpty()) allApps else allApps.filter {
            it.first.lowercase().contains(q) || it.second.lowercase().contains(q)
        }
        if (filtered.isEmpty()) {
            appsContainer.addView(TextView(this).apply {
                text = "لا توجد تطبيقات مطابقة (تأكد من منح صلاحية Root)"
                setTextColor(GlassPalette.TEXT_MUTED)
                textSize = 12.5f
                setPadding(0, dp(8f), 0, dp(8f))
            })
            return
        }
        filtered.take(40).forEach { (label, pkg, enabled) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4f), dp(8f), dp(4f), dp(8f))
            }
            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            textCol.addView(TextView(this).apply {
                text = label
                setTextColor(GlassPalette.TEXT_PRIMARY)
                textSize = 13.5f
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            textCol.addView(TextView(this).apply {
                text = pkg
                setTextColor(GlassPalette.TEXT_MUTED)
                textSize = 11f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.MIDDLE
            })
            val toggle = GlassToggle(this, enabled).apply {
                onCheckedChanged = {
                    executor.execute {
                        val nowEnabled = RootEngine.toggleFocusApp(pkg)
                        allApps = allApps.map { item ->
                            if (item.second == pkg) Triple(item.first, item.second, nowEnabled) else item
                        }
                    }
                }
            }
            row.addView(textCol)
            row.addView(toggle)
            appsContainer.addView(row)
        }
    }

    private fun makeGlassCard(topMarginDp: Float = 0f): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = OpticalGlassDrawable(dpF(22f), 0x2A102542, GlassPalette.CYAN, dpF(1.1f))
            setPadding(dp(16f), dp(15f), dp(16f), dp(15f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(topMarginDp)
            }
        }
    }

    private fun sectionTitle(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(GlassPalette.TEXT_PRIMARY)
        textSize = 15.5f
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }

    private fun subLabel(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(GlassPalette.TEXT_SECONDARY)
        textSize = 12f
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(12f)
            bottomMargin = dp(6f)
        }
    }

    private fun makeStatusPill(text: String, accent: Int): TextView = TextView(this).apply {
        this.text = text
        setTextColor(GlassPalette.TEXT_PRIMARY)
        textSize = 12f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(10f), dp(7f), dp(10f), dp(7f))
        background = OpticalGlassDrawable(dpF(12f), 0x2E122B4C, accent, dpF(1f), active = true)
    }

    private fun makeStatTile(label: String): Pair<LinearLayout, TextView> {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = OpticalGlassDrawable(dpF(15f), 0x2E0D223E, GlassPalette.CYAN, dpF(1f))
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
        }
        box.addView(TextView(this).apply {
            text = label
            setTextColor(GlassPalette.TEXT_MUTED)
            textSize = 11f
        })
        val valTv = TextView(this).apply {
            text = "--"
            setTextColor(GlassPalette.TEXT_PRIMARY)
            textSize = 14.5f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(3f)
            }
        }
        box.addView(valTv)
        return box to valTv
    }

    private fun makeModeCard(modeKey: String, title: String, desc: String, accent: Int): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = OpticalGlassDrawable(dpF(16f), 0x26122B4C, accent, dpF(1.2f), active = false)
            setPadding(dp(12f), dp(11f), dp(12f), dp(11f))
            tag = accent
            setOnClickListener {
                executor.execute {
                    RootEngine.setMode(modeKey)
                    mainHandler.post { refreshTelemetry() }
                }
            }
        }
        box.addView(TextView(this).apply {
            text = title
            setTextColor(GlassPalette.TEXT_PRIMARY)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
        })
        box.addView(TextView(this).apply {
            text = desc
            setTextColor(GlassPalette.TEXT_SECONDARY)
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(3f)
            }
        })
        attachSpringTouch(box)
        modeCards[modeKey] = box
        return box
    }

    private fun makeToggleRow(title: String, subtitle: String, onToggle: (Boolean) -> Unit): Pair<LinearLayout, GlassToggle> {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(9f), 0, dp(9f))
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10f) }
        }
        col.addView(TextView(this).apply {
            text = title
            setTextColor(GlassPalette.TEXT_PRIMARY)
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
        })
        col.addView(TextView(this).apply {
            text = subtitle
            setTextColor(GlassPalette.TEXT_MUTED)
            textSize = 11.5f
        })
        val toggle = GlassToggle(this, true).apply { onCheckedChanged = onToggle }
        row.addView(col)
        row.addView(toggle)
        return row to toggle
    }

    private fun makeChipButton(label: String, onClick: () -> Unit): TextView {
        val tv = TextView(this).apply {
            text = label
            setTextColor(GlassPalette.TEXT_SECONDARY)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(8f), dp(9f), dp(8f), dp(9f))
            background = OpticalGlassDrawable(dpF(13f), 0x26122B4C, GlassPalette.CYAN, dpF(1f))
            setOnClickListener { onClick() }
        }
        attachSpringTouch(tv)
        return tv
    }

    private fun styleChip(tv: TextView, active: Boolean, accent: Int) {
        tv.background = OpticalGlassDrawable(dpF(13f), 0x26122B4C, accent, dpF(1.1f), active = active)
        tv.setTextColor(if (active) Color.WHITE else GlassPalette.TEXT_SECONDARY)
    }
}
