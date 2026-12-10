package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.ui.components.GlassCockpitCard

@Composable
fun OnboardingScreen(
    isAccessibilityEnabled: Boolean,
    isNotificationListenerEnabled: Boolean,
    onContinue: () -> Unit,
    onRefreshTargets: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var permissionTick by remember { mutableIntStateOf(0) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionTick++
                onRefreshTargets()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        permissionTick++
        onRefreshTargets()
    }

    val micGranted = remember(permissionTick) { hasPerm(context, Manifest.permission.RECORD_AUDIO) }
    val overlayGranted = remember(permissionTick) { Settings.canDrawOverlays(context) }
    val callGranted = remember(permissionTick) { hasPerm(context, Manifest.permission.CALL_PHONE) }
    val smsGranted = remember(permissionTick) { hasPerm(context, Manifest.permission.SEND_SMS) }
    val contactsGranted = remember(permissionTick) { hasPerm(context, Manifest.permission.READ_CONTACTS) }
    val postNotifGranted = remember(permissionTick) {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            hasPerm(context, Manifest.permission.POST_NOTIFICATIONS)
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(156.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                        RoundedCornerShape(22.dp)
                    )
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_voice_pilot_hero),
                    contentDescription = "VoicePilot Local cockpit waveform banner",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Surface(
                    color = MaterialTheme.colorScheme.background.copy(alpha = 0.78f),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(
                            text = "VoicePilot Local",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Deterministic rule-based voice control • Zero cloud AI",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }

            GlassCockpitCard(
                borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f),
                containerBrush = Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                        MaterialTheme.colorScheme.surface
                    )
                )
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Privacy & Service Disclosures",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "• AccessibilityService: Used strictly locally for your personal automation (tapping, scrolling, drafting). Never reads or types into password, payment, or banking fields.\n" +
                                "• Background Listen + Top Bar: Minimizes to your Home screen, displays a big top transcript HUD bar and ongoing notification with Stop button. Never records silently.\n" +
                                "• Default SpeechRecognizer may use Google/device services unless Offline ASR (Vosk or Android on-device) is enabled.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            Button(
                onClick = {
                    val toRequest = buildList {
                        add(Manifest.permission.RECORD_AUDIO)
                        add(Manifest.permission.CALL_PHONE)
                        add(Manifest.permission.SEND_SMS)
                        add(Manifest.permission.READ_CONTACTS)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }.toTypedArray()
                    permLauncher.launch(toRequest)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("grant_runtime_permissions_button")
            ) {
                Text("Grant Voice, Call, SMS & Contact Permissions")
            }

            PermissionRowCard(
                icon = Icons.Rounded.Mic,
                title = "Microphone (Required for Voice)",
                reason = "Captures your spoken commands for Push-to-Talk and top-bar background listening.",
                granted = micGranted,
                buttonLabel = if (micGranted) "Granted" else "Allow Mic",
                testTag = "perm_mic_button",
                onClick = { permLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO)) }
            )

            PermissionRowCard(
                icon = Icons.Rounded.Layers,
                title = "Floating Top Bar (Display Over Apps)",
                reason = "Shows the big live listening & transcript bar at the top of your screen when background listening exits the app.",
                granted = overlayGranted,
                buttonLabel = if (overlayGranted) "Enabled" else "Allow Top Bar",
                testTag = "perm_overlay_button",
                onClick = {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                }
            )

            PermissionRowCard(
                icon = Icons.Rounded.AccessibilityNew,
                title = "Accessibility Control (Recommended)",
                reason = "Enables Back, Home, Recents, scrolling, tapping buttons, typing safely, and Instagram/TikTok flows.",
                granted = isAccessibilityEnabled,
                buttonLabel = if (isAccessibilityEnabled) "Enabled" else "Open Settings",
                testTag = "perm_accessibility_button",
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            )

            PermissionRowCard(
                icon = Icons.Rounded.NotificationsActive,
                title = "Notification Reader & Alerts",
                reason = "Supports \"read notifications\" (with OTP/card redaction) and visible background listening notifications.",
                granted = isNotificationListenerEnabled && postNotifGranted,
                buttonLabel = if (isNotificationListenerEnabled) "Enabled" else "Listener Settings",
                testTag = "perm_notifications_button",
                onClick = {
                    if (!postNotifGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        permLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                    } else {
                        context.startActivity(
                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            )

            PermissionRowCard(
                icon = Icons.Rounded.Call,
                title = "Phone Calls",
                reason = "Places calls via official Android call intent (always confirms unless you say \"call now\").",
                granted = callGranted,
                buttonLabel = if (callGranted) "Granted" else "Allow Calls",
                testTag = "perm_call_button",
                onClick = { permLauncher.launch(arrayOf(Manifest.permission.CALL_PHONE)) }
            )

            PermissionRowCard(
                icon = Icons.Rounded.Sms,
                title = "SMS Messaging",
                reason = "Sends SMS via SmsManager only after reading back your exact message and confirming.",
                granted = smsGranted,
                buttonLabel = if (smsGranted) "Granted" else "Allow SMS",
                testTag = "perm_sms_button",
                onClick = { permLauncher.launch(arrayOf(Manifest.permission.SEND_SMS)) }
            )

            PermissionRowCard(
                icon = Icons.Rounded.Contacts,
                title = "Contacts Lookup",
                reason = "Matches spoken contact names locally with Levenshtein fuzzy matching.",
                granted = contactsGranted,
                buttonLabel = if (contactsGranted) "Granted" else "Allow Contacts",
                testTag = "perm_contacts_button",
                onClick = { permLauncher.launch(arrayOf(Manifest.permission.READ_CONTACTS)) }
            )

            Spacer(modifier = Modifier.height(6.dp))

            Button(
                onClick = onContinue,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("onboarding_continue_button")
            ) {
                Text("Enter VoicePilot Cockpit", style = MaterialTheme.typography.titleMedium)
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@Composable
private fun PermissionRowCard(
    icon: ImageVector,
    title: String,
    reason: String,
    granted: Boolean,
    buttonLabel: String,
    testTag: String,
    onClick: () -> Unit
) {
    GlassCockpitCard(
        borderColor = if (granted) {
            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.outline.copy(alpha = 0.42f)
        },
        cornerRadius = 16.dp
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                color = if (granted) {
                    MaterialTheme.colorScheme.tertiaryContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (granted) Icons.Rounded.CheckCircle else icon,
                        contentDescription = null,
                        tint = if (granted) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    reason,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(
                onClick = onClick,
                modifier = Modifier.testTag(testTag)
            ) {
                Text(buttonLabel)
            }
        }
    }
}

private fun hasPerm(context: Context, permission: String): Boolean {
    return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
