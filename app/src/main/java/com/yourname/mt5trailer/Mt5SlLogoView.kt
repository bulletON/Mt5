package com.yourname.mt5trailer

import android.content.Context
import android.graphics.*
import android.view.View

class Mt5SlLogoView(context: Context, private val compact: Boolean = false) : View(context) {

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0F172A")
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F59E0B")
        style = Paint.Style.STROKE
        strokeWidth = if (compact) 2.5f else 4f
    }
    private val greenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#10B981")
        style = Paint.Style.FILL
    }
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F59E0B")
        style = Paint.Style.STROKE
        strokeWidth = if (compact) 2.5f else 3.5f
    }
    private val whiteTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val goldTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F59E0B")
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val density = resources.displayMetrics.density
        val w = ((if (compact) 62 else 128) * density).toInt()
        val h = ((if (compact) 34 else 56) * density).toInt()
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val pad = 3f
        val radius = h * 0.24f

        val rect = RectF(pad, pad, w - pad, h - pad)
        canvas.drawRoundRect(rect, radius, radius, bgPaint)
        canvas.drawRoundRect(rect, radius, radius, borderPaint)

        if (!compact) {
            val barW = w * 0.032f
            canvas.drawRect(w * 0.11f, h * 0.42f, w * 0.11f + barW, h * 0.66f, greenPaint)
            canvas.drawRect(w * 0.165f, h * 0.30f, w * 0.165f + barW, h * 0.58f, greenPaint)
            canvas.drawRect(w * 0.22f, h * 0.22f, w * 0.22f + barW, h * 0.48f, greenPaint)
            canvas.drawLine(w * 0.09f, h * 0.72f, w * 0.27f, h * 0.56f, trailPaint)
        }

        val textSizePx = if (compact) h * 0.45f else h * 0.42f
        whiteTextPaint.textSize = textSizePx
        goldTextPaint.textSize = textSizePx

        val mt5W = whiteTextPaint.measureText("MT5")
        val slW = goldTextPaint.measureText("SL")
        val totalTextW = mt5W + slW + 2f

        val startX = if (compact) (w - totalTextW) / 2f else w * 0.33f
        val baselineY = h * 0.66f

        canvas.drawText("MT5", startX, baselineY, whiteTextPaint)
        canvas.drawText("SL", startX + mt5W + 2f, baselineY, goldTextPaint)
    }
}
