package com.yourname.mt5trailer

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.round

class Mt5AccessibilityService : AccessibilityService() {
    private data class PositionRowInfo(
        val rowNode: AccessibilityNodeInfo,
        val rowRect: Rect,
        val symbol: String,
        val isBuy: Boolean,
        val lot: Double,
        val entryPrice: Double,
        val currentPrice: Double,
        val slIsEmpty: Boolean
    )

    private data class SpatialLeaf(val text: String, val rect: Rect)

    private fun collectSpatialLeaves(node: AccessibilityNodeInfo, out: MutableList<SpatialLeaf>) {
        val t = node.text?.toString()?.trim()
        val d = node.contentDescription?.toString()?.trim()
        val label = when {
            !t.isNullOrBlank() -> t
            !d.isNullOrBlank() -> d
            else -> null
        }
        if (label != null) {
            val r = Rect()
            node.getBoundsInScreen(r)
            out.add(SpatialLeaf(label, r))
        }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collectSpatialLeaves(it, out) }
        }
    }

    private fun getAllWindowRoots(fallbackRoot: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> {
        val roots = mutableListOf<AccessibilityNodeInfo>()
        try {
            val winList = windows
            if (!winList.isNullOrEmpty()) {
                for (w in winList) {
                    w?.root?.let { r ->
                        val p = r.packageName?.toString() ?: ""
                        if (p == TrailState.targetPackage || p.isEmpty()) {
                            roots.add(r)
                        }
                    }
                }
            }
        } catch (_: Exception) {}
        if (roots.isEmpty() && fallbackRoot != null) {
            roots.add(fallbackRoot)
        }
        return roots
    }

    private fun findDetailedPositionRow(
        root: AccessibilityNodeInfo,
        filter: String
    ): PositionRowInfo? {
        val allRoots = getAllWindowRoots(root)
        val dm = resources.displayMetrics
        val pnlColumnMinX = (dm.widthPixels * 0.72).toInt()
        val topHeaderMaxY = (dm.heightPixels * 0.36).toInt()

        for (rNode in allRoots) {
            val allLeaves = mutableListOf<SpatialLeaf>()
            collectSpatialLeaves(rNode, allLeaves)
            if (allLeaves.isEmpty()) continue

            var matchedSymbol = ""
            for (leaf in allLeaves.sortedBy { it.rect.left }) {
                for (line in leaf.text.split("\n")) {
                    val token = line.trim().uppercase(Locale.US).substringBefore(",").substringBefore(" ").trim()
                    if (symbolRegex.matches(token) && token !in ignoredWords) {
                        matchedSymbol = token
                        break
                    }
                }
                if (matchedSymbol.isNotEmpty()) break
            }
            if (matchedSymbol.isEmpty() && !filter.equals("AUTO", ignoreCase = true)) {
                matchedSymbol = filter.uppercase(Locale.US)
            }

            val sideLeaves = allLeaves.filter { sideLotRegex.containsMatchIn(it.text) }
            for (sLeaf in sideLeaves) {
                val slMatch = sideLotRegex.find(sLeaf.text) ?: continue
                val sideStr = slMatch.groupValues[1].lowercase(Locale.US)
                val isBuyRow = (sideStr == "buy")
                val lotVal = slMatch.groupValues[2].toDoubleOrNull() ?: 0.01

                if (!filter.equals("AUTO", ignoreCase = true)) {
                    val rowBand = allLeaves.filter {
                        it.rect.centerY() > topHeaderMaxY &&
                            kotlin.math.abs(it.rect.centerY() - sLeaf.rect.centerY()) < 260
                    }
                    val bandJoined = rowBand.joinToString(" ") { it.text }.uppercase(Locale.US)
                    if (!bandJoined.contains(filter.uppercase(Locale.US))) continue
                }

                val rowDetailLeaves = allLeaves.filter {
                    it.rect.centerY() >= (sLeaf.rect.top - 20) &&
                        it.rect.centerY() <= (sLeaf.rect.bottom + 260) &&
                        it.rect.centerX() < pnlColumnMinX
                }
                var slIsEmpty = true
                for (i in rowDetailLeaves.indices) {
                    val low = rowDetailLeaves[i].text.replace(" ", "").lowercase(Locale.US)
                    if (low.contains("s/l") || low == "sl") {
                        val sameLineTail = rowDetailLeaves[i].text.substringAfter(":", "").trim()
                        val nextLeaf = rowDetailLeaves.getOrNull(i + 1)?.text?.trim() ?: ""
                        val candidateSl = sameLineTail.ifEmpty { nextLeaf }.replace(" ", "")
                        if (candidateSl.isEmpty() || candidateSl == "-" || candidateSl.equals("notset", true)) {
                            slIsEmpty = true
                        } else {
                            val slNum = candidateSl.toDoubleOrNull()
                            slIsEmpty = (slNum == null || slNum <= 0.0)
                        }
                        break
                    }
                }

                val nearbyQuotes = allLeaves.filter { l ->
                    l.rect.centerX() < pnlColumnMinX &&
                        l.rect.centerY() > topHeaderMaxY &&
                        kotlin.math.abs(l.rect.centerY() - sLeaf.rect.centerY()) < 260 &&
                        !l.text.lowercase(Locale.US).contains("buy") &&
                        !l.text.lowercase(Locale.US).contains("sell")
                }.sortedWith(compareBy({ it.rect.top / 32 }, { it.rect.left }))

                val prices = mutableListOf<Pair<String, Double>>()
                for (q in nearbyQuotes) {
                    for (m in spacedPriceRegex.findAll(q.text)) {
                        val clean = m.value.replace(" ", "")
                        val pVal = clean.toDoubleOrNull() ?: continue
                        if (pVal > 1.0) {
                            prices.add(Pair(clean, pVal))
                        }
                    }
                }

                if (prices.size >= 2) {
                    val entryPair = prices[0]
                    val currentPair = prices[1]
                    val relDiff = kotlin.math.abs(currentPair.second - entryPair.second) / entryPair.second.coerceAtLeast(0.0001)
                    if (relDiff <= 0.25) {
                        val parts = currentPair.first.split(".")
                        if (parts.size == 2) TrailState.priceDecimals = parts[1].length.coerceIn(1, 5)
                        val symFinal = matchedSymbol.ifEmpty { "XAUUSD" }
                        TrailState.detectedIsBuy = isBuyRow
                        if (lotVal > 0.0) TrailState.detectedLotSize = lotVal
                        TrailState.activeSymbol = symFinal

                        val rowBounds = Rect(
                            (dm.widthPixels * 0.05).toInt(),
                            (sLeaf.rect.top - 12).coerceAtLeast(topHeaderMaxY),
                            (dm.widthPixels * 0.70).toInt(),
                            (sLeaf.rect.bottom + 24).coerceAtMost((dm.heightPixels * 0.85).toInt())
                        )
                        return PositionRowInfo(
                            rowNode = rNode,
                            rowRect = rowBounds,
                            symbol = symFinal,
                            isBuy = isBuyRow,
                            lot = if (lotVal > 0.0) lotVal else TrailState.effectiveLotSize(),
                            entryPrice = entryPair.second,
                            currentPrice = currentPair.second,
                            slIsEmpty = slIsEmpty
                        )
                    }
                }
            }
        }
        return null
    }

    private fun computeSlPriceFromEntryAndLoss(
        entry: Double,
        isBuy: Boolean,
        lot: Double,
        contract: Double
    ): Double {
        if (entry <= 0.0) return 0.0
        if (TrailState.manualSlPrice > 0.0) {
            return TrailState.manualSlPrice
        }
        val lossUsd = if (TrailState.slUnitMode.equals("DOLLAR", ignoreCase = true)) {
            TrailState.maxLossUsd.coerceAtLeast(0.01)
        } else {
            TrailState.trailDistance.coerceAtLeast(0.01) * (lot * contract)
        }
        val usdPerPt = (lot * contract).coerceAtLeast(0.0001)
        val priceLossPts = lossUsd / usdPerPt
        val rawSl = if (isBuy) (entry - priceLossPts) else (entry + priceLossPts)
        val scale = 10.0.pow(TrailState.priceDecimals)
        return round(rawSl * scale) / scale
    }


    private val TAG = "MT5SL"
    private val spacedPriceRegex = Regex("""\d[\d\s]*\.\d+""")
    private val arrowPriceRegex = Regex("""(\d[\d\s]*\.\d+)\s*(?:\u2192|->|\u2794)\s*(\d[\d\s]*\.\d+)""")
    private val sideLotRegex = Regex("""\b(buy|sell)\s+(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
    private val symbolRegex = Regex("""^(?=[A-Z0-9._-]*[A-Z]{2,})[A-Z][A-Z0-9._-]{2,16}$""")
    private val ignoredWords = setOf(
        "BUY", "SELL", "USD", "EUR", "GBP", "JPY", "INR", "AUD", "CAD", "CHF", "NZD",
        "BALANCE", "EQUITY", "MARGIN", "FREE", "LEVEL", "PROFIT", "CREDIT",
        "POSITIONS", "ORDERS", "QUOTES", "CHARTS", "HISTORY", "MESSAGES", "TRADE", "MT5SL", "NOT", "SET"
    )
    private val pollHandler = Handler(Looper.getMainLooper())
    private var returnToChartsAfter = false
    private var modifyConfirmRetries = 0

    private val pollRunnable = object : Runnable {
        override fun run() {
            updateForegroundAppTracking()
            if (TrailState.scanRequested) {
                TrailState.scanRequested = false
                dumpCurrentScreenNodes()
            }
            if (TrailState.isRunning) {
                processCurrentWindow()
            }
            val delay = TrailState.pollIntervalMs.coerceIn(200L, 3000L)
            pollHandler.postDelayed(this, delay)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        TrailState.loadFromPrefs(this)
        TrailState.statusText = "Service Connected"
        pollHandler.post(pollRunnable)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val evPkg = event?.packageName?.toString()
        if (!evPkg.isNullOrEmpty()) {
            if (evPkg == TrailState.targetPackage) {
                TrailState.isMt5Foreground = true
                TrailState.lastMt5SeenTime = System.currentTimeMillis()
            } else if (evPkg != packageName && evPkg != "android" && evPkg != "com.android.systemui") {
                TrailState.isMt5Foreground = false
            }
        }
        if (TrailState.scanRequested) {
            TrailState.scanRequested = false
            dumpCurrentScreenNodes()
        }
        if (!TrailState.isRunning) return
        processCurrentWindow()
    }

    private fun updateForegroundAppTracking() {
        val root = rootInActiveWindow ?: return
        val pkg = root.packageName?.toString() ?: return
        val now = System.currentTimeMillis()
        if (pkg == TrailState.targetPackage) {
            TrailState.isMt5Foreground = true
            TrailState.lastMt5SeenTime = now
        } else if (pkg == packageName || pkg == "android" || pkg == "com.android.systemui") {
            // Keep brief grace period (1.5s) during MT5 IME keyboard or system permission dialogs
            if (now - TrailState.lastMt5SeenTime > 1500L) {
                TrailState.isMt5Foreground = false
            }
        } else {
            TrailState.isMt5Foreground = false
        }
    }

    private fun dumpCurrentScreenNodes() {
        val root = rootInActiveWindow
        val sb = StringBuilder()
        if (root == null) {
            sb.append("No active accessibility window.\n")
        } else {
            sb.append("Pkg: ").append(root.packageName).append("\n")
            var editIdx = 0
            fun walk(node: AccessibilityNodeInfo) {
                val txt = node.text?.toString()?.trim() ?: ""
                val desc = node.contentDescription?.toString()?.trim() ?: ""
                val cls = node.className?.toString()?.substringAfterLast('.') ?: ""
                val rect = Rect()
                node.getBoundsInScreen(rect)

                if (cls == "EditText") {
                    sb.append("[EditText #").append(editIdx++).append("] text='").append(txt)
                        .append("' en=").append(node.isEnabled)
                        .append(" xy=(").append(rect.centerX()).append(",").append(rect.centerY()).append(")\n")
                } else if (txt.isNotEmpty() || desc.isNotEmpty()) {
                    sb.append("• ").append(cls).append(": '").append(txt.ifEmpty { desc })
                        .append("' click=").append(node.isClickable)
                        .append(" en=").append(node.isEnabled)
                        .append(" xy=(").append(rect.centerX()).append(",").append(rect.centerY()).append(")\n")
                }
                for (i in 0 until node.childCount) {
                    node.getChild(i)?.let { walk(it) }
                }
            }
            walk(root)
        }
        TrailState.lastScreenDump = sb.toString()
        ScreenOcrManager.captureSingleScanNow()
    }

    private fun processCurrentWindow() {
        val root = rootInActiveWindow
        if (root == null) {
            TrailState.statusText = "Waiting for MT5 screen..."
            return
        }

        val pkg = root.packageName?.toString() ?: ""
        if (pkg != TrailState.targetPackage) {
            if (TrailState.phase == BotPhase.MONITORING) {
                TrailState.statusText = "Waiting for MT5 ($pkg)"
                return
            }
        }

        val now = System.currentTimeMillis()
        if (TrailState.phase == BotPhase.COOLDOWN) {
            if (now - TrailState.lastActionTime > TrailState.cooldownMs) {
                TrailState.phase = BotPhase.MONITORING
            }
            return
        }

        if (TrailState.phase == BotPhase.RUNNING_CUSTOM_PIPELINE) {
            executeCustomPipelineStep(root, now)
            return
        }

        val requiredWait = when (TrailState.phase) {
            BotPhase.SWITCHING_TO_TRADE -> TrailState.tabSwitchSettleMs.coerceIn(650L, 3500L)
            BotPhase.MODIFY_INIT_PLUS -> 350L
            BotPhase.MODIFY_SET_EXACT -> 350L
            BotPhase.MODIFY_NUDGE_VALIDATE -> 300L
            BotPhase.MODIFY_STEPPING_TICKS -> 220L
            BotPhase.CONFIRMING_MODIFY -> 400L
            BotPhase.WAITING_HIDE_CONFIRM -> 450L
            else -> TrailState.pollIntervalMs.coerceIn(250L, 2000L)
        }
        if (now - TrailState.lastActionTime < requiredWait) return

        when (TrailState.phase) {
            BotPhase.MONITORING -> handleMonitoring(root, now)
            BotPhase.SWITCHING_TO_TRADE -> {
                val p = findDetailedPositionRow(root, TrailState.symbolFilter)
                if (p != null) {
                    TrailState.tradeTabScanRetries = 0
                    processTradeTabPosition(p, root, now)
                } else if (TrailState.tradeTabScanRetries < 3) {
                    TrailState.tradeTabScanRetries++
                    if (TrailState.tradeTabScanRetries == 1) tapMiddleTradeTab(root)
                    TrailState.lastActionTime = now
                    TrailState.statusText = "Step 1/2: Waiting for Trade rows (${TrailState.tradeTabScanRetries}/3)..."
                } else {
                    TrailState.tradeTabScanRetries = 0
                    TrailState.phase = BotPhase.MONITORING
                    TrailState.lastActionTime = now
                    TrailState.lastTraceNote = "No open position row found on Trade tab"
                }
            }
            BotPhase.OPENING_MENU -> {
                val modOption = findNodeMatchingTextOrDesc(root, TrailState.menuModifyText)
                if (modOption != null) {
                    TrailState.lastTraceNote = "Step 4: Clicking 'Modify position'"
                    tapNodeCenter(modOption)
                    TrailState.phase = BotPhase.TAPPING_SL_FIELD
                    TrailState.lastActionTime = now
                } else if (now - TrailState.lastActionTime > 2600L) {
                    TrailState.phase = BotPhase.MONITORING
                    TrailState.lastActionTime = now
                }
            }
            BotPhase.TAPPING_SL_FIELD -> {
                val edits = getSortedEditFields(root)
                val idx = TrailState.slFieldIndex.coerceIn(0, (edits.size - 1).coerceAtLeast(0))
                if (edits.isNotEmpty()) {
                    val r = Rect()
                    edits[idx].getBoundsInScreen(r)
                    TrailState.lastTraceNote = "Step 4: Clicking SL box @(${r.centerX()},${r.centerY()})"
                    if (r.width() > 0 && r.height() > 0) {
                        dispatchTapGesture(r.centerX().toFloat(), r.centerY().toFloat())
                    }
                    edits[idx].performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                    edits[idx].performAction(AccessibilityNodeInfo.ACTION_CLICK)
                } else {
                    val slLabel = findNodeMatchingTextOrDesc(root, "SL")
                    if (slLabel != null) tapNodeCenter(slLabel)
                }
                TrailState.phase = BotPhase.ENTERING_SL_VALUE
                TrailState.lastActionTime = now
            }
            BotPhase.ENTERING_SL_VALUE -> {
                val edits = getSortedEditFields(root)
                val formattedSl = TrailState.formatPrice(TrailState.pendingNewSl)
                if (edits.isNotEmpty()) {
                    val idx = TrailState.slFieldIndex.coerceIn(0, edits.lastIndex)
                    val slBox = edits[idx]
                    slBox.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                    val args = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, formattedSl)
                    }
                    val ok = slBox.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                    if (!ok) {
                        val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cb.setPrimaryClip(ClipData.newPlainText("MT5SL", formattedSl))
                        slBox.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                    }
                    tapSlStepperButton(root, slBox, isPlus = true)
                    TrailState.lastTraceNote = "Step 4: Entered SL $formattedSl -> clicking Modify"
                }
                TrailState.phase = BotPhase.CONFIRMING_MODIFY
                TrailState.lastActionTime = now
            }
            BotPhase.CLICKING_MODIFY,
            BotPhase.MODIFY_INIT_PLUS,
            BotPhase.MODIFY_SET_EXACT,
            BotPhase.MODIFY_NUDGE_VALIDATE,
            BotPhase.MODIFY_STEPPING_TICKS -> {
                TrailState.phase = BotPhase.TAPPING_SL_FIELD
                TrailState.lastActionTime = now
            }
            BotPhase.CONFIRMING_MODIFY -> handleModifyScreenConfirm(root)
            BotPhase.WAITING_HIDE_CONFIRM -> handleHideConfirmationScreen(root)
            BotPhase.CLICKING_CLOSE -> handleCloseScreen(root)
            BotPhase.RETURNING_TO_CHARTS -> handleReturnToCharts(root, now)
            else -> {}
        }
    }

    private fun detectBottomTabFloatingPnl(root: AccessibilityNodeInfo): Double? {
        val chartsNode = findNodeMatchingTextOrDesc(root, "Charts") ?: return null
        val rCharts = Rect()
        chartsNode.getBoundsInScreen(rCharts)
        if (rCharts.width() <= 0) return null

        val dm = resources.displayMetrics
        val minX = (dm.widthPixels * 0.38).toInt()
        val maxX = (dm.widthPixels * 0.62).toInt()
        val minY = rCharts.top - 50
        val maxY = rCharts.bottom + 50

        val allNodes = mutableListOf<AccessibilityNodeInfo>()
        collectLeafTextNodes(root, allNodes)
        for (n in allNodes) {
            val r = Rect()
            n.getBoundsInScreen(r)
            if (r.centerX() in minX..maxX && r.centerY() in minY..maxY) {
                val txt = (n.text?.toString() ?: n.contentDescription?.toString() ?: "").trim()
                if (txt.equals("Trade", ignoreCase = true)) return null
                if (txt.contains(" ")) continue
                val valNum = txt.replace(",", "").toDoubleOrNull()
                if (valNum != null && kotlin.math.abs(valNum) < 500.0) {
                    return valNum
                }
            }
        }
        return null
    }

    private fun handleMonitoring(root: AccessibilityNodeInfo, now: Long) {
        val hideBtn = findExactButton(root, TrailState.screenHideBtnText)
        if (hideBtn != null) {
            TrailState.lastTraceNote = "Step 4: Tapping HIDE"
            tapNodeCenter(hideBtn)
            TrailState.lastActionTime = now
            return
        }

        val modBtn = findExactButton(root, TrailState.screenModifyBtnText)
        if (modBtn != null && TrailState.pendingNewSl > 0.0) {
            TrailState.lastTraceNote = "Step 4: Tapping SL box & setting ${TrailState.formatPrice(TrailState.pendingNewSl)}"
            TrailState.phase = BotPhase.TAPPING_SL_FIELD
            TrailState.lastActionTime = now
            return
        }

        val menuMod = findNodeMatchingTextOrDesc(root, TrailState.menuModifyText)
        if (menuMod != null && TrailState.pendingNewSl > 0.0) {
            TrailState.lastTraceNote = "Step 3: Tapping Modify position"
            TrailState.pendingAction = PendingAction.MODIFY_SL
            TrailState.phase = BotPhase.OPENING_MENU
            TrailState.lastActionTime = now
            return
        }

        val posInfo = findDetailedPositionRow(root, TrailState.symbolFilter)
        if (posInfo != null) {
            processTradeTabPosition(posInfo, root, now)
            return
        }

        val hopDelay = TrailState.autoHopIntervalMs.coerceIn(1200L, 15000L)
        val tabPnl = detectBottomTabFloatingPnl(root)
        val shouldSwitch = TrailState.forceCheckNow || (tabPnl != null && (TrailState.currentSl <= 0.0 || !TrailState.entryVerifiedFromTradeTab)) || (now - TrailState.lastHopTime >= hopDelay)
        if (shouldSwitch) {
            TrailState.forceCheckNow = false
            TrailState.lastHopTime = now
            TrailState.tradeTabScanRetries = 0
            TrailState.statusText = "Step 1: Clicking Trade tab..."
            TrailState.lastTraceNote = if (tabPnl != null) "Trade P&L $tabPnl -> opening Trade tab" else "Checking Trade tab..."
            if (tapMiddleTradeTab(root)) {
                returnToChartsAfter = false
                TrailState.phase = BotPhase.SWITCHING_TO_TRADE
                TrailState.lastActionTime = now
            }
        } else {
            val waitSec = ((hopDelay - (now - TrailState.lastHopTime)) / 1000.0)
            TrailState.statusText = String.format(Locale.US, "Step 1: Trade tab in %.1fs...", waitSec)
        }
    }

    private fun processTradeTabPosition(pos: PositionRowInfo, root: AccessibilityNodeInfo, now: Long) {
        TrailState.entryPrice = pos.entryPrice
        TrailState.entryVerifiedFromTradeTab = true
        TrailState.activeSymbol = pos.symbol
        TrailState.detectedLotSize = pos.lot
        TrailState.detectedIsBuy = pos.isBuy

        val sideStr = if (pos.isBuy) "BUY" else "SELL"
        val calcLossSl = computeSlPriceFromEntryAndLoss(
            entry = pos.entryPrice,
            isBuy = pos.isBuy,
            lot = pos.lot,
            contract = TrailState.effectiveContractSize()
        )

        if (pos.isBuy) {
            if (TrailState.peakPrice <= 0.0) TrailState.peakPrice = maxOf(pos.entryPrice, pos.currentPrice)
            if (pos.currentPrice > TrailState.peakPrice) TrailState.peakPrice = pos.currentPrice
        } else {
            if (TrailState.peakPrice <= 0.0) TrailState.peakPrice = minOf(pos.entryPrice, pos.currentPrice)
            if (pos.currentPrice < TrailState.peakPrice) TrailState.peakPrice = pos.currentPrice
        }

        val trailGapPts = TrailState.effectiveTrailDistancePoints()
        val scale = 10.0.pow(TrailState.priceDecimals)
        val trailedSlRaw = if (pos.isBuy) (TrailState.peakPrice - trailGapPts) else (TrailState.peakPrice + trailGapPts)
        val trailedSl = round(trailedSlRaw * scale) / scale

        val targetSl = if (pos.slIsEmpty || TrailState.currentSl <= 0.0) {
            calcLossSl
        } else if (pos.isBuy) {
            maxOf(calcLossSl, trailedSl)
        } else {
            minOf(calcLossSl, trailedSl)
        }

        val slDisplay = if (TrailState.currentSl > 0.0) TrailState.formatPrice(TrailState.currentSl) else (if (pos.slIsEmpty) "empty" else "set")
        TrailState.statusText = "${pos.symbol} ($sideStr ${pos.lot}): ${pos.currentPrice} | Entry ${pos.entryPrice} | SL: $slDisplay"

        val minBuffer = 25.0 * 10.0.pow(-TrailState.priceDecimals)
        if (pos.isBuy && targetSl >= pos.currentPrice - minBuffer) {
            TrailState.lastTraceNote = "SL ${TrailState.formatPrice(targetSl)} within 20pts of ${pos.currentPrice}"
            return
        }
        if (!pos.isBuy && targetSl <= pos.currentPrice + minBuffer) {
            TrailState.lastTraceNote = "SL ${TrailState.formatPrice(targetSl)} within 20pts of ${pos.currentPrice}"
            return
        }

        val stepPts = TrailState.effectiveMinStepPoints()
        val needsUpdate = pos.slIsEmpty || TrailState.currentSl <= 0.0 || (
            if (pos.isBuy) targetSl > TrailState.currentSl + stepPts else targetSl < TrailState.currentSl - stepPts
        )

        if (needsUpdate) {
            TrailState.pendingNewSl = targetSl
            TrailState.pendingAction = PendingAction.MODIFY_SL
            modifyConfirmRetries = 0
            TrailState.lastTraceNote = "Step 3: Holding row 1s for SL ${TrailState.formatPrice(targetSl)}"
            TrailState.phase = BotPhase.OPENING_MENU
            TrailState.lastActionTime = now
            val holdMs = TrailState.longPressDurationMs.coerceAtLeast(1000L)
            dispatchLongPressGestureCustomHold(pos.rowRect.centerX().toFloat(), pos.rowRect.centerY().toFloat(), holdMs)
        }
    }

    private fun dispatchLongPressGestureCustomHold(x: Float, y: Float, holdMs: Long) {
        TrailState.requestOverlayPassThrough(holdMs + 600L)
        val ix = x.toInt()
        val iy = y.toInt()
        TrailState.lastGestureDebug = "hold1s($ix,$iy)"
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, holdMs)
        val ok = dispatchGesture(
            GestureDescription.Builder().addStroke(stroke).build(),
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    TrailState.lastGestureDebug = "hold1s($ix,$iy):OK"
                }
                override fun onCancelled(gestureDescription: GestureDescription?) {
                    TrailState.lastGestureDebug = "hold1s($ix,$iy):BLOCKED"
                }
            },
            null
        )
        if (!ok) TrailState.lastGestureDebug = "hold1s($ix,$iy):FAIL"
    }

    private fun tapSlStepperButton(root: AccessibilityNodeInfo, slField: AccessibilityNodeInfo, isPlus: Boolean) {
        val slRect = Rect()
        slField.getBoundsInScreen(slRect)
        val dm = resources.displayMetrics
        val symbol = if (isPlus) "+" else "-"

        val nodes = root.findAccessibilityNodeInfosByText(symbol)
        val btn = nodes?.firstOrNull { n ->
            val r = Rect()
            n.getBoundsInScreen(r)
            val txt = (n.text?.toString() ?: "").trim()
            val xOk = if (isPlus) {
                r.centerX() >= (slRect.right - 12) && r.centerX() <= (dm.widthPixels * 0.54)
            } else {
                r.centerX() <= (slRect.left + 12) && r.centerX() >= 0
            }
            txt == symbol && xOk && kotlin.math.abs(r.centerY() - slRect.centerY()) <= 70
        }

        if (btn != null) {
            tapNodeCenter(btn)
        } else if (slRect.width() > 0 && slRect.height() > 0) {
            val tapX = if (isPlus) {
                slRect.right + (slRect.height() * 0.55f)
            } else {
                (slRect.left - (slRect.height() * 0.55f)).coerceAtLeast(24f)
            }
            dispatchTapGesture(tapX, slRect.centerY().toFloat())
        }
    }

    // Step 4: Tap enabled MODIFY button, then dismiss HIDE confirmation screen
    private fun handleModifyScreenConfirm(root: AccessibilityNodeInfo) {
        if (findExactButton(root, TrailState.screenHideBtnText) != null) {
            TrailState.currentSl = TrailState.pendingNewSl
            TrailState.phase = BotPhase.WAITING_HIDE_CONFIRM
            TrailState.lastActionTime = System.currentTimeMillis()
            return
        }

        val formattedSl = TrailState.formatPrice(TrailState.pendingNewSl)
        val signedUsd = TrailState.slSignedUsdFromEntry(TrailState.pendingNewSl, TrailState.entryPrice)
        val usdTag = TrailState.formatSignedUsd(signedUsd)

        if (TrailState.dryRunMode) {
            TrailState.currentSl = TrailState.pendingNewSl
            TrailState.lastTraceNote = "DRY RUN OK: SL=$formattedSl"
            TrailState.phase = if (returnToChartsAfter) BotPhase.RETURNING_TO_CHARTS else BotPhase.COOLDOWN
            TrailState.lastActionTime = System.currentTimeMillis()
            TrailState.statusText = "DRY RUN SL: $formattedSl ($usdTag)"
            return
        }

        if (TrailState.customConfirmModifyX > 0 && TrailState.customConfirmModifyY > 0) {
            dispatchTapGesture(
                TrailState.customConfirmModifyX.toFloat(),
                TrailState.customConfirmModifyY.toFloat()
            )
            TrailState.currentSl = TrailState.pendingNewSl
            TrailState.phase = BotPhase.WAITING_HIDE_CONFIRM
            TrailState.lastActionTime = System.currentTimeMillis()
            TrailState.statusText = "SL submitted: $formattedSl ($usdTag)"
            return
        }

        val submitBtn = findExactButton(root, TrailState.screenModifyBtnText)
        if (submitBtn != null) {
            if (!submitBtn.isEnabled) {
                val edits = getSortedEditFields(root)
                if (edits.isNotEmpty()) {
                    val idx = TrailState.slFieldIndex.coerceIn(0, edits.lastIndex)
                    tapSlStepperButton(root, edits[idx], isPlus = false)
                }
                TrailState.lastTraceNote = "MODIFY disabled for $formattedSl (check min distance)"
                TrailState.statusText = "MODIFY disabled ($formattedSl)"
                TrailState.phase = if (returnToChartsAfter) BotPhase.RETURNING_TO_CHARTS else BotPhase.COOLDOWN
                TrailState.lastActionTime = System.currentTimeMillis()
                return
            }

            TrailState.lastTraceNote = "MODIFY enabled -> submitting $formattedSl!"
            tapNodeCenter(submitBtn)
            TrailState.currentSl = TrailState.pendingNewSl
            TrailState.phase = BotPhase.WAITING_HIDE_CONFIRM
            TrailState.lastActionTime = System.currentTimeMillis()
            TrailState.statusText = "SL set: $formattedSl ($usdTag)"
            Log.d(TAG, "SL updated to $formattedSl ($usdTag)")
        } else {
            TrailState.phase = if (returnToChartsAfter) BotPhase.RETURNING_TO_CHARTS else BotPhase.COOLDOWN
            TrailState.lastActionTime = System.currentTimeMillis()
        }
    }

    private fun handleHideConfirmationScreen(root: AccessibilityNodeInfo) {
        val hideBtn = findExactButton(root, TrailState.screenHideBtnText)
        if (hideBtn != null) {
            TrailState.lastTraceNote = "Server accepted -> tapping HIDE"
            tapNodeCenter(hideBtn)
        }
        TrailState.phase = if (returnToChartsAfter) BotPhase.RETURNING_TO_CHARTS else BotPhase.COOLDOWN
        TrailState.lastActionTime = System.currentTimeMillis()
    }

    private fun handleCloseScreen(root: AccessibilityNodeInfo) {
        if (TrailState.dryRunMode) {
            TrailState.phase = BotPhase.COOLDOWN
            TrailState.lastActionTime = System.currentTimeMillis()
            TrailState.statusText = "DRY RUN: Close screen reached"
            return
        }

        val submitBtn = findNodeMatchingTextOrDesc(root, TrailState.screenCloseBtnText)
            ?: findNodeMatchingTextOrDesc(root, "Close")
        if (submitBtn != null) {
            tapNodeCenter(submitBtn)
            TrailState.isRunning = false
            TrailState.resetTracking()
            TrailState.statusText = "Target Closed!"
            Log.d(TAG, "Virtual target hit - position closed.")
        }
    }

    private fun handleReturnToCharts(root: AccessibilityNodeInfo, now: Long) {
        if (now - TrailState.lastActionTime < 1100L) return
        returnToChartsAfter = false

        if (TrailState.customChartsTabX > 0 && TrailState.customChartsTabY > 0) {
            dispatchTapGesture(TrailState.customChartsTabX.toFloat(), TrailState.customChartsTabY.toFloat())
            TrailState.phase = BotPhase.COOLDOWN
            TrailState.lastActionTime = now
            return
        }

        val chartsNode = findNodeMatchingTextOrDesc(root, "Charts")
        if (chartsNode != null) {
            tapNodeCenter(chartsNode)
        } else if (!tapBottomTabByIndex(root, 1)) {
            val dm = resources.displayMetrics
            dispatchTapGesture(dm.widthPixels * 0.30f, dm.heightPixels * 0.945f)
        }
        TrailState.phase = BotPhase.COOLDOWN
        TrailState.lastActionTime = now
    }

    private fun tapNodeCenter(node: AccessibilityNodeInfo): Boolean {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (rect.width() > 0 && rect.height() > 0) {
            dispatchTapGesture(rect.centerX().toFloat(), rect.centerY().toFloat())
            return true
        }
        var target: AccessibilityNodeInfo? = node
        while (target != null) {
            if (target.isClickable) {
                return target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            target = target.parent
        }
        return false
    }

    private fun dispatchTapGesture(x: Float, y: Float) {
        TrailState.requestOverlayPassThrough(950L)
        val ix = x.toInt()
        val iy = y.toInt()
        TrailState.lastGestureDebug = "tap($ix,$iy)"
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 140L)
        val ok = dispatchGesture(
            GestureDescription.Builder().addStroke(stroke).build(),
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    TrailState.lastGestureDebug = "tap($ix,$iy):OK"
                }
                override fun onCancelled(gestureDescription: GestureDescription?) {
                    TrailState.lastGestureDebug = "tap($ix,$iy):BLOCKED"
                }
            },
            null
        )
        if (!ok) TrailState.lastGestureDebug = "tap($ix,$iy):FAIL"
    }

    private fun dispatchLongPressGesture(x: Float, y: Float) {
        TrailState.requestOverlayPassThrough(1400L)
        val ix = x.toInt()
        val iy = y.toInt()
        TrailState.lastGestureDebug = "hold($ix,$iy)"
        val path = Path().apply { moveTo(x, y) }
        val hold = TrailState.longPressDurationMs.coerceIn(550L, 2000L)
        val stroke = GestureDescription.StrokeDescription(path, 0L, hold)
        val ok = dispatchGesture(
            GestureDescription.Builder().addStroke(stroke).build(),
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    TrailState.lastGestureDebug = "hold($ix,$iy):OK"
                }
                override fun onCancelled(gestureDescription: GestureDescription?) {
                    TrailState.lastGestureDebug = "hold($ix,$iy):BLOCKED"
                }
            },
            null
        )
        if (!ok) TrailState.lastGestureDebug = "hold($ix,$iy):FAIL"
    }

    private fun collectAllTextAndDesc(node: AccessibilityNodeInfo, out: MutableList<String>) {
        node.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collectAllTextAndDesc(it, out) }
        }
    }

    private fun collectLeafTextNodes(node: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>) {
        if (!node.text.isNullOrBlank() || !node.contentDescription.isNullOrBlank()) out.add(node)
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collectLeafTextNodes(it, out) }
        }
    }

    private fun findNodesByClass(
        node: AccessibilityNodeInfo,
        className: String,
        out: MutableList<AccessibilityNodeInfo>
    ) {
        if (node.className == className) out.add(node)
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { findNodesByClass(it, className, out) }
        }
    }

    private fun findNodesByClassSuffix(
        node: AccessibilityNodeInfo,
        suffix: String,
        out: MutableList<AccessibilityNodeInfo>
    ) {
        if (node.className?.toString()?.endsWith(suffix) == true) out.add(node)
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { findNodesByClassSuffix(it, suffix, out) }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        TrailState.isMt5Foreground = false
        pollHandler.removeCallbacks(pollRunnable)
    }

    override fun onInterrupt() {}
}
