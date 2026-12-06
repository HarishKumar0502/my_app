package com.mylife.ai.wake

import android.content.Context
import com.mylife.ai.models.ModelKind
import com.mylife.ai.models.ModelStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.SpeakerModel
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import kotlin.math.sqrt

/** One "Hey Friday" detection, with the speaker's voice vector when the voice-lock model is installed. */
class WakeHit(val text: String, val voice: FloatArray?)

/**
 * Offline wake word with Vosk. The recognizer is limited to a tiny grammar, so it only ever hears
 * "hey friday" or "unknown", which keeps it light enough to run all day.
 */
class WakeWordEngine(private val models: ModelStore) {
    private var model: Model? = null
    private var speakerModel: SpeakerModel? = null
    private var service: SpeechService? = null
    private var recognizer: Recognizer? = null

    val canRun: Boolean get() = models.isInstalled(ModelKind.WAKE_WORD)

    /** Loads models from storage (slow: call off the main thread, once). */
    suspend fun load() = withContext(Dispatchers.IO) {
        if (model == null) model = Model(models.path(ModelKind.WAKE_WORD).absolutePath)
        if (speakerModel == null && models.isInstalled(ModelKind.VOICEPRINT)) {
            speakerModel = SpeakerModel(models.path(ModelKind.VOICEPRINT).absolutePath)
        }
    }

    /** Starts listening. Callbacks arrive on the main thread. Call [load] first. */
    fun start(onHit: (WakeHit) -> Unit, onError: (String) -> Unit) {
        stop()
        val m = model ?: return onError("wake model not loaded")
        try {
            val rec = Recognizer(m, SAMPLE_RATE, GRAMMAR)
            speakerModel?.let { rec.setSpeakerModel(it) }
            recognizer = rec
            val svc = SpeechService(rec, SAMPLE_RATE)
            service = svc
            svc.startListening(object : RecognitionListener {
                override fun onPartialResult(hypothesis: String?) {}
                override fun onResult(hypothesis: String?) = handle(hypothesis, onHit)
                override fun onFinalResult(hypothesis: String?) = handle(hypothesis, onHit)
                override fun onError(exception: Exception?) = onError(exception?.message ?: "wake word error")
                override fun onTimeout() {}
            })
        } catch (e: Exception) {
            onError(e.message ?: "microphone busy")
        }
    }

    private fun handle(json: String?, onHit: (WakeHit) -> Unit) {
        if (json.isNullOrBlank()) return
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return
        val text = obj.optString("text")
        if (!text.contains("friday")) return
        val vec = obj.optJSONArray("spk")?.toFloatArray()
        onHit(WakeHit(text, vec))
    }

    /** Stops and frees the microphone so the command recognizer can use it. */
    fun stop() {
        runCatching { service?.stop() }
        runCatching { service?.shutdown() }
        service = null
        runCatching { recognizer?.close() }
        recognizer = null
    }

    fun release() {
        stop()
        runCatching { model?.close() }
        runCatching { speakerModel?.close() }
        model = null
        speakerModel = null
    }

    private fun JSONArray.toFloatArray() = FloatArray(length()) { optDouble(it).toFloat() }

    private companion object {
        const val SAMPLE_RATE = 16000f
        const val GRAMMAR = """["hey friday", "friday", "[unk]"]"""
    }
}

/**
 * "Only my voice": an averaged voice vector (x-vector) recorded while the owner says "Hey Friday" a few times.
 * A wake is accepted only when its vector is close enough (cosine similarity) to this one.
 * It lowers false wakes from other people; it is not a security lock like a fingerprint.
 */
class Voiceprint(context: Context) {
    private val prefs = context.getSharedPreferences("friday_voiceprint", Context.MODE_PRIVATE)

    val isEnrolled: Boolean get() = prefs.contains("vector")

    fun save(samples: List<FloatArray>) {
        require(samples.isNotEmpty())
        val size = samples.first().size
        val avg = FloatArray(size)
        samples.map(::normalize).forEach { v -> for (i in 0 until size) avg[i] += v[i] / samples.size }
        prefs.edit().putString("vector", normalize(avg).joinToString(",")).apply()
    }

    fun clear() = prefs.edit().remove("vector").apply()

    /** Similarity 0..1 to the enrolled voice, or null when nothing is enrolled or no vector was heard. */
    fun score(vector: FloatArray?): Float? {
        vector ?: return null
        val stored = prefs.getString("vector", null)?.split(",")?.map { it.toFloat() }?.toFloatArray() ?: return null
        if (stored.size != vector.size) return null
        return cosine(stored, vector)
    }

    companion object {
        fun normalize(v: FloatArray): FloatArray {
            val n = sqrt(v.fold(0f) { acc, x -> acc + x * x })
            return if (n == 0f) v else FloatArray(v.size) { v[it] / n }
        }

        fun cosine(a: FloatArray, b: FloatArray): Float {
            var dot = 0f; var na = 0f; var nb = 0f
            for (i in a.indices) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
            return if (na == 0f || nb == 0f) 0f else dot / (sqrt(na) * sqrt(nb))
        }
    }
}
