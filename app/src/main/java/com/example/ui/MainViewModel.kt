package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.VoicePilotApp
import com.example.data.local.CommandHistoryEntity
import com.example.data.local.UserSettings
import com.example.engine.PilotUiState
import com.example.parser.AliasRule
import com.example.parser.CommandSpec
import com.example.service.VoicePilotAccessibilityService
import com.example.service.VoicePilotForegroundService
import com.example.service.VoicePilotNotificationListenerService
import com.example.voice.VoskModelStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as VoicePilotApp

    val pilotState: StateFlow<PilotUiState> = app.pilotController.uiState

    val settings: StateFlow<UserSettings> = app.preferencesRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    val history: StateFlow<List<CommandHistoryEntity>> = app.grammarRepository.historyFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val aliases: StateFlow<List<AliasRule>> = app.grammarRepository.aliasesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val commands: List<CommandSpec> = app.grammarRepository.grammarConfig.commands

    val partialTranscript: StateFlow<String> = app.voiceCoordinator.partialText
    val rmsDb: StateFlow<Float> = app.voiceCoordinator.rmsDb
    val availableVoices: StateFlow<List<String>> = app.ttsManager.availableVoices
    val voskModelStatus: StateFlow<VoskModelStatus> = app.voskEngine.modelStatus
    val isAccessibilityConnected: StateFlow<Boolean> = VoicePilotAccessibilityService.isConnected
    val isNotificationListenerConnected: StateFlow<Boolean> = VoicePilotNotificationListenerService.isConnected
    val isBackgroundServiceRunning: StateFlow<Boolean> = VoicePilotForegroundService.isRunning

    val isOnDeviceAndroidAsrSupported: Boolean = app.voiceCoordinator.isOnDeviceAndroidRecognizerAvailable()

    private val _modelImportMessage = MutableStateFlow<String?>(null)
    val modelImportMessage: StateFlow<String?> = _modelImportMessage.asStateFlow()

    fun startPushToTalk() = app.pilotController.startPushToTalk()
    fun stopListeningOnly() = app.pilotController.stopListeningOnly()
    fun panicStop() = app.pilotController.panicStop()
    fun submitTextCommand(text: String) = app.pilotController.submitTextCommand(text)
    fun confirmPending() = app.pilotController.confirmPendingAction()
    fun cancelPending() = app.pilotController.cancelPendingAction()
    fun acceptDisambiguation() = app.pilotController.acceptDisambiguation()
    fun rejectDisambiguation() = app.pilotController.rejectDisambiguation()
    fun toggleBackgroundListening(enabled: Boolean) = app.pilotController.toggleBackgroundListening(enabled)
    fun refreshDeviceTargets() = app.pilotController.refreshDeviceTargets()

    fun saveAlias(alias: AliasRule) {
        viewModelScope.launch {
            app.grammarRepository.addOrUpdateAlias(alias)
        }
    }

    fun deleteAlias(id: Long) {
        viewModelScope.launch {
            app.grammarRepository.deleteAlias(id)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            app.grammarRepository.clearHistory()
        }
    }

    fun setOfflineAsr(enabled: Boolean) {
        viewModelScope.launch {
            app.preferencesRepository.setOfflineAsrEnabled(enabled)
        }
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        viewModelScope.launch {
            app.preferencesRepository.setWakeWordEnabled(enabled)
        }
    }

    fun setWakePhrase(phrase: String) {
        viewModelScope.launch {
            app.preferencesRepository.setWakePhrase(phrase)
        }
    }

    fun setTtsSpeed(speed: Float) {
        viewModelScope.launch {
            app.preferencesRepository.setTtsSpeed(speed)
        }
    }

    fun setTtsVoice(voiceName: String?) {
        viewModelScope.launch {
            app.preferencesRepository.setTtsVoiceName(voiceName)
        }
    }

    fun testTtsVoice() {
        app.ttsManager.speak("VoicePilot Local ready. Say a command.")
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            app.preferencesRepository.setOnboardingCompleted(true)
        }
    }

    fun importVoskModelFolder(treeUri: Uri) {
        viewModelScope.launch {
            _modelImportMessage.value = "Importing offline Vosk model…"
            val result = app.voskEngine.importModelFromTree(treeUri)
            result.onSuccess { path ->
                app.preferencesRepository.setVoskModelDirPath(path)
                _modelImportMessage.value = "Vosk offline model ready."
            }.onFailure { err ->
                _modelImportMessage.value = err.message ?: "Failed to import Vosk model."
            }
        }
    }

    fun dismissImportMessage() {
        _modelImportMessage.value = null
    }
}
