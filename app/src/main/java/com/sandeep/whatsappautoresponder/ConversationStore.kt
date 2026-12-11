package com.sandeep.whatsappautoresponder

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class ConversationSummary(
    val contactId: String,
    val contactName: String,
    val lastMessage: String,
    val lastTimestamp: Long,
    val messageCount: Int
)

data class ConversationMessage(
    val id: String,
    val incoming: String,
    val reply: String,
    val timestamp: Long,
    val status: String
)

/**
 * Opt-in, on-device conversation history. The encrypted database is not uploaded.
 * Admin authentication messages are excluded by AutoReplyService.
 */
object ConversationStore {
    private const val PREFS = "conversation_history"
    private const val DATA_KEY = "encrypted_records"
    private const val KEY_ALIAS = "conversation_history_aes_key"
    private const val MAX_RECORDS = 1000
    private const val RETENTION_MS = 30L * 24L * 60L * 60L * 1000L

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean("enabled", false)

    @Synchronized
    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("enabled", enabled).apply()
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun readRecords(context: Context): JSONArray {
        return try {
            val stored = prefs(context).getString(DATA_KEY, null) ?: return JSONArray()
            val parts = stored.split(":", limit = 2)
            if (parts.size != 2) return JSONArray()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                secretKey(),
                GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP))
            )
            JSONArray(String(Base64.decode(parts[1], Base64.NO_WRAP).let { cipher.doFinal(it) }, Charsets.UTF_8))
        } catch (_: Exception) {
            JSONArray()
        }
    }

    private fun writeRecords(context: Context, records: JSONArray) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(records.toString().toByteArray(Charsets.UTF_8))
        val value = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(encrypted, Base64.NO_WRAP)
        prefs(context).edit().putString(DATA_KEY, value).commit()
    }

    private fun prune(records: JSONArray, now: Long): JSONArray {
        val kept = JSONArray()
        val start = (records.length() - MAX_RECORDS).coerceAtLeast(0)
        for (i in start until records.length()) {
            val item = records.optJSONObject(i) ?: continue
            val time = item.optLong("timestamp", 0L)
            if (time > 0L && now - time <= RETENTION_MS) kept.put(item)
        }
        return kept
    }

    @Synchronized
    fun recordIncoming(
        context: Context,
        contactId: String,
        contactName: String,
        incoming: String,
        timestamp: Long
    ): String? {
        if (!isEnabled(context) || incoming.isBlank()) return null
        val now = System.currentTimeMillis()
        val records = prune(readRecords(context), now)
        val id = UUID.randomUUID().toString()
        records.put(
            JSONObject()
                .put("id", id)
                .put("contactId", contactId.take(300))
                .put("contactName", contactName.take(100))
                .put("incoming", incoming.take(8000))
                .put("reply", "")
                .put("timestamp", timestamp.takeIf { it > 0L } ?: now)
                .put("status", "Received")
        )
        writeRecords(context, records)
        return id
    }

    @Synchronized
    fun completeReply(context: Context, recordId: String?, reply: String, sent: Boolean) {
        if (recordId.isNullOrBlank()) return
        val records = prune(readRecords(context), System.currentTimeMillis())
        for (i in 0 until records.length()) {
            val item = records.optJSONObject(i) ?: continue
            if (item.optString("id") == recordId) {
                item.put("reply", reply.take(8000))
                item.put("status", if (sent) "Replied" else "Reply not sent")
                break
            }
        }
        writeRecords(context, records)
    }

    @Synchronized
    fun contacts(context: Context): List<ConversationSummary> {
        val records = prune(readRecords(context), System.currentTimeMillis())
        val grouped = linkedMapOf<String, MutableList<JSONObject>>()
        for (i in 0 until records.length()) {
            val item = records.optJSONObject(i) ?: continue
            val id = item.optString("contactId")
            if (id.isNotBlank()) grouped.getOrPut(id) { mutableListOf() }.add(item)
        }
        return grouped.map { (id, items) ->
            val latest = items.maxByOrNull { it.optLong("timestamp") }!!
            ConversationSummary(
                contactId = id,
                contactName = latest.optString("contactName").ifBlank { "WhatsApp contact" },
                lastMessage = latest.optString("incoming"),
                lastTimestamp = latest.optLong("timestamp"),
                messageCount = items.size
            )
        }.sortedByDescending { it.lastTimestamp }
    }

    @Synchronized
    fun messages(context: Context, contactId: String): List<ConversationMessage> {
        val records = prune(readRecords(context), System.currentTimeMillis())
        val result = mutableListOf<ConversationMessage>()
        for (i in 0 until records.length()) {
            val item = records.optJSONObject(i) ?: continue
            if (item.optString("contactId") == contactId) {
                result.add(
                    ConversationMessage(
                        id = item.optString("id"),
                        incoming = item.optString("incoming"),
                        reply = item.optString("reply"),
                        timestamp = item.optLong("timestamp"),
                        status = item.optString("status")
                    )
                )
            }
        }
        return result.sortedBy { it.timestamp }
    }

    @Synchronized
    fun clearAll(context: Context) {
        prefs(context).edit().remove(DATA_KEY).commit()
    }

    @Synchronized
    fun recordCount(context: Context): Int = contacts(context).sumOf { it.messageCount }
}
