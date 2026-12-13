package com.custom.mitvlauncher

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
    private var server: RemoteServer? = null
    private var serverPort = 8080

    private lateinit var rootFrame: FrameLayout
    private lateinit var wallpaperView: ImageView
    private lateinit var drawingCanvas: DrawingCanvasView
    private lateinit var analogClock: AnalogClockView
    private lateinit var dateText: TextView
    private lateinit var remoteBadgeText: TextView
    private lateinit var clearBtn: TextView
    private lateinit var favContainer: LinearLayout
    private lateinit var topButtonsRow: LinearLayout
    private lateinit var overlayContainer: FrameLayout

    private var currentOverlay: View? = null
    private var cachedApps: List<AppEntry> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = LauncherPrefs(this)
        buildRootUi()
        loadInstalledApps()
        applyWallpaper()
        applyThemeToUi()
        renderFavorites()
        startRemoteServer()
    }

    override fun onResume() {
        super.onResume()
        DrawingStore.isHomeActive = true
        analogClock.startClock()
        updateDateLabel()
        updateRemoteUrlBadge()
        loadInstalledApps()
        renderFavorites()
        updateClearButtonVisibility()
        if (currentOverlay == null && favContainer.childCount > 0) {
            favContainer.getChildAt(0)?.requestFocus()
        }
    }

    override fun onPause() {
        super.onPause()
        DrawingStore.isHomeActive = false
        analogClock.stopClock()
    }

    override fun onDestroy() {
        server?.stop()
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (currentOverlay != null) {
                closeOverlay()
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
                    onCanvasChanged = {
                        runOnUiThread {
                            drawingCanvas.invalidate()
                            updateClearButtonVisibility()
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
                    port = p
                )
                srv.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true)
                server = srv
                serverPort = p
                updateRemoteUrlBadge()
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

        val vignette = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.argb(115, 10, 5, 20),
                    Color.argb(25, 10, 5, 20),
                    Color.argb(165, 10, 5, 20)
                )
            )
        }
        rootFrame.addView(vignette)

        // LAYER 1: Live remote drawing canvas DIRECTLY on the wallpaper
        drawingCanvas = DrawingCanvasView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        rootFrame.addView(drawingCanvas)

        // LAYER 2: Main HUD
        val hud = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setPadding(dp(30), dp(24), dp(30), dp(22))
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val clockBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        analogClock = AnalogClockView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(112), dp(112))
        }
        clockBox.addView(analogClock)

        dateText = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(6), 0, 0)
            setShadowLayer(4f, 0f, 2f, Color.BLACK)
        }
        clockBox.addView(dateText)
        topRow.addView(clockBox)

        topRow.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        })

        val rightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        topButtonsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        clearBtn = createActionChip("Pulisci") {
            DrawingStore.clear()
            drawingCanvas.invalidate()
            updateClearButtonVisibility()
        }
        clearBtn.visibility = View.GONE
        topButtonsRow.addView(clearBtn)

        topButtonsRow.addView(createActionChip("Sfondo") {
            prefs.cycleWallpaper()
            applyWallpaper()
        })

        topButtonsRow.addView(createActionChip("Tema") {
            val preset = prefs.cycleThemePreset()
            applyThemeToUi()
            applyWallpaper()
            renderFavorites()
            Toast.makeText(this, "Tema: ${preset.name}", Toast.LENGTH_SHORT).show()
        })

        topButtonsRow.addView(createActionChip("Disegna (QR)") {
            showRemoteQrOverlay()
        })

        topButtonsRow.addView(createActionChip("Ingressi") {
            showInputsOverlay()
        })

        topButtonsRow.addView(createActionChip("Tutte le App") {
            showAllAppsOverlay()
        })

        topButtonsRow.addView(createActionChip("Impostazioni") {
            openSystemSettings()
        })

        rightCol.addView(topButtonsRow)

        remoteBadgeText = TextView(this).apply {
            setTextColor(Color.argb(215, 255, 255, 255))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(8), dp(8), dp(4), 0)
            setShadowLayer(4f, 0f, 1f, Color.BLACK)
        }
        rightCol.addView(remoteBadgeText)

        topRow.addView(rightCol)
        hud.addView(topRow)

        // Open middle area for live remote drawings directly on the wallpaper
        hud.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        })

        val favHeader = TextView(this).apply {
            text = "App Preferite"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(4), 0, 0, dp(8))
            setShadowLayer(5f, 0f, 2f, Color.BLACK)
        }
        hud.addView(favHeader)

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
            setPadding(dp(4), dp(8), dp(4), dp(8))
            clipChildren = false
            clipToPadding = false
        }
        favScroll.addView(favContainer)
        hud.addView(favScroll)

        rootFrame.addView(hud)

        // LAYER 3: Full-screen modal container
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

    private fun createActionChip(label: String, onClick: () -> Unit): TextView {
        val btn = TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            isFocusable = true
            isFocusableInTouchMode = false
            setPadding(dp(12), dp(8), dp(12), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(dp(4), 0, dp(4), 0)
            }
            setOnClickListener { onClick() }
        }
        applyChipBackground(btn, false)
        btn.setOnFocusChangeListener { v, hasFocus ->
            applyChipBackground(v as TextView, hasFocus)
            v.animate()
                .scaleX(if (hasFocus) 1.08f else 1f)
                .scaleY(if (hasFocus) 1.08f else 1f)
                .setDuration(110)
                .start()
        }
        return btn
    }

    private fun applyChipBackground(view: TextView, focused: Boolean) {
        val t = prefs.getTheme()
        val gd = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            if (focused) {
                setColor(t.primary)
                setStroke(dp(2), t.accent)
            } else {
                setColor(Color.argb(175, 24, 14, 42))
                setStroke(dp(1), Color.argb(120, Color.red(t.secondary), Color.green(t.secondary), Color.blue(t.secondary)))
            }
        }
        view.background = gd
    }

    private fun applyThemeToUi() {
        val t = prefs.getTheme()
        analogClock.updateTheme(t)
        for (i in 0 until topButtonsRow.childCount) {
            val child = topButtonsRow.getChildAt(i)
            if (child is TextView) {
                applyChipBackground(child, child.hasFocus())
            }
        }
    }

    private fun applyWallpaper() {
        val wpId = prefs.getCurrentWallpaper()
        val t = prefs.getTheme()
        if (wpId.startsWith("file:")) {
            val file = File(prefs.wallpapersDir, wpId.removePrefix("file:"))
            if (file.exists()) {
                val bmp = BitmapFactory.decodeFile(file.absolutePath)
                if (bmp != null) {
                    wallpaperView.background = null
                    wallpaperView.setImageBitmap(bmp)
                    return
                }
            }
        }
        wallpaperView.setImageDrawable(null)
        val gradient = when (wpId) {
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
                intArrayOf(Color.parseColor("#161925"), Color.parseColor("#0B0C10"))
            )
            else -> GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.parseColor("#1A082E"),
                    t.secondary,
                    blendDark(t.primary, 0.55f)
                )
            )
        }
        wallpaperView.background = gradient
    }

    private fun blendDark(color: Int, factor: Float): Int {
        val r = (Color.red(color) * factor).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * factor).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * factor).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun updateDateLabel() {
        val fmt = SimpleDateFormat("EEE d MMM", Locale.ITALIAN)
        dateText.text = fmt.format(Date()).replaceFirstChar { it.uppercase() }
    }

    private fun updateClearButtonVisibility() {
        clearBtn.visibility = if (DrawingStore.hasContent()) View.VISIBLE else View.GONE
    }

    private fun updateRemoteUrlBadge() {
        val ip = getLocalIpAddress()
        remoteBadgeText.text = if (ip != null) {
            "Lavagna: http://$ip:$serverPort"
        } else {
            "Rete locale non rilevata"
        }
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
                text = "Apri 'Tutte le App' e tieni premuto OK su un'app per aggiungerla ai Preferiti."
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            }
            favContainer.addView(hint)
            return
        }

        favs.forEach { entry ->
            favContainer.addView(createAppCard(entry, isFavoriteRow = true))
        }
    }

    private fun createAppCard(entry: AppEntry, isFavoriteRow: Boolean): View {
        val cardW = if (isFavoriteRow) dp(164) else dp(142)
        val cardH = if (isFavoriteRow) dp(104) else dp(96)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isFocusable = true
            isFocusableInTouchMode = false
            setPadding(dp(8), dp(8), dp(8), dp(6))
            layoutParams = LinearLayout.LayoutParams(cardW, cardH).apply {
                setMargins(dp(6), dp(6), dp(6), dp(6))
            }
        }

        if (entry.banner != null) {
            val bannerImg = ImageView(this).apply {
                setImageDrawable(entry.banner)
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                )
            }
            card.addView(bannerImg)
        } else {
            val iconImg = ImageView(this).apply {
                setImageDrawable(entry.icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
            }
            card.addView(iconImg)
        }

        val title = TextView(this).apply {
            text = entry.label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(4), dp(4), 0)
        }
        card.addView(title)

        applyCardStyle(card, false)
        card.setOnFocusChangeListener { v, hasFocus ->
            applyCardStyle(v, hasFocus)
            v.animate()
                .scaleX(if (hasFocus) 1.08f else 1f)
                .scaleY(if (hasFocus) 1.08f else 1f)
                .setDuration(120)
                .start()
        }

        card.setOnClickListener {
            launchApp(entry.packageName)
        }

        card.setOnLongClickListener {
            val added = prefs.toggleFavorite(entry.packageName)
            val msg = if (added) "${entry.label} aggiunta alla Home" else "${entry.label} rimossa dalla Home"
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            renderFavorites()
            true
        }

        return card
    }

    private fun applyCardStyle(view: View, focused: Boolean) {
        val t = prefs.getTheme()
        view.background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            if (focused) {
                setColor(Color.argb(235, 36, 18, 60))
                setStroke(dp(3), t.accent)
            } else {
                setColor(Color.argb(170, 22, 14, 38))
                setStroke(dp(1), Color.argb(110, Color.red(t.primary), Color.green(t.primary), Color.blue(t.primary)))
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

    private fun showAllAppsOverlay() {
        loadInstalledApps()
        val panel = createOverlayShell("Tutte le App  (tieni premuto OK per aggiungere/rimuovere dalla Home)")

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
        val panel = createOverlayShell("Ingressi TV & HDMI")
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(12), dp(8), dp(12))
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
            val btn = createActionChip(label) {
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

        val liveTvBtn = createActionChip("Live TV / Canali") {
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

        val wifiBtn = createActionChip("Impostazioni Wi-Fi / Rete") {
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
        val url = if (ip != null) "http://$ip:$serverPort" else "Collega la TV al Wi-Fi"
        val panel = createOverlayShell("Disegna sullo sfondo dal telefono")

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(20), dp(16), dp(20))
        }

        if (ip != null) {
            val qrBmp = generateQrBitmap(url, dp(220))
            val qrView = ImageView(this).apply {
                setImageBitmap(qrBmp)
                setPadding(dp(10), dp(10), dp(10), dp(10))
                setBackgroundColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(dp(230), dp(230))
            }
            content.addView(qrView)
        }

        val info = TextView(this).apply {
            text = "1. Collega il telefono allo stesso Wi-Fi della TV.\n\n" +
                "2. Inquadra il QR Code o apri nel browser:\n$url\n\n" +
                "3. Disegna o scrivi direttamente sullo sfondo della Home, carica sfondi preferiti o cambia i colori del tema.\n\n" +
                "(Premi Indietro per chiudere)"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(dp(28), 0, dp(12), 0)
            layoutParams = LinearLayout.LayoutParams(dp(430), LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        content.addView(info)

        val closeBtn = createActionChip("Chiudi") { closeOverlay() }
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
                cornerRadius = dp(20).toFloat()
                setColor(Color.argb(242, 18, 10, 32))
                setStroke(dp(2), t.primary)
            }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ).apply {
                setMargins(dp(40), dp(30), dp(40), dp(30))
            }
        }

        val header = TextView(this).apply {
            text = titleText
            setTextColor(t.accent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(10))
        }
        wrapper.addView(header)
        return wrapper
    }

    private fun openOverlay(view: View, focusTarget: View?) {
        overlayContainer.removeAllViews()
        overlayContainer.setBackgroundColor(Color.argb(175, 0, 0, 0))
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
                        if (nif.name.startsWith("wlan") || nif.name.startsWith("eth")) {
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
