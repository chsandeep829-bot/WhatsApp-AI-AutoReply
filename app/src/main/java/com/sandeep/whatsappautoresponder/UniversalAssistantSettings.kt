package com.sandeep.whatsappautoresponder

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun UniversalAssistantSettings() {
    val context = LocalContext.current
    var mode by remember { mutableStateOf(AppPrefs.profileMode(context)) }
    var profileName by remember { mutableStateOf(AppPrefs.profileName(context)) }
    var businessName by remember { mutableStateOf(AppPrefs.businessName(context)) }
    var description by remember { mutableStateOf(AppPrefs.businessDescription(context)) }
    var website by remember { mutableStateOf(AppPrefs.businessWebsite(context)) }
    var knowledge by remember { mutableStateOf(AppPrefs.knowledgeBase(context)) }
    var language by remember { mutableStateOf(AppPrefs.replyLanguage(context)) }
    var personality by remember { mutableStateOf(AppPrefs.personality(context)) }
    var memory by remember { mutableStateOf(AppPrefs.memoryEnabled(context)) }
    var emergencyPause by remember { mutableStateOf(AppPrefs.emergencyPaused(context)) }
    var approval by remember { mutableStateOf(AppPrefs.replyApprovalEnabled(context)) }
    var voiceMode by remember { mutableStateOf(AppPrefs.voiceReplyMode(context)) }
    var incomingVoice by remember { mutableStateOf(AppPrefs.incomingVoiceMode(context)) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF10251D))
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("UNIVERSAL ASSISTANT PROFILE", color = Color(0xFF31D69A), style = MaterialTheme.typography.labelMedium)
            Text("Configure this installation for personal use or any business. No Sandeep Developments details are pre-filled.", color = Color(0xFFA8BDB3), style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = mode == "Personal", onClick = { mode = "Personal" }, label = { Text("Personal") })
                FilterChip(selected = mode == "Business", onClick = { mode = "Business" }, label = { Text("Business") })
            }
            OutlinedTextField(value = profileName, onValueChange = { profileName = it }, label = { Text("Your display name (optional)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            if (mode == "Business") {
                OutlinedTextField(value = businessName, onValueChange = { businessName = it }, label = { Text("Your business name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Business description / services") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                OutlinedTextField(value = website, onValueChange = { website = it }, label = { Text("Website (optional)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(value = knowledge, onValueChange = { knowledge = it }, label = { Text("Business knowledge: FAQs, prices, policies") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
            }
            Text("Reply language", color = Color.White)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Auto Detect", "Telugu", "Hindi", "English").forEach {
                    FilterChip(selected = language == it, onClick = { language = it }, label = { Text(it) })
                }
            }
            Text("AI personality", color = Color.White)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Friendly", "Professional", "Casual", "Concise").forEach {
                    FilterChip(selected = personality == it, onClick = { personality = it }, label = { Text(it) })
                }
            }
            Row {
                Column(Modifier.weight(1f)) {
                    Text("Conversation memory", color = Color.White)
                    Text("Off by default. Enable only if you want the app to retain supported context.", color = Color(0xFFA8BDB3), style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = memory, onCheckedChange = { memory = it })
            }
            Row {
                Column(Modifier.weight(1f)) {
                    Text("Emergency pause", color = Color.White)
                    Text("Immediately stops new automatic replies.", color = Color(0xFFA8BDB3), style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = emergencyPause, onCheckedChange = { emergencyPause = it; AppPrefs.setEmergencyPaused(context, it) })
            }
            Row {
                Column(Modifier.weight(1f)) {
                    Text("Reply approval mode", color = Color.White)
                    Text("Preference saved; approval queue is not implemented yet.", color = Color(0xFFA8BDB3), style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = approval, onCheckedChange = { approval = it })
            }
            Text("Voice preferences", color = Color.White)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Text only", "Text + voice", "Voice only").forEach {
                    FilterChip(selected = voiceMode == it, onClick = { voiceMode = it }, label = { Text(it) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Transcribe", "Ignore").forEach {
                    FilterChip(selected = incomingVoice == it, onClick = { incomingVoice = it }, label = { Text("Incoming: $it") })
                }
            }
            Text("Voice delivery and WhatsApp voice-note transcription are not active yet: the current notification quick-reply API exposes text input, not an audio-send channel or the original voice-note file. These settings record your preference only.", color = Color(0xFFFFD18A), style = MaterialTheme.typography.bodySmall)
            Button(onClick = {
                AppPrefs.setProfileMode(context, mode)
                AppPrefs.setProfileName(context, profileName)
                AppPrefs.setBusinessName(context, businessName)
                AppPrefs.setBusinessDescription(context, description)
                AppPrefs.setBusinessWebsite(context, website)
                AppPrefs.setKnowledgeBase(context, knowledge)
                AppPrefs.setReplyLanguage(context, language)
                AppPrefs.setPersonality(context, personality)
                AppPrefs.setMemoryEnabled(context, memory)
                AppPrefs.setEmergencyPaused(context, emergencyPause)
                AppPrefs.setReplyApprovalEnabled(context, approval)
                AppPrefs.setVoiceReplyMode(context, voiceMode)
                AppPrefs.setIncomingVoiceMode(context, incomingVoice)
            }, modifier = Modifier.fillMaxWidth()) { Text("SAVE UNIVERSAL ASSISTANT SETTINGS") }
        }
    }
}
