package com.custom.mitvlauncher

import android.content.Context
import android.graphics.Color
import org.json.JSONArray
import java.io.File

data class ThemeColors(
    val primaryHex: String = "#FF4FA3",   // Rosa
    val secondaryHex: String = "#7B2CBF", // Viola
    val accentHex: String = "#FFD166"     // Giallo
) {
    val primary: Int get() = safeParseColor(primaryHex, 0xFFFF4FA3.toInt())
    val secondary: Int get() = safeParseColor(secondaryHex, 0xFF7B2CBF.toInt())
    val accent: Int get() = safeParseColor(accentHex, 0xFFFFD166.toInt())

    companion object {
        fun safeParseColor(hex: String, fallback: Int): Int {
            return try {
                val cleaned = hex.trim()
                Color.parseColor(if (cleaned.startsWith("#")) cleaned else "#$cleaned")
            } catch (_: Exception) {
                fallback
            }
        }
    }
}

data class ThemePreset(
    val name: String,
    val colors: ThemeColors
)

class LauncherPrefs(private val context: Context) {

    private val prefs = context.getSharedPreferences("mitv_launcher_prefs", Context.MODE_PRIVATE)

    val wallpapersDir: File
        get() = File(context.filesDir, "wallpapers").apply { if (!exists()) mkdirs() }

    companion object {
        val DEFAULT_FAVORITES = listOf(
            "com.google.android.youtube.tv",
            "com.netflix.ninja",
            "com.amazon.amazonvideo.livingroom",
            "com.spotify.tv.android",
            "com.android.vending"
        )

        val BUILTIN_WALLPAPERS = listOf(
            "builtin:cyber_nebula",
            "builtin:neon_wave",
            "builtin:violet_night",
            "builtin:sunset_glow",
            "builtin:midnight_minimal"
        )

        val PRESETS = listOf(
            ThemePreset("Rosa / Viola / Giallo", ThemeColors("#FF4FA3", "#7B2CBF", "#FFD166")),
            ThemePreset("Natale Cyber", ThemeColors("#FF3366", "#5A189A", "#FFD166")),
            ThemePreset("Neo Tokyo", ThemeColors("#FF2E93", "#3A0CA3", "#00F5D4")),
            ThemePreset("Notte Viola", ThemeColors("#E056FD", "#3C096C", "#FFC300")),
            ThemePreset("Aurora Olografica", ThemeColors("#00D4FF", "#480CA8", "#B5FF4D"))
        )
    }

    fun getTheme(): ThemeColors {
        val p = prefs.getString("color_primary", "#FF4FA3") ?: "#FF4FA3"
        val s = prefs.getString("color_secondary", "#7B2CBF") ?: "#7B2CBF"
        val a = prefs.getString("color_accent", "#FFD166") ?: "#FFD166"
        return ThemeColors(p, s, a)
    }

    fun setTheme(colors: ThemeColors) {
        prefs.edit()
            .putString("color_primary", colors.primaryHex)
            .putString("color_secondary", colors.secondaryHex)
            .putString("color_accent", colors.accentHex)
            .apply()
    }

    fun cycleThemePreset(): ThemePreset {
        val current = getTheme()
        val idx = PRESETS.indexOfFirst {
            it.colors.primaryHex.equals(current.primaryHex, true) &&
                it.colors.secondaryHex.equals(current.secondaryHex, true) &&
                it.colors.accentHex.equals(current.accentHex, true)
        }
        val next = PRESETS[(idx + 1) % PRESETS.size]
        setTheme(next.colors)
        return next
    }

    fun isChristmasEnabled(): Boolean = prefs.getBoolean("christmas_enabled", true)

    fun setChristmasEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("christmas_enabled", enabled).apply()
    }

    fun isHudFxEnabled(): Boolean = prefs.getBoolean("hud_fx_enabled", true)

    fun setHudFxEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("hud_fx_enabled", enabled).apply()
    }

    fun getGeminiApiKey(): String = prefs.getString("gemini_api_key", "") ?: ""

    fun setGeminiApiKey(key: String) {
        prefs.edit().putString("gemini_api_key", key.trim()).apply()
    }

    fun getAiTagline(): String =
        prefs.getString("ai_tagline", "SYSTEM ONLINE // MODALITÀ FUTURO ATTIVA") ?: "SYSTEM ONLINE"

    fun setAiTagline(tagline: String) {
        prefs.edit().putString("ai_tagline", tagline.trim().take(90)).apply()
    }

    fun getFavoritePackages(): MutableList<String> {
        val raw = prefs.getString("favorite_packages", null)
        if (raw.isNullOrBlank()) {
            return DEFAULT_FAVORITES.toMutableList()
        }
        return try {
            val arr = JSONArray(raw)
            MutableList(arr.length()) { i -> arr.getString(i) }
        } catch (_: Exception) {
            DEFAULT_FAVORITES.toMutableList()
        }
    }

    fun setFavoritePackages(packages: List<String>) {
        val arr = JSONArray()
        packages.distinct().forEach { arr.put(it) }
        prefs.edit().putString("favorite_packages", arr.toString()).apply()
    }

    fun toggleFavorite(packageName: String): Boolean {
        val list = getFavoritePackages()
        val added = if (list.contains(packageName)) {
            list.remove(packageName)
            false
        } else {
            list.add(packageName)
            true
        }
        setFavoritePackages(list)
        return added
    }

    fun getAllWallpapers(): List<String> {
        val custom = wallpapersDir.listFiles()
            ?.filter { it.isFile && (it.name.endsWith(".jpg", true) || it.name.endsWith(".png", true)) }
            ?.sortedByDescending { it.lastModified() }
            ?.map { "file:${it.name}" }
            ?: emptyList()
        return custom + BUILTIN_WALLPAPERS
    }

    fun getCurrentWallpaper(): String {
        val saved = prefs.getString("current_wallpaper", BUILTIN_WALLPAPERS.first())
            ?: BUILTIN_WALLPAPERS.first()
        val all = getAllWallpapers()
        return if (all.contains(saved)) saved else BUILTIN_WALLPAPERS.first()
    }

    fun setCurrentWallpaper(id: String) {
        prefs.edit().putString("current_wallpaper", id).apply()
    }

    fun cycleWallpaper(): String {
        val all = getAllWallpapers()
        val current = getCurrentWallpaper()
        val idx = all.indexOf(current)
        val next = all[(idx + 1) % all.size]
        setCurrentWallpaper(next)
        return next
    }

    fun deleteCustomWallpaper(id: String): Boolean {
        if (!id.startsWith("file:")) return false
        val name = id.removePrefix("file:")
        val file = File(wallpapersDir, name)
        val deleted = file.exists() && file.delete()
        if (deleted && getCurrentWallpaper() == id) {
            setCurrentWallpaper(BUILTIN_WALLPAPERS.first())
        }
        return deleted
    }
}
