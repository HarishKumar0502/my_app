package com.mylife.ai.asr

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.mylife.ai.voice.VoiceDiagnostics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.coroutines.resume

data class AsrResult(val text: String, val millis: Long, val error: String? = null)

/** A speech recognizer that can transcribe a recorded clip, so every engine hears exactly the same audio. */
interface AsrEngine {
    val id: String
    val title: String
    /** null when ready, otherwise why it cannot run (e.g. model not downloaded, Android too old). */
    fun unavailableReason(): String?
    suspend fun transcribe(samples: ShortArray, sampleRate: Int, language: String): AsrResult
}

/**
 * The phone's own offline recognizer, fed with the recorded clip (Android 13+: EXTRA_AUDIO_SOURCE).
 * No network: it uses createOnDeviceSpeechRecognizer only.
 */
class AndroidOnDeviceEngine(private val context: Context) : AsrEngine {
    override val id = "android-ondevice"
    override val title = "Android on-device recognizer"

    override fun unavailableReason(): String? = when {
        Build.VERSION.SDK_INT < 33 -> "needs Android 13+ to test recorded audio"
        Build.VERSION.SDK_INT >= 33 && !SpeechRecognizer.isOnDeviceRecognitionAvailable(context) ->
            "this phone has no on-device recognizer"
        else -> null
    }

    override suspend fun transcribe(samples: ShortArray, sampleRate: Int, language: String): AsrResult {
        if (Build.VERSION.SDK_INT < 33) return AsrResult("", 0, "Android 13+ needed")
        val start = System.currentTimeMillis()
        val pipe = ParcelFileDescriptor.createPipe()
        val result = withContext(Dispatchers.Main) {
            withTimeoutOrNull(30_000) {
                suspendCancellableCoroutine { cont ->
                    val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                    fun done(res: AsrResult) {
                        runCatching { r.destroy() }
                        if (cont.isActive) cont.resume(res)
                    }
                    r.setRecognitionListener(object : RecognitionListener {
                        override fun onResults(results: Bundle?) {
                            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                            done(AsrResult(text, System.currentTimeMillis() - start))
                        }
                        override fun onError(error: Int) {
                            VoiceDiagnostics.log("test on-device: error ${VoiceDiagnostics.errorName(error)}")
                            done(AsrResult("", System.currentTimeMillis() - start, VoiceDiagnostics.errorName(error)))
                        }
                        override fun onReadyForSpeech(params: Bundle?) {}
                        override fun onBeginningOfSpeech() {}
                        override fun onRmsChanged(rmsdB: Float) {}
                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {}
                        override fun onPartialResults(partialResults: Bundle?) {}
                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0])
                        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, sampleRate)
                    r.startListening(intent)
                    // Feed the clip (plus a little silence so the recognizer sees the end) from a worker thread.
                    thread(name = "asr-feed") {
                        runCatching {
                            FileOutputStream(pipe[1].fileDescriptor).use { out ->
                                val bytes = ByteBuffer.allocate((samples.size + sampleRate) * 2).order(ByteOrder.LITTLE_ENDIAN)
                                samples.forEach { bytes.putShort(it) }
                                repeat(sampleRate) { bytes.putShort(0) }
                                out.write(bytes.array())
                            }
                        }
                        runCatching { pipe[1].close() }
                    }
                    cont.invokeOnCancellation { runCatching { r.destroy() } }
                }
            } ?: AsrResult("", System.currentTimeMillis() - start, "timed out")
        }
        runCatching { pipe[0].close() }
        return result
    }
}
