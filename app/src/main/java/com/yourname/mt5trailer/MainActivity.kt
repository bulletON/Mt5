package com.yourname.mt5trailer

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.widget.*
import java.util.Locale

class MainActivity : Activity() {

    companion object {
        private const val REQ_SCREEN_CAPTURE = 2002
        const val EXTRA_AUTO_REQUEST_OCR = "auto_request_ocr"
    }

    private lateinit var overlayStatusText: TextView
    private lateinit var accessibilityStatusText: TextView
    private lateinit var ocrStatusText: TextView
    private lateinit var oneTapRunBtn: Button
    private lateinit var startBtn: Button

    private lateinit var autoLaunchMt5Switch: Switch
    private lateinit var autoHideWidgetSwitch: Switch
    private lateinit var modeSpinner: Spinner
    private lateinit var slUnitSpinner: Spinner
    private lateinit var symbolInput: EditText
    private lateinit var sideSpinner: Spinner
    private lateinit var maxLossUsdInput: EditText
    private lateinit var trailStepUsdInput: EditText
    private lateinit var trailPtsInput: EditText
    private lateinit var stepPtsInput: EditText
    private lateinit var manualSlPriceInput: EditText
    private lateinit var conversionPreviewText: TextView

    private lateinit var lotOverrideInput: EditText
    private lateinit var contractOverrideInput: EditText
    private lateinit var activationUsdInput: EditText
    private lateinit var beTriggerUsdInput: EditText
    private lateinit var beOffsetUsdInput: EditText
    private lateinit var targetProfitUsdInput: EditText
    private lateinit var targetPriceInput: EditText

    private lateinit var chartRegexInput: EditText
    private lateinit var topBarMinPctInput: EditText
    private lateinit var topBarMaxPctInput: EditText
    private lateinit var ocrMsInput: EditText
    private lateinit var hopMsInput: EditText
    private lateinit var settleMsInput: EditText

    private lateinit var menuModifyInput: EditText
    private lateinit var menuCloseInput: EditText
    private lateinit var confirmModifyInput: EditText
    private lateinit var confirmCloseInput: EditText
    private lateinit var chartsTabInput: EditText
    private lateinit var slIndexInput: EditText
    private lateinit var holdMsInput: EditText
    private lateinit var pollMsInput: EditText
    private lateinit var cooldownMsInput: EditText

    private lateinit var tradeTabXyInput: EditText
    private lateinit var rowXyInput: EditText
    private lateinit var menuXyInput: EditText
    private lateinit var confirmXyInput: EditText
    private lateinit var chartsTabXyInput: EditText

    private lateinit var dryRunSwitch: Switch
    private lateinit var customPipelineSwitch: Switch
    private lateinit var stepsContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TrailState.loadFromPrefs(this)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
            }
        }

        val scrollView = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#121212"))
        }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 44, 36, 80)
        }
        scrollView.addView(layout)

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 16)
        }
        val logoBadge = Mt5SlLogoView(this, compact = false)
        val title = TextView(this).apply {
            text = "Max-Loss & Trailing SL (v3.4)"
            textSize = 18f
            setTextColor(Color.WHITE)
            setPadding(24, 0, 0, 0)
        }
        headerRow.addView(logoBadge)
        headerRow.addView(title)
        layout.addView(headerRow)

        overlayStatusText = makeStatusLabel()
        val overlayBtn = Button(this).apply {
            text = "1. Grant Overlay Permission"
            setOnClickListener {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            }
        }

        accessibilityStatusText = makeStatusLabel()
        val accessibilityBtn = Button(this).apply {
            text = "2. Enable Accessibility Service"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        ocrStatusText = makeStatusLabel()

        oneTapRunBtn = Button(this).apply {
            text = "3. START OCR (Pick 'Entire screen') & OPEN MT5"
            setBackgroundColor(Color.parseColor("#00796B"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                saveAllInputs()
                requestScreenCapturePrompt()
            }
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 16, 0, 12)
        }

        startBtn = Button(this).apply {
            text = "START AUTO-HOP & OPEN MT5 (RECOMMENDED)"
            setBackgroundColor(Color.parseColor("#2E7D32"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                saveAllInputs()
                TrailState.detectionMode = "CHART_AUTOHOP"
                modeSpinner.setSelection(1)
                TrailState.isRunning = true
                TrailState.resetTracking()
                TrailState.saveToPrefs(this@MainActivity)
                launchOverlayService(startOcr = false, openMt5 = TrailState.autoLaunchMt5OnStart)
            }
        }

        val stopBtn = Button(this).apply {
            text = "STOP ALL"
            setBackgroundColor(Color.parseColor("#C62828"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                TrailState.isRunning = false
                ScreenOcrManager.stop()
                stopService(Intent(this@MainActivity, OverlayService::class.java))
                refreshPermissionStatus()
                Toast.makeText(this@MainActivity, "MT5SL stopped", Toast.LENGTH_SHORT).show()
            }
        }
        btnRow.addView(startBtn)
        btnRow.addView(stopBtn)

        autoLaunchMt5Switch = Switch(this).apply {
            text = "Auto-Open MetaTrader 5 when starting"
            setTextColor(Color.parseColor("#A5D6A7"))
            isChecked = TrailState.autoLaunchMt5OnStart
            setPadding(0, 8, 0, 6)
        }

        autoHideWidgetSwitch = Switch(this).apply {
            text = "Auto-Hide Floating Widget when MT5 is not on screen"
            setTextColor(Color.parseColor("#80CBC4"))
            isChecked = TrailState.autoHideOutsideMt5
            setPadding(0, 6, 0, 12)
        }

        layout.addView(overlayStatusText)
        layout.addView(overlayBtn)
        layout.addView(accessibilityStatusText)
        layout.addView(accessibilityBtn)
        layout.addView(ocrStatusText)
        layout.addView(oneTapRunBtn)
        layout.addView(btnRow)
        layout.addView(autoLaunchMt5Switch)
        layout.addView(autoHideWidgetSwitch)

        // --- Section 1: Max Loss ($) & Dual Price/Loss Format ---
        layout.addView(makeSectionHeader("1. Max Loss Limit ($) & SL Format"))

        layout.addView(makeFieldLabel("SL Input Format Mode"))
        slUnitSpinner = Spinner(this).apply {
            val units = arrayOf("DOLLAR", "PRICE")
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, units)
            setSelection(units.indexOf(TrailState.slUnitMode.uppercase()).coerceAtLeast(0))
        }
        layout.addView(slUnitSpinner)

        maxLossUsdInput = addLabeledInput(layout, "Maximum Loss Limit ($ USD, e.g. 3.00)", TrailState.maxLossUsd.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        trailStepUsdInput = addLabeledInput(layout, "Trailing Step ($ USD, e.g. 0.50)", TrailState.trailStepUsd.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        trailPtsInput = addLabeledInput(layout, "Trail Distance in Price Points (when PRICE mode)", TrailState.trailDistance.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        stepPtsInput = addLabeledInput(layout, "Trailing Step in Price Points (when PRICE mode)", TrailState.minStep.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        manualSlPriceInput = addLabeledInput(layout, "Editable Exact SL Price Override (0 = auto from $ loss)", TrailState.manualSlPrice.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)

        conversionPreviewText = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#80CBC4"))
            setPadding(8, 10, 8, 8)
        }
        layout.addView(conversionPreviewText)

        lotOverrideInput = addLabeledInput(layout, "Lot Size Override (0 = Auto-detect e.g. 0.01)", TrailState.lotSizeOverride.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        contractOverrideInput = addLabeledInput(layout, "Contract Size Override (0 = Auto: XAU=100, FX=100000)", TrailState.contractSizeOverride.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)

        val previewWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { updateConversionPreview() }
        }
        maxLossUsdInput.addTextChangedListener(previewWatcher)
        manualSlPriceInput.addTextChangedListener(previewWatcher)
        lotOverrideInput.addTextChangedListener(previewWatcher)
        contractOverrideInput.addTextChangedListener(previewWatcher)
        updateConversionPreview()

        // --- Section 2: Detection Mode & Profit Protection ---
        layout.addView(makeSectionHeader("2. Detection Mode & Profit Protection ($)"))

        layout.addView(makeFieldLabel("Detection Mode"))
        modeSpinner = Spinner(this).apply {
            val modes = arrayOf("CHART_AUTOHOP", "CHART_OCR", "TRADE_TAB")
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, modes)
            setSelection(modes.indexOf(TrailState.detectionMode.uppercase()).coerceAtLeast(0))
        }
        layout.addView(modeSpinner)

        symbolInput = addLabeledInput(layout, "Symbol (AUTO or exact e.g. XAUUSD)", TrailState.symbolFilter, InputType.TYPE_CLASS_TEXT)

        layout.addView(makeFieldLabel("Trade Side Mode"))
        sideSpinner = Spinner(this).apply {
            val sides = arrayOf("AUTO", "BUY", "SELL")
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, sides)
            setSelection(sides.indexOf(TrailState.sideMode.uppercase()).coerceAtLeast(0))
        }
        layout.addView(sideSpinner)

        activationUsdInput = addLabeledInput(layout, "Activation Profit ($ USD, 0 = set SL & trail immediately)", TrailState.activationProfitUsd.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        beTriggerUsdInput = addLabeledInput(layout, "Breakeven Trigger Profit ($ USD, 0 = off)", TrailState.breakevenTriggerUsd.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        beOffsetUsdInput = addLabeledInput(layout, "Breakeven Lock Profit ($ USD)", TrailState.breakevenOffsetUsd.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        targetProfitUsdInput = addLabeledInput(layout, "Virtual Take-Profit ($ USD, 0 = off)", TrailState.targetProfitUsd.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        targetPriceInput = addLabeledInput(layout, "Virtual Take-Profit Price (0 = off)", TrailState.targetPrice.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)

        // --- Section 3: Chart OCR & Auto-Hop Settings ---
        layout.addView(makeSectionHeader("3. Chart OCR & Auto-Hop Rules"))

        chartRegexInput = addLabeledInput(layout, "Chart Trade Line Regex", TrailState.chartTradeRegex, InputType.TYPE_CLASS_TEXT)
        topBarMinPctInput = addLabeledInput(layout, "One-Click Bar Top Y (% of screen)", TrailState.topBarMinYPercent.toString(), InputType.TYPE_CLASS_NUMBER)
        topBarMaxPctInput = addLabeledInput(layout, "One-Click Bar Bottom Y (% of screen)", TrailState.topBarMaxYPercent.toString(), InputType.TYPE_CLASS_NUMBER)
        ocrMsInput = addLabeledInput(layout, "Chart OCR Scan Interval (ms)", TrailState.ocrIntervalMs.toString(), InputType.TYPE_CLASS_NUMBER)
        hopMsInput = addLabeledInput(layout, "Chart Auto-Hop Interval (ms)", TrailState.autoHopIntervalMs.toString(), InputType.TYPE_CLASS_NUMBER)
        settleMsInput = addLabeledInput(layout, "Trade Tab Switch Settle Delay (ms)", TrailState.tabSwitchSettleMs.toString(), InputType.TYPE_CLASS_NUMBER)

        // --- Section 4: MT5 UI Labels & Timings ---
        layout.addView(makeSectionHeader("4. MT5 UI Labels & Timings (Future Update Proof)"))

        menuModifyInput = addLabeledInput(layout, "Menu 'Modify' Label", TrailState.menuModifyText, InputType.TYPE_CLASS_TEXT)
        menuCloseInput = addLabeledInput(layout, "Menu 'Close' Label", TrailState.menuCloseText, InputType.TYPE_CLASS_TEXT)
        confirmModifyInput = addLabeledInput(layout, "Screen 'Modify' Submit Label", TrailState.screenModifyBtnText, InputType.TYPE_CLASS_TEXT)
        confirmCloseInput = addLabeledInput(layout, "Screen 'Close' Submit Label", TrailState.screenCloseBtnText, InputType.TYPE_CLASS_TEXT)
        chartsTabInput = addLabeledInput(layout, "Server Confirmation 'HIDE' Button Label", TrailState.screenHideBtnText, InputType.TYPE_CLASS_TEXT)
        slIndexInput = addLabeledInput(layout, "SL Input Box Index (0 = 1st box, 1 = 2nd box)", TrailState.slFieldIndex.toString(), InputType.TYPE_CLASS_NUMBER)
        holdMsInput = addLabeledInput(layout, "Long-Press Hold Duration (ms)", TrailState.longPressDurationMs.toString(), InputType.TYPE_CLASS_NUMBER)
        pollMsInput = addLabeledInput(layout, "Accessibility Poll Interval (ms)", TrailState.pollIntervalMs.toString(), InputType.TYPE_CLASS_NUMBER)
        cooldownMsInput = addLabeledInput(layout, "Post-Modify Cooldown (ms)", TrailState.cooldownMs.toString(), InputType.TYPE_CLASS_NUMBER)

        // --- Section 5: Custom Screen Coordinates ---
        layout.addView(makeSectionHeader("5. Custom Tap Coordinates X,Y (0,0 = Auto)"))

        tradeTabXyInput = addLabeledInput(layout, "Bottom Middle Trade Tab X,Y", "${TrailState.customTradeTabX},${TrailState.customTradeTabY}", InputType.TYPE_CLASS_TEXT)
        rowXyInput = addLabeledInput(layout, "Trade Position Row Long-Press X,Y", "${TrailState.customRowX},${TrailState.customRowY}", InputType.TYPE_CLASS_TEXT)
        menuXyInput = addLabeledInput(layout, "Popup Menu 'Modify' X,Y", "${TrailState.customMenuModifyX},${TrailState.customMenuModifyY}", InputType.TYPE_CLASS_TEXT)
        confirmXyInput = addLabeledInput(layout, "Modify Screen Submit X,Y", "${TrailState.customConfirmModifyX},${TrailState.customConfirmModifyY}", InputType.TYPE_CLASS_TEXT)
        chartsTabXyInput = addLabeledInput(layout, "Bottom 'Charts' Tab X,Y", "${TrailState.customChartsTabX},${TrailState.customChartsTabY}", InputType.TYPE_CLASS_TEXT)

        dryRunSwitch = Switch(this).apply {
            text = "Dry-Run Safe Mode (Test menus without submitting)"
            setTextColor(Color.parseColor("#FFD54F"))
            isChecked = TrailState.dryRunMode
            setPadding(0, 20, 0, 12)
        }
        layout.addView(dryRunSwitch)

        // --- Section 6: Custom Action Pipeline ---
        layout.addView(makeSectionHeader("6. Custom UI Action Pipeline (Add / Edit Any Step)"))

        customPipelineSwitch = Switch(this).apply {
            text = "Use Custom Step-by-Step Pipeline"
            setTextColor(Color.parseColor("#80CBC4"))
            isChecked = TrailState.useCustomPipeline
            setPadding(0, 8, 0, 12)
        }
        layout.addView(customPipelineSwitch)

        stepsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        layout.addView(stepsContainer)
        rebuildStepsListUI()

        val stepBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 8, 0, 16)
        }
        val addStepBtn = Button(this).apply {
            text = "+ ADD STEP"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { showEditStepDialog(-1) }
        }
        val resetStepsBtn = Button(this).apply {
            text = "RESET STEPS"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                TrailState.resetDefaultSteps()
                TrailState.saveToPrefs(this@MainActivity)
                rebuildStepsListUI()
            }
        }
        stepBtnRow.addView(addStepBtn)
        stepBtnRow.addView(resetStepsBtn)
        layout.addView(stepBtnRow)

        val saveAllBtn = Button(this).apply {
            text = "SAVE ALL CHANGES"
            setBackgroundColor(Color.parseColor("#1565C0"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                saveAllInputs()
                Toast.makeText(this@MainActivity, "All max-loss & SL rules saved!", Toast.LENGTH_SHORT).show()
            }
        }
        layout.addView(saveAllBtn)

        val jsonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 12, 0, 12)
        }
        val exportBtn = Button(this).apply {
            text = "COPY JSON"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                saveAllInputs()
                val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("MT5TrailerConfig", TrailState.exportJson()))
                Toast.makeText(this@MainActivity, "Full JSON config copied", Toast.LENGTH_SHORT).show()
            }
        }
        val importBtn = Button(this).apply {
            text = "PASTE JSON"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { showImportJsonDialog() }
        }
        jsonRow.addView(exportBtn)
        jsonRow.addView(importBtn)
        layout.addView(jsonRow)

        val viewDumpBtn = Button(this).apply {
            text = "VIEW LAST SCREEN & OCR SCAN LOG"
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("MT5 UI & OCR Elements")
                    .setMessage(TrailState.lastScreenDump)
                    .setPositiveButton("Copy") { _, _ ->
                        val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cb.setPrimaryClip(ClipData.newPlainText("MT5Scan", TrailState.lastScreenDump))
                    }
                    .setNegativeButton("Close", null)
                    .show()
            }
        }
        layout.addView(viewDumpBtn)

        setContentView(scrollView)

        if (intent?.getBooleanExtra(EXTRA_AUTO_REQUEST_OCR, false) == true) {
            requestScreenCapturePrompt()
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent?.getBooleanExtra(EXTRA_AUTO_REQUEST_OCR, false) == true) {
            requestScreenCapturePrompt()
        }
    }

    private fun requestScreenCapturePrompt() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Grant Overlay Permission first", Toast.LENGTH_SHORT).show()
            return
        }
        if (!isAccessibilityEnabled()) {
            Toast.makeText(this, "Enable Accessibility Service first", Toast.LENGTH_SHORT).show()
            return
        }
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_SCREEN_CAPTURE)
    }

    private fun updateConversionPreview() {
        val lossUsd = maxLossUsdInput.text.toString().toDoubleOrNull() ?: TrailState.maxLossUsd
        val lot = (lotOverrideInput.text.toString().toDoubleOrNull() ?: 0.0).let {
            if (it > 0.0) it else TrailState.detectedLotSize.coerceAtLeast(0.01)
        }
        val contract = (contractOverrideInput.text.toString().toDoubleOrNull() ?: 0.0).let {
            if (it > 0.0) it else TrailState.effectiveContractSize()
        }
        val usdPerPt = (lot * contract).coerceAtLeast(0.0001)
        val pts = lossUsd / usdPerPt
        val manualPrice = manualSlPriceInput.text.toString().toDoubleOrNull() ?: 0.0

        val base = String.format(
            Locale.US,
            "Preview (%.2f lot, %.0f contract): -$%.2f max loss = %.2f price pts",
            lot, contract, lossUsd, pts
        )
        val extra = if (manualPrice > 0.0 && TrailState.entryPrice > 0.0) {
            val signed = TrailState.slSignedUsdFromEntry(manualPrice, TrailState.entryPrice)
            " | Exact SL ${TrailState.formatPrice(manualPrice)} = ${TrailState.formatSignedUsd(signed)}"
        } else if (TrailState.entryPrice > 0.0) {
            val calcSl = TrailState.slPriceForMaxLossUsd(lossUsd, TrailState.entryPrice)
            " | Auto SL from entry: ${TrailState.formatPrice(calcSl)}"
        } else {
            ""
        }
        conversionPreviewText.text = base + extra
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStatus()
        updateConversionPreview()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_SCREEN_CAPTURE) {
            if (resultCode == RESULT_OK && data != null) {
                TrailState.mediaProjectionResultCode = resultCode
                TrailState.mediaProjectionData = data
                TrailState.detectionMode = "CHART_OCR"
                TrailState.isRunning = true
                TrailState.resetTracking()
                modeSpinner.setSelection(0)
                TrailState.saveToPrefs(this)
                launchOverlayService(startOcr = true, openMt5 = TrailState.autoLaunchMt5OnStart)
            } else {
                Toast.makeText(this, "Screen capture cancelled", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun rebuildStepsListUI() {
        stepsContainer.removeAllViews()
        TrailState.customModifySteps.forEachIndexed { index, step ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setBackgroundColor(Color.parseColor("#1D1D1D"))
                setPadding(16, 12, 16, 12)
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                lp.setMargins(0, 4, 0, 4)
                layoutParams = lp
            }

            val label = TextView(this).apply {
                val stateTag = if (step.enabled) "ON" else "OFF"
                val xyTag = if (step.x > 0 || step.y > 0) " @(${step.x},${step.y})" else ""
                text = "${index + 1}. [$stateTag] ${step.type}: '${step.target}'$xyTag"
                textSize = 12f
                setTextColor(if (step.enabled) Color.WHITE else Color.GRAY)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val editBtn = Button(this).apply {
                text = "Edit"
                textSize = 11f
                setOnClickListener { showEditStepDialog(index) }
            }

            val delBtn = Button(this).apply {
                text = "X"
                textSize = 11f
                setOnClickListener {
                    TrailState.customModifySteps.removeAt(index)
                    TrailState.saveToPrefs(this@MainActivity)
                    rebuildStepsListUI()
                }
            }

            row.addView(label)
            row.addView(editBtn)
            row.addView(delBtn)
            stepsContainer.addView(row)
        }
    }

    private fun showEditStepDialog(index: Int) {
        val existing = if (index >= 0) TrailState.customModifySteps[index] else ActionStep("TAP_TEXT", "")
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 20, 32, 10)
        }

        val types = arrayOf(
            "TAP_BOTTOM_TAB",
            "LONG_PRESS_TEXT",
            "TAP_TEXT",
            "SET_SL_TEXT",
            "TAP_XY",
            "LONG_PRESS_XY",
            "WAIT_MS"
        )
        val typeSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, types)
            setSelection(types.indexOf(existing.type).coerceAtLeast(0))
        }

        val targetEt = EditText(this).apply {
            hint = "Target (text, tab index 1/2, or ms)"
            setText(existing.target)
        }
        val xyEt = EditText(this).apply {
            hint = "Optional X,Y coordinates (e.g. 540,1200)"
            setText("${existing.x},${existing.y}")
        }
        val idxEt = EditText(this).apply {
            hint = "EditText index (0 or 1)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(existing.fieldIndex.toString())
        }
        val enabledCb = CheckBox(this).apply {
            text = "Step Enabled"
            isChecked = existing.enabled
        }

        box.addView(typeSpinner)
        box.addView(targetEt)
        box.addView(xyEt)
        box.addView(idxEt)
        box.addView(enabledCb)

        AlertDialog.Builder(this)
            .setTitle(if (index >= 0) "Edit Step #${index + 1}" else "Add Workflow Step")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val xy = parseXy(xyEt.text.toString())
                val updated = ActionStep(
                    type = typeSpinner.selectedItem.toString(),
                    target = targetEt.text.toString().trim(),
                    x = xy.first,
                    y = xy.second,
                    fieldIndex = idxEt.text.toString().toIntOrNull() ?: 0,
                    enabled = enabledCb.isChecked
                )
                if (index >= 0) {
                    TrailState.customModifySteps[index] = updated
                } else {
                    TrailState.customModifySteps.add(updated)
                }
                TrailState.saveToPrefs(this)
                rebuildStepsListUI()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun saveAllInputs() {
        TrailState.autoLaunchMt5OnStart = autoLaunchMt5Switch.isChecked
        TrailState.autoHideOutsideMt5 = autoHideWidgetSwitch.isChecked
        TrailState.slUnitMode = slUnitSpinner.selectedItem?.toString() ?: "DOLLAR"
        TrailState.maxLossUsd = maxLossUsdInput.text.toString().toDoubleOrNull() ?: TrailState.maxLossUsd
        TrailState.trailStepUsd = trailStepUsdInput.text.toString().toDoubleOrNull() ?: TrailState.trailStepUsd
        TrailState.trailDistance = trailPtsInput.text.toString().toDoubleOrNull() ?: TrailState.trailDistance
        TrailState.minStep = stepPtsInput.text.toString().toDoubleOrNull() ?: TrailState.minStep
        TrailState.manualSlPrice = manualSlPriceInput.text.toString().toDoubleOrNull() ?: 0.0
        TrailState.lotSizeOverride = lotOverrideInput.text.toString().toDoubleOrNull() ?: 0.0
        TrailState.contractSizeOverride = contractOverrideInput.text.toString().toDoubleOrNull() ?: 0.0

        TrailState.detectionMode = modeSpinner.selectedItem?.toString() ?: "CHART_OCR"
        TrailState.symbolFilter = symbolInput.text.toString().trim().uppercase().ifEmpty { "AUTO" }
        TrailState.sideMode = sideSpinner.selectedItem?.toString() ?: "AUTO"
        TrailState.activationProfitUsd = activationUsdInput.text.toString().toDoubleOrNull() ?: 0.0
        TrailState.breakevenTriggerUsd = beTriggerUsdInput.text.toString().toDoubleOrNull() ?: 0.0
        TrailState.breakevenOffsetUsd = beOffsetUsdInput.text.toString().toDoubleOrNull() ?: 0.20
        TrailState.targetProfitUsd = targetProfitUsdInput.text.toString().toDoubleOrNull() ?: 0.0
        TrailState.targetPrice = targetPriceInput.text.toString().toDoubleOrNull() ?: 0.0

        TrailState.chartTradeRegex = chartRegexInput.text.toString().trim().ifEmpty { """\b(BUY|SELL)\s+(\d+(?:\.\d+)?)""" }
        TrailState.topBarMinYPercent = topBarMinPctInput.text.toString().toIntOrNull() ?: 7
        TrailState.topBarMaxYPercent = topBarMaxPctInput.text.toString().toIntOrNull() ?: 15
        TrailState.ocrIntervalMs = ocrMsInput.text.toString().toLongOrNull() ?: 750L
        TrailState.autoHopIntervalMs = hopMsInput.text.toString().toLongOrNull() ?: 3500L
        TrailState.tabSwitchSettleMs = settleMsInput.text.toString().toLongOrNull() ?: 900L

        TrailState.menuModifyText = menuModifyInput.text.toString().trim().ifEmpty { "Modify position" }
        TrailState.menuCloseText = menuCloseInput.text.toString().trim().ifEmpty { "Close position" }
        TrailState.screenModifyBtnText = confirmModifyInput.text.toString().trim().ifEmpty { "Modify" }
        TrailState.screenCloseBtnText = confirmCloseInput.text.toString().trim().ifEmpty { "Close with" }
        TrailState.screenHideBtnText = chartsTabInput.text.toString().trim().ifEmpty { "HIDE" }
        TrailState.slFieldIndex = slIndexInput.text.toString().toIntOrNull() ?: 0
        TrailState.longPressDurationMs = holdMsInput.text.toString().toLongOrNull() ?: 1000L
        TrailState.pollIntervalMs = pollMsInput.text.toString().toLongOrNull() ?: 450L
        TrailState.cooldownMs = cooldownMsInput.text.toString().toLongOrNull() ?: 3500L

        parseXy(tradeTabXyInput.text.toString()).let {
            TrailState.customTradeTabX = it.first
            TrailState.customTradeTabY = it.second
        }
        parseXy(rowXyInput.text.toString()).let {
            TrailState.customRowX = it.first
            TrailState.customRowY = it.second
        }
        parseXy(menuXyInput.text.toString()).let {
            TrailState.customMenuModifyX = it.first
            TrailState.customMenuModifyY = it.second
        }
        parseXy(confirmXyInput.text.toString()).let {
            TrailState.customConfirmModifyX = it.first
            TrailState.customConfirmModifyY = it.second
        }
        parseXy(chartsTabXyInput.text.toString()).let {
            TrailState.customChartsTabX = it.first
            TrailState.customChartsTabY = it.second
        }

        TrailState.dryRunMode = dryRunSwitch.isChecked
        TrailState.useCustomPipeline = customPipelineSwitch.isChecked
        TrailState.saveToPrefs(this)
    }

    private fun parseXy(raw: String): Pair<Int, Int> {
        val parts = raw.split(",")
        if (parts.size != 2) return Pair(0, 0)
        return Pair(parts[0].trim().toIntOrNull() ?: 0, parts[1].trim().toIntOrNull() ?: 0)
    }

    private fun showImportJsonDialog() {
        val input = EditText(this).apply {
            hint = "Paste JSON config here..."
            minLines = 5
            setTextColor(Color.WHITE)
        }
        AlertDialog.Builder(this)
            .setTitle("Import JSON Configuration")
            .setView(input)
            .setPositiveButton("Apply") { _, _ ->
                if (TrailState.importJson(input.text.toString(), this)) {
                    Toast.makeText(this, "Config applied!", Toast.LENGTH_SHORT).show()
                    recreate()
                } else {
                    Toast.makeText(this, "Invalid JSON format", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun refreshPermissionStatus() {
        val hasOverlay = Settings.canDrawOverlays(this)
        val hasAccessibility = isAccessibilityEnabled()
        val hasOcr = TrailState.isOcrActive

        overlayStatusText.text = if (hasOverlay) "Overlay: GRANTED" else "Overlay: REQUIRED"
        overlayStatusText.setTextColor(if (hasOverlay) Color.parseColor("#66BB6A") else Color.parseColor("#EF5350"))

        accessibilityStatusText.text = if (hasAccessibility) "Accessibility: ENABLED" else "Accessibility: REQUIRED"
        accessibilityStatusText.setTextColor(if (hasAccessibility) Color.parseColor("#66BB6A") else Color.parseColor("#EF5350"))

        ocrStatusText.text = if (hasOcr) "Chart Screen OCR: ACTIVE & RUNNING" else "Chart Screen OCR: Ready (Tap Step 3 to start)"
        ocrStatusText.setTextColor(if (hasOcr) Color.parseColor("#66BB6A") else Color.parseColor("#FFD54F"))

        val ready = hasOverlay && hasAccessibility
        oneTapRunBtn.isEnabled = ready
        oneTapRunBtn.alpha = if (ready) 1.0f else 0.4f
        startBtn.isEnabled = ready
        startBtn.alpha = if (ready) 1.0f else 0.4f
    }

    private fun launchOverlayService(startOcr: Boolean, openMt5: Boolean) {
        val intent = Intent(this, OverlayService::class.java).apply {
            action = if (startOcr) OverlayService.ACTION_START_OCR else OverlayService.ACTION_START_BASIC
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }

        if (openMt5) {
            val mt5Intent = packageManager.getLaunchIntentForPackage(TrailState.targetPackage)
            if (mt5Intent != null) {
                mt5Intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(mt5Intent)
                Toast.makeText(this, "MT5SL Running — Opening MetaTrader 5", Toast.LENGTH_SHORT).show()
                return
            }
        }
        Toast.makeText(this, "MT5SL Running — switch to MT5 now", Toast.LENGTH_SHORT).show()
        moveTaskToBack(true)
    }

    private fun isAccessibilityEnabled(): Boolean {
        val enabledServices = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false

        val expectedFull = ComponentName(this, Mt5AccessibilityService::class.java).flattenToString()
        val expectedShort = ComponentName(this, Mt5AccessibilityService::class.java).flattenToShortString()
        return enabledServices.split(':').any {
            it.equals(expectedFull, ignoreCase = true) || it.equals(expectedShort, ignoreCase = true)
        }
    }

    private fun makeStatusLabel(): TextView {
        return TextView(this).apply {
            textSize = 14f
            setPadding(0, 14, 0, 4)
        }
    }

    private fun makeSectionHeader(textStr: String): TextView {
        return TextView(this).apply {
            text = textStr
            textSize = 16f
            setTextColor(Color.parseColor("#64B5F6"))
            setPadding(0, 32, 0, 8)
        }
    }

    private fun makeFieldLabel(textStr: String): TextView {
        return TextView(this).apply {
            text = textStr
            textSize = 12f
            setTextColor(Color.LTGRAY)
            setPadding(0, 12, 0, 2)
        }
    }

    private fun addLabeledInput(
        parent: LinearLayout,
        label: String,
        initial: String,
        typeFlag: Int
    ): EditText {
        parent.addView(makeFieldLabel(label))
        val et = EditText(this).apply {
            setText(initial)
            inputType = typeFlag
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#1E1E1E"))
            setPadding(20, 14, 20, 14)
            textSize = 14f
        }
        parent.addView(et)
        return et
    }
}
