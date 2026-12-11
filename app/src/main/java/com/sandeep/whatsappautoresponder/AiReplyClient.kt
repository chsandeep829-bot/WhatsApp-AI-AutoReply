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

    val providers = listOf(
        Provider("Gemini", "https://aistudio.google.com/app/apikey", "https://generativelanguage.googleapis.com/v1beta/models", "https://generativelanguage.googleapis.com/v1beta/models", "gemini-2.5-flash", true),
        Provider("Groq", "https://console.groq.com/keys", "https://api.groq.com/openai/v1/models", "https://api.groq.com/openai/v1/chat/completions", "llama-3.3-70b-versatile"),
        Provider("OpenAI", "https://platform.openai.com/api-keys", "https://api.openai.com/v1/models", "https://api.openai.com/v1/chat/completions", "gpt-4o-mini"),
        Provider("OpenRouter", "https://openrouter.ai/settings/keys", "https://openrouter.ai/api/v1/models", "https://openrouter.ai/api/v1/chat/completions", "openai/gpt-4o-mini")
    )
    fun provider(name: String) = providers.firstOrNull { it.name == name } ?: providers.first()

    private fun request(url: String, method: String, key: String, body: String? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 8000
            c.readTimeout = 15000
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
        val prompt = "Draft a short WhatsApp reply. Display name: ${sender.take(80)}. Incoming message: ${incoming.take(1200)}. User instructions: ${instruction.take(400)}. Return only the reply. Do not invent facts, make commitments, or claim to be the account owner."
        if (p.gemini) {
            val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            val url = "${p.chatUrl}/${model}:generateContent?key=${URLEncoder.encode(key, "UTF-8")}"
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.requestMethod = "POST"; c.connectTimeout = 8000; c.readTimeout = 15000
                c.setRequestProperty("Content-Type", "application/json"); c.doOutput = true
                c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = c.responseCode
                val stream = if (code in 200..299) c.inputStream else c.errorStream
                val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) throw IllegalStateException("Gemini request failed: $code")
                return JSONObject(raw).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")
                    ?.optJSONArray("parts")?.optJSONObject(0)?.optString("text").orEmpty().trim().take(700)
            } finally { c.disconnect() }
        }
        val body = JSONObject().put("model", model)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", "Return only a concise, safe WhatsApp reply."))
                .put(JSONObject().put("role", "user").put("content", prompt)))
            .put("temperature", 0.5).put("max_tokens", 180)
        return JSONObject(request(p.chatUrl, "POST", key, body.toString()))
            .optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty().trim().take(700)
    }

    // Races up to 11 user-selected provider models. The first valid reply wins; every other result is ignored.
    suspend fun generateFastest(
        name: String, key: String, models: List<String>, fallbackModel: String,
        instruction: String, sender: String, incoming: String
    ): RaceResult = coroutineScope {
        val candidates = (models.ifEmpty { listOf(fallbackModel) }).distinct().take(11)
        val started = System.nanoTime()
        val attempts = candidates.map { candidate ->
            async(Dispatchers.IO) {
                runCatching { generate(name, key, candidate, instruction, sender, incoming) }
                    .map { it.trim() }
                    .map { text -> if (text.isBlank()) throw IllegalStateException("Empty response") else text }
                    .map { text -> RaceResult(text, candidate, (System.nanoTime() - started) / 1_000_000L) }
            }
        }
        var lastError: Throwable? = null
        for (attempt in attempts) {
            // Await in launch order would delay a fast later model; use completion-order below instead.
        }
        val completed = kotlinx.coroutines.channels.Channel<Result<RaceResult>>(candidates.size)
        val jobs = candidates.map { candidate ->
            async {
                val result = withContext(Dispatchers.IO) {
                    runCatching { generate(name, key, candidate, instruction, sender, incoming) }
                        .map { it.trim() }
                        .map { text -> if (text.isBlank()) throw IllegalStateException("Empty response") else text }
                        .map { text -> RaceResult(text, candidate, (System.nanoTime() - started) / 1_000_000L) }
                }
                completed.send(result)
            }
        }
        var winner: RaceResult? = null
        repeat(candidates.size) {
            val result = completed.receive()
            result.onSuccess { if (winner == null) winner = it }.onFailure { lastError = it }
            if (winner != null) return@repeat
        }
        jobs.forEach { it.cancel() }
        completed.close()
        winner ?: throw IllegalStateException("No model returned a reply", lastError)
    }
}
