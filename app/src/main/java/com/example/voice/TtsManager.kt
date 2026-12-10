package com.example.voice

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.example.safety.SensitiveDataRedactor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

class TtsManager(context: Context) : TextToSpeech.OnInitListener {

    private val tts = TextToSpeech(context.applicationContext, this)
    private var isReady = false
    private var currentSpeed = 1.0f
    private var preferredVoiceName: String? = null

    private val _availableVoices = MutableStateFlow<List<String>>(emptyList())
    val availableVoices: StateFlow<List<String>> = _availableVoices.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            isReady = true
            tts.language = Locale.US
            tts.setSpeechRate(currentSpeed)
            refreshVoices()
            applyVoiceIfAvailable(preferredVoiceName)
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    _isSpeaking.value = true
                }

                override fun onDone(utteranceId: String?) {
                    _isSpeaking.value = false
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    _isSpeaking.value = false
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    _isSpeaking.value = false
                }
            })
        }
    }

    private fun refreshVoices() {
        val voices = runCatching {
            tts.voices
                ?.filter { !it.isNetworkConnectionRequired && it.locale.language == Locale.getDefault().language }
                ?.map { it.name }
                ?.sorted()
                ?.take(20)
                ?: emptyList()
        }.getOrDefault(emptyList())
        _availableVoices.value = voices
    }

    fun applySettings(speed: Float, voiceName: String?) {
        currentSpeed = speed.coerceIn(0.6f, 1.8f)
        preferredVoiceName = voiceName
        if (isReady) {
            tts.setSpeechRate(currentSpeed)
            applyVoiceIfAvailable(voiceName)
        }
    }

    private fun applyVoiceIfAvailable(voiceName: String?) {
        if (!isReady || voiceName.isNullOrBlank()) return
        runCatching {
            val match = tts.voices?.firstOrNull { it.name == voiceName }
            if (match != null) tts.voice = match
        }
    }

    fun speak(text: String) {
        val safeText = SensitiveDataRedactor.redactForSpeech(text).trim()
        if (safeText.isEmpty() || !isReady) return
        val params = Bundle()
        val id = UUID.randomUUID().toString()
        tts.speak(safeText, TextToSpeech.QUEUE_FLUSH, params, id)
    }

    fun stop() {
        if (isReady) {
            tts.stop()
        }
        _isSpeaking.value = false
    }

    fun shutdown() {
        tts.stop()
        tts.shutdown()
        isReady = false
        _isSpeaking.value = false
    }
}
