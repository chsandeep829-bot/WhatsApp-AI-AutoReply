package com.sandeep.whatsappautoresponder

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object AiReplyClient {
    data class Provider(val name: String, val keyUrl: String, val modelsUrl: String, val chatUrl: String, val defaultModel: String, val gemini: Boolean = false)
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
            c.requestMethod = method; c.connectTimeout = 12000; c.readTimeout = 20000
            c.setRequestProperty("Authorization", "Bearer $key"); c.setRequestProperty("Content-Type", "application/json")
            if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) } }
            val stream = if (c.responseCode in 200..299) c.inputStream else c.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (c.responseCode !in 200..299) throw IllegalStateException("Provider error ${c.responseCode}: ${response.take(180)}")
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
                c.requestMethod = "POST"; c.connectTimeout = 12000; c.readTimeout = 20000
                c.setRequestProperty("Content-Type", "application/json"); c.doOutput = true
                c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val stream = if (c.responseCode in 200..299) c.inputStream else c.errorStream
                val raw = stream.bufferedReader().use { it.readText() }
                if (c.responseCode !in 200..299) throw IllegalStateException("Gemini request failed: ${c.responseCode}")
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
}