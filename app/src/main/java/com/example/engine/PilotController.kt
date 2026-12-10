package com.example.engine

import android.content.Context
import android.content.Intent
import com.example.actions.ActionExecutionResult
import com.example.actions.AndroidActionExecutor
import com.example.actions.DeviceLookupHelper
import com.example.data.local.GrammarRepository
import com.example.data.local.PreferencesRepository
import com.example.data.local.UserSettings
import com.example.parser.AliasRule
import com.example.parser.CommandParser
import com.example.parser.DisambiguationPrompt
import com.example.parser.GlobalControlAction
import com.example.parser.ParseResult
import com.example.parser.ParsedStep
import com.example.parser.PendingAction
import com.example.parser.SessionContext
import com.example.parser.SlotType
import com.example.safety.SensitiveDataRedactor
import com.example.service.VoicePilotAccessibilityService
import com.example.service.VoicePilotForegroundService
import com.example.voice.ActiveAsrBackend
import com.example.voice.TtsManager
import com.example.voice.VoiceRecognitionCoordinator
import com.example.voice.VoskAsrEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class EngineState {
    IDLE,
    LISTENING,
    MATCHING,
    DISAMBIGUATING,
    CONFIRMING,
    ACTING,
    SUCCESS,
    FAILED
}

data class PilotUiState(
    val engineState: EngineState = EngineState.IDLE,
    val rawTranscript: String = "",
    val normalizedCommand: String = "",
    val matchedIntentLabel: String = "",
    val spokenReply: String = "",
    val errorDetail: String = "",
    val pendingAction: PendingAction? = null,
    val disambiguationPrompt: DisambiguationPrompt? = null,
    val sessionContext: SessionContext = SessionContext(),
    val activeAsrBackend: ActiveAsrBackend = ActiveAsrBackend.ANDROID_SPEECH_RECOGNIZER,
    val installedAppCount: Int = 0,
    val contactCount: Int = 0
)

/**
 * Central deterministic command coordinator shared by the Jetpack Compose UI
 * and VoicePilotForegroundService.
 */
class PilotController(
    private val context: Context,
    private val grammarRepository: GrammarRepository,
    private val preferencesRepository: PreferencesRepository,
    private val ttsManager: TtsManager,
    private val voskEngine: VoskAsrEngine,
    private val voiceCoordinator: VoiceRecognitionCoordinator,
    private val lookupHelper: DeviceLookupHelper,
    private val actionExecutor: AndroidActionExecutor
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val parser = CommandParser(grammarRepository.grammarConfig)

    private var cachedAliases: List<AliasRule> = emptyList()
    private var cachedSettings: UserSettings = UserSettings()

    private val _uiState = MutableStateFlow(PilotUiState())
    val uiState: StateFlow<PilotUiState> = _uiState.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            grammarRepository.seedStarterAliasesIfEmpty()
            refreshDeviceTargets()
        }
        scope.launch {
            grammarRepository.aliasesFlow.collect { cachedAliases = it }
        }
        scope.launch {
            preferencesRepository.settingsFlow.collect { settings ->
                cachedSettings = settings
                ttsManager.applySettings(settings.ttsSpeed, settings.ttsVoiceName)
                if (settings.offlineAsrEnabled) {
                    voskEngine.loadModelIfPresent(settings.voskModelDirPath)
                }
            }
        }
        scope.launch {
            voiceCoordinator.isListening.collect { listening ->
                if (listening) {
                    _uiState.update { it.copy(engineState = EngineState.LISTENING) }
                }
            }
        }
        scope.launch {
            voiceCoordinator.activeBackend.collect { backend ->
                _uiState.update { it.copy(activeAsrBackend = backend) }
            }
        }
    }

    fun refreshDeviceTargets() {
        val apps = lookupHelper.loadInstalledLaunchableApps()
        val contacts = lookupHelper.loadContacts()
        _uiState.update {
            it.copy(installedAppCount = apps.size, contactCount = contacts.size)
        }
    }

    fun startPushToTalk() {
        _uiState.update {
            it.copy(
                engineState = EngineState.LISTENING,
                errorDetail = "",
                spokenReply = ""
            )
        }
        voiceCoordinator.startListening(
            preferOffline = cachedSettings.offlineAsrEnabled,
            onFinalResult = { transcript ->
                processUtterance(transcript, fromBackground = false)
            },
            onError = { message, _ ->
                _uiState.update {
                    it.copy(
                        engineState = EngineState.FAILED,
                        errorDetail = message,
                        spokenReply = message
                    )
                }
            }
        )
    }

    fun stopListeningOnly() {
        voiceCoordinator.stopListening()
        _uiState.update { state ->
            if (state.engineState == EngineState.LISTENING) {
                state.copy(engineState = EngineState.IDLE)
            } else {
                state
            }
        }
    }

    fun panicStop() {
        voiceCoordinator.stopListening()
        ttsManager.stop()
        VoicePilotForegroundService.stop(context)
        scope.launch {
            preferencesRepository.setBackgroundListeningActive(false)
        }
        _uiState.update {
            it.copy(
                engineState = EngineState.IDLE,
                pendingAction = null,
                disambiguationPrompt = null,
                spokenReply = "Stopped.",
                errorDetail = "",
                sessionContext = it.sessionContext.copy(
                    pendingConfirmation = null,
                    pendingDisambiguation = null
                )
            )
        }
    }

    fun toggleBackgroundListening(enable: Boolean, exitAppToHome: Boolean = true) {
        scope.launch {
            preferencesRepository.setBackgroundListeningActive(enable)
        }
        if (enable) {
            VoicePilotForegroundService.start(context)
            if (exitAppToHome) {
                val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { context.startActivity(homeIntent) }
            }
        } else {
            VoicePilotForegroundService.stop(context)
        }
    }

    fun submitTextCommand(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        processUtterance(trimmed, fromBackground = false)
    }

    fun handleBackgroundTranscript(transcript: String) {
        processUtterance(transcript, fromBackground = true)
    }

    private fun processUtterance(rawTranscript: String, fromBackground: Boolean) {
        val currentSession = updateActiveAppInContext(_uiState.value.sessionContext)
        _uiState.update {
            it.copy(
                engineState = EngineState.MATCHING,
                rawTranscript = SensitiveDataRedactor.redactForSpeech(rawTranscript),
                errorDetail = "",
                sessionContext = currentSession
            )
        }

        val apps = lookupHelper.loadInstalledLaunchableApps()
        val contacts = lookupHelper.loadContacts()
        val requireWake = fromBackground && cachedSettings.wakeWordEnabled

        val result = parser.parse(
            rawInput = rawTranscript,
            sessionContext = currentSession,
            aliases = cachedAliases,
            installedApps = apps,
            contacts = contacts,
            requireWakePhrase = requireWake,
            wakePhraseOverride = cachedSettings.wakePhrase
        )

        when (result) {
            is ParseResult.WakePhraseMissing -> {
                // Keep heard text visible on top bar while waiting for wake phrase
                _uiState.update {
                    it.copy(
                        engineState = EngineState.IDLE,
                        spokenReply = "Say \"${cachedSettings.wakePhrase}\" first to run a command."
                    )
                }
            }

            is ParseResult.GlobalControl -> {
                when (result.action) {
                    GlobalControlAction.STOP_CANCEL -> cancelOrStop(rawTranscript)
                    GlobalControlAction.CONFIRM_YES -> handleConfirmationYes(rawTranscript)
                }
            }

            is ParseResult.NeedsDisambiguation -> {
                val prompt = result.prompt
                _uiState.update {
                    it.copy(
                        engineState = EngineState.DISAMBIGUATING,
                        disambiguationPrompt = prompt,
                        pendingAction = null,
                        normalizedCommand = prompt.step.normalizedSegment,
                        matchedIntentLabel = prompt.step.intentId,
                        spokenReply = prompt.question,
                        sessionContext = it.sessionContext.copy(
                            pendingDisambiguation = prompt,
                            pendingConfirmation = null
                        )
                    )
                }
                ttsManager.speak(prompt.question)
            }

            is ParseResult.MatchedChain -> {
                executeSteps(result.steps, rawTranscript)
            }

            is ParseResult.Unmatched -> {
                val reply = "I didn't understand that command."
                _uiState.update {
                    it.copy(
                        engineState = EngineState.FAILED,
                        normalizedCommand = result.normalizedText,
                        matchedIntentLabel = "unmatched",
                        spokenReply = reply,
                        errorDetail = result.reason
                    )
                }
                ttsManager.speak(reply)
                recordHistory(rawTranscript, result.normalizedText, "unmatched", "FAILED", reply)
            }

            is ParseResult.Error -> {
                _uiState.update {
                    it.copy(
                        engineState = EngineState.FAILED,
                        spokenReply = result.message,
                        errorDetail = result.message
                    )
                }
                ttsManager.speak(result.message)
                recordHistory(rawTranscript, rawTranscript, "error", "FAILED", result.message)
            }
        }
    }

    fun confirmPendingAction() {
        handleConfirmationYes("confirm")
    }

    fun cancelPendingAction() {
        cancelOrStop("cancel")
    }

    fun acceptDisambiguation() {
        handleConfirmationYes("yes")
    }

    fun rejectDisambiguation() {
        cancelOrStop("no")
    }

    private fun handleConfirmationYes(rawTranscript: String) {
        val state = _uiState.value
        val disambig = state.disambiguationPrompt
        if (disambig != null) {
            val resolvedStep = when (disambig.slotType) {
                SlotType.APP_NAME -> disambig.step.copy(
                    resolvedApp = com.example.parser.AppTarget(
                        disambig.suggestedLabel,
                        disambig.suggestedValue
                    )
                )
                SlotType.CONTACT_NAME -> disambig.step.copy(
                    resolvedContact = com.example.parser.ContactTarget(
                        disambig.suggestedLabel,
                        disambig.suggestedValue
                    )
                )
                else -> disambig.step
            }
            _uiState.update {
                it.copy(
                    disambiguationPrompt = null,
                    sessionContext = it.sessionContext.copy(pendingDisambiguation = null)
                )
            }
            executeSteps(listOf(resolvedStep) + disambig.remainingSteps, rawTranscript)
            return
        }

        val pending = state.pendingAction
        if (pending != null) {
            _uiState.update {
                it.copy(
                    engineState = EngineState.ACTING,
                    pendingAction = null,
                    sessionContext = it.sessionContext.copy(pendingConfirmation = null)
                )
            }
            val res = actionExecutor.prepareOrExecute(
                step = pending.step,
                remainingSteps = pending.remainingSteps,
                sessionContext = state.sessionContext,
                bypassConfirmation = true
            )
            handleExecutionResult(
                result = res,
                step = pending.step,
                remainingSteps = pending.remainingSteps,
                rawTranscript = rawTranscript,
                statusOverride = "CONFIRMED"
            )
            return
        }

        val reply = "Nothing is waiting for confirmation."
        _uiState.update { it.copy(engineState = EngineState.IDLE, spokenReply = reply) }
        ttsManager.speak(reply)
    }

    private fun cancelOrStop(rawTranscript: String) {
        voiceCoordinator.stopListening()
        val hadPending = _uiState.value.pendingAction != null || _uiState.value.disambiguationPrompt != null
        val reply = if (hadPending) "Action cancelled." else "Stopped."
        _uiState.update {
            it.copy(
                engineState = EngineState.IDLE,
                pendingAction = null,
                disambiguationPrompt = null,
                spokenReply = reply,
                errorDetail = "",
                sessionContext = it.sessionContext.copy(
                    pendingConfirmation = null,
                    pendingDisambiguation = null
                )
            )
        }
        ttsManager.speak(reply)
        if (hadPending) {
            recordHistory(rawTranscript, "cancel", "global_cancel", "CANCELLED", reply)
        }
    }

    private fun executeSteps(steps: List<ParsedStep>, rawTranscript: String) {
        if (steps.isEmpty()) return
        _uiState.update { it.copy(engineState = EngineState.ACTING) }
        val first = steps.first()
        val rest = steps.drop(1)
        val res = actionExecutor.prepareOrExecute(
            step = first,
            remainingSteps = rest,
            sessionContext = _uiState.value.sessionContext,
            bypassConfirmation = false
        )
        handleExecutionResult(res, first, rest, rawTranscript)
    }

    private fun handleExecutionResult(
        result: ActionExecutionResult,
        step: ParsedStep,
        remainingSteps: List<ParsedStep>,
        rawTranscript: String,
        statusOverride: String? = null
    ) {
        when (result) {
            is ActionExecutionResult.NeedsConfirmation -> {
                _uiState.update {
                    it.copy(
                        engineState = EngineState.CONFIRMING,
                        pendingAction = result.pendingAction,
                        normalizedCommand = step.normalizedSegment,
                        matchedIntentLabel = step.intentId,
                        spokenReply = result.spokenPrompt,
                        sessionContext = it.sessionContext.copy(
                            pendingConfirmation = result.pendingAction,
                            lastIntentId = step.intentId,
                            lastDraftText = result.pendingAction.exactDraftText ?: it.sessionContext.lastDraftText
                        )
                    )
                }
                ttsManager.speak(result.spokenPrompt)
            }

            is ActionExecutionResult.Success -> {
                val updatedCtx = _uiState.value.sessionContext.copy(
                    activeAppPackage = result.activeAppPackage ?: _uiState.value.sessionContext.activeAppPackage,
                    activeAppName = result.activeAppName ?: _uiState.value.sessionContext.activeAppName,
                    lastTargetContact = result.lastContact ?: _uiState.value.sessionContext.lastTargetContact,
                    lastDraftText = result.lastDraft ?: _uiState.value.sessionContext.lastDraftText,
                    lastIntentId = step.intentId
                )
                _uiState.update {
                    it.copy(
                        engineState = EngineState.SUCCESS,
                        normalizedCommand = step.normalizedSegment,
                        matchedIntentLabel = step.intentId,
                        spokenReply = result.spokenReply,
                        errorDetail = "",
                        sessionContext = updatedCtx
                    )
                }
                ttsManager.speak(result.spokenReply)
                recordHistory(
                    rawTranscript = rawTranscript,
                    normalizedCommand = step.normalizedSegment,
                    matchedIntent = step.intentId,
                    status = statusOverride ?: "SUCCESS",
                    replyText = result.spokenReply
                )
                if (remainingSteps.isNotEmpty()) {
                    executeSteps(remainingSteps, rawTranscript)
                }
            }

            is ActionExecutionResult.Failed -> {
                _uiState.update {
                    it.copy(
                        engineState = EngineState.FAILED,
                        normalizedCommand = step.normalizedSegment,
                        matchedIntentLabel = step.intentId,
                        spokenReply = result.spokenReason,
                        errorDetail = result.spokenReason
                    )
                }
                ttsManager.speak(result.spokenReason)
                recordHistory(
                    rawTranscript = rawTranscript,
                    normalizedCommand = step.normalizedSegment,
                    matchedIntent = step.intentId,
                    status = "FAILED",
                    replyText = result.spokenReason
                )
            }
        }
    }

    private fun updateActiveAppInContext(ctx: SessionContext): SessionContext {
        val accPkg = VoicePilotAccessibilityService.activePackageName.value
        return if (!accPkg.isNullOrBlank() && accPkg != context.packageName) {
            ctx.copy(activeAppPackage = accPkg)
        } else {
            ctx
        }
    }

    private fun recordHistory(
        rawTranscript: String,
        normalizedCommand: String,
        matchedIntent: String,
        status: String,
        replyText: String
    ) {
        val safeRaw = SensitiveDataRedactor.redactForSpeech(rawTranscript)
        val safeReply = SensitiveDataRedactor.redactForSpeech(replyText)
        scope.launch(Dispatchers.IO) {
            grammarRepository.recordHistory(
                rawTranscript = safeRaw,
                normalizedCommand = normalizedCommand,
                matchedIntent = matchedIntent,
                status = status,
                replyText = safeReply
            )
        }
    }
}
