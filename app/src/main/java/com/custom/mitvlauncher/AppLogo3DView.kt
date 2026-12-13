package com.custom.mitvlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.View
import kotlin.math.min

class AppLogo3DView(context: Context) : View(context) {

    enum class BrandType { YOUTUBE, NETFLIX, PRIME, SPOTIFY, PLAYSTORE, GENERIC }

    private var brand: BrandType = BrandType.GENERIC
    private var fallbackDrawable: Drawable? = null
    private var accentColor: Int = Color.parseColor("#FFD166")
    private var primaryColor: Int = Color.parseColor("#FF4FA3")

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val rect = RectF()
    private val shadowRect = RectF()
    private val path = Path()

    fun configure(packageName: String, label: String, icon: Drawable?, banner: Drawable?, theme: ThemeColors) {
        primaryColor = theme.primary
        accentColor = theme.accent
        val key = (packageName + " " + label).lowercase()
        brand = when {
            key.contains("youtube") -> BrandType.YOUTUBE
            key.contains("netflix") -> BrandType.NETFLIX
            key.contains("amazonvideo") || key.contains("prime video") || key.contains("primevideo") -> BrandType.PRIME
            key.contains("spotify") -> BrandType.SPOTIFY
            key.contains("vending") || key.contains("play store") -> BrandType.PLAYSTORE
            else -> BrandType.GENERIC
        }
        fallbackDrawable = banner ?: icon
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 4f || h <= 4f) return

        when (brand) {
            BrandType.YOUTUBE -> drawYouTube3D(canvas, w, h)
            BrandType.NETFLIX -> drawNetflix3D(canvas, w, h)
            BrandType.PRIME -> drawPrime3D(canvas, w, h)
            BrandType.SPOTIFY -> drawSpotify3D(canvas, w, h)
            BrandType.PLAYSTORE -> drawPlayStore3D(canvas, w, h)
            BrandType.GENERIC -> drawGeneric3D(canvas, w, h)
        }
    }

    private fun drawExtrudedTile(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Float,
        depth: Float,
        topColor: Int,
        bottomColor: Int,
        extrudeColor: Int,
        rimColor: Int
    ) {
        // Ambient floor drop shadow
        shadowRect.set(left + depth * 0.4f, top + depth * 1.45f, right + depth * 0.4f, bottom + depth * 1.45f)
        fillPaint.shader = null
        fillPaint.color = Color.argb(120, 0, 0, 0)
        canvas.drawRoundRect(shadowRect, radius, radius, fillPaint)

        // 3D Extruded thickness layers (bottom bevel)
        for (i in 4 downTo 1) {
            val dy = depth * (i / 4f)
            rect.set(left, top + dy, right, bottom + dy)
            fillPaint.color = extrudeColor
            canvas.drawRoundRect(rect, radius, radius, fillPaint)
        }

        // Main glossy 3D top face
        rect.set(left, top, right, bottom)
        fillPaint.shader = LinearGradient(left, top, right, bottom, topColor, bottomColor, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, radius, radius, fillPaint)

        // Specular diagonal glass highlight (top-left reflection)
        fillPaint.shader = LinearGradient(
            left, top, left, top + (bottom - top) * 0.55f,
            Color.argb(105, 255, 255, 255),
            Color.argb(0, 255, 255, 255),
            Shader.TileMode.CLAMP
        )
        rect.set(left + 2f, top + 2f, right - 2f, top + (bottom - top) * 0.52f)
        canvas.drawRoundRect(rect, radius * 0.85f, radius * 0.85f, fillPaint)
        fillPaint.shader = null

        // Crisp neon/metallic rim highlight
        rect.set(left + 1f, top + 1f, right - 1f, bottom - 1f)
        strokePaint.strokeWidth = 2.2f
        strokePaint.color = rimColor
        canvas.drawRoundRect(rect, radius, radius, strokePaint)
    }

    private fun drawYouTube3D(canvas: Canvas, w: Float, h: Float) {
        val boxW = min(w * 0.78f, h * 1.38f)
        val boxH = boxW * 0.68f
        val left = (w - boxW) / 2f
        val top = (h - boxH) / 2f - 4f
        val depth = boxH * 0.14f

        drawExtrudedTile(
            canvas, left, top, left + boxW, top + boxH,
            radius = boxH * 0.26f, depth = depth,
            topColor = Color.parseColor("#FF3B30"),
            bottomColor = Color.parseColor("#B00018"),
            extrudeColor = Color.parseColor("#6B000E"),
            rimColor = Color.argb(170, 255, 160, 160)
        )

        // 3D Play Triangle shadow + raised white body
        val cx = w / 2f
        val cy = top + boxH / 2f
        val triS = boxH * 0.25f

        path.reset()
        path.moveTo(cx - triS * 0.65f, cy - triS + 3.5f)
        path.lineTo(cx + triS * 0.95f, cy + 3.5f)
        path.lineTo(cx - triS * 0.65f, cy + triS + 3.5f)
        path.close()
        fillPaint.color = Color.argb(140, 80, 0, 10)
        canvas.drawPath(path, fillPaint)

        path.reset()
        path.moveTo(cx - triS * 0.65f, cy - triS)
        path.lineTo(cx + triS * 0.95f, cy)
        path.lineTo(cx - triS * 0.65f, cy + triS)
        path.close()
        fillPaint.shader = LinearGradient(cx, cy - triS, cx, cy + triS, Color.WHITE, Color.parseColor("#E8E8F0"), Shader.TileMode.CLAMP)
        canvas.drawPath(path, fillPaint)
        fillPaint.shader = null
    }

    private fun drawNetflix3D(canvas: Canvas, w: Float, h: Float) {
        val s = min(w * 0.72f, h * 0.86f)
        val left = (w - s) / 2f
        val top = (h - s) / 2f - 4f
        val depth = s * 0.13f

        drawExtrudedTile(
            canvas, left, top, left + s, top + s,
            radius = s * 0.22f, depth = depth,
            topColor = Color.parseColor("#2A0B12"),
            bottomColor = Color.parseColor("#0B0608"),
            extrudeColor = Color.parseColor("#3B0009"),
            rimColor = Color.argb(180, 229, 9, 20)
        )

        // 3D Folded Red "N" Ribbon
        val nW = s * 0.46f
        val nH = s * 0.62f
        val nL = (w - nW) / 2f
        val nT = top + (s - nH) / 2f
        val barW = nW * 0.30f

        // Left vertical ribbon (darker inner face)
        fillPaint.color = Color.parseColor("#A3060F")
        canvas.drawRect(nL, nT, nL + barW, nT + nH, fillPaint)

        // Right vertical ribbon (darker inner face)
        canvas.drawRect(nL + nW - barW, nT, nL + nW, nT + nH, fillPaint)

        // Diagonal shadow behind front fold
        path.reset()
        path.moveTo(nL + 3f, nT + 3f)
        path.lineTo(nL + barW + 3f, nT + 3f)
        path.lineTo(nL + nW + 3f, nT + nH + 3f)
        path.lineTo(nL + nW - barW + 3f, nT + nH + 3f)
        path.close()
        fillPaint.color = Color.argb(150, 0, 0, 0)
        canvas.drawPath(path, fillPaint)

        // Bright red front diagonal 3D fold
        path.reset()
        path.moveTo(nL, nT)
        path.lineTo(nL + barW, nT)
        path.lineTo(nL + nW, nT + nH)
        path.lineTo(nL + nW - barW, nT + nH)
        path.close()
        fillPaint.shader = LinearGradient(nL, nT, nL + nW, nT + nH, Color.parseColor("#FF2A36"), Color.parseColor("#D60812"), Shader.TileMode.CLAMP)
        canvas.drawPath(path, fillPaint)
        fillPaint.shader = null
    }

    private fun drawPrime3D(canvas: Canvas, w: Float, h: Float) {
        val boxW = min(w * 0.80f, h * 1.38f)
        val boxH = boxW * 0.68f
        val left = (w - boxW) / 2f
        val top = (h - boxH) / 2f - 4f
        val depth = boxH * 0.14f

        drawExtrudedTile(
            canvas, left, top, left + boxW, top + boxH,
            radius = boxH * 0.24f, depth = depth,
            topColor = Color.parseColor("#00B4F0"),
            bottomColor = Color.parseColor("#004E8A"),
            extrudeColor = Color.parseColor("#002B4D"),
            rimColor = Color.argb(190, 130, 235, 255)
        )

        // "prime" 3D raised lettering
        val cx = w / 2f
        textPaint.textSize = boxH * 0.36f
        textPaint.color = Color.argb(120, 0, 25, 60)
        canvas.drawText("prime", cx, top + boxH * 0.54f + 2.5f, textPaint)
        textPaint.color = Color.WHITE
        canvas.drawText("prime", cx, top + boxH * 0.54f, textPaint)

        // Glowing smile arc
        val smileY = top + boxH * 0.66f
        val smileW = boxW * 0.54f
        path.reset()
        path.moveTo(cx - smileW / 2f, smileY)
        path.quadTo(cx, smileY + boxH * 0.22f, cx + smileW / 2f, smileY - boxH * 0.04f)
        strokePaint.strokeCap = Paint.Cap.ROUND
        strokePaint.strokeWidth = boxH * 0.075f
        strokePaint.color = Color.parseColor("#7CE8FF")
        canvas.drawPath(path, strokePaint)

        // Arrowhead
        val ax = cx + smileW / 2f
        val ay = smileY - boxH * 0.04f
        path.reset()
        path.moveTo(ax - 7f, ay - 3f)
        path.lineTo(ax + 3f, ay - 1f)
        path.lineTo(ax - 1f, ay + 8f)
        strokePaint.strokeWidth = boxH * 0.06f
        canvas.drawPath(path, strokePaint)
    }

    private fun drawSpotify3D(canvas: Canvas, w: Float, h: Float) {
        val d = min(w * 0.72f, h * 0.88f)
        val cx = w / 2f
        val cy = h / 2f - 4f
        val r = d / 2f
        val depth = d * 0.13f

        // Floor shadow
        fillPaint.shader = null
        fillPaint.color = Color.argb(120, 0, 0, 0)
        canvas.drawCircle(cx + depth * 0.3f, cy + depth * 1.4f, r, fillPaint)

        // Extruded 3D puck thickness
        for (i in 4 downTo 1) {
            fillPaint.color = Color.parseColor("#0B5E2A")
            canvas.drawCircle(cx, cy + depth * (i / 4f), r, fillPaint)
        }

        // Main glossy green dome
        fillPaint.shader = LinearGradient(cx - r, cy - r, cx + r, cy + r, Color.parseColor("#30F278"), Color.parseColor("#128C3E"), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r, fillPaint)

        // Glass dome top highlight
        fillPaint.shader = LinearGradient(cx, cy - r, cx, cy, Color.argb(115, 255, 255, 255), Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy - r * 0.24f, r * 0.65f, fillPaint)
        fillPaint.shader = null

        // Rim glow
        strokePaint.strokeWidth = 2.2f
        strokePaint.color = Color.argb(180, 165, 255, 200)
        canvas.drawCircle(cx, cy, r - 1f, strokePaint)

        // 3 Acoustic wave arcs (deep dark etched into 3D dome)
        strokePaint.strokeCap = Paint.Cap.ROUND
        val waveOffsets = floatArrayOf(-0.22f, 0.02f, 0.24f)
        val waveWidths = floatArrayOf(0.56f, 0.46f, 0.36f)
        val strokes = floatArrayOf(0.11f, 0.095f, 0.08f)
        for (i in 0..2) {
            val wy = cy + r * waveOffsets[i]
            val hw = r * waveWidths[i]
            path.reset()
            path.moveTo(cx - hw, wy)
            path.quadTo(cx, wy - r * 0.24f, cx + hw, wy + r * 0.06f)
            strokePaint.strokeWidth = r * strokes[i]
            strokePaint.color = Color.parseColor("#0B2413")
            canvas.drawPath(path, strokePaint)
        }
    }

    private fun drawPlayStore3D(canvas: Canvas, w: Float, h: Float) {
        val s = min(w * 0.72f, h * 0.86f)
        val left = (w - s) / 2f
        val top = (h - s) / 2f - 4f
        val depth = s * 0.13f

        drawExtrudedTile(
            canvas, left, top, left + s, top + s,
            radius = s * 0.22f, depth = depth,
            topColor = Color.parseColor("#25233D"),
            bottomColor = Color.parseColor("#111022"),
            extrudeColor = Color.parseColor("#080714"),
            rimColor = Color.argb(175, 130, 210, 255)
        )

        // 3D Faceted Google Play Prism
        val pL = left + s * 0.28f
        val pR = left + s * 0.78f
        val pT = top + s * 0.20f
        val pB = top + s * 0.80f
        val pM = (pT + pB) / 2f
        val midX = pL + (pR - pL) * 0.62f

        // Left Cyan facet
        path.reset()
        path.moveTo(pL, pT)
        path.lineTo(midX, pM)
        path.lineTo(pL, pB)
        path.close()
        fillPaint.color = Color.parseColor("#00D4FF")
        canvas.drawPath(path, fillPaint)

        // Top Green facet
        path.reset()
        path.moveTo(pL, pT)
        path.lineTo(pR - (pR - midX) * 0.35f, pM - (pB - pT) * 0.17f)
        path.lineTo(midX, pM)
        path.close()
        fillPaint.color = Color.parseColor("#2EE56B")
        canvas.drawPath(path, fillPaint)

        // Bottom Red/Pink facet
        path.reset()
        path.moveTo(pL, pB)
        path.lineTo(midX, pM)
        path.lineTo(pR - (pR - midX) * 0.35f, pM + (pB - pT) * 0.17f)
        path.close()
        fillPaint.color = Color.parseColor("#FF3B6B")
        canvas.drawPath(path, fillPaint)

        // Right Yellow Tip facet
        path.reset()
        path.moveTo(midX, pM)
        path.lineTo(pR - (pR - midX) * 0.35f, pM - (pB - pT) * 0.17f)
        path.lineTo(pR, pM)
        path.lineTo(pR - (pR - midX) * 0.35f, pM + (pB - pT) * 0.17f)
        path.close()
        fillPaint.color = Color.parseColor("#FFD166")
        canvas.drawPath(path, fillPaint)
    }

    private fun drawGeneric3D(canvas: Canvas, w: Float, h: Float) {
        val padX = w * 0.08f
        val padY = h * 0.08f
        drawExtrudedTile(
            canvas, padX, padY, w - padX, h - padY - 5f,
            radius = 16f, depth = 6f,
            topColor = Color.argb(200, 40, 22, 68),
            bottomColor = Color.argb(220, 16, 10, 32),
            extrudeColor = Color.argb(230, 8, 4, 18),
            rimColor = Color.argb(150, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor))
        )
        val d = fallbackDrawable ?: return
        val iw = d.intrinsicWidth
        val ih = d.intrinsicHeight
        val availW = (w - padX * 2f - 16f).toInt().coerceAtLeast(16)
        val availH = (h - padY * 2f - 18f).toInt().coerceAtLeast(16)
        if (iw > 0 && ih > 0) {
            val scale = min(availW.toFloat() / iw, availH.toFloat() / ih)
            val dw = (iw * scale).toInt()
            val dh = (ih * scale).toInt()
            val l = ((w - dw) / 2f).toInt()
            val t = ((h - dh) / 2f - 2f).toInt()
            d.setBounds(l, t, l + dw, t + dh)
        } else {
            d.setBounds(padX.toInt() + 10, padY.toInt() + 8, (w - padX).toInt() - 10, (h - padY).toInt() - 12)
        }
        d.draw(canvas)
    }
}
