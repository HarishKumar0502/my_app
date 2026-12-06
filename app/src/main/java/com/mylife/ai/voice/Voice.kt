package com.mylife.ai.voice

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Friday's voice. Uses the phone's installed TTS engine.
 * Tamil-script text is read with a Tamil voice (if installed); Tanglish/English with the chosen or best Indian-English voice.
 * Text sent before the engine is ready is queued instead of being dropped.
 */
class Speaker(context: Context) : TextToSpeech.OnInitListener {
    private val main = Handler(Looper.getMainLooper())
    private val tts = TextToSpeech(context.applicationContext, this)
    @Volatile private var ready = false
    private val queued = mutableListOf<Pair<String, (() -> Unit)?>>()
    private val callbacks = ConcurrentHashMap<String, () -> Unit>()
    private var counter = 0

    var preferredVoice: String = ""
    var rate: Float = 1.0f
    var pitch: Float = 1.0f

    var tamilVoiceAvailable = false
        private set

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        tamilVoiceAvailable = tts.isLanguageAvailable(TAMIL) >= TextToSpeech.LANG_AVAILABLE
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) = finish(utteranceId)
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = finish(utteranceId)
            override fun onError(utteranceId: String?, errorCode: Int) = finish(utteranceId)
            override fun onStop(utteranceId: String?, interrupted: Boolean) = finish(utteranceId)
        })
        ready = true
        main.post {
            val pending = queued.toList()
            queued.clear()
            pending.forEach { (text, done) -> speak(text, done) }
        }
    }

    private fun finish(id: String?) {
        val cb = id?.let { callbacks.remove(it) } ?: return
        main.post(cb)
    }

    /** Speaks [text]; [onDone] runs on the main thread when speech ends (or fails). */
    fun speak(text: String, onDone: (() -> Unit)? = null) {
        if (!ready) { queued += text to onDone; return }
        val tamilText = text.any { it in '஀'..'௿' }
        applyVoice(tamilText)
        tts.setSpeechRate(rate)
        tts.setPitch(pitch)
        val id = "friday-${counter++}"
        callbacks.clear() // QUEUE_FLUSH interrupts the previous sentence; its callback must not fire
        if (onDone != null) callbacks[id] = onDone
        val result = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
        if (result != TextToSpeech.SUCCESS) finish(id)
    }

    private fun applyVoice(tamilText: Boolean) {
        val all = runCatching { tts.voices?.toList() }.getOrNull().orEmpty()
        val chosen = all.firstOrNull { it.name == preferredVoice }
        val voice = when {
            chosen != null && (!tamilText || chosen.locale.language == "ta") -> chosen
            tamilText -> best(all, "ta")
            else -> best(all, "en", "IN") ?: best(all, "en")
        }
        if (voice != null) {
            if (tts.voice?.name != voice.name) tts.voice = voice
        } else {
            val r = tts.setLanguage(if (tamilText) TAMIL else EN_IN)
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) tts.setLanguage(Locale.ENGLISH)
        }
    }

    private fun best(all: List<Voice>, language: String, country: String? = null): Voice? =
        all.filter { it.locale.language == language && (country == null || it.locale.country == country) }
            .filter { !it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
            .sortedWith(compareBy<Voice> { it.isNetworkConnectionRequired }.thenByDescending { it.quality })
            .firstOrNull()

    /** Tamil and English voices the phone offers, best first, for the voice picker. */
    fun voices(): List<Voice> = runCatching { tts.voices?.toList() }.getOrNull().orEmpty()
        .filter { it.locale.language == "ta" || it.locale.language == "en" }
        .filter { !it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
        .sortedWith(
            compareByDescending<Voice> { it.locale.language == "ta" }
                .thenByDescending { it.locale.country == "IN" }
                .thenBy { it.isNetworkConnectionRequired }
                .thenByDescending { it.quality }
        )

    /** Stops speaking. Pending "done" callbacks are dropped, not called. */
    fun stop() {
        callbacks.clear()
        queued.clear()
        if (ready) tts.stop()
    }

    fun shutdown() = tts.shutdown()

    companion object {
        val TAMIL: Locale = Locale("ta", "IN")
        val EN_IN: Locale = Locale("en", "IN")
    }
}

/** What happened during one listening turn. All callbacks run on the main thread. */
interface ListenCallbacks {
    fun onReady() {}
    fun onLevel(rmsDb: Float) {}
    fun onPartial(text: String) {}
    fun onNotice(text: String) {}
    /** Alternatives, best first. */
    fun onResults(alternatives: List<String>)
    fun onError(message: String)
    fun onEnd() {}
}

/**
 * Speech input through Android's recognizer, with automatic fallback:
 * - "best": the phone's default (Google) recognizer, best for Tamil; if the network fails it retries on-device.
 * - "offline": on-device recognizer (Android 12+); if the language pack is missing it retries with the default one.
 * Must be used from the main thread.
 */
class Listener(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    /** Set when we cancel/destroy on purpose, so the recognizer's resulting ERROR_CLIENT is not shown as a failure. */
    private var cancelledByUs = false
    private val audio = context.getSystemService(AudioManager::class.java)
    private var focusRequest: AudioFocusRequest? = null

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context) || onDeviceAvailable()

    private fun onDeviceAvailable(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    fun listen(languageTag: String, engine: String, cb: ListenCallbacks) {
        val onDevice = engine == "offline" && onDeviceAvailable()
        VoiceDiagnostics.log("listen: lang=$languageTag engine=$engine onDevice=$onDevice")
        start(languageTag, onDevice, engine == "offline", cb, retriesLeft = 1)
    }

    /** Pauses music/videos while we listen, so the recognizer hears the user and not YouTube. */
    private fun requestFocus() {
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            ).build()
        focusRequest = req
        val r = audio.requestAudioFocus(req)
        if (r != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) VoiceDiagnostics.log("audio focus not granted ($r)")
    }

    private fun abandonFocus() {
        focusRequest?.let { audio.abandonAudioFocusRequest(it) }
        focusRequest = null
    }

    private fun start(languageTag: String, onDevice: Boolean, preferOffline: Boolean, cb: ListenCallbacks, retriesLeft: Int) {
        destroy()
        cancelledByUs = false
        val r = try {
            if (onDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            else SpeechRecognizer.createSpeechRecognizer(context)
        } catch (e: Exception) {
            VoiceDiagnostics.log("create recognizer failed (onDevice=$onDevice): ${e.javaClass.simpleName} ${e.message}")
            if (onDevice && retriesLeft > 0) {
                cb.onNotice("On-device recognizer illa, Google recognizer use panren.")
                start(languageTag, false, preferOffline, cb, retriesLeft - 1)
            } else {
                cb.onError("Speech recognizer kidaikkala. Google app update pannunga, illa type pannunga.")
                cb.onEnd()
            }
            return
        }
        recognizer = r
        VoiceDiagnostics.log("recognizer created: ${if (onDevice) "on-device" else "default service"}, preferOffline=$preferOffline")
        requestFocus()
        var finished = false
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                VoiceDiagnostics.log("ready for speech")
                cb.onReady()
            }
            override fun onRmsChanged(rmsdB: Float) = cb.onLevel(rmsdB)
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    ?.takeIf { it.isNotBlank() }?.let(cb::onPartial)
            }

            override fun onResults(results: Bundle?) {
                if (finished) return
                finished = true
                abandonFocus()
                val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty().filter { it.isNotBlank() }
                VoiceDiagnostics.log("results: ${list.size} alternatives" + (list.firstOrNull()?.let { " first=\"$it\"" } ?: ""))
                if (list.isEmpty()) cb.onError("Onnum kekkala. Thirumba sollunga.") else cb.onResults(list)
                cb.onEnd()
            }

            override fun onError(error: Int) {
                if (finished) return
                finished = true
                abandonFocus()
                VoiceDiagnostics.log("error ${VoiceDiagnostics.errorName(error)}" + if (cancelledByUs) " (after our own cancel: ignored)" else "")
                if (cancelledByUs) { cb.onEnd(); return }
                // Language pack missing / on-device service gone: switch to the default recognizer.
                val onDeviceProblem = error in setOf(ERROR_SERVER_DISCONNECTED, ERROR_LANGUAGE_NOT_SUPPORTED, ERROR_LANGUAGE_UNAVAILABLE)
                // No internet for the default recognizer: try on-device.
                val networkProblem = error in setOf(
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER
                )
                when {
                    retriesLeft > 0 && onDevice && onDeviceProblem -> {
                        cb.onNotice("Offline Tamil/English pack illa, Google recognizer use panren.")
                        main.post { start(languageTag, false, false, cb, retriesLeft - 1) }
                    }
                    retriesLeft > 0 && !onDevice && networkProblem && onDeviceAvailable() -> {
                        cb.onNotice("Internet illa, offline recognizer try panren.")
                        main.post { start(languageTag, true, true, cb, retriesLeft - 1) }
                    }
                    retriesLeft > 0 && error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                        main.postDelayed({ start(languageTag, onDevice, preferOffline, cb, retriesLeft - 1) }, 400)
                    }
                    else -> {
                        cb.onError(message(error))
                        cb.onEnd()
                    }
                }
            }

            override fun onBeginningOfSpeech() = VoiceDiagnostics.log("speech started")
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() = VoiceDiagnostics.log("speech ended")
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
        try {
            r.startListening(intent)
        } catch (e: Exception) {
            VoiceDiagnostics.log("startListening threw ${e.javaClass.simpleName}: ${e.message}")
            abandonFocus()
            finished = true
            cb.onError("Mic start aagala: ${e.message}")
            cb.onEnd()
        }
    }

    private fun message(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Onnum kekkala. Thirumba sollunga."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission venum."
        SpeechRecognizer.ERROR_AUDIO -> "Mic vera app use pannudhu. Konja neram kalichu try pannunga."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER ->
            "Internet illa. Setup-la offline speech pack download pannunga."
        ERROR_LANGUAGE_NOT_SUPPORTED, ERROR_LANGUAGE_UNAVAILABLE ->
            "Indha language-ku speech pack illa. Phone settings-la Tamil/English offline pack download pannunga."
        else -> "Speech error ($error). Thirumba try pannunga."
    }

    fun cancel() {
        if (recognizer == null) return
        cancelledByUs = true
        VoiceDiagnostics.log("cancel requested by Friday")
        runCatching { recognizer?.cancel() }
        abandonFocus()
    }

    fun destroy() {
        if (recognizer != null) cancelledByUs = true
        runCatching { recognizer?.destroy() }
        recognizer = null
        abandonFocus()
    }

    private companion object {
        // Added in Android 12; plain numbers so older phones never touch the new fields.
        const val ERROR_SERVER_DISCONNECTED = 11
        const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
        const val ERROR_LANGUAGE_UNAVAILABLE = 13
    }
}
