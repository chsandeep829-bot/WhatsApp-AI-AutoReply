package com.sandeep.whatsappautoresponder

import android.app.RemoteInput
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class AutoReplyService : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val supported = setOf("com.whatsapp", "com.whatsapp.w4b")
    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!AppPrefs.enabled(this) || sbn.packageName !in supported) return
        val extras = sbn.notification?.extras ?: return
        val sender = extras.getCharSequence("android.title")?.toString()?.trim().orEmpty()
        val message = (extras.getCharSequence("android.bigText")?.toString()
            ?: extras.getCharSequence("android.text")?.toString()).orEmpty().trim()
        if (sender.isBlank() || message.isBlank() || sender.equals("WhatsApp", true) || sender.equals("WhatsApp Business", true)) return
        val action = sbn.notification.actions?.firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true && a.actionIntent != null } ?: return
        val inputs = action.remoteInputs ?: return

        // Use normalized sender + message content so repeated callbacks for one message are claimed once.
        val fingerprint = "${sbn.packageName}|${sender.trim().lowercase()}|${message.trim().lowercase().replace(Regex("\\s+"), " ")}"
        if (!AppPrefs.mayReply(this, fingerprint)) {
            Log.d("AutoReplyService", "Duplicate/cooldown message ignored")
            return
        }

        scope.launch {
            val text = try {
                if (AppPrefs.aiEnabled(this@AutoReplyService) && AppPrefs.apiKeys(this@AutoReplyService, AppPrefs.provider(this@AutoReplyService)).isNotEmpty()) {
                    val result = AiReplyClient.generateWithKeyFallback(
                        this@AutoReplyService,
                        AppPrefs.provider(this@AutoReplyService),
                        AppPrefs.apiKeys(this@AutoReplyService, AppPrefs.provider(this@AutoReplyService)),
                        AppPrefs.model(this@AutoReplyService),
                        AppPrefs.instruction(this@AutoReplyService),
                        sender, message
                    )
                    AppPrefs.setLastRace(this@AutoReplyService, "Key ${result.keyNumber} • ${result.model} • ${result.elapsedMs} ms")
                    Log.i("AutoReplyService", "Reply generated using saved key #${result.keyNumber}")
                    result.text
                } else AppPrefs.reply(this@AutoReplyService)
            } catch (e: Exception) {
                Log.w("AutoReplyService", "AI unavailable; using fallback reply", e)
                AppPrefs.reply(this@AutoReplyService)
            }
            if (text.isNotBlank()) sendReply(action.actionIntent, inputs, text)
        }
    }

    private fun sendReply(pendingIntent: android.app.PendingIntent, inputs: Array<RemoteInput>, text: String) {
        try {
            val fillIn = Intent()
            val results = android.os.Bundle()
            inputs.filter { it.allowFreeFormInput }.forEach { results.putCharSequence(it.resultKey, text) }
            RemoteInput.addResultsToIntent(inputs, fillIn, results)
            pendingIntent.send(this, 0, fillIn)
        } catch (e: Exception) { Log.e("AutoReplyService", "Reply action failed", e) }
    }
}
