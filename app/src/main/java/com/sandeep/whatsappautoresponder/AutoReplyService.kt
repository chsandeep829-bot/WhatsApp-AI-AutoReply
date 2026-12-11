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

class AutoReplyService : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val supported = setOf("com.whatsapp", "com.whatsapp.w4b")
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!AppPrefs.enabled(this) || sbn.packageName !in supported) return
        val extras = sbn.notification?.extras ?: return
        val sender = extras.getCharSequence("android.title")?.toString()?.trim().orEmpty()
        val message = (extras.getCharSequence("android.bigText")?.toString()
            ?: extras.getCharSequence("android.text")?.toString()).orEmpty().trim()
        if (sender.isBlank() || message.isBlank() || sender.equals("WhatsApp", true) || sender.equals("WhatsApp Business", true)) return
        val action = sbn.notification.actions?.firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true && a.actionIntent != null } ?: return
        val inputs = action.remoteInputs ?: return
        val fingerprint = "${sbn.packageName}|${sender}|${message}"
        if (!AppPrefs.mayReply(this, fingerprint)) return
        scope.launch {
            val text = try {
                if (AppPrefs.aiEnabled(this@AutoReplyService) && AppPrefs.apiKey(this@AutoReplyService).isNotBlank()) {
                    AiReplyClient.generate(AppPrefs.provider(this@AutoReplyService), AppPrefs.apiKey(this@AutoReplyService),
                        AppPrefs.model(this@AutoReplyService), AppPrefs.instruction(this@AutoReplyService), sender, message)
                        .ifBlank { AppPrefs.reply(this@AutoReplyService) }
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