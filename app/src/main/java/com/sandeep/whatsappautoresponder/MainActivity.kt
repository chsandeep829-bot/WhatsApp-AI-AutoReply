package com.sandeep.whatsappautoresponder

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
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
import org.json.JSONObject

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

private fun parseProviderKeys(raw: String, provider: String): List<String> {
    val input = raw.trim()
    if (input.isBlank()) return emptyList()

    // Accept environment-style input, e.g. GROQ_API_KEYS=key1,key2,key3.
    // If both provider lines are pasted, save only the currently selected provider.
    val expectedEnvName = when (provider) {
        "Groq" -> "GROQ_API_KEYS"
        "Sandeep AI Gateway" -> "SANDEEP_AI_GATEWAY_API_KEYS"
        else -> "GEMINI_API_KEYS"
    }
    val envLines = input.lines().filter { line ->
        line.substringBefore("=", "").trim().endsWith("_API_KEYS", ignoreCase = true)
    }
    if (envLines.isNotEmpty()) {
        val selectedLine = envLines.firstOrNull {
            it.substringBefore("=", "").trim().equals(expectedEnvName, ignoreCase = true)
        } ?: return emptyList()
        return selectedLine.substringAfter("=", "")
            .split(Regex("[,\\r\\n]+"))
            .map { it.trim().trim('"').trim('\'') }
            .filter { it.isNotBlank() }
            .distinct()
    }

    val parsed = try {
        val json = JSONObject(input)
        val keyName = provider.lowercase().replace(" ", "") + "Keys"
        val array = json.optJSONArray(keyName) ?: json.optJSONArray("apiKeys") ?: json.optJSONArray("keys")
        if (array != null) (0 until array.length()).mapNotNull { index ->
            array.optString(index).trim().takeIf { key -> key.isNotBlank() }
        } else emptyList()
    } catch (_: Exception) {
        // Also accept comma-separated or one-key-per-line input.
        input.split(Regex("[,\\r\\n]+"))
            .map { it.trim().trim('"').trim('\'') }
            .filter { it.isNotBlank() }
    }
    return parsed.distinct()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AutoReplyScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val listState = rememberLazyListState()
    var enabled by remember { mutableStateOf(AppPrefs.enabled(context)) }
    var aiEnabled by remember { mutableStateOf(AppPrefs.aiEnabled(context)) }
    var reply by remember { mutableStateOf(AppPrefs.reply(context)) }
    var provider by remember { mutableStateOf(AppPrefs.provider(context)) }
    var model by remember { mutableStateOf(AppPrefs.model(context)) }
    var instruction by remember { mutableStateOf(AppPrefs.instruction(context)) }
    var adminPhone by remember { mutableStateOf(AppPrefs.adminPhone(context)) }
    var adminPasswordInput by remember { mutableStateOf("") }
    var apiKeyInput by remember { mutableStateOf("") }
    var savedKeyCount by remember { mutableIntStateOf(AppPrefs.apiKeys(context, provider).size) }
    var models by remember { mutableStateOf(AppPrefs.modelPool(context)) }
    var loading by remember { mutableStateOf(false) }
    var modelCheck by remember { mutableStateOf("Model availability not checked") }
    var showPermissionDialog by remember { mutableStateOf(false) }
    var providerMenu by remember { mutableStateOf(false) }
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
        AppPrefs.setAdminPhone(context, adminPhone)
    }

    if (showPermissionDialog) {
        AlertDialog(
            onDismissRequest = { showPermissionDialog = false },
            title = { Text("Allow notification access?") },
            text = { Text("Notification access lets this app read WhatsApp notifications and use their quick-reply action. When AI is enabled, message text is sent to your selected AI provider. You can revoke access in Android Settings.") },
            confirmButton = { TextButton(onClick = {
                showPermissionDialog = false
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }) { Text("Continue to Settings") } },
            dismissButton = { TextButton(onClick = { showPermissionDialog = false }) { Text("Not now") } }
        )
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = Panel) {
                Text("SANDEEP LABS", color = Mint, fontWeight = FontWeight.Bold, modifier = Modifier.padding(22.dp))
                HorizontalDivider(color = Color(0xFF284238))
                val destinations = listOf("Dashboard" to 0, "Automation" to 1, "User requests & chats" to 2, "Quick reply" to 3, "Universal profile" to 4, "AI & API keys" to 5, "Save settings" to 6, "About" to 7)
                destinations.forEach { (label, index) ->
                    NavigationDrawerItem(
                        label = { Text(label) },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close(); listState.animateScrollToItem(index) }
                        },
                        modifier = Modifier.padding(horizontal = 12.dp),
                        colors = NavigationDrawerItemDefaults.colors(unselectedTextColor = Color.White, unselectedIconColor = Mint)
                    )
                }
                Spacer(Modifier.weight(1f))
                Text("WhatsApp AI AutoReply • v1.2.0", color = Muted, modifier = Modifier.padding(20.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
    ) {
        Column(Modifier.fillMaxSize().background(Ink).statusBarsPadding().navigationBarsPadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().background(Panel).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { scope.launch { drawerState.open() } }) {
                    Text("☰", color = Mint, style = MaterialTheme.typography.headlineSmall)
                }
                Text("WhatsApp AI AutoReply", color = Color.White, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text("v1.2", color = Muted, style = MaterialTheme.typography.labelSmall)
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF174B37), Color(0xFF0C2119))), RoundedCornerShape(28.dp)).padding(22.dp)) {
                        Text("S A N D E E P   •   L A B S", color = Mint, style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.height(12.dp))
                        Text("WhatsApp\nAI AutoReply", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold, color = Color.White)
                        Spacer(Modifier.height(8.dp))
                        Text("One message. One AI reply. Smart key backup.", color = Muted)
                        Spacer(Modifier.height(18.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(color = if (permissionGranted) Color(0xFF174A36) else Color(0xFF49351A), shape = RoundedCornerShape(50)) {
                                Text(if (permissionGranted) "  NOTIFICATIONS CONNECTED  " else "  PERMISSION REQUIRED  ", color = if (permissionGranted) Mint else Color(0xFFFFD18A), modifier = Modifier.padding(8.dp), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                item {
                    SectionCard("AUTOMATION") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Auto responder", color = Color.White, fontWeight = FontWeight.SemiBold)
                                Text("Only one reply for each unique message", color = Muted, style = MaterialTheme.typography.bodySmall)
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
                    ConversationDashboard()
                }
                item {
                    SectionCard("QUICK REPLY") {
                        OutlinedTextField(value = reply, onValueChange = { reply = it }, label = { Text("Fallback auto-reply") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                        Text("Used only when AI is disabled. If AI generation fails, no generic reply is sent.", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
                item {
                    UniversalAssistantSettings()
                }
                item {
                    SectionCard("AI & API KEY VAULT") {
                        Text("ADMIN MODE • WHATSAPP COMMAND ACCESS", color = Mint, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                        OutlinedTextField(
                            value = adminPhone,
                            onValueChange = { adminPhone = it },
                            label = { Text("Admin WhatsApp phone number") },
                            placeholder = { Text("+919XXXXXXXXX") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = adminPasswordInput,
                            onValueChange = { adminPasswordInput = it },
                            label = { Text("Set / change private admin password") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Button(onClick = {
                            val digits = adminPhone.filter { it.isDigit() }
                            if (digits.length < 8) {
                                Toast.makeText(context, "Enter the admin phone number with country code", Toast.LENGTH_LONG).show()
                            } else if (adminPasswordInput.isNotBlank() && adminPasswordInput.length < 8) {
                                Toast.makeText(context, "Use an admin password with at least 8 characters", Toast.LENGTH_LONG).show()
                            } else {
                                AppPrefs.setAdminPhone(context, adminPhone)
                                if (adminPasswordInput.isNotBlank()) {
                                    AppPrefs.setAdminPassword(context, adminPasswordInput)
                                    adminPasswordInput = ""
                                }
                                AppPrefs.endAdminSession(context)
                                Toast.makeText(context, "Admin settings saved securely on this device", Toast.LENGTH_LONG).show()
                            }
                        }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Ink)) {
                            Text("SAVE ADMIN SECURITY")
                        }
                        Text(
                            if (AppPrefs.adminConfigured(context)) "Admin credentials configured • password encrypted with Android Keystore" else "Set a phone number and password to enable admin mode.",
                            color = Muted, style = MaterialTheme.typography.bodySmall
                        )
                        Text("Admin must message from the configured number. After password verification, send INSTRUCTION: followed by your new AI behavior rules. Send LOGOUT to end the 30-minute admin session. The password is never sent to the AI provider.",
                            color = Muted, style = MaterialTheme.typography.bodySmall
                        )
                        HorizontalDivider(color = Color(0xFF284238))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("AI auto-reply", color = Color.White, fontWeight = FontWeight.SemiBold)
                                Text("One model request at a time", color = Muted, style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(checked = aiEnabled, onCheckedChange = { aiEnabled = it; AppPrefs.setAiEnabled(context, it) })
                        }
                        Box {
                            OutlinedButton(onClick = { providerMenu = true }, modifier = Modifier.fillMaxWidth()) { Text("Provider: $provider") }
                            DropdownMenu(expanded = providerMenu, onDismissRequest = { providerMenu = false }) {
                                AiReplyClient.providers.forEach { p -> DropdownMenuItem(text = { Text(p.name) }, onClick = {
                                    provider = p.name
                                    model = p.defaultModel
                                    models = emptyList()
                                    AppPrefs.setModelPool(context, emptyList())
                                    savedKeyCount = AppPrefs.apiKeys(context, provider).size
                                    providerMenu = false
                                }) }
                            }
                        }
                        Text("$savedKeyCount encrypted key(s) saved on this device", color = Mint, style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(
                            value = apiKeyInput,
                            onValueChange = { apiKeyInput = it },
                            label = { Text("Paste $provider key(s) JSON") },
                            placeholder = { Text("{\"groqKeys\":[\"KEY_1\",\"KEY_2\"]}") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2,
                            maxLines = 5
                        )
                        Button(
                            onClick = {
                                val newKeys = parseProviderKeys(apiKeyInput, provider)
                                if (newKeys.isEmpty()) Toast.makeText(context, "Paste one API key or a valid keys JSON array", Toast.LENGTH_LONG).show()
                                else {
                                    AppPrefs.saveApiKeys(context, provider, newKeys)
                                    savedKeyCount = AppPrefs.apiKeys(context, provider).size
                                    apiKeyInput = ""
                                    Toast.makeText(context, "Saved $savedKeyCount encrypted API key(s). You will not need to enter them again.", Toast.LENGTH_LONG).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Ink)
                        ) { Text("SAVE API KEYS SECURELY", fontWeight = FontWeight.Bold) }
                        TextButton(onClick = {
                            AppPrefs.saveApiKeys(context, provider, emptyList())
                            savedKeyCount = 0
                            apiKeyInput = ""
                            Toast.makeText(context, "Saved API keys cleared", Toast.LENGTH_SHORT).show()
                        }) { Text("Remove saved keys", color = Color(0xFFFFB3A8)) }
                        Text(if (provider == "Sandeep AI Gateway") "Endpoint: https://sandeep-ai-gateway.fancy-sunset-3893.workers.dev/v1/chat/completions • Model: auto. Paste your gateway API key below." else "Fixed model for $provider: ${AiReplyClient.provider(provider).defaultModel}. Only this one model is used; no model list, parallel model tests, or model switching.", color = Muted, style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val key = AppPrefs.apiKeys(context, provider).firstOrNull()
                                    if (key.isNullOrBlank()) {
                                        modelCheck = "Add an API key before checking model availability."
                                    } else {
                                        loading = true
                                        modelCheck = "Checking " + AiReplyClient.provider(provider).defaultModel + "..."
                                        try {
                                            val available = withContext(Dispatchers.IO) { AiReplyClient.fetchModels(provider, key) }
                                            val required = AiReplyClient.provider(provider).defaultModel
                                            modelCheck = if (available.contains(required)) "AVAILABLE: " + required + " is listed by " + provider + "." else "NOT AVAILABLE: " + required + " was not returned by " + provider + ". Check provider access or model ID."
                                        } catch (e: Exception) {
                                            modelCheck = "CHECK FAILED: " + e.message.orEmpty().take(160)
                                        } finally { loading = false }
                                    }
                                }
                            },
                            enabled = !loading,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (loading) "CHECKING MODEL..." else "REFRESH AVAILABLE MODEL") }
                        Text(modelCheck, color = if (modelCheck.startsWith("AVAILABLE")) Mint else Muted, style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(value = instruction, onValueChange = { instruction = it }, label = { Text("AI instructions") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                        Text("Failover order: saved key 1, then key 2, and so on. Quota/auth-failed keys are paused until the next day. Only one successful AI response is sent. Keys are encrypted with Android Keystore and are never displayed after saving.", color = Muted, style = MaterialTheme.typography.bodySmall)
                        Text("Last successful key/model: ${AppPrefs.lastRace(context)}", color = Mint, style = MaterialTheme.typography.bodySmall)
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
                    SectionCard("ABOUT") {
                        Text("Native Android app. No browser wrapper. Replies require WhatsApp to expose its notification quick-reply action. Test with a trusted contact before enabling automation.", color = Muted, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/chsandeep829-bot/WhatsApp-AI-AutoReply"))) }) { Text("GitHub project ↗") }
                    }
                }
            }
        }
    }
}


@Composable
private fun ConversationDashboard() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(ConversationStore.isEnabled(context)) }
    var search by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<ConversationSummary?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    val contacts = remember(refresh, enabled) { ConversationStore.contacts(context) }
    val selectedMessages = remember(selected?.contactId, refresh) {
        selected?.let { ConversationStore.messages(context, it.contactId) }.orEmpty()
    }
    val filtered = contacts.filter {
        search.isBlank() ||
            it.contactName.contains(search, ignoreCase = true) ||
            it.lastMessage.contains(search, ignoreCase = true)
    }

    SectionCard("USER REQUESTS & CONVERSATIONS") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Save customer chats", color = Color.White, fontWeight = FontWeight.SemiBold)
                Text("Opt-in recording for incoming messages and AI replies", color = Muted, style = MaterialTheme.typography.bodySmall)
            }
            Switch(
                checked = enabled,
                onCheckedChange = {
                    enabled = it
                    ConversationStore.setEnabled(context, it)
                    refresh++
                }
            )
        }
        Text(
            "Records stay encrypted on this device. Nothing is uploaded. Admin password and admin command messages are excluded. History is automatically limited to 30 days and 1,000 messages.",
            color = Muted,
            style = MaterialTheme.typography.bodySmall
        )
        if (enabled) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${contacts.size} contacts • ${contacts.sumOf { it.messageCount }} incoming requests", color = Mint, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = { refresh++ }) { Text("Refresh") }
            }
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                label = { Text("Search contacts or requests") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            if (filtered.isEmpty()) {
                Text("No saved conversations yet. New chats will appear here after recording is enabled.", color = Muted)
            } else {
                filtered.forEach { contact ->
                    Surface(
                        modifier = Modifier.fillMaxWidth().clickable { selected = contact },
                        color = Color(0xFF17352A),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(contact.contactName, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                Text("${contact.messageCount} requests", color = Mint, style = MaterialTheme.typography.labelSmall)
                            }
                            Text(contact.lastMessage, color = Muted, maxLines = 2, style = MaterialTheme.typography.bodySmall)
                            Text(
                                java.text.DateFormat.getDateTimeInstance().format(java.util.Date(contact.lastTimestamp)),
                                color = Muted,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
            TextButton(onClick = { confirmClear = true }) {
                Text("Delete all saved conversations", color = Color(0xFFFFB3A8))
            }
        } else {
            Text("Recording is off. Turn it on to save each contact's incoming requests and the reply sent by the AI.", color = Muted)
        }
    }

    if (selected != null) {
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(selected?.contactName ?: "Conversation") },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (selectedMessages.isEmpty()) {
                        Text("No saved messages for this contact.", color = Muted)
                    } else {
                        selectedMessages.takeLast(30).forEach { message ->
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(
                                    "CUSTOMER REQUEST • " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(message.timestamp)),
                                    color = Mint,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(message.incoming, color = Color.White)
                                if (message.reply.isNotBlank()) {
                                    Text("AI REPLY", color = Mint, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                    Text(message.reply, color = Muted)
                                } else {
                                    Text(message.status, color = Muted, style = MaterialTheme.typography.labelSmall)
                                }
                                HorizontalDivider(color = Color(0xFF284238))
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { selected = null }) { Text("Close") } }
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Delete saved conversations?") },
            text = { Text("This permanently deletes all locally saved customer requests and AI replies from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    ConversationStore.clearAll(context)
                    confirmClear = false
                    selected = null
                    refresh++
                }) { Text("Delete", color = Color(0xFFFFB3A8)) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(22.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, color = Mint, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        content()
    }
}
