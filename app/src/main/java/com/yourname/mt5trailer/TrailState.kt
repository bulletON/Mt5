package com.yourname.mt5trailer

import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class BotPhase {
    MONITORING,
    SWITCHING_TO_TRADE,
    EXPANDING_ROW_CHECK_SL,
    OPENING_MENU,
    CLICKING_MODIFY,
    MODIFY_INIT_PLUS,
    MODIFY_SET_EXACT,
    MODIFY_NUDGE_VALIDATE,
    MODIFY_STEPPING_TICKS,
    CONFIRMING_MODIFY,
    WAITING_HIDE_CONFIRM,
    CLICKING_CLOSE,
    RETURNING_TO_CHARTS,
    RUNNING_CUSTOM_PIPELINE,
    COOLDOWN
}

enum class PendingAction {
    NONE,
    MODIFY_SL,
    CLOSE_TARGET
}

data class ActionStep(
    var type: String,
    var target: String = "",
    var x: Int = 0,
    var y: Int = 0,
    var fieldIndex: Int = 0,
    var enabled: Boolean = true
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type)
        put("target", target)
        put("x", x)
        put("y", y)
        put("fieldIndex", fieldIndex)
        put("enabled", enabled)
    }

    companion object {
        fun fromJson(obj: JSONObject): ActionStep = ActionStep(
            type = obj.optString("type", "WAIT_MS"),
            target = obj.optString("target", ""),
            x = obj.optInt("x", 0),
            y = obj.optInt("y", 0),
            fieldIndex = obj.optInt("fieldIndex", 0),
            enabled = obj.optBoolean("enabled", true)
        )
    }
}

object TrailState {
    @Volatile var isRunning = false
    @Volatile var autoLaunchMt5OnStart = true
    @Volatile var autoHideOutsideMt5 = true
    @Volatile var isMt5Foreground = false
    @Volatile var lastMt5SeenTime = 0L
    // Default to CHART_AUTOHOP so it works immediately without needing screen-recording permissions!
    @Volatile var detectionMode = "CHART_AUTOHOP" // "CHART_AUTOHOP", "CHART_OCR", "TRADE_TAB"
    @Volatile var sideMode = "AUTO"               // "AUTO", "BUY", "SELL"
    @Volatile var detectedIsBuy = true
    @Volatile var symbolFilter = "AUTO"           // "AUTO" or exact symbol e.g. "XAUUSD"
    @Volatile var activeSymbol = ""

    // --- Max Dollar ($) Loss Limit & Dual Price/Loss Format Settings ---
    @Volatile var slUnitMode = "DOLLAR"           // "DOLLAR" ($ loss limit) or "PRICE" (price points)
    @Volatile var maxLossUsd = 3.00               // Maximum $ loss allowed from entry (default $3.00)
    @Volatile var trailStepUsd = 0.50             // Minimum $ improvement before modifying SL
    @Volatile var trailDistance = 3.00            // Price points distance (when slUnitMode == "PRICE")
    @Volatile var minStep = 0.50                  // Price points step (when slUnitMode == "PRICE")
    @Volatile var manualSlPrice = 0.0             // Optional exact SL price override (0.0 = auto from Max Loss)
    @Volatile var lotSizeOverride = 0.0           // 0.0 = auto-detect from MT5 (e.g. 0.01)
    @Volatile var detectedLotSize = 0.01
    @Volatile var contractSizeOverride = 0.0      // 0.0 = auto (XAU=100, XAG=5000, FX=100000)

    // --- Profit Protection & Virtual TP ---
    @Volatile var activationProfitUsd = 0.0
    @Volatile var breakevenTriggerUsd = 0.0
    @Volatile var breakevenOffsetUsd = 0.20
    @Volatile var targetProfitUsd = 0.0
    @Volatile var targetPrice = 0.0
    @Volatile var priceDecimals = 2

    // --- Chart OCR & Auto-Hop Settings ---
    @Volatile var chartTradeRegex = """\b(BUY|SELL)\s+(\d+(?:\.\d+)?)"""
    @Volatile var topBarMinYPercent = 7
    @Volatile var topBarMaxYPercent = 15
    @Volatile var ocrIntervalMs = 750L
    @Volatile var autoHopIntervalMs = 2500L
    @Volatile var tabSwitchSettleMs = 850L

    // --- Editable MT5 UI Selectors & Timings ---
    @Volatile var targetPackage = "net.metaquotes.metatrader5"
    @Volatile var menuModifyText = "Modify position"
    @Volatile var menuCloseText = "Close position"
    @Volatile var screenModifyBtnText = "Modify"
    @Volatile var screenCloseBtnText = "Close with"
    @Volatile var screenHideBtnText = "HIDE"
    @Volatile var slFieldIndex = 0
    @Volatile var longPressDurationMs = 1000L
    @Volatile var pollIntervalMs = 400L
    @Volatile var cooldownMs = 3000L
    @Volatile var dryRunMode = false
    @Volatile var useCustomPipeline = false

    // --- Custom Screen Coordinates ---
    @Volatile var customTradeTabX = 0
    @Volatile var customTradeTabY = 0
    @Volatile var customRowX = 0
    @Volatile var customRowY = 0
    @Volatile var customMenuModifyX = 0
    @Volatile var customMenuModifyY = 0
    @Volatile var customConfirmModifyX = 0
    @Volatile var customConfirmModifyY = 0
    @Volatile var customChartsTabX = 0
    @Volatile var customChartsTabY = 0

    val customModifySteps = mutableListOf<ActionStep>()

    // --- Live MediaProjection Token & OCR Diagnostics ---
    @Volatile var mediaProjectionResultCode = 0
    @Volatile var mediaProjectionData: Intent? = null
    @Volatile var isOcrActive = false
    @Volatile var lastOcrSummary = "Auto-Hop Mode (No screen capture needed)"
    @Volatile var lastOcrTradeDetected = false
    @Volatile var lastOcrTradeSide = ""
    @Volatile var lastOcrFloatingPnl = Double.NaN
    @Volatile var lastOcrBid = 0.0
    @Volatile var lastOcrAsk = 0.0

    // --- Live Tracking & Diagnostic Trace State ---
    @Volatile var entryPrice = 0.0
    @Volatile var entryVerifiedFromTradeTab = false
    @Volatile var peakPrice = 0.0
    @Volatile var currentSl = 0.0
    @Volatile var pendingNewSl = 0.0
    @Volatile var pendingAction = PendingAction.NONE
    @Volatile var phase = BotPhase.MONITORING
    @Volatile var forceCheckNow = false
    @Volatile var tradeTabScanRetries = 0
    @Volatile var rowExpandChecked = false
    @Volatile var serverSlValue = -1.0 // -1.0 = unread, 0.0 = empty (-), >0 = active SL price
    @Volatile var nudgeToggleState = 0
    @Volatile var stepTicksRemaining = 0
    @Volatile var customStepIndex = 0
    @Volatile var lastActionTime = 0L
    @Volatile var lastHopTime = 0L
    @Volatile var passThroughUntilMs = 0L
    @Volatile var statusText = "Idle (Ready)"
    @Volatile var lastTraceNote = "Ready — tap SET SL or toggle ON"
    @Volatile var lastGestureDebug = ""
    @Volatile var lastScreenDump = "Tap 🔍 while MT5 is open to inspect UI + OCR."
    @Volatile var scanRequested = false
    @Volatile var pickedX = 0
    @Volatile var pickedY = 0

    init {
        resetDefaultSteps()
    }

    fun requestOverlayPassThrough(durationMs: Long = 1200L) {
        val targetTime = System.currentTimeMillis() + durationMs
        if (targetTime > passThroughUntilMs) {
            passThroughUntilMs = targetTime
        }
    }

    fun resetDefaultSteps() {
        customModifySteps.clear()
        customModifySteps.addAll(
            listOf(
                ActionStep("TAP_BOTTOM_TAB", "2", 0, 0, 0, true),
                ActionStep("WAIT_MS", "850", 0, 0, 0, true),
                ActionStep("LONG_PRESS_TEXT", "AUTO", 0, 0, 0, true),
                ActionStep("WAIT_MS", "500", 0, 0, 0, true),
                ActionStep("TAP_TEXT", "Modify position", 0, 0, 0, true),
                ActionStep("WAIT_MS", "500", 0, 0, 0, true),
                ActionStep("SET_SL_TEXT", "", 0, 0, 0, true),
                ActionStep("TAP_TEXT", "Modify", 0, 0, 0, true),
                ActionStep("WAIT_MS", "800", 0, 0, 0, true),
                ActionStep("TAP_TEXT", "HIDE", 0, 0, 0, true),
                ActionStep("WAIT_MS", "800", 0, 0, 0, true),
                ActionStep("TAP_TEXT", "Charts", 0, 0, 0, true)
            )
        )
    }

    fun effectiveIsBuy(): Boolean {
        return when (sideMode.uppercase()) {
            "BUY" -> true
            "SELL" -> false
            else -> detectedIsBuy
        }
    }

    fun effectiveLotSize(): Double {
        return if (lotSizeOverride > 0.0) lotSizeOverride else detectedLotSize.coerceAtLeast(0.01)
    }

    fun effectiveContractSize(): Double {
        if (contractSizeOverride > 0.0) return contractSizeOverride
        val sym = activeSymbol.ifEmpty { symbolFilter }.uppercase(Locale.US)
        return when {
            sym.contains("XAU") || sym.contains("GOLD") -> 100.0
            sym.contains("XAG") || sym.contains("SILVER") -> 5000.0
            sym.contains("BTC") || sym.contains("ETH") -> 1.0
            sym.contains("US30") || sym.contains("NAS") || sym.contains("SPX") -> 1.0
            else -> 100000.0
        }
    }

    fun usdPerPricePoint(): Double {
        return (effectiveLotSize() * effectiveContractSize()).coerceAtLeast(0.0001)
    }

    fun usdToPricePoints(usd: Double): Double {
        return usd / usdPerPricePoint()
    }

    fun pricePointsToUsd(points: Double): Double {
        return points * usdPerPricePoint()
    }

    fun effectiveTrailDistancePoints(): Double {
        return if (slUnitMode.equals("DOLLAR", ignoreCase = true)) {
            usdToPricePoints(maxLossUsd.coerceAtLeast(0.01))
        } else {
            trailDistance.coerceAtLeast(0.01)
        }
    }

    fun effectiveMinStepPoints(): Double {
        return if (slUnitMode.equals("DOLLAR", ignoreCase = true)) {
            usdToPricePoints(trailStepUsd.coerceAtLeast(0.01))
        } else {
            minStep.coerceAtLeast(0.01)
        }
    }

    fun slSignedUsdFromEntry(slPrice: Double, refEntry: Double = entryPrice): Double {
        if (slPrice <= 0.0 || refEntry <= 0.0) return 0.0
        val diff = if (effectiveIsBuy()) (slPrice - refEntry) else (refEntry - slPrice)
        return pricePointsToUsd(diff)
    }

    fun slPriceForMaxLossUsd(lossUsd: Double, refEntry: Double = entryPrice): Double {
        if (refEntry <= 0.0) return 0.0
        val pts = usdToPricePoints(kotlin.math.abs(lossUsd))
        return if (effectiveIsBuy()) (refEntry - pts) else (refEntry + pts)
    }

    fun formatPrice(value: Double): String {
        val fmt = "%.${priceDecimals}f"
        return String.format(Locale.US, fmt, value)
    }

    fun formatSignedUsd(usd: Double): String {
        return if (usd >= 0.0) {
            String.format(Locale.US, "+$%.2f", usd)
        } else {
            String.format(Locale.US, "-$%.2f", kotlin.math.abs(usd))
        }
    }

    fun resetTracking() {
        entryPrice = 0.0
        entryVerifiedFromTradeTab = false
        peakPrice = 0.0
        currentSl = 0.0
        pendingNewSl = 0.0
        pendingAction = PendingAction.NONE
        phase = BotPhase.MONITORING
        tradeTabScanRetries = 0
        rowExpandChecked = false
        serverSlValue = -1.0
        nudgeToggleState = 0
        stepTicksRemaining = 0
        customStepIndex = 0
        statusText = if (isRunning) "Scanning ($detectionMode)..." else "Stopped"
    }

    fun saveToPrefs(context: Context) {
        val prefs = context.getSharedPreferences("mt5_trailer_v34", Context.MODE_PRIVATE)
        val stepsArr = JSONArray()
        customModifySteps.forEach { stepsArr.put(it.toJson()) }

        prefs.edit()
            .putBoolean("autoLaunchMt5OnStart", autoLaunchMt5OnStart)
            .putBoolean("autoHideOutsideMt5", autoHideOutsideMt5)
            .putString("detectionMode", detectionMode)
            .putString("sideMode", sideMode)
            .putString("symbolFilter", symbolFilter)
            .putString("slUnitMode", slUnitMode)
            .putString("maxLossUsd", maxLossUsd.toString())
            .putString("trailStepUsd", trailStepUsd.toString())
            .putString("trailDistance", trailDistance.toString())
            .putString("minStep", minStep.toString())
            .putString("manualSlPrice", manualSlPrice.toString())
            .putString("lotSizeOverride", lotSizeOverride.toString())
            .putString("contractSizeOverride", contractSizeOverride.toString())
            .putString("activationProfitUsd", activationProfitUsd.toString())
            .putString("breakevenTriggerUsd", breakevenTriggerUsd.toString())
            .putString("breakevenOffsetUsd", breakevenOffsetUsd.toString())
            .putString("targetProfitUsd", targetProfitUsd.toString())
            .putString("targetPrice", targetPrice.toString())
            .putString("chartTradeRegex", chartTradeRegex)
            .putInt("topBarMinYPercent", topBarMinYPercent)
            .putInt("topBarMaxYPercent", topBarMaxYPercent)
            .putLong("ocrIntervalMs", ocrIntervalMs)
            .putLong("autoHopIntervalMs", autoHopIntervalMs)
            .putLong("tabSwitchSettleMs", tabSwitchSettleMs)
            .putString("targetPackage", targetPackage)
            .putString("menuModifyText", menuModifyText)
            .putString("menuCloseText", menuCloseText)
            .putString("screenModifyBtnText", screenModifyBtnText)
            .putString("screenCloseBtnText", screenCloseBtnText)
            .putString("screenHideBtnText", screenHideBtnText)
            .putInt("slFieldIndex", slFieldIndex)
            .putLong("longPressDurationMs", longPressDurationMs)
            .putLong("pollIntervalMs", pollIntervalMs)
            .putLong("cooldownMs", cooldownMs)
            .putBoolean("dryRunMode", dryRunMode)
            .putBoolean("useCustomPipeline", useCustomPipeline)
            .putInt("customTradeTabX", customTradeTabX)
            .putInt("customTradeTabY", customTradeTabY)
            .putInt("customRowX", customRowX)
            .putInt("customRowY", customRowY)
            .putInt("customMenuModifyX", customMenuModifyX)
            .putInt("customMenuModifyY", customMenuModifyY)
            .putInt("customConfirmModifyX", customConfirmModifyX)
            .putInt("customConfirmModifyY", customConfirmModifyY)
            .putInt("customChartsTabX", customChartsTabX)
            .putInt("customChartsTabY", customChartsTabY)
            .putString("customModifySteps", stepsArr.toString())
            .apply()
    }

    fun loadFromPrefs(context: Context) {
        val prefs = context.getSharedPreferences("mt5_trailer_v34", Context.MODE_PRIVATE)
        autoLaunchMt5OnStart = prefs.getBoolean("autoLaunchMt5OnStart", true)
        autoHideOutsideMt5 = prefs.getBoolean("autoHideOutsideMt5", true)
        detectionMode = prefs.getString("detectionMode", detectionMode) ?: "CHART_AUTOHOP"
        sideMode = prefs.getString("sideMode", sideMode) ?: "AUTO"
        symbolFilter = prefs.getString("symbolFilter", symbolFilter) ?: "AUTO"
        slUnitMode = prefs.getString("slUnitMode", slUnitMode) ?: "DOLLAR"
        maxLossUsd = prefs.getString("maxLossUsd", "3.00")?.toDoubleOrNull() ?: 3.00
        trailStepUsd = prefs.getString("trailStepUsd", "0.50")?.toDoubleOrNull() ?: 0.50
        trailDistance = prefs.getString("trailDistance", "3.00")?.toDoubleOrNull() ?: 3.00
        minStep = prefs.getString("minStep", "0.50")?.toDoubleOrNull() ?: 0.50
        manualSlPrice = prefs.getString("manualSlPrice", "0.0")?.toDoubleOrNull() ?: 0.0
        lotSizeOverride = prefs.getString("lotSizeOverride", "0.0")?.toDoubleOrNull() ?: 0.0
        contractSizeOverride = prefs.getString("contractSizeOverride", "0.0")?.toDoubleOrNull() ?: 0.0
        activationProfitUsd = prefs.getString("activationProfitUsd", "0.0")?.toDoubleOrNull() ?: 0.0
        breakevenTriggerUsd = prefs.getString("breakevenTriggerUsd", "0.0")?.toDoubleOrNull() ?: 0.0
        breakevenOffsetUsd = prefs.getString("breakevenOffsetUsd", "0.20")?.toDoubleOrNull() ?: 0.20
        targetProfitUsd = prefs.getString("targetProfitUsd", "0.0")?.toDoubleOrNull() ?: 0.0
        targetPrice = prefs.getString("targetPrice", "0.0")?.toDoubleOrNull() ?: 0.0
        chartTradeRegex = prefs.getString("chartTradeRegex", chartTradeRegex) ?: """\b(BUY|SELL)\s+(\d+(?:\.\d+)?)"""
        topBarMinYPercent = prefs.getInt("topBarMinYPercent", 7)
        topBarMaxYPercent = prefs.getInt("topBarMaxYPercent", 15)
        ocrIntervalMs = prefs.getLong("ocrIntervalMs", 750L)
        autoHopIntervalMs = prefs.getLong("autoHopIntervalMs", 2500L)
        tabSwitchSettleMs = prefs.getLong("tabSwitchSettleMs", 850L)
        targetPackage = prefs.getString("targetPackage", targetPackage) ?: "net.metaquotes.metatrader5"
        menuModifyText = prefs.getString("menuModifyText", menuModifyText) ?: "Modify position"
        menuCloseText = prefs.getString("menuCloseText", menuCloseText) ?: "Close position"
        screenModifyBtnText = prefs.getString("screenModifyBtnText", screenModifyBtnText) ?: "Modify"
        screenCloseBtnText = prefs.getString("screenCloseBtnText", screenCloseBtnText) ?: "Close with"
        screenHideBtnText = prefs.getString("screenHideBtnText", screenHideBtnText) ?: "HIDE"
        slFieldIndex = prefs.getInt("slFieldIndex", 0)
        longPressDurationMs = prefs.getLong("longPressDurationMs", 1000L)
        pollIntervalMs = prefs.getLong("pollIntervalMs", 400L)
        cooldownMs = prefs.getLong("cooldownMs", 3000L)
        dryRunMode = prefs.getBoolean("dryRunMode", false)
        useCustomPipeline = prefs.getBoolean("useCustomPipeline", false)
        customTradeTabX = prefs.getInt("customTradeTabX", 0)
        customTradeTabY = prefs.getInt("customTradeTabY", 0)
        customRowX = prefs.getInt("customRowX", 0)
        customRowY = prefs.getInt("customRowY", 0)
        customMenuModifyX = prefs.getInt("customMenuModifyX", 0)
        customMenuModifyY = prefs.getInt("customMenuModifyY", 0)
        customConfirmModifyX = prefs.getInt("customConfirmModifyX", 0)
        customConfirmModifyY = prefs.getInt("customConfirmModifyY", 0)
        customChartsTabX = prefs.getInt("customChartsTabX", 0)
        customChartsTabY = prefs.getInt("customChartsTabY", 0)

        val stepsJson = prefs.getString("customModifySteps", null)
        if (!stepsJson.isNullOrBlank()) {
            try {
                val arr = JSONArray(stepsJson)
                customModifySteps.clear()
                for (i in 0 until arr.length()) {
                    customModifySteps.add(ActionStep.fromJson(arr.getJSONObject(i)))
                }
            } catch (_: Exception) {
                resetDefaultSteps()
            }
        }
    }

    fun exportJson(): String {
        val stepsArr = JSONArray()
        customModifySteps.forEach { stepsArr.put(it.toJson()) }
        return JSONObject().apply {
            put("autoLaunchMt5OnStart", autoLaunchMt5OnStart)
            put("autoHideOutsideMt5", autoHideOutsideMt5)
            put("detectionMode", detectionMode)
            put("sideMode", sideMode)
            put("symbolFilter", symbolFilter)
            put("slUnitMode", slUnitMode)
            put("maxLossUsd", maxLossUsd)
            put("trailStepUsd", trailStepUsd)
            put("trailDistance", trailDistance)
            put("minStep", minStep)
            put("manualSlPrice", manualSlPrice)
            put("lotSizeOverride", lotSizeOverride)
            put("contractSizeOverride", contractSizeOverride)
            put("activationProfitUsd", activationProfitUsd)
            put("breakevenTriggerUsd", breakevenTriggerUsd)
            put("breakevenOffsetUsd", breakevenOffsetUsd)
            put("targetProfitUsd", targetProfitUsd)
            put("targetPrice", targetPrice)
            put("chartTradeRegex", chartTradeRegex)
            put("topBarMinYPercent", topBarMinYPercent)
            put("topBarMaxYPercent", topBarMaxYPercent)
            put("ocrIntervalMs", ocrIntervalMs)
            put("autoHopIntervalMs", autoHopIntervalMs)
            put("tabSwitchSettleMs", tabSwitchSettleMs)
            put("targetPackage", targetPackage)
            put("menuModifyText", menuModifyText)
            put("menuCloseText", menuCloseText)
            put("screenModifyBtnText", screenModifyBtnText)
            put("screenCloseBtnText", screenCloseBtnText)
            put("screenHideBtnText", screenHideBtnText)
            put("slFieldIndex", slFieldIndex)
            put("longPressDurationMs", longPressDurationMs)
            put("pollIntervalMs", pollIntervalMs)
            put("cooldownMs", cooldownMs)
            put("dryRunMode", dryRunMode)
            put("useCustomPipeline", useCustomPipeline)
            put("customTradeTabX", customTradeTabX)
            put("customTradeTabY", customTradeTabY)
            put("customRowX", customRowX)
            put("customRowY", customRowY)
            put("customMenuModifyX", customMenuModifyX)
            put("customMenuModifyY", customMenuModifyY)
            put("customConfirmModifyX", customConfirmModifyX)
            put("customConfirmModifyY", customConfirmModifyY)
            put("customChartsTabX", customChartsTabX)
            put("customChartsTabY", customChartsTabY)
            put("customModifySteps", stepsArr)
        }.toString(2)
    }

    fun importJson(jsonStr: String, context: Context): Boolean {
        return try {
            val obj = JSONObject(jsonStr)
            if (obj.has("autoLaunchMt5OnStart")) autoLaunchMt5OnStart = obj.getBoolean("autoLaunchMt5OnStart")
            if (obj.has("autoHideOutsideMt5")) autoHideOutsideMt5 = obj.getBoolean("autoHideOutsideMt5")
            if (obj.has("detectionMode")) detectionMode = obj.getString("detectionMode")
            if (obj.has("sideMode")) sideMode = obj.getString("sideMode")
            if (obj.has("symbolFilter")) symbolFilter = obj.getString("symbolFilter")
            if (obj.has("slUnitMode")) slUnitMode = obj.getString("slUnitMode")
            if (obj.has("maxLossUsd")) maxLossUsd = obj.getDouble("maxLossUsd")
            if (obj.has("trailStepUsd")) trailStepUsd = obj.getDouble("trailStepUsd")
            if (obj.has("trailDistance")) trailDistance = obj.getDouble("trailDistance")
            if (obj.has("minStep")) minStep = obj.getDouble("minStep")
            if (obj.has("manualSlPrice")) manualSlPrice = obj.getDouble("manualSlPrice")
            if (obj.has("lotSizeOverride")) lotSizeOverride = obj.getDouble("lotSizeOverride")
            if (obj.has("contractSizeOverride")) contractSizeOverride = obj.getDouble("contractSizeOverride")
            if (obj.has("activationProfitUsd")) activationProfitUsd = obj.getDouble("activationProfitUsd")
            if (obj.has("breakevenTriggerUsd")) breakevenTriggerUsd = obj.getDouble("breakevenTriggerUsd")
            if (obj.has("breakevenOffsetUsd")) breakevenOffsetUsd = obj.getDouble("breakevenOffsetUsd")
            if (obj.has("targetProfitUsd")) targetProfitUsd = obj.getDouble("targetProfitUsd")
            if (obj.has("targetPrice")) targetPrice = obj.getDouble("targetPrice")
            if (obj.has("chartTradeRegex")) chartTradeRegex = obj.getString("chartTradeRegex")
            if (obj.has("topBarMinYPercent")) topBarMinYPercent = obj.getInt("topBarMinYPercent")
            if (obj.has("topBarMaxYPercent")) topBarMaxYPercent = obj.getInt("topBarMaxYPercent")
            if (obj.has("ocrIntervalMs")) ocrIntervalMs = obj.getLong("ocrIntervalMs")
            if (obj.has("autoHopIntervalMs")) autoHopIntervalMs = obj.getLong("autoHopIntervalMs")
            if (obj.has("tabSwitchSettleMs")) tabSwitchSettleMs = obj.getLong("tabSwitchSettleMs")
            if (obj.has("targetPackage")) targetPackage = obj.getString("targetPackage")
            if (obj.has("menuModifyText")) menuModifyText = obj.getString("menuModifyText")
            if (obj.has("menuCloseText")) menuCloseText = obj.getString("menuCloseText")
            if (obj.has("screenModifyBtnText")) screenModifyBtnText = obj.getString("screenModifyBtnText")
            if (obj.has("screenCloseBtnText")) screenCloseBtnText = obj.getString("screenCloseBtnText")
            if (obj.has("screenHideBtnText")) screenHideBtnText = obj.getString("screenHideBtnText")
            if (obj.has("slFieldIndex")) slFieldIndex = obj.getInt("slFieldIndex")
            if (obj.has("longPressDurationMs")) longPressDurationMs = obj.getLong("longPressDurationMs")
            if (obj.has("pollIntervalMs")) pollIntervalMs = obj.getLong("pollIntervalMs")
            if (obj.has("cooldownMs")) cooldownMs = obj.getLong("cooldownMs")
            if (obj.has("dryRunMode")) dryRunMode = obj.getBoolean("dryRunMode")
            if (obj.has("useCustomPipeline")) useCustomPipeline = obj.getBoolean("useCustomPipeline")
            if (obj.has("customTradeTabX")) customTradeTabX = obj.getInt("customTradeTabX")
            if (obj.has("customTradeTabY")) customTradeTabY = obj.getInt("customTradeTabY")
            if (obj.has("customRowX")) customRowX = obj.getInt("customRowX")
            if (obj.has("customRowY")) customRowY = obj.getInt("customRowY")
            if (obj.has("customMenuModifyX")) customMenuModifyX = obj.getInt("customMenuModifyX")
            if (obj.has("customMenuModifyY")) customMenuModifyY = obj.getInt("customMenuModifyY")
            if (obj.has("customConfirmModifyX")) customConfirmModifyX = obj.getInt("customConfirmModifyX")
            if (obj.has("customConfirmModifyY")) customConfirmModifyY = obj.getInt("customConfirmModifyY")
            if (obj.has("customChartsTabX")) customChartsTabX = obj.getInt("customChartsTabX")
            if (obj.has("customChartsTabY")) customChartsTabY = obj.getInt("customChartsTabY")
            if (obj.has("customModifySteps")) {
                val arr = obj.getJSONArray("customModifySteps")
                customModifySteps.clear()
                for (i in 0 until arr.length()) {
                    customModifySteps.add(ActionStep.fromJson(arr.getJSONObject(i)))
                }
            }
            saveToPrefs(context)
            resetTracking()
            true
        } catch (_: Exception) {
            false
        }
    }
}
