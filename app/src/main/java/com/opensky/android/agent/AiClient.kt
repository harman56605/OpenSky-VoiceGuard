package com.opensky.android.agent

import com.opensky.android.security.AiProvider
import com.opensky.android.security.SecurePrefs
import com.opensky.android.service.UiNodeSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AiActionDecision(
    val action: String, // tap, type, scroll_down, scroll_up, back, home, done, ask_user
    val x: Int = 0,
    val y: Int = 0,
    val text: String = "",
    val reason: String = ""
)

object AiClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun decideNextAction(
        goal: String,
        currentPackage: String,
        nodes: List<UiNodeSummary>,
        history: List<String>,
        prefs: SecurePrefs
    ): Result<AiActionDecision> = withContext(Dispatchers.IO) {
        val apiKey = prefs.apiKey
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("API key not configured. Open Settings to add your key."))
        }

        val model = prefs.modelName.ifBlank { prefs.aiProvider.defaultModel }
        val systemPrompt = """
            You are Opensky, a calm, secure Android phone assistant.
            Respond ONLY with a single valid JSON object (no markdown, no extra text):
            {"action":"tap|type|open_app|scroll_down|scroll_up|back|home|done|ask_user","x":0,"y":0,"text":"","reason":""}
            Rules:
            - Use "open_app" with app name in "text" if the user wants to open an app first.
            - Use "tap" with x,y center coordinates from the Visible UI list.
            - Use "type" with text to enter into the focused input field.
            - Use "ask_user" if a choice is ambiguous, sensitive, or needs confirmation.
            - Use "done" when the goal is achieved, with a concise summary in "reason".
            - Never attempt to bypass security or access payment/password fields.
        """.trimIndent()

        val uiSummary = if (nodes.isEmpty()) {
            "(No UI nodes available or screen is protected)"
        } else {
            nodes.joinToString("\n") { n ->
                "[${n.index}] ${n.className} \"${n.label}\" @(${n.centerX},${n.centerY}) click=${n.clickable} edit=${n.editable}"
            }
        }

        val historyText = if (history.isEmpty()) "None" else history.joinToString(" -> ")
        val userPrompt = "Goal: $goal\nPrevious steps: $historyText\nCurrent App: $currentPackage\nVisible UI:\n$uiSummary"

        try {
            val rawText = when (prefs.aiProvider) {
                AiProvider.GEMINI -> callGemini(apiKey, model, systemPrompt, userPrompt)
                AiProvider.OPENAI -> callOpenAiCompatible(
                    "https://api.openai.com/v1/chat/completions",
                    apiKey,
                    model,
                    systemPrompt,
                    userPrompt
                )
                AiProvider.OPENROUTER -> callOpenAiCompatible(
                    "https://openrouter.ai/api/v1/chat/completions",
                    apiKey,
                    model,
                    systemPrompt,
                    userPrompt
                )
            }
            Result.success(parseDecision(rawText))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun callGemini(
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String
    ): String {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        val bodyJson = JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
            })
            put("contents", JSONArray().put(JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))
            }))
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.2)
                put("responseMimeType", "application/json")
            })
        }

        val req = Request.Builder()
            .url(url)
            .post(bodyJson.toString().toRequestBody(jsonMedia))
            .build()

        client.newCall(req).execute().use { resp ->
            val respStr = resp.body?.string() ?: ""
            if (!resp.isSuccessful) error("Gemini HTTP ${resp.code}: ${respStr.take(200)}")
            val root = JSONObject(respStr)
            return root.getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
        }
    }

    private fun callOpenAiCompatible(
        endpoint: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String
    ): String {
        val bodyJson = JSONObject().apply {
            put("model", model)
            put("temperature", 0.2)
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", systemPrompt))
                put(JSONObject().put("role", "user").put("content", userPrompt))
            })
        }

        val req = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer $apiKey")
            .header("HTTP-Referer", "https://github.com/harman56605")
            .header("X-Title", "OpenSky VoiceGuard")
            .post(bodyJson.toString().toRequestBody(jsonMedia))
            .build()

        client.newCall(req).execute().use { resp ->
            val respStr = resp.body?.string() ?: ""
            if (!resp.isSuccessful) error("API HTTP ${resp.code}: ${respStr.take(200)}")
            val root = JSONObject(respStr)
            return root.getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")
        }
    }

    private fun parseDecision(raw: String): AiActionDecision {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val json = JSONObject(cleaned)
        return AiActionDecision(
            action = json.optString("action", "done"),
            x = json.optInt("x", 0),
            y = json.optInt("y", 0),
            text = json.optString("text", ""),
            reason = json.optString("reason", "")
        )
    }
}
