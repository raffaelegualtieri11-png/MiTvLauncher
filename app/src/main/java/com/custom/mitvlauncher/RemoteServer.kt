package com.custom.mitvlauncher

import android.content.Context
import android.graphics.Color
import android.util.Base64
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class RemoteServer(
    private val context: Context,
    private val prefs: LauncherPrefs,
    private val onCanvasChanged: () -> Unit,
    private val onThemeChanged: () -> Unit,
    private val onWallpaperChanged: () -> Unit,
    port: Int = 8080
) : NanoHTTPD(port) {

    override fun serve(session: IHTTPSession): Response {
        val uri = session.uri ?: "/"
        val method = session.method

        if (method == Method.OPTIONS) {
            return withCors(newFixedLengthResponse(Response.Status.OK, "text/plain", ""))
        }

        return try {
            when {
                method == Method.GET && (uri == "/" || uri == "/index.html") -> {
                    val html = context.assets.open("remote.html").bufferedReader().use { it.readText() }
                    withCors(newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", html))
                }

                method == Method.GET && uri == "/api/status" -> {
                    val theme = prefs.getTheme()
                    val obj = JSONObject().apply {
                        put("homeActive", DrawingStore.isHomeActive)
                        put("itemCount", DrawingStore.itemCount())
                        put("primary", theme.primaryHex)
                        put("secondary", theme.secondaryHex)
                        put("accent", theme.accentHex)
                        put("currentWallpaper", prefs.getCurrentWallpaper())
                        put("wallpapers", JSONArray(prefs.getAllWallpapers()))
                    }
                    jsonResponse(Response.Status.OK, obj)
                }

                method == Method.POST && uri == "/api/stroke" -> {
                    if (!DrawingStore.isHomeActive) {
                        return jsonError(Response.Status.CONFLICT, "TV occupata con un'altra app. Torna alla Home per disegnare.")
                    }
                    val body = readJsonBody(session)
                    val id = body.optString("id", System.currentTimeMillis().toString())
                    val colorHex = body.optString("color", "#FFD166")
                    val widthRatio = body.optDouble("widthRatio", 0.009).toFloat()
                    val ptsArr = body.optJSONArray("points") ?: JSONArray()
                    val pts = mutableListOf<Pair<Float, Float>>()
                    for (i in 0 until ptsArr.length()) {
                        val p = ptsArr.optJSONArray(i) ?: continue
                        if (p.length() >= 2) {
                            pts.add(p.optDouble(0).toFloat() to p.optDouble(1).toFloat())
                        }
                    }
                    val colorInt = ThemeColors.safeParseColor(colorHex, Color.YELLOW)
                    DrawingStore.upsertStroke(id, colorInt, widthRatio, pts)
                    onCanvasChanged()
                    jsonResponse(Response.Status.OK, JSONObject().put("ok", true))
                }

                method == Method.POST && uri == "/api/text" -> {
                    if (!DrawingStore.isHomeActive) {
                        return jsonError(Response.Status.CONFLICT, "TV occupata con un'altra app. Torna alla Home per scrivere.")
                    }
                    val body = readJsonBody(session)
                    val text = body.optString("text", "").trim()
                    if (text.isEmpty()) {
                        return jsonError(Response.Status.BAD_REQUEST, "Testo vuoto")
                    }
                    val x = body.optDouble("x", 0.5).toFloat().coerceIn(0.08f, 0.92f)
                    val y = body.optDouble("y", 0.45).toFloat().coerceIn(0.15f, 0.80f)
                    val colorHex = body.optString("color", "#FFFFFF")
                    val sizeRatio = body.optDouble("sizeRatio", 0.065).toFloat().coerceIn(0.03f, 0.14f)
                    val item = DrawTextItem(
                        id = "t_${System.currentTimeMillis()}",
                        text = text.take(120),
                        x = x,
                        y = y,
                        color = ThemeColors.safeParseColor(colorHex, Color.WHITE),
                        sizeRatio = sizeRatio
                    )
                    DrawingStore.addText(item)
                    onCanvasChanged()
                    jsonResponse(Response.Status.OK, JSONObject().put("ok", true))
                }

                method == Method.POST && uri == "/api/undo" -> {
                    DrawingStore.undo()
                    onCanvasChanged()
                    jsonResponse(Response.Status.OK, JSONObject().put("ok", true))
                }

                method == Method.POST && uri == "/api/clear" -> {
                    DrawingStore.clear()
                    onCanvasChanged()
                    jsonResponse(Response.Status.OK, JSONObject().put("ok", true))
                }

                method == Method.POST && uri == "/api/theme" -> {
                    val body = readJsonBody(session)
                    val p = body.optString("primary", "#FF4FA3")
                    val s = body.optString("secondary", "#7B2CBF")
                    val a = body.optString("accent", "#FFD166")
                    prefs.setTheme(ThemeColors(p, s, a))
                    onThemeChanged()
                    jsonResponse(Response.Status.OK, JSONObject().put("ok", true))
                }

                method == Method.POST && uri == "/api/wallpaper/select" -> {
                    val body = readJsonBody(session)
                    val id = body.optString("id", "")
                    if (id.isNotEmpty()) {
                        prefs.setCurrentWallpaper(id)
                        onWallpaperChanged()
                    }
                    jsonResponse(Response.Status.OK, JSONObject().put("ok", true))
                }

                method == Method.POST && uri == "/api/wallpaper/delete" -> {
                    val body = readJsonBody(session)
                    val id = body.optString("id", "")
                    prefs.deleteCustomWallpaper(id)
                    onWallpaperChanged()
                    jsonResponse(Response.Status.OK, JSONObject().put("ok", true))
                }

                method == Method.POST && uri == "/api/wallpaper/upload" -> {
                    val body = readJsonBody(session)
                    val dataUrl = body.optString("data", "")
                    val base64Part = if (dataUrl.contains(",")) dataUrl.substringAfter(",") else dataUrl
                    if (base64Part.isBlank()) {
                        return jsonError(Response.Status.BAD_REQUEST, "Immagine non valida")
                    }
                    val bytes = Base64.decode(base64Part, Base64.DEFAULT)
                    val fileName = "wp_${System.currentTimeMillis()}.jpg"
                    val outFile = File(prefs.wallpapersDir, fileName)
                    outFile.writeBytes(bytes)
                    val wpId = "file:$fileName"
                    prefs.setCurrentWallpaper(wpId)
                    onWallpaperChanged()
                    jsonResponse(Response.Status.OK, JSONObject().put("ok", true).put("id", wpId))
                }

                else -> jsonError(Response.Status.NOT_FOUND, "Endpoint non trovato")
            }
        } catch (e: Exception) {
            jsonError(Response.Status.INTERNAL_ERROR, e.message ?: "Errore interno")
        }
    }

    private fun readJsonBody(session: IHTTPSession): JSONObject {
        val map = HashMap<String, String>()
        session.parseBody(map)
        val raw = map["postData"] ?: "{}"
        return if (raw.isBlank()) JSONObject() else JSONObject(raw)
    }

    private fun jsonResponse(status: Response.Status, obj: JSONObject): Response {
        return withCors(newFixedLengthResponse(status, "application/json; charset=utf-8", obj.toString()))
    }

    private fun jsonError(status: Response.Status, msg: String): Response {
        return jsonResponse(status, JSONObject().put("ok", false).put("error", msg))
    }

    private fun withCors(res: Response): Response {
        res.addHeader("Access-Control-Allow-Origin", "*")
        res.addHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        res.addHeader("Access-Control-Allow-Headers", "Content-Type")
        return res
    }
}
