package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "voicepilot_prefs")

data class UserSettings(
    val offlineAsrEnabled: Boolean = false,
    val wakeWordEnabled: Boolean = true,
    val wakePhrase: String = "hey pilot",
    val ttsSpeed: Float = 1.0f,
    val ttsVoiceName: String? = null,
    val onboardingCompleted: Boolean = false,
    val backgroundListeningActive: Boolean = false,
    val voskModelDirPath: String? = null
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val OFFLINE_ASR = booleanPreferencesKey("offline_asr_enabled")
        val WAKE_WORD = booleanPreferencesKey("wake_word_enabled")
        val WAKE_PHRASE = stringPreferencesKey("wake_phrase")
        val TTS_SPEED = floatPreferencesKey("tts_speed")
        val TTS_VOICE = stringPreferencesKey("tts_voice_name")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_completed")
        val BG_LISTENING = booleanPreferencesKey("background_listening_active")
        val VOSK_MODEL_PATH = stringPreferencesKey("vosk_model_dir_path")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            offlineAsrEnabled = prefs[Keys.OFFLINE_ASR] ?: false,
            wakeWordEnabled = prefs[Keys.WAKE_WORD] ?: true,
            wakePhrase = prefs[Keys.WAKE_PHRASE] ?: "hey pilot",
            ttsSpeed = prefs[Keys.TTS_SPEED] ?: 1.0f,
            ttsVoiceName = prefs[Keys.TTS_VOICE],
            onboardingCompleted = prefs[Keys.ONBOARDING_DONE] ?: false,
            backgroundListeningActive = prefs[Keys.BG_LISTENING] ?: false,
            voskModelDirPath = prefs[Keys.VOSK_MODEL_PATH]
        )
    }

    suspend fun setOfflineAsrEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.OFFLINE_ASR] = enabled }
    }

    suspend fun setWakeWordEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.WAKE_WORD] = enabled }
    }

    suspend fun setWakePhrase(phrase: String) {
        val cleaned = phrase.lowercase().trim().ifEmpty { "hey pilot" }
        context.dataStore.edit { it[Keys.WAKE_PHRASE] = cleaned }
    }

    suspend fun setTtsSpeed(speed: Float) {
        context.dataStore.edit { it[Keys.TTS_SPEED] = speed.coerceIn(0.6f, 1.8f) }
    }

    suspend fun setTtsVoiceName(voiceName: String?) {
        context.dataStore.edit { prefs ->
            if (voiceName.isNullOrBlank()) prefs.remove(Keys.TTS_VOICE)
            else prefs[Keys.TTS_VOICE] = voiceName
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.dataStore.edit { it[Keys.ONBOARDING_DONE] = completed }
    }

    suspend fun setBackgroundListeningActive(active: Boolean) {
        context.dataStore.edit { it[Keys.BG_LISTENING] = active }
    }

    suspend fun setVoskModelDirPath(path: String?) {
        context.dataStore.edit { prefs ->
            if (path.isNullOrBlank()) prefs.remove(Keys.VOSK_MODEL_PATH)
            else prefs[Keys.VOSK_MODEL_PATH] = path
        }
    }
}
