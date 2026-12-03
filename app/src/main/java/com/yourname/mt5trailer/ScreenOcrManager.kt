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

object ScreenOcrManager {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private val handler = Handler(Looper.getMainLooper())
    private var isProcessingFrame = false
    private var frameStartTimeMs = 0L
    private var capWidth = 0
    private var capHeight = 0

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
            TrailState.isOcrActive = true
            TrailState.lastOcrSummary = "Screen capture active (${capWidth}x${capHeight})"
            handler.post(ocrLoop)
            true
        } catch (e: Exception) {
            TrailState.isOcrActive = false
            TrailState.lastOcrSummary = "Capture start error: ${e.message}"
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
        } ?: return

        isProcessingFrame = true
        frameStartTimeMs = System.currentTimeMillis()
        try {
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
            cropped.recycle()
            TrailState.lastOcrSummary = "Frame captured (${capWidth}x${capHeight})"
        } catch (e: Exception) {
            TrailState.lastOcrSummary = "Frame error: ${e.message}"
        } finally {
            image.close()
            isProcessingFrame = false
        }
    }
}
