package com.mylife.ai.voice

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Evidence for the voice-engine audit: every recognizer event (which service, language, errors with names,
 * retries, who cancelled) plus a snapshot of what this phone supports. Kept in memory only; the user can
 * copy/share it from the Speech diagnostics screen. No audio and no transcripts of other apps are stored.
 */
object VoiceDiagnostics {
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val _events = MutableStateFlow<List<String>>(emptyList())
    val events: StateFlow<List<String>> = _events.asStateFlow()

    private val _environment = MutableStateFlow<List<String>>(emptyList())
    val environment: StateFlow<List<String>> = _environment.asStateFlow()

    fun log(event: String) {
        _events.update { (it + "${fmt.format(Date())}  $event").takeLast(300) }
    }

    fun clear() { _events.value = emptyList() }

    fun errorName(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "1 NETWORK_TIMEOUT"
        SpeechRecognizer.ERROR_NETWORK -> "2 NETWORK"
        SpeechRecognizer.ERROR_AUDIO -> "3 AUDIO (mic could not record)"
        SpeechRecognizer.ERROR_SERVER -> "4 SERVER"
        SpeechRecognizer.ERROR_CLIENT -> "5 CLIENT (call order/state problem on our side, or cancel)"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "6 SPEECH_TIMEOUT (no speech)"
        SpeechRecognizer.ERROR_NO_MATCH -> "7 NO_MATCH"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "8 RECOGNIZER_BUSY"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "9 INSUFFICIENT_PERMISSIONS"
        10 -> "10 TOO_MANY_REQUESTS"
        11 -> "11 SERVER_DISCONNECTED (recognition service process died/unbound)"
        12 -> "12 LANGUAGE_NOT_SUPPORTED"
        13 -> "13 LANGUAGE_UNAVAILABLE (language pack not downloaded)"
        14 -> "14 CANNOT_CHECK_SUPPORT"
        15 -> "15 CANNOT_LISTEN_TO_DOWNLOAD_EVENTS"
        else -> "$code UNKNOWN"
    }

    /** Collects facts about this phone's speech setup. Call from the main thread. */
    fun snapshot(context: Context) {
        val lines = mutableListOf<String>()
        lines += "Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        lines += "Mic permission: " +
            (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        lines += "Recognition available (default service): ${SpeechRecognizer.isRecognitionAvailable(context)}"
        val defaultService = Settings.Secure.getString(context.contentResolver, "voice_recognition_service")
        lines += "Default recognition service: ${defaultService?.let { ComponentName.unflattenFromString(it)?.packageName } ?: "not set"}"
        val services = context.packageManager.queryIntentServices(Intent("android.speech.RecognitionService"), 0)
            .map { it.serviceInfo.packageName + "/" + it.serviceInfo.name.substringAfterLast('.') }
        lines += "Installed recognition services: ${services.ifEmpty { listOf("none") }.joinToString()}"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            lines += "On-device recognition available: ${SpeechRecognizer.isOnDeviceRecognitionAvailable(context)}"
        } else {
            lines += "On-device recognition: not on this Android version (needs Android 12)"
        }
        _environment.value = lines
        if (Build.VERSION.SDK_INT >= 33) checkOnDeviceLanguages(context)
    }

    /** Android 13+: asks the on-device recognizer which languages are installed / downloadable. */
    @RequiresApi(33)
    private fun checkOnDeviceLanguages(context: Context) {
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) return
        val recognizer = runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(context) }.getOrNull() ?: return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        recognizer.checkRecognitionSupport(intent, ContextCompat.getMainExecutor(context), object : RecognitionSupportCallback {
            override fun onSupportResult(support: RecognitionSupport) {
                val installed = support.installedOnDeviceLanguages
                val downloadable = support.supportedOnDeviceLanguages
                fun has(list: List<String>, lang: String) = list.any { it.startsWith(lang, ignoreCase = true) }
                _environment.update {
                    it + listOf(
                        "On-device languages installed: ${installed.joinToString().ifEmpty { "none" }}",
                        "On-device Tamil: " + when {
                            has(installed, "ta") -> "INSTALLED"
                            has(downloadable, "ta") -> "downloadable, not installed"
                            else -> "NOT OFFERED by this phone's recognizer"
                        },
                        "On-device English (India): " + when {
                            installed.any { it.equals("en-IN", true) } -> "INSTALLED"
                            downloadable.any { it.equals("en-IN", true) } -> "downloadable, not installed"
                            else -> "not offered"
                        },
                    )
                }
                runCatching { recognizer.destroy() }
            }

            override fun onError(error: Int) {
                _environment.update { it + "On-device language check failed: ${errorName(error)}" }
                runCatching { recognizer.destroy() }
            }
        })
    }

    fun report(): String = buildString {
        appendLine("FRIDAY speech diagnostics")
        environment.value.forEach { appendLine(it) }
        appendLine()
        appendLine("Events:")
        events.value.forEach { appendLine(it) }
    }
}
