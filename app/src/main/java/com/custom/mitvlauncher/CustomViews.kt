package com.custom.mitvlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.view.View
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

data class DrawStroke(
    val id: String,
    val color: Int,
    val widthRatio: Float,
    val points: MutableList<Pair<Float, Float>> = mutableListOf()
)

data class DrawTextItem(
    val id: String,
    val text: String,
    val x: Float,
    val y: Float,
    val color: Int,
    val sizeRatio: Float
)

object DrawingStore {
    private val lock = Any()
    private val strokes = mutableListOf<DrawStroke>()
    private val texts = mutableListOf<DrawTextItem>()
    private val history = mutableListOf<String>()

    @Volatile
    var isHomeActive: Boolean = false

    fun upsertStroke(id: String, color: Int, widthRatio: Float, newPoints: List<Pair<Float, Float>>) {
        synchronized(lock) {
            val existing = strokes.find { it.id == id }
            if (existing != null) {
                existing.points.clear()
                existing.points.addAll(newPoints)
            } else {
                strokes.add(DrawStroke(id, color, widthRatio, newPoints.toMutableList()))
                history.add("stroke:$id")
            }
        }
    }

    fun addText(item: DrawTextItem) {
        synchronized(lock) {
            texts.add(item)
            history.add("text:${item.id}")
        }
    }

    fun undo(): Boolean {
        synchronized(lock) {
            if (history.isEmpty()) return false
            val last = history.removeAt(history.lastIndex)
            if (last.startsWith("stroke:")) {
                val id = last.removePrefix("stroke:")
                strokes.removeAll { it.id == id }
            } else if (last.startsWith("text:")) {
                val id = last.removePrefix("text:")
                texts.removeAll { it.id == id }
            }
            return true
        }
    }

    fun clear() {
        synchronized(lock) {
            strokes.clear()
            texts.clear()
            history.clear()
        }
    }

    fun hasContent(): Boolean = synchronized(lock) { strokes.isNotEmpty() || texts.isNotEmpty() }

    fun itemCount(): Int = synchronized(lock) { strokes.size + texts.size }

    fun snapshot(): Pair<List<DrawStroke>, List<DrawTextItem>> {
        synchronized(lock) {
            val sCopy = strokes.map { it.copy(points = it.points.toMutableList()) }
            val tCopy = texts.toList()
            return sCopy to tCopy
        }
    }
}

class DrawingCanvasView(context: Context) : View(context) {

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textAlign = Paint.Align.CENTER
        setShadowLayer(8f, 0f, 3f, Color.argb(190, 0, 0, 0))
    }

    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val (strokes, texts) = DrawingStore.snapshot()

        for (stroke in strokes) {
            if (stroke.points.isEmpty()) continue
            strokePaint.color = stroke.color
            strokePaint.strokeWidth = (stroke.widthRatio * h).coerceIn(3f, 48f)

            if (stroke.points.size == 1) {
                val p = stroke.points[0]
                canvas.drawPoint(p.first * w, p.second * h, strokePaint)
            } else {
                path.reset()
                val first = stroke.points[0]
                path.moveTo(first.first * w, first.second * h)
                for (i in 1 until stroke.points.size) {
                    val prev = stroke.points[i - 1]
                    val curr = stroke.points[i]
                    val midX = ((prev.first + curr.first) / 2f) * w
                    val midY = ((prev.second + curr.second) / 2f) * h
                    path.quadTo(prev.first * w, prev.second * h, midX, midY)
                }
                val last = stroke.points.last()
                path.lineTo(last.first * w, last.second * h)
                canvas.drawPath(path, strokePaint)
            }
        }

        for (item in texts) {
            textPaint.color = item.color
            textPaint.textSize = (item.sizeRatio * h).coerceIn(22f, 120f)
            textPaint.isFakeBoldText = true
            val lines = item.text.split("\n")
            val lineHeight = textPaint.textSize * 1.25f
            val startY = item.y * h - ((lines.size - 1) * lineHeight / 2f)
            lines.forEachIndexed { idx, line ->
                canvas.drawText(line, item.x * w, startY + idx * lineHeight, textPaint)
            }
        }
    }
}

class AnalogClockView(context: Context) : View(context) {

    private var theme = ThemeColors()
    private val handler = Handler(Looper.getMainLooper())
    private var running = false

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(150, 18, 12, 32)
    }

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }

    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val handPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val centerDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (!running) return
            invalidate()
            handler.postDelayed(this, 1000L)
        }
    }

    fun updateTheme(newTheme: ThemeColors) {
        theme = newTheme
        invalidate()
    }

    fun startClock() {
        if (running) return
        running = true
        handler.post(ticker)
    }

    fun stopClock() {
        running = false
        handler.removeCallbacks(ticker)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startClock()
    }

    override fun onDetachedFromWindow() {
        stopClock()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(cx, cy) - 8f
        if (radius <= 0f) return

        canvas.drawCircle(cx, cy, radius, bgPaint)

        ringPaint.shader = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            intArrayOf(theme.primary, theme.secondary, theme.accent),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius, ringPaint)

        for (i in 0 until 12) {
            val angle = Math.toRadians((i * 30 - 90).toDouble())
            val isMajor = i % 3 == 0
            tickPaint.strokeWidth = if (isMajor) 4.5f else 2.2f
            tickPaint.color = if (isMajor) theme.accent else Color.argb(180, 255, 255, 255)
            val inner = radius * if (isMajor) 0.78f else 0.85f
            val outer = radius * 0.92f
            canvas.drawLine(
                cx + (cos(angle) * inner).toFloat(),
                cy + (sin(angle) * inner).toFloat(),
                cx + (cos(angle) * outer).toFloat(),
                cy + (sin(angle) * outer).toFloat(),
                tickPaint
            )
        }

        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR)
        val minute = cal.get(Calendar.MINUTE)
        val second = cal.get(Calendar.SECOND)

        val hourAngle = Math.toRadians(((hour + minute / 60.0) * 30.0) - 90.0)
        handPaint.color = Color.WHITE
        handPaint.strokeWidth = 6.5f
        canvas.drawLine(
            cx, cy,
            cx + (cos(hourAngle) * radius * 0.50f).toFloat(),
            cy + (sin(hourAngle) * radius * 0.50f).toFloat(),
            handPaint
        )

        val minAngle = Math.toRadians(((minute + second / 60.0) * 6.0) - 90.0)
        handPaint.color = theme.primary
        handPaint.strokeWidth = 4.5f
        canvas.drawLine(
            cx, cy,
            cx + (cos(minAngle) * radius * 0.72f).toFloat(),
            cy + (sin(minAngle) * radius * 0.72f).toFloat(),
            handPaint
        )

        val secAngle = Math.toRadians((second * 6.0) - 90.0)
        handPaint.color = theme.accent
        handPaint.strokeWidth = 2.5f
        canvas.drawLine(
            cx - (cos(secAngle) * radius * 0.14f).toFloat(),
            cy - (sin(secAngle) * radius * 0.14f).toFloat(),
            cx + (cos(secAngle) * radius * 0.80f).toFloat(),
            cy + (sin(secAngle) * radius * 0.80f).toFloat(),
            handPaint
        )

        centerDotPaint.color = theme.accent
        canvas.drawCircle(cx, cy, 5.5f, centerDotPaint)
    }
}
