package com.custom.mitvlauncher

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

data class AiThemeResult(
    val colors: ThemeColors,
    val tagline: String,
    val usedCloudAi: Boolean
)

data class AiTextResult(
    val title: String,
    val text: String,
    val usedCloudAi: Boolean
)

class GeminiAiClient(private val prefs: LauncherPrefs) {

    private val executor = Executors.newSingleThreadExecutor()

    private val models = listOf("gemini-2.5-flash", "gemini-2.0-flash")

    fun askAsync(title: String, prompt: String, callback: (AiTextResult) -> Unit) {
        executor.execute {
            val apiKey = prefs.getGeminiApiKey()
            if (apiKey.isBlank()) {
                callback(offlineResponse(title, prompt))
                return@execute
            }
            val systemPrompt = "Sei l'assistente AI olografico integrato in una Smart TV futuristica. " +
                "Rispondi in italiano, in modo brillante, conciso e facile da leggere dal divano (massimo 4-5 righe brevi, niente markdown complesso). " +
                "Richiesta: $prompt"
            val cloudText = callGemini(apiKey, systemPrompt)
            if (cloudText != null) {
                callback(AiTextResult(title, cloudText.trim(), true))
            } else {
                val fb = offlineResponse(title, prompt)
                callback(fb.copy(text = fb.text + "\n\n(Nota: chiave Gemini non valida o rete occupata, risposta locale.)"))
            }
        }
    }

    fun generateThemeAsync(moodPrompt: String, callback: (AiThemeResult) -> Unit) {
        executor.execute {
            val apiKey = prefs.getGeminiApiKey()
            if (apiKey.isNotBlank()) {
                val prompt = "Genera una palette futuristica per una Smart TV ispirata a: \"$moodPrompt\". " +
                    "Rispondi SOLO con un oggetto JSON valido con queste chiavi esatte: " +
                    "{\"primary\":\"#RRGGBB\",\"secondary\":\"#RRGGBB\",\"accent\":\"#RRGGBB\",\"tagline\":\"FRASE BREVE IN ITALIANO MAX 55 CARATTERI\"}. " +
                    "Usa colori vividi e leggibili su sfondo scuro."
                val raw = callGemini(apiKey, prompt)
                if (raw != null) {
                    val parsed = parseThemeJson(raw)
                    if (parsed != null) {
                        callback(parsed)
                        return@execute
                    }
                }
            }
            // Smart offline mood matcher
            val lower = moodPrompt.lowercase()
            val result = when {
                lower.contains("natal") || lower.contains("neve") || lower.contains("inverno") ->
                    AiThemeResult(ThemeColors("#FF2A6D", "#3B0D6E", "#FFD166"), "ATMOSFERA NATALIZIA // LUCI CYBER ATTIVE", false)
                lower.contains("cyber") || lower.contains("tokyo") || lower.contains("futur") ->
                    AiThemeResult(ThemeColors("#FF2E93", "#3A0CA3", "#00F5D4"), "NEO-TOKYO HUD // CONNESSIONE NEURALE ATTIVA", false)
                lower.contains("relax") || lower.contains("notte") || lower.contains("spazio") ->
                    AiThemeResult(ThemeColors("#9D4EDD", "#10002B", "#4CC9F0"), "ORBITA NOTTURNA // MODALITÀ RELAX", false)
                lower.contains("mare") || lower.contains("aurora") || lower.contains("verde") ->
                    AiThemeResult(ThemeColors("#00D4FF", "#1D3557", "#B5FF4D"), "AURORA BOREALE // SPETTRO ATTIVO", false)
                else ->
                    AiThemeResult(ThemeColors("#FF4FA3", "#7B2CBF", "#FFD166"), "VIBRAZIONE CUSTOM // ${moodPrompt.uppercase().take(36)}", false)
            }
            callback(result)
        }
    }

    private fun parseThemeJson(raw: String): AiThemeResult? {
        return try {
            val start = raw.indexOf('{')
            val end = raw.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            val json = JSONObject(raw.substring(start, end + 1))
            val p = json.optString("primary", "#FF4FA3")
            val s = json.optString("secondary", "#7B2CBF")
            val a = json.optString("accent", "#FFD166")
            val tag = json.optString("tagline", "TEMA AI FUTURISTICO ATTIVO")
            AiThemeResult(ThemeColors(p, s, a), tag, true)
        } catch (_: Exception) {
            null
        }
    }

    private fun callGemini(apiKey: String, prompt: String): String? {
        for (model in models) {
            var conn: HttpURLConnection? = null
            try {
                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 9000
                    readTimeout = 14000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                }

                val payload = JSONObject().apply {
                    put("contents", JSONArray().put(
                        JSONObject().put("parts", JSONArray().put(
                            JSONObject().put("text", prompt)
                        ))
                    ))
                    put("generationConfig", JSONObject().apply {
                        put("temperature", 0.85)
                        put("maxOutputTokens", 360)
                    })
                }

                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(payload.toString())
                    writer.flush()
                }

                if (conn.responseCode in 200..299) {
                    val responseText = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
                    val obj = JSONObject(responseText)
                    val candidates = obj.optJSONArray("candidates") ?: continue
                    if (candidates.length() == 0) continue
                    val parts = candidates.getJSONObject(0)
                        .optJSONObject("content")
                        ?.optJSONArray("parts") ?: continue
                    if (parts.length() == 0) continue
                    val text = parts.getJSONObject(0).optString("text", "")
                    if (text.isNotBlank()) return text
                }
            } catch (_: Exception) {
                // try next model
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }

    private fun offlineResponse(title: String, prompt: String): AiTextResult {
        val lower = prompt.lowercase()
        val msg = when {
            lower.contains("film") || lower.contains("serata") || lower.contains("guard") ->
                "1. Blade Runner 2049 — Sci-fi visivamente ipnotico.\n" +
                "2. Klaus (Netflix) — Capolavoro d'animazione natalizio.\n" +
                "3. The Holdovers / Interstellar — Perfetto per una serata intensa.\n\n" +
                "Inserisci la chiave Gemini dal telefono per consigli personalizzati live!"
            lower.contains("music") || lower.contains("spotify") ->
                "Vibe consigliata su Spotify:\n" +
                "• Synthwave & Retrowave Nights per l'atmosfera futuristica.\n" +
                "• Lo-Fi Christmas Chill per sottofondo natalizio rilassante.\n\n" +
                "Collega una chiave Gemini dal telefono per playlist su misura!"
            lower.contains("curios") || lower.contains("spazio") ->
                "Lo sapevi? La luce che vediamo dalla galassia di Andromeda è partita circa 2,5 milioni di anni fa: guardare il cielo di notte significa osservare una vera macchina del tempo.\n\n" +
                "Collega una chiave Gemini dal telefono per curiosità AI infinite!"
            lower.contains("natal") ->
                "Buone Feste dal futuro! Usa la lavagna sul telefono per disegnare sullo sfondo e far oscillare le decorazioni natalizie in tempo reale."
            else ->
                "Modalità AI Locale attiva. Per sbloccare risposte AI illimitate su qualsiasi domanda, incolla la tua chiave gratuita Google Gemini nella pagina web del telefono."
        }
        return AiTextResult(title, msg, false)
    }

    fun shutdown() {
        executor.shutdownNow()
    }
}
