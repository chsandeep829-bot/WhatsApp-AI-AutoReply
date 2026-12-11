package com.sandeep.whatsappautoresponder

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.security.MessageDigest

object AppPrefs {
    private const val PREFS = "auto_reply_settings"
    private const val KEY_ALIAS = "whatsapp_ai_autoreply_key"
    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun enabled(c: Context) = prefs(c).getBoolean("enabled", false)
    fun setEnabled(c: Context, v: Boolean) { prefs(c).edit().putBoolean("enabled", v).apply() }
    fun aiEnabled(c: Context) = prefs(c).getBoolean("ai_enabled", false)
    fun setAiEnabled(c: Context, v: Boolean) { prefs(c).edit().putBoolean("ai_enabled", v).apply() }
    fun reply(c: Context) = prefs(c).getString("reply", "Thanks for your message! I'll get back to you soon.") ?: ""
    fun setReply(c: Context, v: String) { prefs(c).edit().putString("reply", v).apply() }
    fun provider(c: Context) = prefs(c).getString("provider", "Gemini") ?: "Gemini"
    fun setProvider(c: Context, v: String) { prefs(c).edit().putString("provider", v).apply() }
    fun model(c: Context) = prefs(c).getString("model", "gemini-3.5-flash") ?: "gemini-3.5-flash"
    fun setModel(c: Context, v: String) { prefs(c).edit().putString("model", v).apply() }
    fun modelPool(c: Context): List<String> = prefs(c).getString("model_pool", "").orEmpty().split("\n").filter { it.isNotBlank() }.distinct().take(11)
    fun setModelPool(c: Context, models: List<String>) { prefs(c).edit().putString("model_pool", models.distinct().take(11).joinToString("\n")).apply() }
    fun lastRace(c: Context) = prefs(c).getString("last_race", "No model test yet") ?: "No model test yet"
    fun setLastRace(c: Context, value: String) { prefs(c).edit().putString("last_race", value).apply() }
    fun instruction(c: Context) = prefs(c).getString("instruction", "Write a short, friendly reply. Do not claim to be the account owner.") ?: ""
    fun setInstruction(c: Context, v: String) { prefs(c).edit().putString("instruction", v).apply() }

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build())
        return gen.generateKey()
    }
    // All provider keys are encrypted together with Android Keystore AES-GCM.
    fun saveApiKeys(c: Context, provider: String, values: List<String>) {
        val clean = values.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val plain = clean.joinToString("\n")
        val ivName = "api_iv_" + provider
        val cipherName = "api_cipher_" + provider
        if (plain.isBlank()) {
            val edit = prefs(c).edit().remove(ivName).remove(cipherName)
            if (provider == AppPrefs.provider(c)) edit.remove("api_iv").remove("api_cipher")
            edit.apply()
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        prefs(c).edit().putString(ivName, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(cipherName, Base64.encodeToString(encrypted, Base64.NO_WRAP)).apply()
    }
    fun apiKeys(c: Context, provider: String): List<String> = try {
        val p = prefs(c)
        val legacyAllowed = provider == AppPrefs.provider(c)
        val ivText = p.getString("api_iv_" + provider, null) ?: (if (legacyAllowed) p.getString("api_iv", null) else null) ?: throw IllegalStateException("No saved key")
        val dataText = p.getString("api_cipher_" + provider, null) ?: (if (legacyAllowed) p.getString("api_cipher", null) else null) ?: throw IllegalStateException("No saved key")
        val iv = Base64.decode(ivText, Base64.NO_WRAP)
        val data = Base64.decode(dataText, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(data), Charsets.UTF_8).split("\n").map { it.trim() }.filter { it.isNotBlank() }
    } catch (_: Exception) { emptyList() }

    // Backward compatibility for installs that saved one key in the earlier version.
    fun saveApiKey(c: Context, value: String) = saveApiKeys(c, provider(c), listOf(value))
    fun apiKey(c: Context): String = apiKeys(c, provider(c)).firstOrNull().orEmpty()
    fun keyCursor(c: Context, provider: String): Int = prefs(c).getInt("key_cursor_" + provider, 0)
    fun setKeyCursor(c: Context, provider: String, index: Int) { prefs(c).edit().putInt("key_cursor_" + provider, index).apply() }
    fun isKeyCoolingDown(c: Context, provider: String, key: String): Boolean {
        val id = key.hashCode().toString()
        val until = prefs(c).getLong("key_block_" + provider + "_" + id, 0L)
        return System.currentTimeMillis() < until
    }
    fun blockKeyForDay(c: Context, provider: String, key: String) {
        val id = key.hashCode().toString()
        val nextDay = (System.currentTimeMillis() / 86_400_000L + 1L) * 86_400_000L
        prefs(c).edit().putLong("key_block_" + provider + "_" + id, nextDay).apply()
    }

    // Admin credentials are encrypted with the Android Keystore key; never send them to an AI provider.
    private fun normalizeAdminPhone(value: String): String = value.filter { it.isDigit() }
    fun adminPhone(c: Context): String = prefs(c).getString("admin_phone", "").orEmpty()
    fun setAdminPhone(c: Context, value: String) {
        prefs(c).edit().putString("admin_phone", normalizeAdminPhone(value)).apply()
    }
    fun adminConfigured(c: Context): Boolean = adminPhone(c).length >= 8 && adminPassword(c).isNotBlank()
    private fun adminPassword(c: Context): String = try {
        val p = prefs(c)
        val ivText = p.getString("admin_password_iv", null) ?: throw IllegalStateException("Admin password is not configured")
        val dataText = p.getString("admin_password_cipher", null) ?: throw IllegalStateException("Admin password is not configured")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, Base64.decode(ivText, Base64.NO_WRAP)))
        String(cipher.doFinal(Base64.decode(dataText, Base64.NO_WRAP)), Charsets.UTF_8)
    } catch (_: Exception) { "" }
    fun setAdminPassword(c: Context, value: String) {
        if (value.isBlank()) {
            prefs(c).edit().remove("admin_password_iv").remove("admin_password_cipher").apply()
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        prefs(c).edit().putString("admin_password_iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString("admin_password_cipher", Base64.encodeToString(encrypted, Base64.NO_WRAP)).apply()
    }
    fun adminPasswordMatches(c: Context, candidate: String): Boolean {
        val saved = adminPassword(c)
        return saved.isNotBlank() && MessageDigest.isEqual(saved.toByteArray(Charsets.UTF_8), candidate.trim().toByteArray(Charsets.UTF_8))
    }
    fun isAdminSender(c: Context, senderUri: String, title: String): Boolean {
        val expected = adminPhone(c)
        if (expected.isBlank()) return false
        val uriNumber = runCatching {
            val uri = android.net.Uri.parse(senderUri)
            if (uri.scheme.equals("tel", true)) uri.schemeSpecificPart.filter { it.isDigit() } else ""
        }.getOrDefault("")
        val titleNumber = title.filter { it.isDigit() }.takeIf { title.any { ch -> ch.isDigit() } }.orEmpty()
        // Require a complete phone-number match. Never trust a display name as admin identity.
        return uriNumber == expected || titleNumber == expected
    }
    fun adminAwaitingPassword(c: Context) = prefs(c).getBoolean("admin_waiting_password", false)
    fun setAdminAwaitingPassword(c: Context, value: Boolean) { prefs(c).edit().putBoolean("admin_waiting_password", value).apply() }
    fun adminSessionActive(c: Context): Boolean = System.currentTimeMillis() < prefs(c).getLong("admin_session_until", 0L)
    fun startAdminSession(c: Context) { prefs(c).edit().putLong("admin_session_until", System.currentTimeMillis() + 30L * 60L * 1000L).putBoolean("admin_waiting_password", false).apply() }
    fun endAdminSession(c: Context) { prefs(c).edit().remove("admin_session_until").putBoolean("admin_waiting_password", false).apply() }

    // Per-contact names are stored locally on this device. Keys are hashed so raw
    // phone numbers or WhatsApp identifiers are not used as preference names.
    private fun contactStorageKey(contactId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(contactId.trim().lowercase().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return digest.take(32)
    }
    fun contactName(c: Context, contactId: String): String =
        prefs(c).getString("contact_name_" + contactStorageKey(contactId), "").orEmpty()
    fun saveContactName(c: Context, contactId: String, name: String) {
        val clean = name.trim().replace(Regex("\\s+"), " ").take(50)
        if (clean.isNotBlank()) prefs(c).edit()
            .putString("contact_name_" + contactStorageKey(contactId), clean)
            .putBoolean("contact_awaiting_name_" + contactStorageKey(contactId), false)
            .apply()
    }
    fun isAwaitingContactName(c: Context, contactId: String): Boolean =
        prefs(c).getBoolean("contact_awaiting_name_" + contactStorageKey(contactId), false)
    fun setAwaitingContactName(c: Context, contactId: String, value: Boolean) {
        prefs(c).edit().putBoolean("contact_awaiting_name_" + contactStorageKey(contactId), value).apply()
    }

    // Keep a short-lived global record of replies sent by this app. WhatsApp may
    // label the outgoing notification with the account name rather than the contact,
    // so a sender-keyed record is not reliable for identifying our own reply.
    fun rememberSentReply(c: Context, sender: String, text: String) {
        prefs(c).edit()
            .putString("recent_sent_reply", text.trim().lowercase().replace(Regex("\\s+"), " "))
            .putLong("recent_sent_reply_at", System.currentTimeMillis())
            .apply()
    }
    fun isOwnReplyNotification(c: Context, sender: String, message: String): Boolean {
        val p = prefs(c)
        val sentAt = p.getLong("recent_sent_reply_at", 0L)
        if (sentAt <= 0L || System.currentTimeMillis() - sentAt > 120_000L) return false
        val last = p.getString("recent_sent_reply", null)?.trim().orEmpty()
        val incoming = message.trim().lowercase().replace(Regex("\\s+"), " ")
        return last.isNotBlank() && incoming == last
    }

    // Prevent repeated notification callbacks from starting a second AI request.
    // Stable MessagingStyle timestamps are remembered for 7 days. When WhatsApp
    // omits that timestamp, use an 8-second sender+message window because postTime
    // changes on notification reposts.
    @Synchronized fun claimNotification(
        c: Context,
        fingerprint: String,
        eventTime: Long,
        hasStableMessageTime: Boolean
    ): Boolean {
        val p = prefs(c)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(fingerprint.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val now = System.currentTimeMillis()
        val key = if (hasStableMessageTime) "processed_message_$digest" else "recent_message_$digest"
        val previous = p.getLong(key, 0L)
        if (hasStableMessageTime && previous > 0L) return false
        if (!hasStableMessageTime && previous > 0L && now - previous < 8_000L) return false

        val edit = p.edit().putLong(key, if (hasStableMessageTime) eventTime else now)
        if (hasStableMessageTime) {
            val processed = p.all.entries
                .filter { it.key.startsWith("processed_message_") }
                .mapNotNull { entry -> (entry.value as? Long)?.let { entry.key to it } }
            processed.filter { now - it.second > 7L * 24L * 60L * 60L * 1000L }
                .forEach { edit.remove(it.first) }
            if (processed.size >= 5000) {
                processed.sortedBy { it.second }.take(processed.size - 4999)
                    .forEach { edit.remove(it.first) }
            }
        } else {
            val recent = p.all.entries
                .filter { it.key.startsWith("recent_message_") }
                .mapNotNull { entry -> (entry.value as? Long)?.let { entry.key to it } }
            recent.filter { now - it.second > 60_000L }.forEach { edit.remove(it.first) }
        }
        return edit.commit()
    }

    // Universal user profile and assistant preferences. Each installation owns its own settings.
    fun profileMode(c: Context) = prefs(c).getString("profile_mode", "Personal") ?: "Personal"
    fun setProfileMode(c: Context, v: String) { prefs(c).edit().putString("profile_mode", v.take(20)).apply() }
    fun profileName(c: Context) = prefs(c).getString("profile_name", "").orEmpty()
    fun setProfileName(c: Context, v: String) { prefs(c).edit().putString("profile_name", v.trim().take(80)).apply() }
    fun businessName(c: Context) = prefs(c).getString("business_name", "").orEmpty()
    fun setBusinessName(c: Context, v: String) { prefs(c).edit().putString("business_name", v.trim().take(100)).apply() }
    fun businessDescription(c: Context) = prefs(c).getString("business_description", "").orEmpty()
    fun setBusinessDescription(c: Context, v: String) { prefs(c).edit().putString("business_description", v.trim().take(2000)).apply() }
    fun businessWebsite(c: Context) = prefs(c).getString("business_website", "").orEmpty()
    fun setBusinessWebsite(c: Context, v: String) { prefs(c).edit().putString("business_website", v.trim().take(300)).apply() }
    fun knowledgeBase(c: Context) = prefs(c).getString("knowledge_base", "").orEmpty()
    fun setKnowledgeBase(c: Context, v: String) { prefs(c).edit().putString("knowledge_base", v.trim().take(6000)).apply() }
    fun replyLanguage(c: Context) = prefs(c).getString("reply_language", "Auto Detect") ?: "Auto Detect"
    fun setReplyLanguage(c: Context, v: String) { prefs(c).edit().putString("reply_language", v.take(30)).apply() }
    fun personality(c: Context) = prefs(c).getString("personality", "Friendly") ?: "Friendly"
    fun setPersonality(c: Context, v: String) { prefs(c).edit().putString("personality", v.take(40)).apply() }
    fun memoryEnabled(c: Context) = prefs(c).getBoolean("memory_enabled", false)
    fun setMemoryEnabled(c: Context, v: Boolean) { prefs(c).edit().putBoolean("memory_enabled", v).apply() }
    fun emergencyPaused(c: Context) = prefs(c).getBoolean("emergency_paused", false)
    fun setEmergencyPaused(c: Context, v: Boolean) { prefs(c).edit().putBoolean("emergency_paused", v).apply() }
    fun replyApprovalEnabled(c: Context) = prefs(c).getBoolean("reply_approval_enabled", false)
    fun setReplyApprovalEnabled(c: Context, v: Boolean) { prefs(c).edit().putBoolean("reply_approval_enabled", v).apply() }
    fun voiceReplyMode(c: Context) = prefs(c).getString("voice_reply_mode", "Text + voice") ?: "Text + voice"
    fun setVoiceReplyMode(c: Context, v: String) { prefs(c).edit().putString("voice_reply_mode", v.take(30)).apply() }
    fun incomingVoiceMode(c: Context) = prefs(c).getString("incoming_voice_mode", "Transcribe") ?: "Transcribe"
    fun setIncomingVoiceMode(c: Context, v: String) { prefs(c).edit().putString("incoming_voice_mode", v.take(30)).apply() }

    fun assistantContext(c: Context): String = buildString {
        val mode = profileMode(c)
        append("User mode: ").append(mode).append(". ")
        profileName(c).takeIf { it.isNotBlank() }?.let { append("User display name: ").append(it).append(". ") }
        if (mode.equals("Business", true)) {
            businessName(c).takeIf { it.isNotBlank() }?.let { append("Business name: ").append(it).append(". ") }
            businessDescription(c).takeIf { it.isNotBlank() }?.let { append("Business description: ").append(it).append(". ") }
            businessWebsite(c).takeIf { it.isNotBlank() }?.let { append("Business website: ").append(it).append(". ") }
            knowledgeBase(c).takeIf { it.isNotBlank() }?.let { append("Business knowledge supplied by the user: ").append(it).append(". ") }
        }
        append("Preferred reply language: ").append(replyLanguage(c)).append(". ")
        append("Reply personality: ").append(personality(c)).append(". ")
        if (memoryEnabled(c)) append("Memory preference is enabled, but only use earlier messages if actually available in context. ")
        else append("Do not claim to remember earlier conversations. ")
    }
}
