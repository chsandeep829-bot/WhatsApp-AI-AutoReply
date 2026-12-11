package com.sandeep.whatsappautoresponder

import android.app.Notification
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AutoReplyService : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val supported = setOf("com.whatsapp", "com.whatsapp.w4b")
    private val replyMutex = Mutex()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!AppPrefs.enabled(this) || AppPrefs.emergencyPaused(this) || sbn.packageName !in supported) return
        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        if (title.isBlank() || title.equals("WhatsApp", true) || title.equals("WhatsApp Business", true)) return

        // Prefer the latest MessagingStyle message and its original timestamp.
        val latest = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            ?.mapNotNull { it as? Bundle }
            ?.mapNotNull { bundle ->
                val text = bundle.getCharSequence("text")?.toString()?.trim().orEmpty()
                val time = bundle.getLong("time", 0L)
                if (text.isBlank()) null else {
                    val senderPerson = if (Build.VERSION.SDK_INT >= 28) {
                        @Suppress("DEPRECATION")
                        bundle.getParcelable("sender_person") as? android.app.Person
                    } else null
                    val personName = senderPerson?.name?.toString().orEmpty()
                    val senderName = bundle.getCharSequence("sender")?.toString().orEmpty().ifBlank { personName }
                    val senderUri = senderPerson?.uri?.toString().orEmpty()
                    Triple(text, time, senderName to senderUri)
                }
            }
            ?.maxByOrNull { it.second }

        val message = latest?.first
            ?: (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()).orEmpty().trim()
        if (message.isBlank()) return
        val sender = latest?.third?.first?.takeIf { it.isNotBlank() } ?: title
        // Use only sender metadata explicitly exposed by WhatsApp in the notification.
        // A tel: URI can provide a number; opaque identifiers are passed as metadata, not guessed.
        val senderIdentifier = latest?.third?.second.orEmpty().take(200)
        // Prefer a stable identifier exposed by WhatsApp; otherwise use the chat title.
        // Notification access cannot reveal a phone number or username that WhatsApp hides.
        val contactId = senderIdentifier.ifBlank { "${sbn.packageName}:$title" }
        val savedContactName = AppPrefs.contactName(this, contactId)
        // MessagingStyle exposes the account's own display name. Never auto-reply
        // when the newest message was authored by this WhatsApp account.
        val selfDisplayName = extras.getCharSequence("android.selfDisplayName")?.toString()?.trim().orEmpty()
        val normalizedSender = sender.trim().lowercase()
        val normalizedSelf = selfDisplayName.trim().lowercase()
        if (normalizedSelf.isNotBlank() && normalizedSender == normalizedSelf) {
            Log.d("AutoReplyService", "Own-account WhatsApp message ignored")
            return
        }
        if (normalizedSender == "you" || normalizedSender.startsWith("you:")) {
            Log.d("AutoReplyService", "WhatsApp self-authored message ignored")
            return
        }
        if (AppPrefs.isOwnReplyNotification(this, sender, message)) {
            Log.d("AutoReplyService", "Recently sent reply notification ignored")
            return
        }

        val action = notification.actions?.firstOrNull { a ->
            a.remoteInputs?.any { it.allowFreeFormInput } == true && a.actionIntent != null
        } ?: return
        val inputs = action.remoteInputs ?: return

        val originalMessageTime = latest?.second?.takeIf { it > 0L }
        val messageTime = originalMessageTime ?: notification.`when`.takeIf { it > 0L } ?: sbn.postTime
        val normalizedMessage = message.lowercase().replace(Regex("\\s+"), " ").trim()
        // A MessagingStyle message timestamp is stable and identifies the actual message.
        // If WhatsApp omits it, use a short sender+text duplicate window instead of
        // sbn.postTime, which changes whenever WhatsApp reposts the notification.
        val fingerprint = if (originalMessageTime != null) {
            "${sbn.packageName}|${originalMessageTime}|${sender.trim().lowercase()}|${normalizedMessage}"
        } else {
            "${sbn.packageName}|fallback|${sender.trim().lowercase()}|${normalizedMessage}"
        }

        // Claim synchronously before scheduling any AI work.
        if (!AppPrefs.claimNotification(this, fingerprint, messageTime, hasStableMessageTime = originalMessageTime != null)) {
            Log.d("AutoReplyService", "Duplicate WhatsApp message ignored")
            return
        }

        scope.launch {
            try {
                replyMutex.withLock {
                    val aiOn = AppPrefs.aiEnabled(this@AutoReplyService)
                    val provider = AppPrefs.provider(this@AutoReplyService)
                    val keys = AppPrefs.apiKeys(this@AutoReplyService, provider)
                    val currentName = AppPrefs.contactName(this@AutoReplyService, contactId)
                    val awaitingName = AppPrefs.isAwaitingContactName(this@AutoReplyService, contactId)
                    val isAdmin = AppPrefs.isAdminSender(this@AutoReplyService, senderIdentifier, title)
                    // Never save admin authentication or command messages in customer history.
                    val conversationRecordId = if (!isAdmin) ConversationStore.recordIncoming(
                        this@AutoReplyService, contactId, sender, message, messageTime
                    ) else null
                    val adminSession = isAdmin && AppPrefs.adminSessionActive(this@AutoReplyService)
                    val adminAwaitingPassword = isAdmin && AppPrefs.adminAwaitingPassword(this@AutoReplyService)
                    val normalized = message.trim().lowercase().replace(Regex("[^a-z ]"), "").trim()
                    val isGreetingOnly = normalized in setOf(
                        "hi", "hii", "hiii", "hello", "helo", "hlo", "hey", "heyy",
                        "good morning", "good afternoon", "good evening"
                    )
                    val explicitName = Regex("(?i)^(?:my name is|i am|i'm|this is)\\s+([\\p{L}][\\p{L} .'-]{1,39})$").find(message.trim())?.groupValues?.getOrNull(1)?.trim()
                    val plainName = message.trim()
                    val looksLikeName = explicitName != null || (
                        plainName.matches(Regex("[\\p{L}][\\p{L} .'-]{1,39}")) &&
                        plainName.split(Regex("\\s+")).size <= 3 &&
                        !plainName.contains("?") && !plainName.contains("!") &&
                        !normalized.startsWith("what ") && !normalized.startsWith("how ") &&
                        !normalized.startsWith("where ") && !normalized.startsWith("when ") &&
                        !normalized.startsWith("why ") && !normalized.startsWith("can ") &&
                        !normalized.startsWith("do ") && !normalized.startsWith("is ") &&
                        !normalized.startsWith("are ") && !normalized.startsWith("please ")
                    )
                    val text = when {
                        isAdmin && !AppPrefs.adminConfigured(this@AutoReplyService) -> {
                            "Admin setup is incomplete. Please configure the admin phone number and password in the app settings."
                        }
                        isAdmin && !adminSession && !adminAwaitingPassword -> {
                            AppPrefs.setAdminAwaitingPassword(this@AutoReplyService, true)
                            "Hi Admin! How are you? Please enter your admin password."
                        }
                        isAdmin && !adminSession && adminAwaitingPassword && AppPrefs.adminPasswordMatches(this@AutoReplyService, message) -> {
                            AppPrefs.startAdminSession(this@AutoReplyService)
                            "Admin access granted for 30 minutes. Send an instruction such as: INSTRUCTION: Always answer customers in a friendly, detailed way. Send LOGOUT to end admin access."
                        }
                        isAdmin && !adminSession && adminAwaitingPassword -> {
                            "Incorrect password. You are not authenticated as admin. Please try again."
                        }
                        isAdmin && adminSession && normalized == "logout" -> {
                            AppPrefs.endAdminSession(this@AutoReplyService)
                            "Admin session ended. Normal auto-replies are active."
                        }
                        isAdmin && adminSession && normalized == "reset instructions" -> {
                            AppPrefs.setInstruction(this@AutoReplyService, "Write a short, friendly reply. Do not claim to be the account owner.")
                            "Admin instructions reset to the default behavior."
                        }
                        isAdmin && adminSession -> {
                            val adminInstruction = message.trim().replace(Regex("(?i)^(instruction|instructions|behavior|behaviour)\\s*:\\s*"), "").take(4000)
                            if (adminInstruction.isBlank()) {
                                "Please send an instruction, for example: INSTRUCTION: Answer customer questions clearly and include all relevant details."
                            } else {
                                AppPrefs.setInstruction(this@AutoReplyService, adminInstruction)
                                "Admin instructions saved. Future AI replies will follow your updated behavior rules."
                            }
                        }
                        currentName.isBlank() && !awaitingName -> {
                            AppPrefs.setAwaitingContactName(this@AutoReplyService, contactId, true)
                            namePromptFor(message)
                        }
                        currentName.isBlank() && awaitingName && looksLikeName && !isGreetingOnly -> {
                            val newName = (explicitName ?: message.trim()).replace(Regex("\\s+"), " ").take(50)
                            AppPrefs.saveContactName(this@AutoReplyService, contactId, newName)
                            nameThanksFor(message, newName)
                        }
                        aiOn -> {
                            if (keys.isEmpty()) {
                                AppPrefs.setLastRace(this@AutoReplyService, "AI error: no saved API keys for $provider")
                                Log.e("AutoReplyService", "AI enabled but no saved keys; no fallback sent")
                                return@withLock
                            }
                            val contactContext = buildString {
                                if (currentName.isNotBlank()) append("Contact's saved preferred name: ").append(currentName)
                                if (sender.isNotBlank()) {
                                    if (isNotEmpty()) append("; ")
                                    append("WhatsApp display name: ").append(sender)
                                }
                                if (senderIdentifier.isNotBlank()) {
                                    if (isNotEmpty()) append("; ")
                                    append("WhatsApp-provided identifier: ").append(senderIdentifier)
                                }
                            }
                            val result = AiReplyClient.generateWithKeyFallback(
                                this@AutoReplyService, provider, keys,
                                AiReplyClient.provider(provider).defaultModel,
                                (AppPrefs.instruction(this@AutoReplyService) + "\n\n" + AppPrefs.assistantContext(this@AutoReplyService)), contactContext, message
                            )
                            AppPrefs.setLastRace(this@AutoReplyService, "AI OK • key ${result.keyNumber} • ${result.model} • ${result.elapsedMs} ms")
                            result.text
                        }
                        else -> {
                            AppPrefs.setLastRace(this@AutoReplyService, "AI disabled • fallback reply used")
                            AppPrefs.reply(this@AutoReplyService)
                        }
                    }
                    val replySent = text.isNotBlank() && sendReply(action.actionIntent, inputs, text)
                    ConversationStore.completeReply(this@AutoReplyService, conversationRecordId, text, replySent)
                    if (replySent) {
                        AppPrefs.rememberSentReply(this@AutoReplyService, sender, text)
                    }
                }
            } catch (e: Exception) {
                Log.e("AutoReplyService", "Reply processing failed; no second send will be attempted", e)
                AppPrefs.setLastRace(this@AutoReplyService, "AI/reply error: ${e.message.orEmpty().take(100)}")
            }
        }
    }

    private fun namePromptFor(message: String): String {
        val telugu = message.count { it in '\u0C00'..'\u0C7F' }
        val hindi = message.count { it in '\u0900'..'\u097F' }
        return when {
            telugu > 0 && telugu >= hindi -> "మీకు ఏ పేరుతో సంబోధించాలి?"
            hindi > 0 -> "मैं आपको किस नाम से संबोधित करूँ?"
            else -> "Thanks for reaching out! What name would you like me to use when addressing you?"
        }
    }

    private fun nameThanksFor(message: String, name: String): String {
        val telugu = message.count { it in '\u0C00'..'\u0C7F' }
        val hindi = message.count { it in '\u0900'..'\u097F' }
        return when {
            telugu > 0 && telugu >= hindi -> "ధన్యవాదాలు, $name! మీకు ఎలా సహాయం చేయగలను?"
            hindi > 0 -> "धन्यवाद, $name! मैं आपकी कैसे मदद कर सकता हूँ?"
            else -> "Thank you, $name! How can I help you today?"
        }
    }

    private fun sendReply(pendingIntent: android.app.PendingIntent, inputs: Array<RemoteInput>, text: String): Boolean {
        return try {
            val fillIn = Intent()
            val results = Bundle()
            val input = inputs.firstOrNull { it.allowFreeFormInput } ?: return false
            results.putCharSequence(input.resultKey, text)
            RemoteInput.addResultsToIntent(inputs, fillIn, results)
            pendingIntent.send(this, 0, fillIn)
            true
        } catch (e: Exception) {
            Log.e("AutoReplyService", "WhatsApp quick reply action failed", e)
            false
        }
    }
}