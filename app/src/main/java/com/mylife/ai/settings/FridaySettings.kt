package com.mylife.ai.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Small key-value settings, stored only on this phone. */
class FridaySettings(context: Context) {
    private val prefs = context.getSharedPreferences("friday_settings", Context.MODE_PRIVATE)

    private fun str(key: String, def: String) = MutableStateFlow(prefs.getString(key, def) ?: def)
    private fun bool(key: String, def: Boolean) = MutableStateFlow(prefs.getBoolean(key, def))
    private fun float(key: String, def: Float) = MutableStateFlow(prefs.getFloat(key, def))

    /** "ta-IN" (Tamil + Tanglish words) or "en-IN" (English / Tanglish in Latin letters). */
    private val _speechLanguage = str("speech_language", "ta-IN")
    val speechLanguage: StateFlow<String> = _speechLanguage.asStateFlow()
    fun setSpeechLanguage(v: String) { _speechLanguage.value = v; prefs.edit().putString("speech_language", v).apply() }

    /**
     * "offline": on-device recognizer only (default; the spec forbids online speech APIs).
     * "best": Google's service, which may send audio online. Temporary opt-in until the offline Tamil engine ships.
     */
    private val _speechEngine = str("speech_engine", "offline")
    val speechEngine: StateFlow<String> = _speechEngine.asStateFlow()
    fun setSpeechEngine(v: String) { _speechEngine.value = v; prefs.edit().putString("speech_engine", v).apply() }

    /** Name of the chosen text-to-speech voice, or "" for automatic. */
    private val _ttsVoice = str("tts_voice", "")
    val ttsVoice: StateFlow<String> = _ttsVoice.asStateFlow()
    fun setTtsVoice(v: String) { _ttsVoice.value = v; prefs.edit().putString("tts_voice", v).apply() }

    private val _ttsRate = float("tts_rate", 1.0f)
    val ttsRate: StateFlow<Float> = _ttsRate.asStateFlow()
    fun setTtsRate(v: Float) { _ttsRate.value = v; prefs.edit().putFloat("tts_rate", v).apply() }

    private val _ttsPitch = float("tts_pitch", 1.0f)
    val ttsPitch: StateFlow<Float> = _ttsPitch.asStateFlow()
    fun setTtsPitch(v: Float) { _ttsPitch.value = v; prefs.edit().putFloat("tts_pitch", v).apply() }

    /** "Hey Friday" background listening switch. */
    private val _wakeEnabled = bool("wake_enabled", false)
    val wakeEnabled: StateFlow<Boolean> = _wakeEnabled.asStateFlow()
    fun setWakeEnabled(v: Boolean) { _wakeEnabled.value = v; prefs.edit().putBoolean("wake_enabled", v).apply() }

    /** Only wake for the enrolled voice. */
    private val _voiceLock = bool("voice_lock", true)
    val voiceLock: StateFlow<Boolean> = _voiceLock.asStateFlow()
    fun setVoiceLock(v: Boolean) { _voiceLock.value = v; prefs.edit().putBoolean("voice_lock", v).apply() }

    /** Minimum voice match (cosine similarity, 0..1). Higher = stricter. */
    private val _voiceThreshold = float("voice_threshold", 0.55f)
    val voiceThreshold: StateFlow<Float> = _voiceThreshold.asStateFlow()
    fun setVoiceThreshold(v: Float) { _voiceThreshold.value = v; prefs.edit().putFloat("voice_threshold", v).apply() }

    /** Say "Call varudhu" when the phone rings, so the user can answer with "Hey Friday, call edu". */
    private val _announceCalls = bool("announce_calls", false)
    val announceCalls: StateFlow<Boolean> = _announceCalls.asStateFlow()
    fun setAnnounceCalls(v: Boolean) { _announceCalls.value = v; prefs.edit().putBoolean("announce_calls", v).apply() }

    /** Use the downloaded local AI model for things the rules do not understand. */
    private val _llmEnabled = bool("llm_enabled", true)
    val llmEnabled: StateFlow<Boolean> = _llmEnabled.asStateFlow()
    fun setLlmEnabled(v: Boolean) { _llmEnabled.value = v; prefs.edit().putBoolean("llm_enabled", v).apply() }
}
