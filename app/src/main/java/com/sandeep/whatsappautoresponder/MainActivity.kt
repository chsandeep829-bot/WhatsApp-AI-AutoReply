package com.sandeep.whatsappautoresponder

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Ink = Color(0xFF071410)
private val Panel = Color(0xFF10251D)
private val Mint = Color(0xFF31D69A)
private val Muted = Color(0xFFA8BDB3)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = Mint, background = Ink, surface = Panel)) { AutoReplyScreen() } }
    }
}

@Composable
private fun AutoReplyScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(AppPrefs.enabled(context)) }
    var aiEnabled by remember { mutableStateOf(AppPrefs.aiEnabled(context)) }
    var reply by remember { mutableStateOf(AppPrefs.reply(context)) }
    var provider by remember { mutableStateOf(AppPrefs.provider(context)) }
    var model by remember { mutableStateOf(AppPrefs.model(context)) }
    var instruction by remember { mutableStateOf(AppPrefs.instruction(context)) }
    var apiKey by remember { mutableStateOf(AppPrefs.apiKey(context)) }
    var models by remember { mutableStateOf(AppPrefs.modelPool(context)) }
    var loading by remember { mutableStateOf(false) }
    var showPermissionDialog by remember { mutableStateOf(false) }
    var providerMenu by remember { mutableStateOf(false) }
    var modelMenu by remember { mutableStateOf(false) }
    var cooldown by remember { mutableIntStateOf(AppPrefs.cooldown(context)) }
    var statusTick by remember { mutableIntStateOf(0) }
    val permissionGranted = remember(statusTick) {
        Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty().contains(context.packageName)
    }

    fun saveSettings() {
        AppPrefs.setEnabled(context, enabled)
        AppPrefs.setAiEnabled(context, aiEnabled)
        AppPrefs.setReply(context, reply)
        AppPrefs.setProvider(context, provider)
        AppPrefs.setModel(context, model)
        AppPrefs.setModelPool(context, models)
        AppPrefs.setInstruction(context, instruction)
        AppPrefs.saveApiKey(context, apiKey)
        AppPrefs.setCooldown(context, cooldown)
    }

    if (showPermissionDialog) {
        AlertDialog(
            onDismissRequest = { showPermissionDialog = false },
            title = { Text("Allow notification access?") },
            text = { Text("This app needs notification access to detect incoming WhatsApp and WhatsApp Business messages and use their built-in quick-reply action. Notification text is sent to your selected AI provider only when AI mode is enabled. You can revoke access anytime in Android Settings.") },
            confirmButton = { TextButton(onClick = {
                showPermissionDialog = false
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }) { Text("Continue to Settings") } },
            dismissButton = { TextButton(onClick = { showPermissionDialog = false }) { Text("Not now") } }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(Ink),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF174B37), Color(0xFF0C2119))), RoundedCornerShape(28.dp)).padding(22.dp)) {
                Text("S A N D E E P   •   L A B S", color = Mint, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(12.dp))
                Text("WhatsApp\nAI AutoReply", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold, color = Color.White)
                Spacer(Modifier.height(8.dp))
                Text("Your messages. Your rules. Your AI.", color = Muted)
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = if (permissionGranted) Color(0xFF174A36) else Color(0xFF49351A), shape = RoundedCornerShape(50)) {
                        Text(if (permissionGranted) "  NOTIFICATIONS CONNECTED  " else "  PERMISSION REQUIRED  ", color = if (permissionGranted) Mint else Color(0xFFFFD18A), modifier = Modifier.padding(8.dp), style = MaterialTheme.typography.labelSmall)
                    }
                    Spacer(Modifier.weight(1f))
                    Text("v1.1.0", color = Muted, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        item {
            SectionCard("AUTOMATION") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Auto responder", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("One reply per unique incoming message", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = enabled, onCheckedChange = {
                        enabled = it
                        AppPrefs.setEnabled(context, it)
                        if (it && !permissionGranted) showPermissionDialog = true
                    })
                }
                Button(onClick = { showPermissionDialog = true }, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = if (permissionGranted) Color(0xFF214B3A) else Mint, contentColor = if (permissionGranted) Mint else Ink)) {
                    Text(if (permissionGranted) "Manage notification access" else "Grant notification access")
                }
                Text("Supported: WhatsApp and WhatsApp Business", color = Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            SectionCard("QUICK REPLY") {
                OutlinedTextField(value = reply, onValueChange = { reply = it }, label = { Text("Fallback auto-reply") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                Text("Used when AI is off or unavailable.", color = Muted, style = MaterialTheme.typography.bodySmall)
                Text("Reply cooldown: $cooldown minutes", color = Color.White)
                Slider(value = cooldown.toFloat(), onValueChange = { cooldown = it.toInt() }, valueRange = 1f..240f)
            }
        }
        item {
            SectionCard("AI REPLY ENGINE") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Race all loaded models", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("First valid response wins • up to 11 models in parallel", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = aiEnabled, onCheckedChange = { aiEnabled = it; AppPrefs.setAiEnabled(context, it) })
                }
                Box {
                    OutlinedButton(onClick = { providerMenu = true }, modifier = Modifier.fillMaxWidth()) { Text("Provider: $provider") }
                    DropdownMenu(expanded = providerMenu, onDismissRequest = { providerMenu = false }) {
                        AiReplyClient.providers.forEach { p -> DropdownMenuItem(text = { Text(p.name) }, onClick = {
                            provider = p.name; model = p.defaultModel; models = emptyList(); AppPrefs.setModelPool(context, emptyList()); providerMenu = false
                        }) }
                    }
                }
                OutlinedTextField(value = apiKey, onValueChange = { apiKey = it }, label = { Text("$provider API key") },
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), singleLine = true)
                TextButton(onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(AiReplyClient.provider(provider).keyUrl)))
                }) { Text("Get $provider API key ↗") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = {
                        if (apiKey.isBlank()) Toast.makeText(context, "Add your API key first", Toast.LENGTH_SHORT).show()
                        else {
                            loading = true
                            scope.launch {
                                val result = withContext(Dispatchers.IO) { runCatching { AiReplyClient.fetchModels(provider, apiKey) } }
                                loading = false
                                result.onSuccess { list ->
                                    models = list.take(11)
                                    AppPrefs.setModelPool(context, models)
                                    if (models.isNotEmpty() && model !in models) model = models.first()
                                    Toast.makeText(context, "Loaded ${models.size} models for parallel speed test", Toast.LENGTH_SHORT).show()
                                }.onFailure { Toast.makeText(context, it.message ?: "Could not load models", Toast.LENGTH_LONG).show() }
                            }
                        }
                    }, enabled = !loading) { Text(if (loading) "Loading…" else "Refresh models") }
                    Spacer(Modifier.width(8.dp))
                    Text("${models.size} racing", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
                Text("Fastest model last used: ${AppPrefs.lastRace(context)}", color = Mint, style = MaterialTheme.typography.bodySmall)
                if (models.isNotEmpty()) {
                    Text("Models included in race (first 11):", color = Muted, style = MaterialTheme.typography.bodySmall)
                    models.forEach { Text("• $it", color = Muted, style = MaterialTheme.typography.bodySmall) }
                } else OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Fallback model ID") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(value = instruction, onValueChange = { instruction = it }, label = { Text("AI instructions") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                Text("Your key is encrypted on this device. The incoming message is sent to every selected model provider in parallel. Up to 11 requests can be billed for one message. Only the first valid reply is sent; other replies are ignored.", color = Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            Button(onClick = {
                saveSettings()
                Toast.makeText(context, "Settings saved on this device", Toast.LENGTH_SHORT).show()
            }, modifier = Modifier.fillMaxWidth().height(54.dp), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Ink)) {
                Text("SAVE SETTINGS", fontWeight = FontWeight.Bold)
            }
        }
        item {
            Text("Replies depend on WhatsApp exposing a notification quick-reply action. Some message types, privacy settings, or device versions may not expose one. Test with a trusted contact before relying on automation.", color = Muted, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/chsandeep829-bot/WhatsApp-AI-AutoReply"))) }) { Text("GitHub project ↗") }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(22.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, color = Mint, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        content()
    }
}
