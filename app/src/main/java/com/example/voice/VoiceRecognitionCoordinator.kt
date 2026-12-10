package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class ActiveAsrBackend {
    ANDROID_SPEECH_RECOGNIZER,
    ANDROID_ON_DEVICE,
    VOSK_OFFLINE
}

/**
 * Coordinates Push-to-Talk and background speech recognition across
 * Android SpeechRecognizer (standard or API 31+ on-device) and local Vosk offline ASR.
 */
class VoiceRecognitionCoordinator(
    private val context: Context,
    private val voskEngine: VoskAsrEngine
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _partialText = MutableStateFlow("")
    val partialText: StateFlow<String> = _partialText.asStateFlow()

    private val _rmsDb = MutableStateFlow(0f)
    val rmsDb: StateFlow<Float> = _rmsDb.asStateFlow()

    private val _activeBackend = MutableStateFlow(ActiveAsrBackend.ANDROID_SPEECH_RECOGNIZER)
    val activeBackend: StateFlow<ActiveAsrBackend> = _activeBackend.asStateFlow()

    fun isOnDeviceAndroidRecognizerAvailable(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    }

    fun startListening(
        preferOffline: Boolean,
        onFinalResult: (String) -> Unit,
        onError: (String, Int?) -> Unit
    ) {
        mainHandler.post {
            stopListeningInternal()
            _partialText.value = ""

            if (preferOffline && voskEngine.detectLocalModel() == VoskModelStatus.READY) {
                val started = voskEngine.start(
                    onPartial = { partial ->
                        mainHandler.post { _partialText.value = partial }
                    },
                    onResult = { result ->
                        mainHandler.post {
                            _isListening.value = false
                            _partialText.value = ""
                            onFinalResult(result)
                        }
                    },
                    onError = { message ->
                        mainHandler.post {
                            _isListening.value = false
                            onError(message, null)
                        }
                    }
                )
                if (started) {
                    _activeBackend.value = ActiveAsrBackend.VOSK_OFFLINE
                    _isListening.value = true
                    return@post
                }
            }

            if (preferOffline && !isOnDeviceAndroidRecognizerAvailable() &&
                voskEngine.detectLocalModel() != VoskModelStatus.READY
            ) {
                onError(
                    "Offline ASR enabled, but no Vosk model is imported and Android on-device recognizer is unavailable on this device.",
                    null
                )
                return@post
            }

            val useOnDevice = preferOffline && isOnDeviceAndroidRecognizerAvailable()
            if (!useOnDevice && !SpeechRecognizer.isRecognitionAvailable(context)) {
                onError("System SpeechRecognizer service is unavailable on this device. Use text input or import a Vosk offline model.", null)
                return@post
            }

            val recognizer = if (useOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                _activeBackend.value = ActiveAsrBackend.ANDROID_ON_DEVICE
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else {
                _activeBackend.value = ActiveAsrBackend.ANDROID_SPEECH_RECOGNIZER
                SpeechRecognizer.createSpeechRecognizer(context)
            }
            speechRecognizer = recognizer

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _isListening.value = true
                }

                override fun onBeginningOfSpeech() {
                    _isListening.value = true
                }

                override fun onRmsChanged(rmsdB: Float) {
                    _rmsDb.value = rmsdB.coerceIn(0f, 12f)
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    _rmsDb.value = 0f
                }

                override fun onError(error: Int) {
                    _isListening.value = false
                    _rmsDb.value = 0f
                    onError(mapRecognizerError(error), error)
                }

                override fun onResults(results: Bundle?) {
                    _isListening.value = false
                    _rmsDb.value = 0f
                    _partialText.value = ""
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val top = matches?.firstOrNull().orEmpty().trim()
                    if (top.isNotEmpty()) {
                        onFinalResult(top)
                    } else {
                        onError("No speech recognized", SpeechRecognizer.ERROR_NO_MATCH)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    if (partial.isNotEmpty()) {
                        _partialText.value = partial
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                if (useOnDevice) {
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                }
            }

            _isListening.value = true
            recognizer.startListening(intent)
        }
    }

    fun stopListening() {
        mainHandler.post { stopListeningInternal() }
    }

    private fun stopListeningInternal() {
        voskEngine.stop()
        runCatching {
            speechRecognizer?.stopListening()
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
        _isListening.value = false
        _rmsDb.value = 0f
        _partialText.value = ""
    }

    fun shutdown() {
        stopListening()
    }

    private fun mapRecognizerError(code: Int): String {
        return when (code) {
            SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
            SpeechRecognizer.ERROR_CLIENT -> "Speech client reset"
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                "Speech service network unavailable"
            SpeechRecognizer.ERROR_NO_MATCH -> "No speech recognized"
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Recognizer busy"
            SpeechRecognizer.ERROR_SERVER -> "Speech recognizer service error"
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening timed out"
            else -> "Speech recognition error ($code)"
        }
    }
}
