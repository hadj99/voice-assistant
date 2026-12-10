package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.UserSettings
import com.example.voice.VoskModelStatus

@Composable
fun SettingsScreen(
    settings: UserSettings,
    voskModelStatus: VoskModelStatus,
    isOnDeviceAndroidAsrSupported: Boolean,
    availableVoices: List<String>,
    modelImportMessage: String?,
    onToggleOfflineAsr: (Boolean) -> Unit,
    onImportVoskModel: (Uri) -> Unit,
    onDismissImportMessage: () -> Unit,
    onToggleWakeWord: (Boolean) -> Unit,
    onUpdateWakePhrase: (String) -> Unit,
    onUpdateTtsSpeed: (Float) -> Unit,
    onSelectTtsVoice: (String?) -> Unit,
    onTestTtsVoice: () -> Unit,
    onOpenOnboarding: () -> Unit,
    onClearHistory: () -> Unit,
    onPanicStop: () -> Unit
) {
    var wakeInput by remember(settings.wakePhrase) { mutableStateOf(settings.wakePhrase) }
    var voiceDropdownOpen by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    val checklistState = remember { mutableStateMapOf<String, Boolean>() }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) onImportVoskModel(uri)
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 700.dp)
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Spacer(Modifier.height(6.dp)) }

            item {
                Text("Settings & Diagnostics", style = MaterialTheme.typography.headlineMedium)
            }

            // Offline ASR Card
            item {
                SettingsCard(title = "Speech Recognition Mode") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Offline ASR Mode", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Uses local Vosk (if model imported) or Android 12+ on-device recognizer. Default SpeechRecognizer may use Google/device services.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.offlineAsrEnabled,
                            onCheckedChange = onToggleOfflineAsr,
                            modifier = Modifier.testTag("offline_asr_switch")
                        )
                    }

                    Text(
                        text = "Vosk model: ${voskModelStatus.name} • Android on-device ASR: ${if (isOnDeviceAndroidAsrSupported) "Supported" else "Unavailable"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )

                    OutlinedButton(
                        onClick = { folderPicker.launch(null) },
                        modifier = Modifier.fillMaxWidth().testTag("import_vosk_button")
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                        Spacer(Modifier.padding(4.dp))
                        Text("Import Unpacked Vosk Model Folder")
                    }

                    if (!modelImportMessage.isNullOrBlank()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                modelImportMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onDismissImportMessage) { Text("OK") }
                        }
                    }
                }
            }

            // Wake Word & Background Trade-offs
            item {
                SettingsCard(title = "Background Wake Phrase") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Require Wake Phrase", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Gates background commands behind a wake phrase to avoid false triggers. Background listening increases battery use and may encounter OS/speech timeouts.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.wakeWordEnabled,
                            onCheckedChange = onToggleWakeWord,
                            modifier = Modifier.testTag("wake_word_switch")
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = wakeInput,
                            onValueChange = { wakeInput = it },
                            label = { Text("Wake phrase") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("wake_phrase_input")
                        )
                        Button(onClick = { onUpdateWakePhrase(wakeInput) }) {
                            Text("Save")
                        }
                    }
                }
            }

            // TTS Speed & Voice
            item {
                SettingsCard(title = "Text-to-Speech Replies") {
                    Text(
                        text = "Speech Speed: ${"%.2f".format(settings.ttsSpeed)}x",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Slider(
                        value = settings.ttsSpeed,
                        onValueChange = onUpdateTtsSpeed,
                        valueRange = 0.7f..1.6f,
                        modifier = Modifier.testTag("tts_speed_slider")
                    )

                    Box {
                        OutlinedButton(
                            onClick = { voiceDropdownOpen = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Voice: ${settings.ttsVoiceName ?: "System Default"}")
                        }
                        DropdownMenu(
                            expanded = voiceDropdownOpen,
                            onDismissRequest = { voiceDropdownOpen = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("System Default") },
                                onClick = {
                                    onSelectTtsVoice(null)
                                    voiceDropdownOpen = false
                                }
                            )
                            availableVoices.forEach { voiceName ->
                                DropdownMenuItem(
                                    text = { Text(voiceName) },
                                    onClick = {
                                        onSelectTtsVoice(voiceName)
                                        voiceDropdownOpen = false
                                    }
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = onTestTtsVoice,
                        modifier = Modifier.fillMaxWidth().testTag("test_tts_button")
                    ) {
                        Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null)
                        Spacer(Modifier.padding(4.dp))
                        Text("Test Voice Reply")
                    }
                }
            }

            // Safety, Permissions, Delete History, Panic Stop
            item {
                SettingsCard(title = "Safety & Controls") {
                    OutlinedButton(
                        onClick = onOpenOnboarding,
                        modifier = Modifier.fillMaxWidth().testTag("open_permissions_setup_button")
                    ) {
                        Icon(Icons.Rounded.Security, contentDescription = null)
                        Spacer(Modifier.padding(4.dp))
                        Text("Permissions & Privacy Disclosures")
                    }

                    OutlinedButton(
                        onClick = { showClearDialog = true },
                        modifier = Modifier.fillMaxWidth().testTag("delete_history_button")
                    ) {
                        Icon(Icons.Rounded.DeleteForever, contentDescription = null)
                        Spacer(Modifier.padding(4.dp))
                        Text("Delete Command History")
                    }

                    Button(
                        onClick = onPanicStop,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("settings_panic_stop_button")
                    ) {
                        Icon(Icons.Rounded.PanTool, contentDescription = null)
                        Spacer(Modifier.padding(4.dp))
                        Text("PANIC STOP ALL LISTENING & TTS")
                    }
                }
            }

            // Interactive Verification Test Checklist
            item {
                SettingsCard(title = "Test Checklist") {
                    val phrases = listOf(
                        "open Spotify",
                        "play",
                        "next",
                        "scroll down twice",
                        "type this in Notes",
                        "text John I'm late",
                        "call Mom",
                        "set a timer for 10 minutes",
                        "open Instagram",
                        "search john",
                        "comment nice setup",
                        "open TikTok",
                        "next video",
                        "confirm"
                    )
                    phrases.forEach { phrase ->
                        val checked = checklistState[phrase] ?: false
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { checklistState[phrase] = !checked }
                                .padding(vertical = 2.dp)
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { checklistState[phrase] = it }
                            )
                            Text(phrase, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            // Honest Limitations
            item {
                SettingsCard(title = "Honest Limitations") {
                    Text(
                        text = "• Only configured local grammar commands and user aliases work — this app contains zero LLM/AI and cannot understand arbitrary open-ended conversation.\n" +
                            "• Instagram and TikTok UI automation relies on Accessibility node labels and screen gestures; app updates from Meta or ByteDance may change layouts and break specific steps.\n" +
                            "• Background wake-word listening keeps a microphone foreground service active, which increases battery usage and may encounter OS/SpeechRecognizer silence timeouts.\n" +
                            "• Default Android SpeechRecognizer may use Google/device speech services unless Offline ASR (Vosk model or Android 12+ on-device ASR) is enabled.\n" +
                            "• Designed for personal/sideloaded Android use; iOS does not allow third-party apps to perform universal cross-app Accessibility automation.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item { Spacer(Modifier.height(20.dp)) }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Delete Command History?") },
            text = { Text("This permanently deletes all local command history stored on this device.") },
            confirmButton = {
                Button(
                    onClick = {
                        onClearHistory()
                        showClearDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    com.example.ui.components.GlassCockpitCard(cornerRadius = 18.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}
