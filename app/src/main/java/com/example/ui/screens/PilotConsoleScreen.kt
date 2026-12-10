package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.local.CommandHistoryEntity
import com.example.data.local.UserSettings
import com.example.engine.EngineState
import com.example.engine.PilotUiState
import com.example.ui.components.GlassCockpitCard
import com.example.ui.components.VoiceReactorOrb
import com.example.voice.ActiveAsrBackend

@Composable
fun PilotConsoleScreen(
    pilotState: PilotUiState,
    settings: UserSettings,
    history: List<CommandHistoryEntity>,
    partialTranscript: String,
    rmsDb: Float,
    isBackgroundRunning: Boolean,
    isAccessibilityConnected: Boolean,
    prefillText: String,
    onClearPrefill: () -> Unit,
    onPushToTalk: () -> Unit,
    onStopListening: () -> Unit,
    onPanicStop: () -> Unit,
    onToggleBackground: (Boolean) -> Unit,
    onSubmitText: (String) -> Unit,
    onConfirmPending: () -> Unit,
    onCancelPending: () -> Unit,
    onAcceptDisambiguation: () -> Unit,
    onRejectDisambiguation: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var commandInput by rememberSaveable(prefillText) { mutableStateOf(prefillText) }
    var showOverlayPrompt by remember { mutableStateOf(false) }
    var overlayTick by remember { mutableIntStateOf(0) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                overlayTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val canDrawOverlay = remember(overlayTick) { Settings.canDrawOverlays(context) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onPushToTalk()
    }

    val bgPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (Settings.canDrawOverlays(context)) {
                onToggleBackground(true)
            } else {
                showOverlayPrompt = true
            }
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item { Spacer(modifier = Modifier.height(6.dp)) }

            // Sleek Cockpit Status Strip
            item {
                CockpitStatusStrip(
                    pilotState = pilotState,
                    isBackgroundRunning = isBackgroundRunning,
                    isAccessibilityConnected = isAccessibilityConnected,
                    canDrawOverlay = canDrawOverlay,
                    onPanicStop = onPanicStop
                )
            }

            // Disambiguation HUD Card
            item {
                AnimatedVisibility(visible = pilotState.disambiguationPrompt != null) {
                    val prompt = pilotState.disambiguationPrompt
                    if (prompt != null) {
                        ConfirmationHudCard(
                            title = "Clarify Target",
                            body = prompt.question,
                            draftPreview = "Suggested: ${prompt.suggestedLabel}",
                            confirmLabel = "Yes, ${prompt.suggestedLabel}",
                            onConfirm = onAcceptDisambiguation,
                            onCancel = onRejectDisambiguation,
                            confirmTag = "disambiguation_yes_button",
                            cancelTag = "disambiguation_no_button"
                        )
                    }
                }
            }

            // Confirmation Gate HUD Card
            item {
                AnimatedVisibility(visible = pilotState.pendingAction != null) {
                    val pending = pilotState.pendingAction
                    if (pending != null) {
                        ConfirmationHudCard(
                            title = "Confirmation Required",
                            body = pending.summaryPrompt,
                            draftPreview = pending.exactDraftText?.let { "Exact text: \"$it\"" }
                                ?: pending.targetLabel?.let { "Target: $it" },
                            confirmLabel = "Confirm / Send",
                            onConfirm = onConfirmPending,
                            onCancel = onCancelPending,
                            confirmTag = "confirm_action_button",
                            cancelTag = "cancel_action_button"
                        )
                    }
                }
            }

            // Centerpiece Voice Reactor Deck + Background Top Bar Toggle
            item {
                VoiceReactorDeck(
                    pilotState = pilotState,
                    rmsDb = rmsDb,
                    partialTranscript = partialTranscript,
                    isBackgroundRunning = isBackgroundRunning,
                    canDrawOverlay = canDrawOverlay,
                    wakeWordEnabled = settings.wakeWordEnabled,
                    wakePhrase = settings.wakePhrase,
                    offlineAsrEnabled = settings.offlineAsrEnabled,
                    onMicClick = {
                        if (pilotState.engineState == EngineState.LISTENING) {
                            onStopListening()
                        } else {
                            val hasMic = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasMic) onPushToTalk()
                            else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    onToggleBackground = { wantEnable ->
                        if (wantEnable) {
                            val hasMic = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (!hasMic) {
                                bgPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            } else if (!Settings.canDrawOverlays(context)) {
                                showOverlayPrompt = true
                            } else {
                                onToggleBackground(true)
                            }
                        } else {
                            onToggleBackground(false)
                        }
                    },
                    onStopAll = onPanicStop
                )
            }

            // Text Command Fallback Dock
            item {
                GlassCockpitCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Terminal,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text("Command Console", style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = commandInput,
                            onValueChange = { commandInput = it },
                            placeholder = { Text("Type command (e.g. open Spotify, scroll down twice)…") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    if (commandInput.isNotBlank()) {
                                        onSubmitText(commandInput)
                                        commandInput = ""
                                        onClearPrefill()
                                    }
                                }
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("text_command_input")
                        )
                        IconButton(
                            onClick = {
                                if (commandInput.isNotBlank()) {
                                    onSubmitText(commandInput)
                                    commandInput = ""
                                    onClearPrefill()
                                }
                            },
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            MaterialTheme.colorScheme.primary,
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.78f)
                                        )
                                    )
                                )
                                .testTag("text_command_send_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                contentDescription = "Run text command",
                                tint = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            "open Settings",
                            "scroll down twice",
                            "set a timer for 10 minutes",
                            "text John I'm late",
                            "read notifications"
                        ).forEach { sample ->
                            AssistChip(
                                onClick = { onSubmitText(sample) },
                                label = { Text(sample, style = MaterialTheme.typography.labelMedium) }
                            )
                        }
                    }
                }
            }

            // Parser Telemetry Card
            item {
                GlassCockpitCard(cornerRadius = 18.dp) {
                    Text("Live Parser Telemetry", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    TelemetryRow("Transcript", pilotState.rawTranscript.ifBlank { "—" })
                    TelemetryRow("Normalized", pilotState.normalizedCommand.ifBlank { "—" })
                    TelemetryRow("Intent", pilotState.matchedIntentLabel.ifBlank { "—" })
                    TelemetryRow("Reply", pilotState.spokenReply.ifBlank { "—" })
                    if (pilotState.errorDetail.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = pilotState.errorDetail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            // Command History Timeline
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Execution Timeline", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "${history.size} logged",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (history.isEmpty()) {
                item {
                    GlassCockpitCard(cornerRadius = 16.dp) {
                        Text(
                            text = "No commands executed yet. Tap the orb above, toggle Background Listen to float the top listening bar, or type a command.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(history.take(12), key = { it.id }) { entry ->
                    HistoryRowCard(entry)
                }
            }

            item { Spacer(modifier = Modifier.height(22.dp)) }
        }
    }

    if (showOverlayPrompt) {
        AlertDialog(
            onDismissRequest = { showOverlayPrompt = false },
            title = { Text("Enable Floating Top Listening Bar") },
            text = {
                Text(
                    "To display the big live listening & transcript bar at the top of your screen after VoicePilot exits to Home, allow \"Display over other apps\"."
                )
            },
            confirmButton = {
                Button(onClick = {
                    showOverlayPrompt = false
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                }) {
                    Text("Allow Top Bar")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showOverlayPrompt = false
                    onToggleBackground(true)
                }) {
                    Text("Start Without Top Bar")
                }
            }
        )
    }
}

@Composable
private fun CockpitStatusStrip(
    pilotState: PilotUiState,
    isBackgroundRunning: Boolean,
    isAccessibilityConnected: Boolean,
    canDrawOverlay: Boolean,
    onPanicStop: () -> Unit
) {
    val stateColor = when (pilotState.engineState) {
        EngineState.IDLE -> MaterialTheme.colorScheme.primary
        EngineState.LISTENING, EngineState.MATCHING, EngineState.ACTING -> MaterialTheme.colorScheme.primary
        EngineState.DISAMBIGUATING, EngineState.CONFIRMING -> MaterialTheme.colorScheme.secondary
        EngineState.SUCCESS -> MaterialTheme.colorScheme.tertiary
        EngineState.FAILED -> MaterialTheme.colorScheme.error
    }

    GlassCockpitCard(borderColor = stateColor.copy(alpha = 0.55f)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(stateColor)
                )
                Text(
                    text = pilotState.engineState.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = stateColor,
                    modifier = Modifier.testTag("engine_state_badge")
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                pilotState.sessionContext.activeAppName?.let { app ->
                    StatusPill(
                        label = app,
                        bg = MaterialTheme.colorScheme.primaryContainer,
                        fg = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                StatusPill(
                    label = if (canDrawOverlay) "HUD ON" else "HUD OFF",
                    bg = if (canDrawOverlay) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    fg = if (canDrawOverlay) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                )
                StatusPill(
                    label = if (isAccessibilityConnected) "ACC ON" else "ACC OFF",
                    bg = if (isAccessibilityConnected) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.errorContainer,
                    fg = if (isAccessibilityConnected) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }

        if (pilotState.engineState == EngineState.LISTENING ||
            pilotState.engineState == EngineState.CONFIRMING ||
            pilotState.engineState == EngineState.ACTING ||
            isBackgroundRunning
        ) {
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onPanicStop,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("panic_stop_banner_button")
            ) {
                Icon(Icons.Rounded.PanTool, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("STOP / CANCEL ALL")
            }
        }
    }
}

@Composable
private fun StatusPill(
    label: String,
    bg: androidx.compose.ui.graphics.Color,
    fg: androidx.compose.ui.graphics.Color
) {
    Surface(color = bg, shape = RoundedCornerShape(8.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun VoiceReactorDeck(
    pilotState: PilotUiState,
    rmsDb: Float,
    partialTranscript: String,
    isBackgroundRunning: Boolean,
    canDrawOverlay: Boolean,
    wakeWordEnabled: Boolean,
    wakePhrase: String,
    offlineAsrEnabled: Boolean,
    onMicClick: () -> Unit,
    onToggleBackground: (Boolean) -> Unit,
    onStopAll: () -> Unit
) {
    val isListening = pilotState.engineState == EngineState.LISTENING

    GlassCockpitCard(cornerRadius = 24.dp) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = when {
                    isListening -> "Listening… speak a configured command"
                    isBackgroundRunning && wakeWordEnabled -> "Top Bar Active • Say \"$wakePhrase\""
                    isBackgroundRunning -> "Top Bar Active • Always-on commands"
                    else -> "VoicePilot Reactor"
                },
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )

            VoiceReactorOrb(
                isListening = isListening,
                rmsDb = rmsDb,
                accentColor = MaterialTheme.colorScheme.primary,
                onClick = onMicClick
            )

            // Live Speech-to-Text Readout inside app too
            Surface(
                color = MaterialTheme.colorScheme.background.copy(alpha = 0.65f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = when {
                        partialTranscript.isNotBlank() -> "“$partialTranscript”"
                        pilotState.rawTranscript.isNotBlank() -> "“${pilotState.rawTranscript}”"
                        else -> "Live transcript appears here as you speak…"
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (partialTranscript.isNotBlank() || pilotState.rawTranscript.isNotBlank()) {
                        MaterialTheme.colorScheme.onBackground
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                )
            }

            // Background Listen + Exit to Top Bar Toggle
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = if (isBackgroundRunning) Icons.Rounded.GraphicEq else Icons.Rounded.Layers,
                        contentDescription = null,
                        tint = if (isBackgroundRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Background Listen + Top Bar", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (canDrawOverlay) {
                                "Exits app & floats live transcript bar at top"
                            } else {
                                "Requires 'Display over other apps' for top bar"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = isBackgroundRunning,
                        onCheckedChange = onToggleBackground,
                        modifier = Modifier.testTag("background_listen_switch")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val backendLabel = when {
                    pilotState.activeAsrBackend == ActiveAsrBackend.VOSK_OFFLINE -> "ASR: Vosk Offline"
                    pilotState.activeAsrBackend == ActiveAsrBackend.ANDROID_ON_DEVICE -> "ASR: Android On-Device"
                    offlineAsrEnabled -> "ASR: Offline Mode"
                    else -> "ASR: Android SpeechRecognizer"
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Rounded.Hearing,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = backendLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(
                    onClick = onStopAll,
                    modifier = Modifier.testTag("stop_cancel_button")
                ) {
                    Text("Stop / Cancel")
                }
            }
        }
    }
}

@Composable
private fun ConfirmationHudCard(
    title: String,
    body: String,
    draftPreview: String?,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    confirmTag: String,
    cancelTag: String
) {
    GlassCockpitCard(
        borderColor = MaterialTheme.colorScheme.secondary,
        containerBrush = Brush.verticalGradient(
            listOf(
                MaterialTheme.colorScheme.secondaryContainer,
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
            )
        )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSecondaryContainer
        )
        if (!draftPreview.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = draftPreview,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag(cancelTag)
            ) {
                Icon(Icons.Rounded.Cancel, contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text("Cancel")
            }
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag(confirmTag)
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text(confirmLabel)
            }
        }
    }
}

@Composable
private fun TelemetryRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "$label:",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 88.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun HistoryRowCard(entry: CommandHistoryEntity) {
    val badgeColor = when (entry.status) {
        "SUCCESS", "CONFIRMED" -> MaterialTheme.colorScheme.tertiary
        "CANCELLED" -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.error
    }
    GlassCockpitCard(cornerRadius = 16.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = entry.rawTranscript,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            Surface(
                color = badgeColor.copy(alpha = 0.16f),
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(
                    text = entry.status,
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeColor,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "${entry.matchedIntent} → ${entry.replyText}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
