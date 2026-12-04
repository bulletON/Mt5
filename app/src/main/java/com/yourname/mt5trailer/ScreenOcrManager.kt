package com.yourname.mt5trailer

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.Locale

object ScreenOcrManager {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val handler = Handler(Looper.getMainLooper())
    private var isProcessingFrame = false
    private var frameStartTimeMs = 0L
    private var capWidth = 0
    private var capHeight = 0
    private var nullImageStreak = 0

    private val ocrLoop = object : Runnable {
        override fun run() {
            if (isProcessingFrame && (System.currentTimeMillis() - frameStartTimeMs > 2000L)) {
                isProcessingFrame = false
            }
            if (TrailState.isOcrActive && (TrailState.isRunning || TrailState.scanRequested)) {
                captureAndAnalyzeFrame()
            }
            val delay = TrailState.ocrIntervalMs.coerceIn(450L, 4000L)
            handler.postDelayed(this, delay)
        }
    }

    fun start(context: Context, resultCode: Int, data: Intent): Boolean {
        stop()
        return try {
            val metrics = context.resources.displayMetrics
            capWidth = metrics.widthPixels.coerceAtLeast(720)
            capHeight = metrics.heightPixels.coerceAtLeast(1280)
            val density = metrics.densityDpi

            val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val mp = mpm.getMediaProjection(resultCode, data) ?: return false
            mp.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    stop()
                }
            }, handler)

            val reader = ImageReader.newInstance(capWidth, capHeight, PixelFormat.RGBA_8888, 2)
            val vd = mp.createVirtualDisplay(
                "MT5ChartOCR",
                capWidth,
                capHeight,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler
            )

            mediaProjection = mp
            imageReader = reader
            virtualDisplay = vd
            isProcessingFrame = false
            nullImageStreak = 0
            TrailState.isOcrActive = true
            TrailState.lastOcrSummary = "OCR Active (${capWidth}x${capHeight})"
            handler.post(ocrLoop)
            true
        } catch (e: Exception) {
            TrailState.isOcrActive = false
            TrailState.lastOcrSummary = "OCR start error: ${e.message}"
            false
        }
    }

    fun stop() {
        handler.removeCallbacks(ocrLoop)
        isProcessingFrame = false
        TrailState.isOcrActive = false
        try { virtualDisplay?.release() } catch (_: Exception) {}
        try { imageReader?.close() } catch (_: Exception) {}
        try { mediaProjection?.stop() } catch (_: Exception) {}
        virtualDisplay = null
        imageReader = null
        mediaProjection = null
    }

    fun captureSingleScanNow() {
        if (TrailState.isOcrActive) {
            captureAndAnalyzeFrame()
        }
    }

    private fun captureAndAnalyzeFrame() {
        if (isProcessingFrame) return
        val reader = imageReader ?: return
        val image = try {
            reader.acquireLatestImage()
        } catch (_: Exception) {
            null
        }
        if (image == null) {
            nullImageStreak++
            if (nullImageStreak >= 8) {
                TrailState.lastOcrSummary = "OCR paused — pick 'Entire screen' or use Auto-Hop"
            }
            return
        }
        nullImageStreak = 0

        isProcessingFrame = true
        frameStartTimeMs = System.currentTimeMillis()
        val bitmap: Bitmap? = try {
            val planes = image.planes
            val buffer = planes[0].buffer
            val pixelStride = planes[0].pixelStride
            val rowStride = planes[0].rowStride
            val rowPadding = rowStride - pixelStride * capWidth
            val paddedBmp = Bitmap.createBitmap(
                capWidth + rowPadding / pixelStride,
                capHeight,
                Bitmap.Config.ARGB_8888
            )
            paddedBmp.copyPixelsFromBuffer(buffer)
            val cropped = Bitmap.createBitmap(paddedBmp, 0, 0, capWidth, capHeight)
            if (cropped !== paddedBmp) paddedBmp.recycle()
            cropped
        } catch (_: Exception) {
            null
        } finally {
            image.close()
        }

        if (bitmap == null) {
            isProcessingFrame = false
            return
        }

        val inputImage = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(inputImage)
            .addOnSuccessListener { visionText ->
                try {
                    parseChartVisionText(visionText)
                } finally {
                    bitmap.recycle()
                    isProcessingFrame = false
                }
            }
            .addOnFailureListener { e ->
                TrailState.lastOcrSummary = "OCR fail: ${e.message}"
                bitmap.recycle()
                isProcessingFrame = false
            }
    }

    private data class OcrToken(val text: String, val cx: Int, val cy: Int)

    private fun parseChartVisionText(visionText: Text) {
        val priceRegex = Regex("""\d[\d\s]*\.\d+""")
        val pnlRegex = Regex("""([+-]?\s*\d+\.\d+)\s*USD""", RegexOption.IGNORE_CASE)
        val fuzzyTradeRegex = Regex("""\b(BUY|BUV|8UY|B0Y|SELL|5ELL|S3LL)\s+(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)

        val topMinY = (capHeight * (TrailState.topBarMinYPercent.coerceIn(3, 12) / 100.0)).toInt()
        val topMaxY = (capHeight * (TrailState.topBarMaxYPercent.coerceIn(12, 25) / 100.0)).toInt()
        val leftZoneMaxX = (capWidth * 0.36).toInt()
        val rightZoneMinX = (capWidth * 0.64).toInt()
        val halfWidth = capWidth / 2

        val leftBarTokens = mutableListOf<String>()
        val rightBarTokens = mutableListOf<String>()
        val chartTokens = mutableListOf<OcrToken>()
        var detectedChartSymbol = ""
        val dumpLines = mutableListOf<String>()

        val ignoredSymbols = setOf("SELL", "BUY", "USD", "EUR", "GBP", "JPY", "INR", "MT5SL", "ON", "OFF", "OCR")

        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                val raw = line.text.trim()
                val box = line.boundingBox ?: continue
                val cx = box.centerX()
                val cy = box.centerY()
                dumpLines.add("[OCR] '$raw' @($cx,$cy)")

                if (cy in topMinY..topMaxY) {
                    val cleaned = raw.replace("SELL", "", ignoreCase = true)
                        .replace("BUY", "", ignoreCase = true)
                        .trim()
                    if (cleaned.isNotEmpty()) {
                        if (cx <= leftZoneMaxX) {
                            leftBarTokens.add(cleaned)
                        } else if (cx >= rightZoneMinX) {
                            rightBarTokens.add(cleaned)
                        }
                    }
                } else if (cy > topMaxY && cy < (capHeight * 0.90)) {
                    chartTokens.add(OcrToken(raw, cx, cy))
                    if (detectedChartSymbol.isEmpty() && cx < halfWidth && cy < (capHeight * 0.30)) {
                        val symCandidate = raw.substringBefore(" ").substringBefore("•").trim().uppercase(Locale.US)
                        if (symCandidate.matches(Regex("""^(?=[A-Z0-9._-]*[A-Z]{2,})[A-Z][A-Z0-9._-]{2,14}$""")) &&
                            symCandidate !in ignoredSymbols
                        ) {
                            detectedChartSymbol = symCandidate
                        }
                    }
                }
            }
        }

        val mergedRows = mutableListOf<String>()
        val sortedTokens = chartTokens.sortedWith(compareBy({ it.cy }, { it.cx }))
        var currentBandY = -999
        val currentRowParts = mutableListOf<String>()
        for (tok in sortedTokens) {
            if (currentBandY < 0 || kotlin.math.abs(tok.cy - currentBandY) <= 24) {
                if (currentBandY < 0) currentBandY = tok.cy
                currentRowParts.add(tok.text)
            } else {
                mergedRows.add(currentRowParts.joinToString(" "))
                currentRowParts.clear()
                currentRowParts.add(tok.text)
                currentBandY = tok.cy
            }
        }
        if (currentRowParts.isNotEmpty()) {
            mergedRows.add(currentRowParts.joinToString(" "))
        }

        var foundTrade = false
        var detectedSide = ""
        var detectedLot = 0.0
        var detectedPnl = Double.NaN

        for (rowText in mergedRows) {
            val match = fuzzyTradeRegex.find(rowText)
            if (match != null) {
                foundTrade = true
                val rawSide = match.groupValues[1].uppercase(Locale.US)
                detectedSide = if (rawSide.startsWith("S") || rawSide.startsWith("5")) "SELL" else "BUY"
                val lotCandidate = match.groupValues.getOrNull(2)?.toDoubleOrNull()
                if (lotCandidate != null && lotCandidate > 0.0 && lotCandidate <= 100.0) {
                    detectedLot = lotCandidate
                }
                val pnlMatch = pnlRegex.find(rowText.replace(",", " "))
                val pnlVal = pnlMatch?.groupValues?.getOrNull(1)?.replace(" ", "")?.toDoubleOrNull()
                if (pnlVal != null) {
                    detectedPnl = pnlVal
                }
                break
            }
        }

        fun parseButtonTokens(tokens: List<String>): Double {
            if (tokens.isEmpty()) return 0.0
            val joined = tokens.joinToString("").replace(" ", "")
            val match = priceRegex.find(joined)?.value ?: return 0.0
            val v = match.toDoubleOrNull() ?: return 0.0
            val parts = match.split(".")
            if (parts.size == 2) {
                TrailState.priceDecimals = parts[1].length.coerceIn(1, 5)
            }
            return v
        }

        var foundBid = parseButtonTokens(leftBarTokens)
        var foundAsk = parseButtonTokens(rightBarTokens)

        if (foundBid > 0.0 && foundAsk <= 0.0) foundAsk = foundBid
        if (foundAsk > 0.0 && foundBid <= 0.0) foundBid = foundAsk

        if (foundBid > 0.0 && foundAsk > 0.0) {
            val ratio = kotlin.math.abs(foundAsk - foundBid) / foundBid
            if (ratio > 0.02) {
                foundAsk = foundBid
            }
        }

        if (foundBid > 0.0) TrailState.lastOcrBid = foundBid
        if (foundAsk > 0.0) TrailState.lastOcrAsk = foundAsk
        if (detectedChartSymbol.isNotEmpty() && TrailState.symbolFilter.equals("AUTO", ignoreCase = true)) {
            TrailState.activeSymbol = detectedChartSymbol
        }
        if (detectedLot > 0.0) {
            TrailState.detectedLotSize = detectedLot
        }
        TrailState.lastOcrTradeDetected = foundTrade
        if (foundTrade) {
            TrailState.lastOcrTradeSide = detectedSide
            TrailState.lastOcrFloatingPnl = detectedPnl
            if (TrailState.sideMode.equals("AUTO", ignoreCase = true)) {
                TrailState.detectedIsBuy = (detectedSide == "BUY")
            }

            val refPrice = if (detectedSide == "BUY") TrailState.lastOcrBid else TrailState.lastOcrAsk
            if (refPrice > 0.0 && !detectedPnl.isNaN() && !TrailState.entryVerifiedFromTradeTab) {
                val pnlPts = TrailState.usdToPricePoints(detectedPnl)
                val estEntry = if (detectedSide == "BUY") (refPrice - pnlPts) else (refPrice + pnlPts)
                if (estEntry > 0.0) {
                    TrailState.entryPrice = estEntry
                }
            }
        }

        val pnlStr = if (!detectedPnl.isNaN()) " (${TrailState.formatSignedUsd(detectedPnl)})" else ""
        val tradeTag = if (foundTrade) "$detectedSide ${TrailState.effectiveLotSize()}$pnlStr" else "No trade line"
        TrailState.lastOcrSummary = "OCR: $tradeTag | Bid=${TrailState.lastOcrBid} Ask=${TrailState.lastOcrAsk}"

        if (dumpLines.isNotEmpty()) {
            val ocrBlock = "--- LIVE CHART OCR BLOCKS ---\n" + dumpLines.joinToString("\n")
            if (!TrailState.lastScreenDump.contains("--- LIVE CHART OCR BLOCKS ---")) {
                TrailState.lastScreenDump = TrailState.lastScreenDump + "\n\n" + ocrBlock
            }
        }
    }
}
