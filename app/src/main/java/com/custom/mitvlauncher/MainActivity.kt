package com.custom.mitvlauncher

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.media.tv.TvContract
import android.media.tv.TvInputManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import fi.iki.elonen.NanoHTTPD
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AppEntry(
    val packageName: String,
    val label: String,
    val icon: Drawable?,
    val banner: Drawable?
)

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: LauncherPrefs
    private lateinit var aiClient: GeminiAiClient
    private var server: RemoteServer? = null
    private var serverPort = 8080

    private lateinit var rootFrame: FrameLayout
    private lateinit var wallpaperView: ImageView
    private lateinit var futuristicHudView: FuturisticHudView
    private lateinit var drawingCanvas: DrawingCanvasView
    private lateinit var festiveBorderView: FestiveBorderView
    private lateinit var hudLayout: LinearLayout

    private lateinit var analogClock: AnalogClockView
    private lateinit var dateText: TextView
    private lateinit var taglineText: TextView
    private lateinit var telemetryText: TextView
    private lateinit var clearBtn: TextView
    private lateinit var xmasChip: TextView
    private lateinit var favContainer: LinearLayout
    private lateinit var topButtonsRow: LinearLayout

    private lateinit var aiCard: LinearLayout
    private lateinit var aiCardTitle: TextView
    private lateinit var aiCardBody: TextView

    private lateinit var overlayContainer: FrameLayout
    private var currentOverlay: View? = null
    private var cachedApps: List<AppEntry> = emptyList()
    private var zenMode = false

    private val fxHandler = Handler(Looper.getMainLooper())
    private var fxRunning = false
    private val fxTick = object : Runnable {
        override fun run() {
            if (!fxRunning) return
            futuristicHudView.stepAnimation()
            festiveBorderView.stepPhysics(0.033f)
            fxHandler.postDelayed(this, 33L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = LauncherPrefs(this)
        aiClient = GeminiAiClient(prefs)
        buildRootUi()
        loadInstalledApps()
        applyWallpaper()
        applyThemeToUi()
        applyFxToggles()
        renderFavorites()
        startRemoteServer()
    }

    override fun onResume() {
        super.onResume()
        DrawingStore.isHomeActive = true
        analogClock.startClock()
        startFxLoop()
        updateDateAndTelemetry()
        loadInstalledApps()
        renderFavorites()
        updateClearButtonVisibility()
        if (currentOverlay == null && !zenMode && favContainer.childCount > 0) {
            favContainer.getChildAt(0)?.requestFocus()
        }
    }

    override fun onPause() {
        super.onPause()
        DrawingStore.isHomeActive = false
        analogClock.stopClock()
        stopFxLoop()
    }

    override fun onDestroy() {
        stopFxLoop()
        server?.stop()
        aiClient.shutdown()
        super.onDestroy()
    }

    private fun startFxLoop() {
        if (fxRunning) return
        fxRunning = true
        fxHandler.post(fxTick)
    }

    private fun stopFxLoop() {
        fxRunning = false
        fxHandler.removeCallbacks(fxTick)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (zenMode) {
            setZenMode(false)
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (currentOverlay != null) {
                closeOverlay()
                return true
            }
            if (aiCard.visibility == View.VISIBLE) {
                aiCard.visibility = View.GONE
                return true
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun startRemoteServer() {
        val ports = listOf(8080, 8081, 8888)
        for (p in ports) {
            try {
                val srv = RemoteServer(
                    context = applicationContext,
                    prefs = prefs,
                    aiClient = aiClient,
                    onCanvasChanged = { nx, ny, color ->
                        runOnUiThread {
                            drawingCanvas.invalidate()
                            updateClearButtonVisibility()
                            if (nx != null && ny != null && color != null) {
                                festiveBorderView.triggerInteraction(nx, ny, color, burstCount = 5)
                            }
                        }
                    },
                    onThemeChanged = {
                        runOnUiThread {
                            applyThemeToUi()
                            applyWallpaper()
                            renderFavorites()
                        }
                    },
                    onWallpaperChanged = {
                        runOnUiThread { applyWallpaper() }
                    },
                    onFxSettingsChanged = {
                        runOnUiThread { applyFxToggles() }
                    },
                    onAiMessage = { title, text ->
                        runOnUiThread { showAiHudCard(title, text) }
                    },
                    onZenToggle = { enabled ->
                        runOnUiThread { setZenMode(enabled) }
                    },
                    port = p
                )
                srv.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true)
                server = srv
                serverPort = p
                updateDateAndTelemetry()
                return
            } catch (_: Exception) {
                // try next port
            }
        }
    }

    private fun buildRootUi() {
        rootFrame = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.BLACK)
        }

        // LAYER 0: Wallpaper
        wallpaperView = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        rootFrame.addView(wallpaperView)

        // Cinematic dark vignette for futuristic contrast
        rootFrame.addView(View(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.argb(128, 8, 3, 18),
                    Color.argb(35, 8, 3, 18),
                    Color.argb(185, 8, 3, 18)
                )
            )
        })

        // LAYER 1: Sci-Fi Holographic HUD Background FX
        futuristicHudView = FuturisticHudView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        rootFrame.addView(futuristicHudView)

        // LAYER 2: Live Remote Neon Drawing Canvas directly on wallpaper
        drawingCanvas = DrawingCanvasView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        rootFrame.addView(drawingCanvas)

        // LAYER 3: Main Futuristic HUD
        hudLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setPadding(dp(28), dp(26), dp(28), dp(20))
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        // Left: Numbered Futuristic Analog Clock + Date
        val clockBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        analogClock = AnalogClockView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(122), dp(122))
        }
        clockBox.addView(analogClock)

        dateText = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(4), 0, 0)
            setShadowLayer(5f, 0f, 2f, Color.BLACK)
        }
        clockBox.addView(dateText)
        topRow.addView(clockBox)

        topRow.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(14), 1)
        })

        // Right: Futuristic Action Deck + Tagline + Live Telemetry
        val rightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
        }

        val topScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
        }

        topButtonsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(4), dp(2), dp(4))
        }

        clearBtn = createHudChip("Pulisci") {
            DrawingStore.clear()
            drawingCanvas.invalidate()
            updateClearButtonVisibility()
        }
        clearBtn.visibility = View.GONE
        topButtonsRow.addView(clearBtn)

        topButtonsRow.addView(createHudChip("AI Hub") {
            showAiHubOverlay()
        })

        topButtonsRow.addView(createHudChip("Disegna (QR)") {
            showRemoteQrOverlay()
        })

        topButtonsRow.addView(createHudChip("Sfondo") {
            prefs.cycleWallpaper()
            applyWallpaper()
        })

        topButtonsRow.addView(createHudChip("Tema") {
            val preset = prefs.cycleThemePreset()
            applyThemeToUi()
            applyWallpaper()
            renderFavorites()
            Toast.makeText(this, "Tema: ${preset.name}", Toast.LENGTH_SHORT).show()
        })

        xmasChip = createHudChip("Natale") {
            prefs.setChristmasEnabled(!prefs.isChristmasEnabled())
            applyFxToggles()
        }
        topButtonsRow.addView(xmasChip)

        topButtonsRow.addView(createHudChip("Zen") {
            setZenMode(true)
        })

        topButtonsRow.addView(createHudChip("Ingressi") {
            showInputsOverlay()
        })

        topButtonsRow.addView(createHudChip("App") {
            showAllAppsOverlay()
        })

        topButtonsRow.addView(createHudChip("Setup") {
            openSystemSettings()
        })

        topScroll.addView(topButtonsRow)
        rightCol.addView(topScroll)

        taglineText = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.MONOSPACE
            setPadding(dp(6), dp(6), dp(4), 0)
            setShadowLayer(4f, 0f, 1f, Color.BLACK)
        }
        rightCol.addView(taglineText)

        telemetryText = TextView(this).apply {
            setTextColor(Color.argb(205, 225, 235, 255))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
            setPadding(dp(6), dp(2), dp(4), 0)
            setShadowLayer(4f, 0f, 1f, Color.BLACK)
        }
        rightCol.addView(telemetryText)

        topRow.addView(rightCol)
        hudLayout.addView(topRow)

        // Middle Area: Open Wallpaper for Live Drawings + Floating Holographic AI Card (hidden until invoked)
        val middleBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        aiCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(14))
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                dp(540),
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL or Gravity.END
            ).apply {
                setMargins(0, dp(8), dp(8), dp(8))
            }
        }

        val aiHeaderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        aiCardTitle = TextView(this).apply {
            text = "AI COPILOT"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.MONOSPACE
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        aiHeaderRow.addView(aiCardTitle)

        val closeAiHint = TextView(this).apply {
            text = "[Indietro chiude]"
            setTextColor(Color.argb(175, 255, 255, 255))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        }
        aiHeaderRow.addView(closeAiHint)
        aiCard.addView(aiHeaderRow)

        aiCardBody = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            setPadding(0, dp(6), 0, 0)
            setLineSpacing(4f, 1.05f)
        }
        aiCard.addView(aiCardBody)

        middleBox.addView(aiCard)
        hudLayout.addView(middleBox)

        // Bottom Section: Favorites Dock with 3D Glossy Logos (same bottom position!)
        val favHeader = TextView(this).apply {
            text = "APP PREFERITE // 3D DOCK"
            setTextColor(Color.argb(235, 255, 255, 255))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.MONOSPACE
            setPadding(dp(6), 0, 0, dp(6))
            setShadowLayer(6f, 0f, 2f, Color.BLACK)
        }
        hudLayout.addView(favHeader)

        val favScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        favContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(8), dp(6), dp(8))
            clipChildren = false
            clipToPadding = false
        }
        favScroll.addView(favContainer)
        hudLayout.addView(favScroll)

        rootFrame.addView(hudLayout)

        // LAYER 4: Interactive Christmas Border Overlay (frames the whole screen!)
        festiveBorderView = FestiveBorderView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        rootFrame.addView(festiveBorderView)

        // LAYER 5: Full-screen modal overlays (AI Hub, All Apps, QR Code, Inputs)
        overlayContainer = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            visibility = View.GONE
        }
        rootFrame.addView(overlayContainer)

        setContentView(rootFrame)
    }

    private fun createHudChip(label: String, onClick: () -> Unit): TextView {
        val btn = TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            isFocusable = true
            isFocusableInTouchMode = false
            setPadding(dp(11), dp(7), dp(11), dp(7))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(dp(3), 0, dp(3), 0)
            }
            setOnClickListener { onClick() }
        }
        applyChipBackground(btn, false)
        btn.setOnFocusChangeListener { v, hasFocus ->
            applyChipBackground(v as TextView, hasFocus)
            v.animate()
                .scaleX(if (hasFocus) 1.09f else 1f)
                .scaleY(if (hasFocus) 1.09f else 1f)
                .setDuration(110)
                .start()
            if (hasFocus) {
                festiveBorderView.triggerInteraction(0.65f, 0.08f, prefs.getTheme().accent, burstCount = 2)
            }
        }
        return btn
    }

    private fun applyChipBackground(view: TextView, focused: Boolean) {
        val t = prefs.getTheme()
        view.background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            if (focused) {
                orientation = GradientDrawable.Orientation.TL_BR
                colors = intArrayOf(t.primary, t.secondary)
                setStroke(dp(2), t.accent)
            } else {
                setColor(Color.argb(170, 18, 10, 36))
                setStroke(dp(1), Color.argb(135, Color.red(t.primary), Color.green(t.primary), Color.blue(t.primary)))
            }
        }
    }

    private fun applyThemeToUi() {
        val t = prefs.getTheme()
        analogClock.updateTheme(t)
        futuristicHudView.updateTheme(t)
        festiveBorderView.updateTheme(t)
        taglineText.text = prefs.getAiTagline()
        taglineText.setTextColor(t.accent)
        aiCardTitle.setTextColor(t.accent)
        aiCard.background = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setColor(Color.argb(225, 16, 8, 34))
            setStroke(dp(2), t.primary)
        }
        for (i in 0 until topButtonsRow.childCount) {
            val child = topButtonsRow.getChildAt(i)
            if (child is TextView) {
                applyChipBackground(child, child.hasFocus())
            }
        }
    }

    private fun applyFxToggles() {
        val xmas = prefs.isChristmasEnabled()
        val hud = prefs.isHudFxEnabled()
        festiveBorderView.setFestiveEnabled(xmas)
        futuristicHudView.setFxEnabled(hud)
        xmasChip.text = if (xmas) "Natale: ON" else "Natale: OFF"
    }

    private fun setZenMode(enabled: Boolean) {
        zenMode = enabled
        server?.zenModeActive = enabled
        hudLayout.animate()
            .alpha(if (enabled) 0f else 1f)
            .setDuration(240)
            .withEndAction {
                hudLayout.visibility = if (enabled) View.INVISIBLE else View.VISIBLE
            }
            .start()
        if (enabled) {
            Toast.makeText(this, "Modalità Zen attiva — premi qualsiasi tasto per tornare al menu", Toast.LENGTH_SHORT).show()
        } else {
            hudLayout.visibility = View.VISIBLE
            if (favContainer.childCount > 0) favContainer.getChildAt(0)?.requestFocus()
        }
    }

    private fun showAiHudCard(title: String, body: String) {
        if (zenMode) setZenMode(false)
        aiCardTitle.text = title
        aiCardBody.text = body
        aiCard.visibility = View.VISIBLE
        aiCard.alpha = 0f
        aiCard.translationX = dp(24).toFloat()
        aiCard.animate().alpha(1f).translationX(0f).setDuration(220).start()
        festiveBorderView.triggerInteraction(0.75f, 0.45f, prefs.getTheme().accent, burstCount = 10)
    }

    private fun applyWallpaper() {
        val wpId = prefs.getCurrentWallpaper()
        val t = prefs.getTheme()
        if (wpId.startsWith("file:")) {
            val file = File(prefs.wallpapersDir, wpId.removePrefix("file:"))
            if (file.exists()) {
                val bmp = decodeSampledBitmap(file.absolutePath, 1920, 1080)
                if (bmp != null) {
                    wallpaperView.background = null
                    wallpaperView.setImageBitmap(bmp)
                    return
                }
            }
        }
        wallpaperView.setImageDrawable(null)
        val gradient = when (wpId) {
            "builtin:cyber_nebula" -> GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.parseColor("#0B041A"),
                    blendDark(t.secondary, 0.85f),
                    blendDark(t.primary, 0.45f),
                    Color.parseColor("#070212")
                )
            )
            "builtin:violet_night" -> GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#140726"), t.secondary, Color.parseColor("#0A0414"))
            )
            "builtin:sunset_glow" -> GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(t.secondary, t.primary, t.accent)
            )
            "builtin:midnight_minimal" -> GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#141828"), Color.parseColor("#08090F"))
            )
            else -> GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#1A082E"), t.secondary, blendDark(t.primary, 0.55f))
            )
        }
        wallpaperView.background = gradient
    }

    /** Memory-safe RGB_565 bitmap decoder to protect 2GB RAM on Xiaomi Mi TV 4S. */
    private fun decodeSampledBitmap(path: String, reqW: Int, reqH: Int): Bitmap? {
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, opts)
            var sample = 1
            while (opts.outWidth / sample > reqW || opts.outHeight / sample > reqH) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(path, decodeOpts)
        } catch (_: Exception) {
            null
        }
    }

    private fun blendDark(color: Int, factor: Float): Int {
        val r = (Color.red(color) * factor).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * factor).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * factor).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun updateDateAndTelemetry() {
        val fmt = SimpleDateFormat("EEE d MMM", Locale.ITALIAN)
        dateText.text = fmt.format(Date()).replaceFirstChar { it.uppercase() }

        val ip = getLocalIpAddress()
        val ipStr = if (ip != null) "http://$ip:$serverPort" else "Offline"

        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val mi = ActivityManager.MemoryInfo()
        val ramStr = if (am != null) {
            am.getMemoryInfo(mi)
            val freeMb = mi.availMem / (1024 * 1024)
            "RAM libera: ${freeMb}MB"
        } else {
            ""
        }

        val aiMode = if (prefs.getGeminiApiKey().isNotBlank()) "AI: Cloud" else "AI: Locale"
        telemetryText.text = "$ipStr  •  $aiMode  •  $ramStr"
    }

    private fun updateClearButtonVisibility() {
        clearBtn.visibility = if (DrawingStore.hasContent()) View.VISIBLE else View.GONE
    }

    private fun loadInstalledApps() {
        val pm = packageManager
        val map = LinkedHashMap<String, AppEntry>()

        fun collect(category: String) {
            val intent = Intent(Intent.ACTION_MAIN, null).addCategory(category)
            val resolved: List<ResolveInfo> = pm.queryIntentActivities(intent, 0)
            for (ri in resolved) {
                val pkg = ri.activityInfo.packageName
                if (pkg == packageName || map.containsKey(pkg)) continue
                val label = ri.loadLabel(pm)?.toString() ?: pkg
                val banner = try {
                    ri.activityInfo.loadBanner(pm) ?: ri.activityInfo.applicationInfo.loadBanner(pm)
                } catch (_: Exception) {
                    null
                }
                val icon = try {
                    ri.loadIcon(pm)
                } catch (_: Exception) {
                    null
                }
                map[pkg] = AppEntry(pkg, label, icon, banner)
            }
        }

        collect(Intent.CATEGORY_LEANBACK_LAUNCHER)
        collect(Intent.CATEGORY_LAUNCHER)

        cachedApps = map.values.sortedBy { it.label.lowercase(Locale.ITALIAN) }
    }

    private fun resolveFavoriteEntries(): List<AppEntry> {
        val saved = prefs.getFavoritePackages()
        val byPkg = cachedApps.associateBy { it.packageName }
        val result = mutableListOf<AppEntry>()

        for (pkg in saved) {
            val direct = byPkg[pkg]
            if (direct != null) {
                result.add(direct)
            } else {
                val keyword = when (pkg) {
                    "com.google.android.youtube.tv" -> "youtube"
                    "com.netflix.ninja" -> "netflix"
                    "com.amazon.amazonvideo.livingroom" -> "amazonvideo"
                    "com.spotify.tv.android" -> "spotify"
                    "com.android.vending" -> "vending"
                    else -> null
                }
                if (keyword != null) {
                    val alt = cachedApps.firstOrNull {
                        it.packageName.contains(keyword, true) && result.none { r -> r.packageName == it.packageName }
                    }
                    if (alt != null) result.add(alt)
                }
            }
        }
        return result
    }

    private fun renderFavorites() {
        favContainer.removeAllViews()
        val favs = resolveFavoriteEntries()
        if (favs.isEmpty()) {
            val hint = TextView(this).apply {
                text = "Apri 'App' e tieni premuto OK su un'app per aggiungerla al Dock 3D."
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            }
            favContainer.addView(hint)
            return
        }

        favs.forEachIndexed { index, entry ->
            favContainer.addView(createAppCard(entry, isFavoriteRow = true, indexInRow = index, totalInRow = favs.size))
        }
    }

    private fun createAppCard(entry: AppEntry, isFavoriteRow: Boolean, indexInRow: Int = 0, totalInRow: Int = 5): View {
        val cardW = if (isFavoriteRow) dp(168) else dp(142)
        val cardH = if (isFavoriteRow) dp(112) else dp(96)
        val theme = prefs.getTheme()

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isFocusable = true
            isFocusableInTouchMode = false
            cameraDistance = 9000f * resources.displayMetrics.density
            setPadding(dp(8), dp(6), dp(8), dp(6))
            layoutParams = LinearLayout.LayoutParams(cardW, cardH).apply {
                setMargins(dp(7), dp(6), dp(7), dp(6))
            }
        }

        if (isFavoriteRow) {
            // Custom 3D Glossy Extruded Logo View!
            val logo3D = AppLogo3DView(this).apply {
                configure(entry.packageName, entry.label, entry.icon, entry.banner, theme)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                )
            }
            card.addView(logo3D)
        } else {
            if (entry.banner != null) {
                card.addView(ImageView(this).apply {
                    setImageDrawable(entry.banner)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
                })
            } else {
                card.addView(ImageView(this).apply {
                    setImageDrawable(entry.icon)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
                })
            }
        }

        val title = TextView(this).apply {
            text = entry.label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(2), dp(4), 0)
            setShadowLayer(4f, 0f, 1f, Color.BLACK)
        }
        card.addView(title)

        // Neon holographic focus under-bar
        val glowBar = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(3)).apply {
                topMargin = dp(3)
            }
            background = GradientDrawable().apply {
                cornerRadius = dp(3).toFloat()
                setColor(theme.accent)
            }
            alpha = 0f
        }
        card.addView(glowBar)

        applyCardStyle(card, false)
        card.setOnFocusChangeListener { v, hasFocus ->
            applyCardStyle(v, hasFocus)
            glowBar.animate().alpha(if (hasFocus) 1f else 0f).setDuration(140).start()
            v.animate()
                .scaleX(if (hasFocus) 1.11f else 1f)
                .scaleY(if (hasFocus) 1.11f else 1f)
                .translationY(if (hasFocus) -dp(6).toFloat() else 0f)
                .rotationX(if (hasFocus) 7f else 0f)
                .setDuration(150)
                .start()
            if (hasFocus && isFavoriteRow) {
                val nx = ((indexInRow + 0.5f) / totalInRow.coerceAtLeast(1)).coerceIn(0.1f, 0.9f)
                festiveBorderView.triggerInteraction(nx, 0.88f, prefs.getTheme().primary, burstCount = 3)
            }
        }

        card.setOnClickListener { launchApp(entry.packageName) }

        card.setOnLongClickListener {
            val added = prefs.toggleFavorite(entry.packageName)
            val msg = if (added) "${entry.label} aggiunta al Dock 3D" else "${entry.label} rimossa dal Dock 3D"
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            renderFavorites()
            true
        }

        return card
    }

    private fun applyCardStyle(view: View, focused: Boolean) {
        val t = prefs.getTheme()
        view.background = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            if (focused) {
                orientation = GradientDrawable.Orientation.TL_BR
                colors = intArrayOf(
                    Color.argb(235, 42, 18, 74),
                    Color.argb(240, 22, 10, 44)
                )
                setStroke(dp(2), t.accent)
            } else {
                setColor(Color.argb(155, 16, 10, 32))
                setStroke(dp(1), Color.argb(115, Color.red(t.primary), Color.green(t.primary), Color.blue(t.primary)))
            }
        }
    }

    private fun launchApp(pkg: String) {
        val intent = packageManager.getLeanbackLaunchIntentForPackage(pkg)
            ?: packageManager.getLaunchIntentForPackage(pkg)
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                startActivity(intent)
                closeOverlay()
            } catch (_: Exception) {
                Toast.makeText(this, "Impossibile avviare l'app", Toast.LENGTH_SHORT).show()
            }
        } else {
            Toast.makeText(this, "App non avviabile", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openSystemSettings() {
        try {
            startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            Toast.makeText(this, "Impostazioni non disponibili", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showAiHubOverlay() {
        val panel = createOverlayShell("AI HUB FUTURISTICO // GEMINI COPILOT")
        val statusInfo = TextView(this).apply {
            val hasKey = prefs.getGeminiApiKey().isNotBlank()
            text = if (hasKey) {
                "Google Gemini Cloud attivo. Scegli un comando rapido col telecomando oppure scrivi prompt liberi dal telefono."
            } else {
                "Modalità AI Locale attiva. Per sbloccare risposte AI illimitate, incolla una chiave gratuita Google Gemini dalla pagina web del telefono."
            }
            setTextColor(Color.argb(220, 235, 240, 255))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, 0, 0, dp(12))
        }
        panel.addView(statusInfo)

        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        fun addAiAction(label: String, action: () -> Unit): TextView {
            val btn = createHudChip(label) {
                closeOverlay()
                action()
            }
            (btn.layoutParams as LinearLayout.LayoutParams).apply {
                width = LinearLayout.LayoutParams.MATCH_PARENT
                setMargins(0, dp(5), 0, dp(5))
            }
            btn.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            btn.setPadding(dp(16), dp(11), dp(16), dp(11))
            list.addView(btn)
            return btn
        }

        val first = addAiAction("Consigliami un film o una serie per stasera (Netflix / Prime)") {
            showAiHudCard("AI COPILOT // RICERCA FILM...", "Elaborazione consigli cinematografici in corso...")
            aiClient.askAsync("CONSIGLI SERATA", "Suggerisci 3 film o serie TV imperdibili da guardare stasera su Netflix o Prime Video con 1 frase ciascuno.") { res ->
                runOnUiThread { showAiHudCard(res.title, res.text) }
            }
        }

        addAiAction("Genera un Tema Futuristico AI a sorpresa (Colori + Tagline)") {
            showAiHudCard("AI THEME ENGINE", "Generazione nuova atmosfera futuristica...")
            aiClient.generateThemeAsync("Futuristico sci-fi elegante natalizio") { res ->
                runOnUiThread {
                    prefs.setTheme(res.colors)
                    prefs.setAiTagline(res.tagline)
                    applyThemeToUi()
                    applyWallpaper()
                    renderFavorites()
                    showAiHudCard("NUOVO TEMA AI", res.tagline)
                }
            }
        }

        addAiAction("Suggerisci vibe musicale per Spotify") {
            showAiHudCard("AI DJ // SPOTIFY", "Creazione suggerimento musicale...")
            aiClient.askAsync("AI DJ", "Suggerisci 2 generi o atmosfere musicali perfette da mettere su Spotify in salotto adesso.") { res ->
                runOnUiThread { showAiHudCard(res.title, res.text) }
            }
        }

        addAiAction("Curiosità spaziale o futuristica del giorno") {
            showAiHudCard("AI SCIENCE", "Caricamento curiosità...")
            aiClient.askAsync("CURIOSITÀ DEL GIORNO", "Racconta una curiosità affascinante sullo spazio, la tecnologia o il futuro in massimo 3 righe.") { res ->
                runOnUiThread { showAiHudCard(res.title, res.text) }
            }
        }

        addAiAction("Scrivi un augurio natalizio luminoso sullo sfondo") {
            val item = DrawTextItem(
                id = "xmas_${System.currentTimeMillis()}",
                text = "Buone Feste!",
                x = 0.5f,
                y = 0.42f,
                color = prefs.getTheme().accent,
                colorHex = prefs.getTheme().accentHex,
                sizeRatio = 0.085f
            )
            DrawingStore.addText(item)
            drawingCanvas.invalidate()
            updateClearButtonVisibility()
            festiveBorderView.triggerInteraction(0.5f, 0.42f, prefs.getTheme().accent, burstCount = 16)
        }

        addAiAction("Attiva / Disattiva Effetti HUD Olografici") {
            prefs.setHudFxEnabled(!prefs.isHudFxEnabled())
            applyFxToggles()
        }

        val aiScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        aiScroll.addView(list)
        panel.addView(aiScroll)
        openOverlay(panel, first)
    }

    private fun showAllAppsOverlay() {
        loadInstalledApps()
        val panel = createOverlayShell("TUTTE LE APP  (tieni premuto OK per fissare nel Dock 3D)")

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val grid = GridLayout(this).apply {
            columnCount = 5
            alignmentMode = GridLayout.ALIGN_BOUNDS
            setPadding(dp(4), dp(8), dp(4), dp(16))
        }

        var firstCard: View? = null
        cachedApps.forEach { entry ->
            val card = createAppCard(entry, isFavoriteRow = false)
            if (firstCard == null) firstCard = card
            grid.addView(card)
        }

        scroll.addView(grid)
        panel.addView(scroll)
        openOverlay(panel, firstCard)
    }

    private fun showInputsOverlay() {
        val panel = createOverlayShell("INGRESSI TV, HDMI & RETE")
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(10), dp(8), dp(10))
        }

        var firstBtn: View? = null
        val manager = getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager
        val inputs = try {
            manager?.tvInputList?.filter { it.isPassthroughInput } ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        for (info in inputs) {
            val label = (info.loadCustomLabel(this) ?: info.loadLabel(this))?.toString() ?: info.id
            val btn = createHudChip(label) {
                try {
                    val uri = TvContract.buildChannelUriForPassthroughInput(info.id)
                    startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    closeOverlay()
                } catch (_: Exception) {
                    Toast.makeText(this, "Impossibile aprire $label", Toast.LENGTH_SHORT).show()
                }
            }
            (btn.layoutParams as LinearLayout.LayoutParams).setMargins(0, dp(6), 0, dp(6))
            if (firstBtn == null) firstBtn = btn
            list.addView(btn)
        }

        val liveTvBtn = createHudChip("Live TV / Canali") {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("content://android.media.tv/channel")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                closeOverlay()
            } catch (_: Exception) {
                Toast.makeText(this, "Live TV non disponibile", Toast.LENGTH_SHORT).show()
            }
        }
        (liveTvBtn.layoutParams as LinearLayout.LayoutParams).setMargins(0, dp(6), 0, dp(6))
        if (firstBtn == null) firstBtn = liveTvBtn
        list.addView(liveTvBtn)

        val wifiBtn = createHudChip("Impostazioni Rete / Wi-Fi") {
            try {
                startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                closeOverlay()
            } catch (_: Exception) {
                openSystemSettings()
            }
        }
        (wifiBtn.layoutParams as LinearLayout.LayoutParams).setMargins(0, dp(6), 0, dp(6))
        list.addView(wifiBtn)

        panel.addView(list)
        openOverlay(panel, firstBtn)
    }

    private fun showRemoteQrOverlay() {
        val ip = getLocalIpAddress()
        val url = if (ip != null) "http://$ip:$serverPort" else "Collega la TV alla rete locale"
        val panel = createOverlayShell("CONTROLLO REMOTO, LAVAGNA NEON & AI")

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(18), dp(16), dp(18))
        }

        if (ip != null) {
            val qrBmp = generateQrBitmap(url, dp(220))
            val qrView = ImageView(this).apply {
                setImageBitmap(qrBmp)
                setPadding(dp(10), dp(10), dp(10), dp(10))
                setBackgroundColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(dp(225), dp(225))
            }
            content.addView(qrView)
        }

        val info = TextView(this).apply {
            text = "1. Collega il telefono alla stessa rete di casa della TV.\n\n" +
                "2. Inquadra il QR Code o apri nel browser:\n$url\n\n" +
                "3. Disegna col pennello Neon sullo sfondo (le luci natalizie reagiscono al tuo tratto!), invia prompt AI, carica sfondi o cambia tema.\n\n" +
                "(Premi Indietro per chiudere)"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            setPadding(dp(26), 0, dp(12), 0)
            layoutParams = LinearLayout.LayoutParams(dp(440), LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        content.addView(info)

        val closeBtn = createHudChip("Chiudi") { closeOverlay() }
        panel.addView(content)
        panel.addView(closeBtn)
        openOverlay(panel, closeBtn)
    }

    private fun createOverlayShell(titleText: String): LinearLayout {
        val t = prefs.getTheme()
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(22), dp(28), dp(22))
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(Color.argb(244, 14, 7, 28))
                setStroke(dp(2), t.primary)
            }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ).apply {
                setMargins(dp(40), dp(32), dp(40), dp(32))
            }
        }

        val header = TextView(this).apply {
            text = titleText
            setTextColor(t.accent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.MONOSPACE
            setPadding(0, 0, 0, dp(10))
        }
        wrapper.addView(header)
        return wrapper
    }

    private fun openOverlay(view: View, focusTarget: View?) {
        overlayContainer.removeAllViews()
        overlayContainer.setBackgroundColor(Color.argb(180, 0, 0, 0))
        overlayContainer.addView(view)
        overlayContainer.visibility = View.VISIBLE
        currentOverlay = view
        focusTarget?.post { focusTarget.requestFocus() }
    }

    private fun closeOverlay() {
        overlayContainer.removeAllViews()
        overlayContainer.visibility = View.GONE
        currentOverlay = null
        if (favContainer.childCount > 0) {
            favContainer.getChildAt(0)?.requestFocus()
        }
    }

    private fun generateQrBitmap(text: String, size: Int): Bitmap {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
        val pixels = IntArray(size * size)
        for (y in 0 until size) {
            val offset = y * size
            for (x in 0 until size) {
                pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    private fun getLocalIpAddress(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            var fallback: String? = null
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val host = addr.hostAddress ?: continue
                        if (nif.name.startsWith("eth") || nif.name.startsWith("wlan")) {
                            return host
                        }
                        if (fallback == null) fallback = host
                    }
                }
            }
            fallback
        } catch (_: Exception) {
            null
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }
}
