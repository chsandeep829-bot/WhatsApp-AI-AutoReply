package com.sandeep.whatsappautoresponder

import android.app.RemoteInput
import android.app.Notification
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

class AutoReplyService : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val supported = setOf("com.whatsapp", "com.whatsapp.w4b")
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val replyMutex = Mutex()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!AppPrefs.enabled(this) || sbn.packageName !in supported) return
        if ((sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        val extras = sbn.notification?.extras ?: return
        val sender = extras.getCharSequence("android.title")?.toString()?.trim().orEmpty()
        val message = (extras.getCharSequence("android.bigText")?.toString()
            ?: extras.getCharSequence("android.text")?.toString()).orEmpty().trim()
        if (sender.isBlank() || message.isBlank() || sender.equals("WhatsApp", true) || sender.equals("WhatsApp Business", true)) return
        if (AppPrefs.isOwnReplyNotification(this, sender, message)) { Log.d("AutoReplyService", "Ignoring own reply notification"); return }
        val action = sbn.notification.actions?.firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true && a.actionIntent != null } ?: return
        val inputs = action.remoteInputs ?: return

        // Include notification key and message content; atomically prevent duplicate callbacks.
        val fingerprint = "${sbn.packageName}|${sender.trim().lowercase()}|${message.trim().lowercase().replace(Regex("\\s+"), " ")}"
        if (!inFlight.add(fingerprint)) return
        if (!AppPrefs.mayReply(this, fingerprint)) { inFlight.remove(fingerprint); return }

        scope.launch {
            try {
                replyMutex.withLock {
                val aiOn = AppPrefs.aiEnabled(this@AutoReplyService)
                val provider = AppPrefs.provider(this@AutoReplyService)
                val keys = AppPrefs.apiKeys(this@AutoReplyService, provider)
                val text = if (aiOn) {
                    if (keys.isEmpty()) {
                        AppPrefs.setLastRace(this@AutoReplyService, "AI error: no saved API keys for $provider")
                        Log.e("AutoReplyService", "AI enabled but no saved keys; no fallback sent")
                        return@launch
                    }
                    val result = AiReplyClient.generateWithKeyFallback(this@AutoReplyService, provider, keys, AppPrefs.model(this@AutoReplyService), AppPrefs.instruction(this@AutoReplyService), sender, message)
                    AppPrefs.setLastRace(this@AutoReplyService, "AI OK • key ${result.keyNumber} • ${result.model} • ${result.elapsedMs} ms")
                    result.text
                } else {
                    AppPrefs.setLastRace(this@AutoReplyService, "AI disabled • fallback reply used")
                    AppPrefs.reply(this@AutoReplyService)
                }
                if (text.isNotBlank() && sendReply(action.actionIntent, inputs, text)) AppPrefs.rememberSentReply(this@AutoReplyService, sender, text)
                }
            } catch (e: Exception) {
                Log.e("AutoReplyService", "AI generation failed; no generic fallback sent", e)
                AppPrefs.setLastRace(this@AutoReplyService, "AI error: ${e.message.orEmpty().take(100)}")
            } finally {
                inFlight.remove(fingerprint)
            }
        }
    }

    private fun sendReply(pendingIntent: android.app.PendingIntent, inputs: Array<RemoteInput>, text: String): Boolean {
        try {
            val fillIn = Intent()
            val results = android.os.Bundle()
            inputs.filter { it.allowFreeFormInput }.forEach { results.putCharSequence(it.resultKey, text) }
            RemoteInput.addResultsToIntent(inputs, fillIn, results)
            pendingIntent.send(this, 0, fillIn)
            return true
        } catch (e: Exception) { Log.e("AutoReplyService", "Reply action failed", e); return false }
    }
}
