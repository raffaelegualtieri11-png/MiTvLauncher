package com.custom.mitvlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

data class DrawStroke(
    val id: String,
    val color: Int,
    val colorHex: String,
    val widthRatio: Float,
    val neonGlow: Boolean = true,
    val points: MutableList<Pair<Float, Float>> = mutableListOf()
)

data class DrawTextItem(
    val id: String,
    val text: String,
    val x: Float,
    val y: Float,
    val color: Int,
    val colorHex: String,
    val sizeRatio: Float
)

object DrawingStore {
    private val lock = Any()
    private val strokes = mutableListOf<DrawStroke>()
    private val texts = mutableListOf<DrawTextItem>()
    private val history = mutableListOf<String>()

    @Volatile
    var isHomeActive: Boolean = false

    fun upsertStroke(
        id: String,
        color: Int,
        colorHex: String,
        widthRatio: Float,
        neonGlow: Boolean,
        newPoints: List<Pair<Float, Float>>
    ) {
        synchronized(lock) {
            val existing = strokes.find { it.id == id }
            if (existing != null) {
                existing.points.clear()
                existing.points.addAll(newPoints)
            } else {
                strokes.add(DrawStroke(id, color, colorHex, widthRatio, neonGlow, newPoints.toMutableList()))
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

    fun toJson(): JSONObject {
        synchronized(lock) {
            val sArr = JSONArray()
            for (s in strokes) {
                val pts = JSONArray()
                for (p in s.points) {
                    pts.put(JSONArray().put(p.first.toDouble()).put(p.second.toDouble()))
                }
                sArr.put(JSONObject().apply {
                    put("id", s.id)
                    put("color", s.colorHex)
                    put("widthRatio", s.widthRatio.toDouble())
                    put("neonGlow", s.neonGlow)
                    put("points", pts)
                })
            }
            val tArr = JSONArray()
            for (t in texts) {
                tArr.put(JSONObject().apply {
                    put("id", t.id)
                    put("text", t.text)
                    put("x", t.x.toDouble())
                    put("y", t.y.toDouble())
                    put("color", t.colorHex)
                    put("sizeRatio", t.sizeRatio.toDouble())
                })
            }
            return JSONObject().apply {
                put("strokes", sArr)
                put("texts", tArr)
            }
        }
    }
}

/**
 * Neon-capable live remote drawing canvas rendered directly on the wallpaper.
 */
class DrawingCanvasView(context: Context) : View(context) {

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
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
            val baseW = (stroke.widthRatio * h).coerceIn(3.5f, 44f)

            path.reset()
            val first = stroke.points[0]
            path.moveTo(first.first * w, first.second * h)
            if (stroke.points.size == 1) {
                path.lineTo(first.first * w + 0.5f, first.second * h + 0.5f)
            } else {
                for (i in 1 until stroke.points.size) {
                    val prev = stroke.points[i - 1]
                    val curr = stroke.points[i]
                    val midX = ((prev.first + curr.first) / 2f) * w
                    val midY = ((prev.second + curr.second) / 2f) * h
                    path.quadTo(prev.first * w, prev.second * h, midX, midY)
                }
                val last = stroke.points.last()
                path.lineTo(last.first * w, last.second * h)
            }

            if (stroke.neonGlow) {
                // Multi-pass hardware-accelerated futuristic neon glow (zero Mali BlurMaskFilter lag)
                strokePaint.color = withAlpha(stroke.color, 46)
                strokePaint.strokeWidth = baseW * 3.1f
                canvas.drawPath(path, strokePaint)

                strokePaint.color = withAlpha(stroke.color, 110)
                strokePaint.strokeWidth = baseW * 1.85f
                canvas.drawPath(path, strokePaint)

                strokePaint.color = stroke.color
                strokePaint.strokeWidth = baseW
                canvas.drawPath(path, strokePaint)

                strokePaint.color = Color.argb(215, 255, 255, 255)
                strokePaint.strokeWidth = (baseW * 0.34f).coerceAtLeast(1.8f)
                canvas.drawPath(path, strokePaint)
            } else {
                strokePaint.color = stroke.color
                strokePaint.strokeWidth = baseW
                canvas.drawPath(path, strokePaint)
            }
        }

        for (item in texts) {
            textPaint.textSize = (item.sizeRatio * h).coerceIn(22f, 118f)
            val lines = item.text.split("\n")
            val lineHeight = textPaint.textSize * 1.25f
            val startY = item.y * h - ((lines.size - 1) * lineHeight / 2f)
            textPaint.setShadowLayer(16f, 0f, 0f, item.color)
            textPaint.color = item.color
            lines.forEachIndexed { idx, line ->
                canvas.drawText(line, item.x * w, startY + idx * lineHeight, textPaint)
            }
            textPaint.setShadowLayer(6f, 0f, 2f, Color.argb(180, 0, 0, 0))
            textPaint.color = Color.argb(235, 255, 255, 255)
            lines.forEachIndexed { idx, line ->
                canvas.drawText(line, item.x * w, startY + idx * lineHeight, textPaint)
            }
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
}

/**
 * Futuristic Holographic Analog Clock WITH crisp hour numbers (1-12) and rotating HUD arcs.
 */
class AnalogClockView(context: Context) : View(context) {

    private var theme = ThemeColors()
    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var hudAngle = 0f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val handPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val arcRect = RectF()

    private val ticker = object : Runnable {
        override fun run() {
            if (!running) return
            hudAngle = (hudAngle + 2.4f) % 360f
            invalidate()
            handler.postDelayed(this, 80L)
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
        val radius = min(cx, cy) - 10f
        if (radius <= 0f) return

        // Deep holographic radial glass dial
        bgPaint.shader = RadialGradient(
            cx, cy, radius,
            intArrayOf(Color.argb(195, 28, 16, 52), Color.argb(215, 10, 6, 22)),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius, bgPaint)
        bgPaint.shader = null

        // Outer rotating futuristic segmented HUD arc
        arcRect.set(cx - radius - 4f, cy - radius - 4f, cx + radius + 4f, cy + radius + 4f)
        ringPaint.shader = null
        ringPaint.strokeWidth = 2.6f
        ringPaint.color = Color.argb(190, Color.red(theme.accent), Color.green(theme.accent), Color.blue(theme.accent))
        canvas.drawArc(arcRect, hudAngle, 58f, false, ringPaint)
        ringPaint.color = Color.argb(190, Color.red(theme.primary), Color.green(theme.primary), Color.blue(theme.primary))
        canvas.drawArc(arcRect, (hudAngle + 180f) % 360f, 58f, false, ringPaint)

        // Main luminous gradient ring
        ringPaint.strokeWidth = 4.2f
        ringPaint.shader = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            intArrayOf(theme.primary, theme.secondary, theme.accent),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius, ringPaint)
        ringPaint.shader = null

        // Subtle inner tech ring
        ringPaint.strokeWidth = 1.2f
        ringPaint.color = Color.argb(65, 255, 255, 255)
        canvas.drawCircle(cx, cy, radius * 0.56f, ringPaint)

        // 60 minute ticks + 12 luminous hour markers
        for (i in 0 until 60) {
            val angle = Math.toRadians((i * 6 - 90).toDouble())
            val isHour = i % 5 == 0
            val isQuarter = i % 15 == 0
            val inner = radius * when {
                isQuarter -> 0.87f
                isHour -> 0.89f
                else -> 0.92f
            }
            val outer = radius * 0.96f
            tickPaint.strokeWidth = when {
                isQuarter -> 3.4f
                isHour -> 2.4f
                else -> 1.1f
            }
            tickPaint.color = when {
                isQuarter -> theme.accent
                isHour -> Color.argb(215, 255, 255, 255)
                else -> Color.argb(85, 255, 255, 255)
            }
            canvas.drawLine(
                cx + (cos(angle) * inner).toFloat(),
                cy + (sin(angle) * inner).toFloat(),
                cx + (cos(angle) * outer).toFloat(),
                cy + (sin(angle) * outer).toFloat(),
                tickPaint
            )
        }

        // Crisp Numbers 1 to 12 around the dial
        val numRadius = radius * 0.72f
        for (hourNum in 1..12) {
            val angle = Math.toRadians((hourNum * 30 - 90).toDouble())
            val isQuarter = hourNum % 3 == 0
            numPaint.textSize = radius * if (isQuarter) 0.21f else 0.165f
            numPaint.color = if (isQuarter) theme.accent else Color.argb(235, 245, 245, 255)
            val fm = numPaint.fontMetrics
            val nx = cx + (cos(angle) * numRadius).toFloat()
            val ny = cy + (sin(angle) * numRadius).toFloat() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(hourNum.toString(), nx, ny, numPaint)
        }

        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR)
        val minute = cal.get(Calendar.MINUTE)
        val second = cal.get(Calendar.SECOND)
        val millis = cal.get(Calendar.MILLISECOND)

        // Hour hand (neon halo + crisp white core)
        val hourAngle = Math.toRadians(((hour + minute / 60.0) * 30.0) - 90.0)
        val hx = cx + (cos(hourAngle) * radius * 0.44f).toFloat()
        val hy = cy + (sin(hourAngle) * radius * 0.44f).toFloat()
        handPaint.color = Color.argb(90, Color.red(theme.secondary), Color.green(theme.secondary), Color.blue(theme.secondary))
        handPaint.strokeWidth = 9.5f
        canvas.drawLine(cx, cy, hx, hy, handPaint)
        handPaint.color = Color.WHITE
        handPaint.strokeWidth = 5.2f
        canvas.drawLine(cx, cy, hx, hy, handPaint)

        // Minute hand (primary neon glow)
        val minAngle = Math.toRadians(((minute + second / 60.0) * 6.0) - 90.0)
        val mx = cx + (cos(minAngle) * radius * 0.62f).toFloat()
        val my = cy + (sin(minAngle) * radius * 0.62f).toFloat()
        handPaint.color = Color.argb(95, Color.red(theme.primary), Color.green(theme.primary), Color.blue(theme.primary))
        handPaint.strokeWidth = 8.0f
        canvas.drawLine(cx, cy, mx, my, handPaint)
        handPaint.color = theme.primary
        handPaint.strokeWidth = 3.8f
        canvas.drawLine(cx, cy, mx, my, handPaint)

        // Sweeping laser Second hand
        val secAngle = Math.toRadians(((second + millis / 1000.0) * 6.0) - 90.0)
        val sx = cx + (cos(secAngle) * radius * 0.74f).toFloat()
        val sy = cy + (sin(secAngle) * radius * 0.74f).toFloat()
        val sTailX = cx - (cos(secAngle) * radius * 0.14f).toFloat()
        val sTailY = cy - (sin(secAngle) * radius * 0.14f).toFloat()
        handPaint.color = theme.accent
        handPaint.strokeWidth = 2.0f
        canvas.drawLine(sTailX, sTailY, sx, sy, handPaint)

        dotPaint.color = theme.accent
        canvas.drawCircle(sx, sy, 2.8f, dotPaint)

        // Center holographic core
        dotPaint.color = Color.WHITE
        canvas.drawCircle(cx, cy, 5.2f, dotPaint)
        dotPaint.color = theme.primary
        canvas.drawCircle(cx, cy, 2.8f, dotPaint)
    }
}

/**
 * Sci-Fi Holographic Background HUD: subtle perspective cyber-grid, animated corner reticles, faint scanline.
 */
class FuturisticHudView(context: Context) : View(context) {

    private var theme = ThemeColors()
    private var enabledFx = true
    private var phase = 0f

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val scanPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    fun updateTheme(t: ThemeColors) {
        theme = t
        invalidate()
    }

    fun setFxEnabled(enabled: Boolean) {
        enabledFx = enabled
        visibility = if (enabled) View.VISIBLE else View.GONE
        invalidate()
    }

    fun stepAnimation() {
        if (!enabledFx) return
        phase = (phase + 0.012f) % 1f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!enabledFx) return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // 1. Subtle futuristic perspective floor grid under the favorites dock
        val horizonY = h * 0.74f
        val vpX = w * 0.5f
        linePaint.strokeWidth = 1.2f
        linePaint.color = Color.argb(46, Color.red(theme.primary), Color.green(theme.primary), Color.blue(theme.primary))
        for (i in -6..6) {
            val bottomX = vpX + i * (w * 0.13f)
            val topX = vpX + i * (w * 0.045f)
            canvas.drawLine(topX, horizonY, bottomX, h, linePaint)
        }
        // Moving horizontal perspective lines
        for (j in 0..5) {
            val t = ((j / 6f) + phase * 0.5f) % 1f
            val curved = t * t
            val y = horizonY + curved * (h - horizonY)
            val alpha = (curved * 58f).toInt().coerceIn(6, 58)
            linePaint.color = Color.argb(alpha, Color.red(theme.accent), Color.green(theme.accent), Color.blue(theme.accent))
            canvas.drawLine(0f, y, w, y, linePaint)
        }

        // 2. Subtle animated horizontal holographic scanner sweep
        val scanY = phase * h
        scanPaint.shader = LinearGradient(
            0f, scanY - 36f, 0f, scanY + 36f,
            intArrayOf(
                Color.TRANSPARENT,
                Color.argb(18, Color.red(theme.accent), Color.green(theme.accent), Color.blue(theme.accent)),
                Color.TRANSPARENT
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, scanY - 36f, w, scanY + 36f, scanPaint)
        scanPaint.shader = null

        // 3. Sci-Fi HUD Corner Brackets
        val m = 18f
        val len = 34f
        linePaint.strokeWidth = 2.6f
        linePaint.color = Color.argb(135, Color.red(theme.accent), Color.green(theme.accent), Color.blue(theme.accent))

        // Top-left
        canvas.drawLine(m, m, m + len, m, linePaint)
        canvas.drawLine(m, m, m, m + len, linePaint)
        // Top-right
        canvas.drawLine(w - m - len, m, w - m, m, linePaint)
        canvas.drawLine(w - m, m, w - m, m + len, linePaint)
        // Bottom-left
        canvas.drawLine(m, h - m, m + len, h - m, linePaint)
        canvas.drawLine(m, h - m - len, m, h - m, linePaint)
        // Bottom-right
        canvas.drawLine(w - m - len, h - m, w - m, h - m, linePaint)
        canvas.drawLine(w - m, h - m - len, w - m, h - m, linePaint)
    }
}

/**
 * Interactive Christmas Border Overlay:
 * - Draped glowing fairy-light garland along the screen edges
 * - Physics-driven hanging baubles & glowing stars that SWING when you draw/write remotely
 * - Light-wave ripples & sparkling snow/star particles reacting to the remote pen coordinates!
 */
class FestiveBorderView(context: Context) : View(context) {

    private data class Ornament(
        val xRatio: Float,
        val stringLenRatio: Float,
        val radiusDp: Float,
        val isStar: Boolean,
        val baseColor: Int,
        var angle: Float = 0f,
        var angularVel: Float = 0f
    )

    private data class Spark(
        var active: Boolean = false,
        var x: Float = 0f,
        var y: Float = 0f,
        var vx: Float = 0f,
        var vy: Float = 0f,
        var life: Float = 0f,
        var maxLife: Float = 1f,
        var size: Float = 4f,
        var color: Int = Color.WHITE
    )

    private data class EdgeSnow(
        var xRatio: Float,
        var yRatio: Float,
        var speed: Float,
        var size: Float,
        var driftPhase: Float
    )

    private var theme = ThemeColors()
    private var festiveEnabled = true
    private var timeSec = 0f

    // Reactive ripple state triggered by remote drawing/text or D-pad focus
    private var rippleX = 0.5f
    private var rippleY = 0.5f
    private var rippleRadius = 2.0f
    private var rippleColor = Color.parseColor("#FFD166")

    private val ornaments = listOf(
        Ornament(0.18f, 0.068f, 11f, false, Color.parseColor("#FF3B6B")),
        Ornament(0.28f, 0.052f, 10f, true, Color.parseColor("#FFD166")),
        Ornament(0.39f, 0.075f, 12f, false, Color.parseColor("#9D4EDD")),
        Ornament(0.50f, 0.058f, 11f, true, Color.parseColor("#00F5D4")),
        Ornament(0.61f, 0.072f, 12f, false, Color.parseColor("#FF4FA3")),
        Ornament(0.72f, 0.052f, 10f, true, Color.parseColor("#FFD166")),
        Ornament(0.83f, 0.065f, 11f, false, Color.parseColor("#FF3B6B"))
    )

    private val sparkPool = Array(64) { Spark() }
    private var sparkCursor = 0

    private val edgeSnow = Array(26) { i ->
        val onLeft = i % 2 == 0
        val xR = if (onLeft) Random.nextFloat() * 0.07f else 0.93f + Random.nextFloat() * 0.07f
        EdgeSnow(
            xRatio = xR,
            yRatio = Random.nextFloat(),
            speed = 0.0022f + Random.nextFloat() * 0.0032f,
            size = 2.2f + Random.nextFloat() * 3.4f,
            driftPhase = Random.nextFloat() * 6.28f
        )
    }

    private val wirePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.4f
        color = Color.argb(145, 220, 200, 255)
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()

    fun updateTheme(t: ThemeColors) {
        theme = t
        invalidate()
    }

    fun setFestiveEnabled(enabled: Boolean) {
        festiveEnabled = enabled
        visibility = if (enabled) View.VISIBLE else View.GONE
        invalidate()
    }

    /**
     * Called whenever the user draws a stroke point or sends text from the phone (nx, ny in 0..1).
     * Drives ornament pendulum swing, edge fairy-light ripple, and glowing festive sparks!
     */
    fun triggerInteraction(nx: Float, ny: Float, color: Int, burstCount: Int = 4) {
        if (!festiveEnabled) return
        rippleX = nx
        rippleY = ny
        rippleRadius = 0.02f
        rippleColor = color

        // Push hanging ornaments based on proximity to where the user is writing!
        for (orn in ornaments) {
            val dx = orn.xRatio - nx
            val dy = orn.stringLenRatio - ny
            val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(0.08f)
            val impulse = (0.045f / (dist * dist + 0.14f)).coerceAtMost(0.24f)
            val dir = if (dx >= 0f) 1f else -1f
            orn.angularVel = (orn.angularVel + dir * impulse).coerceIn(-0.42f, 0.42f)
        }

        // Emit festive glowing sparks at the remote pen location
        val w = width.toFloat()
        val h = height.toFloat()
        if (w > 0f && h > 0f) {
            for (i in 0 until burstCount) {
                val s = sparkPool[sparkCursor]
                sparkCursor = (sparkCursor + 1) % sparkPool.size
                val ang = Random.nextFloat() * (2f * PI.toFloat())
                val spd = 1.4f + Random.nextFloat() * 4.2f
                s.active = true
                s.x = nx * w
                s.y = ny * h
                s.vx = cos(ang) * spd
                s.vy = sin(ang) * spd - 1.0f
                s.life = 1f
                s.maxLife = 0.65f + Random.nextFloat() * 0.55f
                s.size = 2.8f + Random.nextFloat() * 4.2f
                s.color = if (i % 2 == 0) color else Color.parseColor("#FFD166")
            }
        }
        invalidate()
    }

    fun stepPhysics(dt: Float) {
        if (!festiveEnabled) return
        timeSec += dt

        if (rippleRadius < 1.8f) {
            rippleRadius += dt * 1.35f
        }

        // Damped harmonic pendulum physics for hanging Christmas ornaments
        val stiffness = 14.5f
        val damping = 2.2f
        for (orn in ornaments) {
            val gentleBreeze = sin((timeSec * 1.4f + orn.xRatio * 9f).toDouble()).toFloat() * 0.04f
            val acc = -stiffness * (orn.angle - gentleBreeze) - damping * orn.angularVel
            orn.angularVel += acc * dt
            orn.angle = (orn.angle + orn.angularVel * dt).coerceIn(-0.75f, 0.75f)
        }

        // Update edge snowflakes
        for (flake in edgeSnow) {
            flake.yRatio += flake.speed
            if (flake.yRatio > 1.02f) {
                flake.yRatio = -0.02f
            }
        }

        // Update sparks
        for (s in sparkPool) {
            if (!s.active) continue
            s.x += s.vx
            s.y += s.vy
            s.vy += 0.08f
            s.life -= dt / s.maxLife
            if (s.life <= 0f) s.active = false
        }

        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!festiveEnabled) return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val density = resources.displayMetrics.density

        val bulbPalette = intArrayOf(
            Color.parseColor("#FFD166"), // Warm Gold
            theme.primary,               // Neon Pink
            Color.parseColor("#00F5D4"), // Ice Cyan
            theme.secondary,             // Violet
            Color.parseColor("#FF3B5C")  // Christmas Ruby
        )

        // 1. Top draped garland wire + hanging physics ornaments
        val segments = 6
        val segW = w / segments
        path.reset()
        path.moveTo(0f, 8f)
        for (i in 0 until segments) {
            val sx = i * segW
            val ex = (i + 1) * segW
            val mx = (sx + ex) / 2f
            path.quadTo(mx, 28f, ex, 10f)
        }
        canvas.drawPath(path, wirePaint)

        // Hanging ornaments with pendulum swing
        for (orn in ornaments) {
            val anchorX = orn.xRatio * w
            val anchorY = 16f + sin((orn.xRatio * segments * PI)).toFloat().let { abs(it) * 10f }
            val len = orn.stringLenRatio * h
            val bx = anchorX + sin(orn.angle.toDouble()).toFloat() * len
            val by = anchorY + cos(orn.angle.toDouble()).toFloat() * len
            val rad = orn.radiusDp * density

            // Gold thread
            wirePaint.strokeWidth = 1.6f
            canvas.drawLine(anchorX, anchorY, bx, by, wirePaint)

            // Outer festive halo
            val boost = rippleBoost(orn.xRatio, by / h)
            fillPaint.color = withAlpha(if (boost > 0.3f) rippleColor else orn.baseColor, (55 + boost * 110).toInt().coerceAtMost(185))
            canvas.drawCircle(bx, by, rad * (1.75f + boost * 0.65f), fillPaint)

            if (orn.isStar) {
                drawGlowingStar(canvas, bx, by, rad * 1.15f, orn.baseColor)
            } else {
                // 3D glossy Christmas bauble
                fillPaint.shader = RadialGradient(
                    bx - rad * 0.32f, by - rad * 0.32f, rad * 1.25f,
                    intArrayOf(Color.WHITE, orn.baseColor, darken(orn.baseColor, 0.45f)),
                    floatArrayOf(0f, 0.38f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(bx, by, rad, fillPaint)
                fillPaint.shader = null
                // Tiny gold cap
                fillPaint.color = Color.parseColor("#FFD166")
                canvas.drawRect(bx - rad * 0.25f, by - rad - 3f, bx + rad * 0.25f, by - rad + 2f, fillPaint)
            }
        }
        wirePaint.strokeWidth = 2.4f

        // 2. Top & Bottom Fairy Lights
        val topBulbs = 28
        for (i in 0..topBulbs) {
            val xr = i.toFloat() / topBulbs
            val x = xr * w
            val sag = abs(sin(xr * segments * PI)).toFloat() * 14f
            val y = 10f + sag
            val color = bulbPalette[i % bulbPalette.size]
            val twinkle = 0.55f + 0.45f * sin((timeSec * 3.1f + i * 0.9f).toDouble()).toFloat()
            val boost = rippleBoost(xr, y / h)
            drawBulb(canvas, x, y, color, twinkle, boost)
        }

        // Left & Right Edge Fairy Lights
        val sideBulbs = 12
        for (i in 1 until sideBulbs) {
            val yr = i.toFloat() / sideBulbs
            val y = yr * h
            val colorL = bulbPalette[(i + 1) % bulbPalette.size]
            val colorR = bulbPalette[(i + 3) % bulbPalette.size]
            val twL = 0.55f + 0.45f * sin((timeSec * 2.8f + i * 1.1f).toDouble()).toFloat()
            val twR = 0.55f + 0.45f * sin((timeSec * 2.8f + i * 1.1f + 2f).toDouble()).toFloat()
            drawBulb(canvas, 11f, y, colorL, twL, rippleBoost(0.01f, yr))
            drawBulb(canvas, w - 11f, y, colorR, twR, rippleBoost(0.99f, yr))
        }

        // Bottom subtle frost lights
        val bottomBulbs = 22
        for (i in 0..bottomBulbs) {
            val xr = i.toFloat() / bottomBulbs
            val x = xr * w
            val y = h - 9f
            val color = bulbPalette[(i + 2) % bulbPalette.size]
            val twinkle = 0.45f + 0.40f * sin((timeSec * 2.5f + i * 1.3f).toDouble()).toFloat()
            drawBulb(canvas, x, y, color, twinkle, rippleBoost(xr, 0.99f))
        }

        // 3. Delicate snowflakes falling along left & right margins
        for (flake in edgeSnow) {
            val fx = flake.xRatio * w + sin((timeSec * 1.5f + flake.driftPhase).toDouble()).toFloat() * 8f
            val fy = flake.yRatio * h
            fillPaint.color = Color.argb(145, 225, 245, 255)
            canvas.drawCircle(fx, fy, flake.size, fillPaint)
        }

        // 4. Interactive Festive Pen Sparks
        for (s in sparkPool) {
            if (!s.active) continue
            val a = (s.life.coerceIn(0f, 1f) * 235f).toInt()
            fillPaint.color = withAlpha(s.color, a / 2)
            canvas.drawCircle(s.x, s.y, s.size * 2.1f, fillPaint)
            fillPaint.color = withAlpha(Color.WHITE, a)
            canvas.drawCircle(s.x, s.y, s.size * 0.8f, fillPaint)
        }
    }

    private fun drawBulb(canvas: Canvas, x: Float, y: Float, baseColor: Int, twinkle: Float, boost: Float) {
        val color = if (boost > 0.35f) rippleColor else baseColor
        val intensity = (twinkle + boost * 0.9f).coerceIn(0.25f, 1.8f)
        val r = 3.8f + boost * 3.0f
        fillPaint.color = withAlpha(color, (65 * intensity).toInt().coerceAtMost(185))
        canvas.drawCircle(x, y, r * 3.0f, fillPaint)
        fillPaint.color = withAlpha(color, (215 * intensity).toInt().coerceAtMost(255))
        canvas.drawCircle(x, y, r, fillPaint)
        fillPaint.color = Color.argb((210 * twinkle).toInt().coerceAtMost(255), 255, 255, 255)
        canvas.drawCircle(x, y, r * 0.45f, fillPaint)
    }

    private fun drawGlowingStar(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        path.reset()
        for (i in 0 until 10) {
            val rad = if (i % 2 == 0) r else r * 0.45f
            val ang = Math.toRadians((i * 36 - 90).toDouble())
            val px = cx + (cos(ang) * rad).toFloat()
            val py = cy + (sin(ang) * rad).toFloat()
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        fillPaint.color = color
        canvas.drawPath(path, fillPaint)
        fillPaint.color = Color.argb(190, 255, 255, 255)
        canvas.drawCircle(cx, cy, r * 0.25f, fillPaint)
    }

    private fun rippleBoost(nx: Float, ny: Float): Float {
        if (rippleRadius >= 1.75f) return 0f
        val d = hypot((nx - rippleX).toDouble(), (ny - rippleY).toDouble()).toFloat()
        val ringDist = abs(d - rippleRadius)
        return if (ringDist < 0.20f) (1f - ringDist / 0.20f) else 0f
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun darken(color: Int, factor: Float): Int =
        Color.rgb(
            (Color.red(color) * factor).toInt().coerceIn(0, 255),
            (Color.green(color) * factor).toInt().coerceIn(0, 255),
            (Color.blue(color) * factor).toInt().coerceIn(0, 255)
        )
}
