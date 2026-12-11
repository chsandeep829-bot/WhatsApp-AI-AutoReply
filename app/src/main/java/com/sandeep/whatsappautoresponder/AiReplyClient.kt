package com.sandeep.whatsappautoresponder

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object AiReplyClient {
    data class Provider(val name: String, val keyUrl: String, val modelsUrl: String, val chatUrl: String, val defaultModel: String, val gemini: Boolean = false)
    data class RaceResult(val text: String, val model: String, val elapsedMs: Long)

    // One fixed production model per supported provider; no model racing or model pool.
    val providers = listOf(
        Provider("Gemini", "https://aistudio.google.com/app/apikey", "https://generativelanguage.googleapis.com/v1beta/models", "https://generativelanguage.googleapis.com/v1beta/models", "gemini-3.5-flash", true),
        Provider("Groq", "https://console.groq.com/keys", "https://api.groq.com/openai/v1/models", "https://api.groq.com/openai/v1/chat/completions", "openai/gpt-oss-120b"),
        Provider("Sandeep AI Gateway", "https://sandeep-ai-gateway.fancy-sunset-3893.workers.dev/", "https://sandeep-ai-gateway.fancy-sunset-3893.workers.dev/v1/models", "https://sandeep-ai-gateway.fancy-sunset-3893.workers.dev/v1/chat/completions", "auto")
    )
    fun provider(name: String) = providers.firstOrNull { it.name == name } ?: providers.first()

    private fun request(url: String, method: String, key: String, body: String? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 12000
            c.readTimeout = 45000
            c.setRequestProperty("Authorization", "Bearer $key")
            c.setRequestProperty("Content-Type", "application/json")
            if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) } }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IllegalStateException("Provider error $code: ${response.take(180)}")
            return response
        } finally { c.disconnect() }
    }

    fun fetchModels(name: String, key: String): List<String> {
        val p = provider(name)
        if (name == "Sandeep AI Gateway") return listOf("auto")
        val raw = if (p.gemini) {
            val c = URL("${p.modelsUrl}?key=${URLEncoder.encode(key, "UTF-8")}").openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 12000; c.readTimeout = 20000
                if (c.responseCode !in 200..299) throw IllegalStateException("Gemini model list failed: ${c.responseCode}")
                c.inputStream.bufferedReader().use { it.readText() }
            } finally { c.disconnect() }
        } else request(p.modelsUrl, "GET", key)
        val root = JSONObject(raw)
        val array = root.optJSONArray(if (p.gemini) "models" else "data") ?: JSONArray()
        val names = mutableListOf<String>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val id = if (p.gemini) item.optString("name").removePrefix("models/") else item.optString("id")
            if (id.isNotBlank() && (!p.gemini || item.optString("supportedGenerationMethods").contains("generateContent"))) names += id
        }
        return names.distinct().sorted()
    }

    fun generate(name: String, key: String, model: String, instruction: String, sender: String, incoming: String): String {
        val p = provider(name)
        val prompt = "Write a specific WhatsApp reply to the actual incoming message, not a generic template. Understand the message intent and answer its question or respond naturally. Detect the language of THIS incoming message and reply in that same language; support Telugu, Hindi, English and mixed-language messages. If the sender changes language, switch with them. In mixed-language messages, naturally mirror the dominant language and script. If the configured language is Auto Detect, follow the incoming message; otherwise use the user-selected language. Never add a generic greeting, thank-you line, website, or introduction unless relevant. If a saved contact name is provided, use it naturally without repetition. Keep simple replies concise and answer all parts of longer messages. Never invent prices, services, policies, order/payment confirmations or facts. If information is missing or uncertain, ask a short clarification. Do not claim to be the account owner. Available sender details: ${sender.take(300)}. Incoming message: ${incoming.take(8000)}. User profile, business knowledge and style settings: ${instruction.take(6000)}. These fixed accuracy and language rules override conflicting user style instructions. Return only the reply."
        if (p.gemini) {
            val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
                .put("generationConfig", JSONObject().put("maxOutputTokens", 512))
            val url = "${p.chatUrl}/${model}:generateContent?key=${URLEncoder.encode(key, "UTF-8")}"
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.requestMethod = "POST"; c.connectTimeout = 12000; c.readTimeout = 45000
                c.setRequestProperty("Content-Type", "application/json"); c.doOutput = true
                c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = c.responseCode
                val stream = if (code in 200..299) c.inputStream else c.errorStream
                val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) throw IllegalStateException("Gemini request failed: $code: ${raw.take(180)}")
                return JSONObject(raw).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")
                    ?.optJSONArray("parts")?.optJSONObject(0)?.optString("text").orEmpty().trim().take(2000)
            } finally { c.disconnect() }
        }
        val body = JSONObject().put("model", model)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", "Return only a concise, safe WhatsApp reply."))
                .put(JSONObject().put("role", "user").put("content", prompt)))
            .put("temperature", 0.5)
        if (name == "Sandeep AI Gateway") body.put("max_tokens", 512)
        else body.put("max_completion_tokens", 512)
        return JSONObject(request(p.chatUrl, "POST", key, body.toString()))
            .optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty().trim().take(2000)
    }

    data class KeyResult(val text: String, val model: String, val keyNumber: Int, val elapsedMs: Long)

    private fun shouldRotate(error: Throwable): Boolean {
        val msg = error.message.orEmpty().lowercase()
        return msg.contains("empty reply") || msg.contains("provider error 401") || msg.contains("provider error 403") ||
            msg.contains("provider error 408") || msg.contains("provider error 429") ||
            msg.contains("provider error 500") || msg.contains("provider error 502") ||
            msg.contains("provider error 503") || msg.contains("provider error 504") ||
            msg.contains("gemini request failed: 401") || msg.contains("gemini request failed: 403") ||
            msg.contains("gemini request failed: 408") || msg.contains("gemini request failed: 429") ||
            msg.contains("gemini request failed: 500") || msg.contains("gemini request failed: 502") ||
            msg.contains("gemini request failed: 503") || msg.contains("gemini request failed: 504") ||
            msg.contains("quota") || msg.contains("resource_exhausted") ||
            error is java.io.IOException
    }

    private fun isDailyQuotaFailure(error: Throwable): Boolean {
        val msg = error.message.orEmpty().lowercase()
        return msg.contains("quota") || msg.contains("resource_exhausted") ||
            msg.contains("insufficient_quota") || msg.contains("401") || msg.contains("403")
    }

    // Strict sequential failover: one request at a time, one successful reply returned.
    suspend fun generateWithKeyFallback(
        context: android.content.Context,
        name: String, keys: List<String>, model: String,
        instruction: String, sender: String, incoming: String
    ): KeyResult = withContext(Dispatchers.IO) {
        val cleanKeys = keys.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanKeys.isEmpty()) throw IllegalStateException("Add at least one API key in AI settings")
        val effectiveModel = provider(name).defaultModel
        val startIndex = AppPrefs.keyCursor(context, name).let { ((it % cleanKeys.size) + cleanKeys.size) % cleanKeys.size }
        val order = cleanKeys.indices.map { (startIndex + it) % cleanKeys.size }
            .filter { !AppPrefs.isKeyCoolingDown(context, name, cleanKeys[it]) }
        if (order.isEmpty()) throw IllegalStateException("All saved API keys are temporarily paused after quota or authentication errors. Try again tomorrow or replace the keys.")
        val started = System.nanoTime()
        var lastError: Throwable? = null
        for (index in order) {
            try {
                val answer = generate(name, cleanKeys[index], effectiveModel, instruction, sender, incoming).trim()
                if (answer.isBlank()) throw IllegalStateException("The AI provider returned an empty reply")
                AppPrefs.setKeyCursor(context, name, index)
                return@withContext KeyResult(answer.take(700), effectiveModel, index + 1, (System.nanoTime() - started) / 1_000_000L)
            } catch (error: Exception) {
                lastError = error
                if (!shouldRotate(error)) throw error
                if (isDailyQuotaFailure(error)) AppPrefs.blockKeyForDay(context, name, cleanKeys[index])
                // Do not run concurrent requests: only advance after this key has failed.
            }
        }
        throw IllegalStateException("No saved API key is currently able to generate a reply.", lastError)
    }
}
