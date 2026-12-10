package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesomeMotion
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.rounded.AutoAwesomeMotion
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.MainViewModel
import com.example.ui.components.CockpitBackdrop
import com.example.ui.screens.AliasesScreen
import com.example.ui.screens.CommandsScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.PilotConsoleScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.VoicePilotTheme

private enum class PilotTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    PILOT("Pilot", Icons.Rounded.Mic, Icons.Outlined.Mic, "nav_pilot"),
    COMMANDS("Commands", Icons.Rounded.AutoAwesomeMotion, Icons.Outlined.AutoAwesomeMotion, "nav_commands"),
    ALIASES("Aliases", Icons.Rounded.Translate, Icons.Outlined.Translate, "nav_aliases"),
    SETTINGS("Settings", Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VoicePilotTheme {
                VoicePilotRoot()
            }
        }
    }
}

@Composable
fun VoicePilotRoot(vm: MainViewModel = viewModel()) {
    val pilotState by vm.pilotState.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val aliases by vm.aliases.collectAsStateWithLifecycle()
    val partialTranscript by vm.partialTranscript.collectAsStateWithLifecycle()
    val rmsDb by vm.rmsDb.collectAsStateWithLifecycle()
    val availableVoices by vm.availableVoices.collectAsStateWithLifecycle()
    val voskStatus by vm.voskModelStatus.collectAsStateWithLifecycle()
    val isAccessibilityConnected by vm.isAccessibilityConnected.collectAsStateWithLifecycle()
    val isNotificationConnected by vm.isNotificationListenerConnected.collectAsStateWithLifecycle()
    val isBackgroundRunning by vm.isBackgroundServiceRunning.collectAsStateWithLifecycle()
    val modelImportMsg by vm.modelImportMessage.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(PilotTab.PILOT) }
    var forceOnboarding by rememberSaveable { mutableStateOf(false) }
    var prefillCommand by rememberSaveable { mutableStateOf("") }

    val showOnboarding = forceOnboarding || !settings.onboardingCompleted

    if (forceOnboarding) {
        BackHandler { forceOnboarding = false }
    } else if (currentTab != PilotTab.PILOT) {
        BackHandler { currentTab = PilotTab.PILOT }
    }

    val isExpandedWidth = LocalConfiguration.current.screenWidthDp >= 600

    CockpitBackdrop {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!showOnboarding && !isExpandedWidth) {
                    NavigationBar(
                        containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                    ) {
                        PilotTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
        if (showOnboarding) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                OnboardingScreen(
                    isAccessibilityEnabled = isAccessibilityConnected,
                    isNotificationListenerEnabled = isNotificationConnected,
                    onContinue = {
                        vm.completeOnboarding()
                        forceOnboarding = false
                    },
                    onRefreshTargets = vm::refreshDeviceTargets
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isExpandedWidth) {
                    NavigationRail {
                        PilotTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    when (currentTab) {
                        PilotTab.PILOT -> PilotConsoleScreen(
                            pilotState = pilotState,
                            settings = settings,
                            history = history,
                            partialTranscript = partialTranscript,
                            rmsDb = rmsDb,
                            isBackgroundRunning = isBackgroundRunning,
                            isAccessibilityConnected = isAccessibilityConnected,
                            prefillText = prefillCommand,
                            onClearPrefill = { prefillCommand = "" },
                            onPushToTalk = vm::startPushToTalk,
                            onStopListening = vm::stopListeningOnly,
                            onPanicStop = vm::panicStop,
                            onToggleBackground = vm::toggleBackgroundListening,
                            onSubmitText = vm::submitTextCommand,
                            onConfirmPending = vm::confirmPending,
                            onCancelPending = vm::cancelPending,
                            onAcceptDisambiguation = vm::acceptDisambiguation,
                            onRejectDisambiguation = vm::rejectDisambiguation
                        )

                        PilotTab.COMMANDS -> CommandsScreen(
                            commands = vm.commands,
                            onUseExample = { example ->
                                prefillCommand = example
                                currentTab = PilotTab.PILOT
                            }
                        )

                        PilotTab.ALIASES -> AliasesScreen(
                            aliases = aliases,
                            onSaveAlias = vm::saveAlias,
                            onDeleteAlias = vm::deleteAlias
                        )

                        PilotTab.SETTINGS -> SettingsScreen(
                            settings = settings,
                            voskModelStatus = voskStatus,
                            isOnDeviceAndroidAsrSupported = vm.isOnDeviceAndroidAsrSupported,
                            availableVoices = availableVoices,
                            modelImportMessage = modelImportMsg,
                            onToggleOfflineAsr = vm::setOfflineAsr,
                            onImportVoskModel = vm::importVoskModelFolder,
                            onDismissImportMessage = vm::dismissImportMessage,
                            onToggleWakeWord = vm::setWakeWordEnabled,
                            onUpdateWakePhrase = vm::setWakePhrase,
                            onUpdateTtsSpeed = vm::setTtsSpeed,
                            onSelectTtsVoice = vm::setTtsVoice,
                            onTestTtsVoice = vm::testTtsVoice,
                            onOpenOnboarding = { forceOnboarding = true },
                            onClearHistory = vm::clearHistory,
                            onPanicStop = vm::panicStop
                        )
                    }
                }
            }
        }
        }
    }
}
