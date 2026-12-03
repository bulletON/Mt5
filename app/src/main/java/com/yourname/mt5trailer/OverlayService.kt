package com.yourname.mt5trailer

import android.annotation.SuppressLint
import android.app.*
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.*
import android.widget.*
import java.util.Locale

class OverlayService : Service() {

    companion object {
        const val ACTION_START_BASIC = "com.yourname.mt5trailer.START_BASIC"
        const val ACTION_START_OCR = "com.yourname.mt5trailer.START_OCR"
    }

    private lateinit var windowManager: WindowManager
    private lateinit var rootLayout: LinearLayout
    private lateinit var settingsPanel: LinearLayout
    private lateinit var inspectorPanel: LinearLayout
    private lateinit var inspectorLogText: TextView
    private lateinit var toggleBtn: Button
    private lateinit var statusLabel: TextView
    private lateinit var traceSubLabel: TextView
    private lateinit var params: WindowManager.LayoutParams
    private var isCurrentlyPassThrough = false

    private var crosshairView: TextView? = null
    private var crosshairParams: WindowManager.LayoutParams? = null

    private val uiHandler = Handler(Looper.getMainLooper())
    private val statusUpdater = object : Runnable {
        override fun run() {
            if (::rootLayout.isInitialized) {
                val shouldShowWidget = !TrailState.autoHideOutsideMt5 || TrailState.isMt5Foreground
                val targetVis = if (shouldShowWidget) View.VISIBLE else View.GONE
                if (rootLayout.visibility != targetVis) {
                    rootLayout.visibility = targetVis
                    if (targetVis == View.GONE) {
                        settingsPanel.visibility = View.GONE
                        inspectorPanel.visibility = View.GONE
                        crosshairView?.visibility = View.GONE
                    } else {
                        crosshairView?.visibility = View.VISIBLE
                    }
                }
            }

            val panelClosed = settingsPanel.visibility == View.GONE && inspectorPanel.visibility == View.GONE
            val wantPassThrough = panelClosed && (System.currentTimeMillis() < TrailState.passThroughUntilMs)
            if (wantPassThrough != isCurrentlyPassThrough && ::rootLayout.isInitialized) {
                isCurrentlyPassThrough = wantPassThrough
                params.flags = if (wantPassThrough) {
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                } else {
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                }
                rootLayout.alpha = if (wantPassThrough) 0.45f else 1.0f
                try {
                    windowManager.updateViewLayout(rootLayout, params)
                } catch (_: Exception) {}
            }

            if (::toggleBtn.isInitialized) {
                toggleBtn.text = if (TrailState.isRunning) "ON" else "OFF"
                toggleBtn.setBackgroundColor(
                    if (TrailState.isRunning) Color.parseColor("#2E7D32") else Color.parseColor("#C62828")
                )
            }
            if (::statusLabel.isInitialized) {
                statusLabel.text = TrailState.statusText
            }
            if (::traceSubLabel.isInitialized) {
                traceSubLabel.visibility = View.VISIBLE
                val gesturePart = if (TrailState.lastGestureDebug.isNotEmpty()) " [${TrailState.lastGestureDebug}]" else ""
                traceSubLabel.text = "${TrailState.lastTraceNote}$gesturePart"
            }
            if (::inspectorPanel.isInitialized && inspectorPanel.visibility == View.VISIBLE) {
                inspectorLogText.text = TrailState.lastScreenDump
            }
            uiHandler.postDelayed(this, 180L)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate() {
        super.onCreate()
        TrailState.loadFromPrefs(this)
        startForegroundWithTypes(includeProjection = false)

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        val dm = resources.displayMetrics
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 20
            y = (dm.heightPixels * 0.72f).toInt()
        }

        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#EB1A1A1A"))
            setPadding(10, 8, 10, 8)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val dragHandle = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(2, 0, 6, 0)
            addView(Mt5SlLogoView(this@OverlayService, compact = true))
        }

        toggleBtn = Button(this).apply {
            text = if (TrailState.isRunning) "ON" else "OFF"
            textSize = 12f
            setBackgroundColor(if (TrailState.isRunning) Color.parseColor("#2E7D32") else Color.parseColor("#C62828"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                TrailState.isRunning = !TrailState.isRunning
                TrailState.resetTracking()
                text = if (TrailState.isRunning) "ON" else "OFF"
                setBackgroundColor(if (TrailState.isRunning) Color.parseColor("#2E7D32") else Color.parseColor("#C62828"))
            }
        }

        val setSlNowBtn = Button(this).apply {
            text = "SET SL"
            textSize = 11f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#EF6C00"))
            setOnClickListener {
                TrailState.isRunning = true
                TrailState.currentSl = 0.0
                TrailState.pendingNewSl = 0.0
                TrailState.phase = BotPhase.MONITORING
                TrailState.forceCheckNow = true
                TrailState.lastActionTime = 0L
                TrailState.lastHopTime = 0L
                TrailState.lastTraceNote = "Manual SET SL triggered..."
            }
        }

        val settingsBtn = Button(this).apply {
            text = "\u2699"
            textSize = 13f
            setOnClickListener { togglePanel(settingsPanel) }
        }

        val inspectBtn = Button(this).apply {
            text = "\uD83D\uDD0D"
            textSize = 12f
            setOnClickListener {
                TrailState.scanRequested = true
                ScreenOcrManager.captureSingleScanNow()
                togglePanel(inspectorPanel)
            }
        }

        topBar.addView(dragHandle)
        topBar.addView(toggleBtn)
        topBar.addView(setSlNowBtn)
        topBar.addView(settingsBtn)
        topBar.addView(inspectBtn)
        rootLayout.addView(topBar)

        statusLabel = TextView(this).apply {
            text = TrailState.statusText
            textSize = 11f
            setTextColor(Color.parseColor("#90CAF9"))
            setPadding(6, 4, 6, 0)
        }
        rootLayout.addView(statusLabel)

        traceSubLabel = TextView(this).apply {
            text = TrailState.lastTraceNote
            textSize = 10f
            setTextColor(Color.parseColor("#FFD54F"))
            setPadding(6, 2, 6, 0)
        }
        rootLayout.addView(traceSubLabel)

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        dragHandle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - initialTouchX).toInt()
                    params.y = initialY + (event.rawY - initialTouchY).toInt()
                    windowManager.updateViewLayout(rootLayout, params)
                    true
                }
                else -> false
            }
        }

        settingsPanel = buildSettingsPanel()
        settingsPanel.visibility = View.GONE
        rootLayout.addView(settingsPanel)

        inspectorPanel = buildInspectorPanel()
        inspectorPanel.visibility = View.GONE
        rootLayout.addView(inspectorPanel)

        if (TrailState.autoHideOutsideMt5 && !TrailState.isMt5Foreground) {
            rootLayout.visibility = View.GONE
        }
        windowManager.addView(rootLayout, params)
        uiHandler.post(statusUpdater)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_START_OCR) {
            val code = TrailState.mediaProjectionResultCode
            val data = TrailState.mediaProjectionData
            if (code != 0 && data != null) {
                startForegroundWithTypes(includeProjection = true)
                ScreenOcrManager.start(this, code, data)
            }
        }
        return START_STICKY
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun toggleCrosshairPicker() {
        if (crosshairView != null) {
            try { windowManager.removeView(crosshairView) } catch (_: Exception) {}
            crosshairView = null
            crosshairParams = null
            Toast.makeText(this, "Crosshair closed", Toast.LENGTH_SHORT).show()
            return
        }

        val cp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 420
            y = 900
        }

        val badge = TextView(this).apply {
            text = " \u271A 420,900 "
            textSize = 13f
            setTextColor(Color.BLACK)
            setBackgroundColor(Color.parseColor("#00E5FF"))
            setPadding(12, 8, 12, 8)
        }

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        badge.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = cp.x
                    startY = cp.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (kotlin.math.abs(dx) > 6 || kotlin.math.abs(dy) > 6) moved = true
                    cp.x = startX + dx
                    cp.y = startY + dy
                    windowManager.updateViewLayout(badge, cp)
                    val cx = cp.x + badge.width / 2
                    val cy = cp.y + badge.height / 2
                    TrailState.pickedX = cx
                    TrailState.pickedY = cy
                    badge.text = " \u271A $cx,$cy "
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        val cx = cp.x + badge.width / 2
                        val cy = cp.y + badge.height / 2
                        val xyStr = "$cx,$cy"
                        val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cb.setPrimaryClip(ClipData.newPlainText("MT5XY", xyStr))
                        Toast.makeText(this@OverlayService, "Copied XY: $xyStr", Toast.LENGTH_SHORT).show()
                    }
                    true
                }
                else -> false
            }
        }

        crosshairParams = cp
        crosshairView = badge
        windowManager.addView(badge, cp)
        Toast.makeText(this, "Drag \u271A onto any MT5 button, tap to copy X,Y", Toast.LENGTH_SHORT).show()
    }

    private fun buildSettingsPanel(): LinearLayout {
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(620, 760)
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(4, 10, 4, 6)
        }
        scroll.addView(panel)

        val unitModes = listOf("DOLLAR", "PRICE")
        var unitIdx = unitModes.indexOf(TrailState.slUnitMode.uppercase()).coerceAtLeast(0)
        val unitBtn = Button(this).apply {
            text = if (unitModes[unitIdx] == "DOLLAR") "SL FORMAT: $ MAX LOSS" else "SL FORMAT: PRICE PTS"
            setBackgroundColor(Color.parseColor("#00695C"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                unitIdx = (unitIdx + 1) % unitModes.size
                text = if (unitModes[unitIdx] == "DOLLAR") "SL FORMAT: $ MAX LOSS" else "SL FORMAT: PRICE PTS"
            }
        }

        val maxLossInput = makeInput("Max Loss ($ USD, e.g. 3.00)", TrailState.maxLossUsd.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val stepUsdInput = makeInput("Trail Step ($ USD, e.g. 0.50)", TrailState.trailStepUsd.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val trailPtsInput = makeInput("Trail Dist (Price Pts)", TrailState.trailDistance.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val stepPtsInput = makeInput("Min Step (Price Pts)", TrailState.minStep.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val manualPriceInput = makeInput("Exact SL Price (0 = auto)", TrailState.manualSlPrice.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)

        val liveCalcLabel = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.parseColor("#80CBC4"))
            setPadding(4, 4, 4, 6)
        }

        fun refreshOverlayPreview() {
            val usd = maxLossInput.text.toString().toDoubleOrNull() ?: TrailState.maxLossUsd
            val pts = usd / TrailState.usdPerPricePoint()
            val exact = manualPriceInput.text.toString().toDoubleOrNull() ?: 0.0
            val lot = TrailState.effectiveLotSize()
            if (exact > 0.0 && TrailState.entryPrice > 0.0) {
                val signed = TrailState.slSignedUsdFromEntry(exact, TrailState.entryPrice)
                liveCalcLabel.text = "Exact SL ${TrailState.formatPrice(exact)} = ${TrailState.formatSignedUsd(signed)} ($lot lot)"
            } else if (TrailState.entryPrice > 0.0) {
                val autoPrice = TrailState.slPriceForMaxLossUsd(usd, TrailState.entryPrice)
                liveCalcLabel.text = "-$${String.format(Locale.US, "%.2f", usd)} loss -> SL ${TrailState.formatPrice(autoPrice)} ($lot lot)"
            } else {
                liveCalcLabel.text = "-$${String.format(Locale.US, "%.2f", usd)} max loss = ${String.format(Locale.US, "%.2f", pts)} pts ($lot lot)"
            }
        }
        refreshOverlayPreview()

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { refreshOverlayPreview() }
        }
        maxLossInput.addTextChangedListener(watcher)
        manualPriceInput.addTextChangedListener(watcher)

        val modes = listOf("CHART_AUTOHOP", "CHART_OCR", "TRADE_TAB")
        var modeIdx = modes.indexOf(TrailState.detectionMode.uppercase()).coerceAtLeast(0)
        val modeBtn = Button(this).apply {
            text = "MODE: ${modes[modeIdx]}"
            setOnClickListener {
                modeIdx = (modeIdx + 1) % modes.size
                text = "MODE: ${modes[modeIdx]}"
            }
        }

        val sides = listOf("AUTO", "BUY", "SELL")
        var sideIdx = sides.indexOf(TrailState.sideMode.uppercase()).coerceAtLeast(0)
        val sideBtn = Button(this).apply {
            text = "SIDE: ${sides[sideIdx]}"
            setOnClickListener {
                sideIdx = (sideIdx + 1) % sides.size
                text = "SIDE: ${sides[sideIdx]}"
            }
        }

        val symbolInput = makeInput("Symbol (AUTO or XAUUSD)", TrailState.symbolFilter, InputType.TYPE_CLASS_TEXT)
        val targetUsdInput = makeInput("Target Profit ($ USD, 0=off)", TrailState.targetProfitUsd.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val slIdxInput = makeInput("SL Box Index (0 or 1)", TrailState.slFieldIndex.toString(), InputType.TYPE_CLASS_NUMBER)

        val crosshairBtn = Button(this).apply {
            text = "\uD83C\uDFAF TOGGLE XY CROSSHAIR PICKER"
            setOnClickListener { toggleCrosshairPicker() }
        }

        val autoHideBtn = Button(this).apply {
            text = if (TrailState.autoHideOutsideMt5) "AUTO-HIDE OUTSIDE MT5: ON" else "AUTO-HIDE OUTSIDE MT5: OFF"
            setOnClickListener {
                TrailState.autoHideOutsideMt5 = !TrailState.autoHideOutsideMt5
                TrailState.saveToPrefs(this@OverlayService)
                text = if (TrailState.autoHideOutsideMt5) "AUTO-HIDE OUTSIDE MT5: ON" else "AUTO-HIDE OUTSIDE MT5: OFF"
            }
        }

        val dryRunBtn = Button(this).apply {
            text = if (TrailState.dryRunMode) "DRY RUN: ON (Safe)" else "DRY RUN: OFF (Live)"
            setOnClickListener {
                TrailState.dryRunMode = !TrailState.dryRunMode
                text = if (TrailState.dryRunMode) "DRY RUN: ON (Safe)" else "DRY RUN: OFF (Live)"
            }
        }

        val saveBtn = Button(this).apply {
            text = "SAVE & APPLY SL NOW"
            setBackgroundColor(Color.parseColor("#1565C0"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                val prevEntry = TrailState.entryPrice
                val prevVerified = TrailState.entryVerifiedFromTradeTab
                val prevPeak = TrailState.peakPrice
                TrailState.slUnitMode = unitModes[unitIdx]
                TrailState.maxLossUsd = maxLossInput.text.toString().toDoubleOrNull() ?: TrailState.maxLossUsd
                TrailState.trailStepUsd = stepUsdInput.text.toString().toDoubleOrNull() ?: TrailState.trailStepUsd
                TrailState.trailDistance = trailPtsInput.text.toString().toDoubleOrNull() ?: TrailState.trailDistance
                TrailState.minStep = stepPtsInput.text.toString().toDoubleOrNull() ?: TrailState.minStep
                TrailState.manualSlPrice = manualPriceInput.text.toString().toDoubleOrNull() ?: 0.0
                TrailState.detectionMode = modes[modeIdx]
                TrailState.sideMode = sides[sideIdx]
                TrailState.symbolFilter = symbolInput.text.toString().trim().uppercase().ifEmpty { "AUTO" }
                TrailState.targetProfitUsd = targetUsdInput.text.toString().toDoubleOrNull() ?: 0.0
                TrailState.slFieldIndex = slIdxInput.text.toString().toIntOrNull() ?: 0
                TrailState.saveToPrefs(this@OverlayService)

                TrailState.currentSl = 0.0
                TrailState.pendingNewSl = 0.0
                TrailState.phase = BotPhase.MONITORING
                TrailState.forceCheckNow = true
                if (prevEntry > 0.0) {
                    TrailState.entryPrice = prevEntry
                    TrailState.entryVerifiedFromTradeTab = prevVerified
                }
                if (prevPeak > 0.0) TrailState.peakPrice = prevPeak
                togglePanel(settingsPanel)
            }
        }

        val openFullEditorBtn = Button(this).apply {
            text = "FULL EDITOR / WORKFLOW STEPS / JSON"
            setOnClickListener {
                togglePanel(settingsPanel)
                val i = Intent(this@OverlayService, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(i)
            }
        }

        panel.addView(unitBtn)
        panel.addView(makeMiniLabel("Max Loss Limit ($ USD, e.g. 3.00)"))
        panel.addView(maxLossInput)
        panel.addView(makeMiniLabel("Trailing Step ($ USD, e.g. 0.50)"))
        panel.addView(stepUsdInput)
        panel.addView(makeMiniLabel("Exact SL Price Override (0 = auto from $ loss)"))
        panel.addView(manualPriceInput)
        panel.addView(liveCalcLabel)
        panel.addView(makeMiniLabel("Trail Distance (Price Pts - if PRICE mode)"))
        panel.addView(trailPtsInput)
        panel.addView(makeMiniLabel("Min Step (Price Pts - if PRICE mode)"))
        panel.addView(stepPtsInput)
        panel.addView(modeBtn)
        panel.addView(sideBtn)
        panel.addView(makeMiniLabel("Symbol (AUTO = auto-detect)"))
        panel.addView(symbolInput)
        panel.addView(makeMiniLabel("Virtual Take-Profit ($ USD, 0 = off)"))
        panel.addView(targetUsdInput)
        panel.addView(makeMiniLabel("SL Input Index (0 or 1)"))
        panel.addView(slIdxInput)
        panel.addView(crosshairBtn)
        panel.addView(autoHideBtn)
        panel.addView(dryRunBtn)
        panel.addView(saveBtn)
        panel.addView(openFullEditorBtn)

        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(scroll)
        }
        return wrapper
    }

    private fun buildInspectorPanel(): LinearLayout {
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(4, 10, 4, 6)
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val rescanBtn = Button(this).apply {
            text = "RESCAN"
            setOnClickListener {
                TrailState.scanRequested = true
                ScreenOcrManager.captureSingleScanNow()
            }
        }

        val copyBtn = Button(this).apply {
            text = "COPY"
            setOnClickListener {
                val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("MT5Scan", TrailState.lastScreenDump))
                Toast.makeText(this@OverlayService, "UI + OCR log copied", Toast.LENGTH_SHORT).show()
            }
        }

        val closeBtn = Button(this).apply {
            text = "X"
            setOnClickListener { togglePanel(inspectorPanel) }
        }

        btnRow.addView(rescanBtn)
        btnRow.addView(copyBtn)
        btnRow.addView(closeBtn)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(640, 520)
            setBackgroundColor(Color.parseColor("#111111"))
        }

        inspectorLogText = TextView(this).apply {
            text = TrailState.lastScreenDump
            textSize = 11f
            setTextColor(Color.parseColor("#A5D6A7"))
            setPadding(12, 12, 12, 12)
        }
        scroll.addView(inspectorLogText)

        wrapper.addView(btnRow)
        wrapper.addView(scroll)
        return wrapper
    }

    private fun makeMiniLabel(textStr: String): TextView {
        return TextView(this).apply {
            text = textStr
            textSize = 11f
            setTextColor(Color.LTGRAY)
            setPadding(2, 6, 0, 0)
        }
    }

    private fun makeInput(hintText: String, initialValue: String, inputTypeFlag: Int): EditText {
        return EditText(this).apply {
            hint = hintText
            setText(initialValue)
            inputType = inputTypeFlag
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            textSize = 13f
        }
    }

    private fun togglePanel(target: LinearLayout) {
        val isOpening = target.visibility == View.GONE
        settingsPanel.visibility = View.GONE
        inspectorPanel.visibility = View.GONE
        target.visibility = if (isOpening) View.VISIBLE else View.GONE

        isCurrentlyPassThrough = false
        rootLayout.alpha = 1.0f
        params.flags = if (isOpening && target === settingsPanel) {
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        windowManager.updateViewLayout(rootLayout, params)
    }

    private fun startForegroundWithTypes(includeProjection: Boolean) {
        val channelId = "mt5_overlay_channel"
        val channel = NotificationChannel(channelId, "MT5SL Overlay", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)

        val notification = Notification.Builder(this, channelId)
            .setContentTitle("MT5SL Trailing SL Active")
            .setContentText(if (includeProjection) "Chart OCR & Max-Loss SL running" else "Auto-Hop & Max-Loss SL running")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val types = if (includeProjection) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            startForeground(101, notification, types)
        } else {
            startForeground(101, notification)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        uiHandler.removeCallbacks(statusUpdater)
        ScreenOcrManager.stop()
        if (crosshairView != null) {
            try { windowManager.removeView(crosshairView) } catch (_: Exception) {}
        }
        if (::rootLayout.isInitialized) windowManager.removeView(rootLayout)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
