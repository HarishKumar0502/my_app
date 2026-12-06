package com.mylife.ai.asr

import android.content.Context
import android.os.Debug
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineOmnilingualAsrCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.mylife.ai.models.ModelKind
import com.mylife.ai.models.ModelStore
import com.mylife.ai.voice.VoiceDiagnostics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** An engine whose model file is downloaded separately (never inside the APK). */
interface ModelBackedEngine : AsrEngine {
    val model: ModelKind
}

/** Every offline engine the speech test compares. */
object AsrEngines {
    fun all(context: Context, models: ModelStore): List<AsrEngine> = listOf(
        SherpaEngine(models, ModelKind.ASR_INDIC_TA, "IndicConformer Tamil 120M") { dir, _ ->
            OfflineModelConfig(
                nemo = OfflineNemoEncDecCtcModelConfig(model = File(dir, "model.int8.onnx").path),
                tokens = File(dir, "tokens.txt").path,
            )
        },
        SherpaEngine(models, ModelKind.ASR_WHISPER_SMALL, "Whisper small (multilingual)", padSeconds = 2) { dir, lang ->
            OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = File(dir, "small-encoder.int8.onnx").path,
                    decoder = File(dir, "small-decoder.int8.onnx").path,
                    language = if (lang.startsWith("ta")) "ta" else "en",
                    task = "transcribe",
                ),
                tokens = File(dir, "small-tokens.txt").path,
            )
        },
        SherpaEngine(models, ModelKind.ASR_OMNI_300M, "Omnilingual 300M (1600 languages)") { dir, _ ->
            OfflineModelConfig(
                omnilingual = OfflineOmnilingualAsrCtcModelConfig(model = File(dir, "model.int8.onnx").path),
                tokens = File(dir, "tokens.txt").path,
            )
        },
        AndroidOnDeviceEngine(context),
    )
}

/**
 * A sherpa-onnx offline (non-streaming) recognizer. Loaded on first use, kept for the test run, released after.
 * Load time and memory growth are written to the diagnostics log for the test report.
 */
class SherpaEngine(
    private val models: ModelStore,
    override val model: ModelKind,
    override val title: String,
    /** Extra silence appended at the end. Whisper needs it: sherpa-onnx issue #4209 cut short Tamil output otherwise. */
    private val padSeconds: Int = 0,
    private val build: (dir: File, language: String) -> OfflineModelConfig,
) : ModelBackedEngine, AutoCloseable {
    override val id: String = "sherpa-" + model.name.lowercase()
    private var recognizer: OfflineRecognizer? = null
    private var loadedLanguage: String? = null

    override fun unavailableReason(): String? =
        if (models.isInstalled(model)) null else "model not downloaded"

    override suspend fun transcribe(samples: ShortArray, sampleRate: Int, language: String): AsrResult =
        withContext(Dispatchers.Default) {
            val r = load(language)
            val audio = if (padSeconds > 0) samples + ShortArray(sampleRate * padSeconds) else samples
            val start = System.currentTimeMillis()
            val stream = r.createStream()
            try {
                stream.acceptWaveform(PcmRecorder.toFloat(audio), sampleRate)
                r.decode(stream)
                val text = r.getResult(stream).text.trim()
                AsrResult(text, System.currentTimeMillis() - start)
            } finally {
                stream.release()
            }
        }

    private fun load(language: String): OfflineRecognizer {
        recognizer?.let { if (loadedLanguage == language) return it }
        close()
        val pssBefore = Debug.getPss()
        val t0 = System.currentTimeMillis()
        val config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
            modelConfig = build(models.path(model), language).apply {
                numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            },
        )
        val r = OfflineRecognizer(null, config)
        val loadMs = System.currentTimeMillis() - t0
        val grewMb = (Debug.getPss() - pssBefore) / 1024
        VoiceDiagnostics.log("loaded $title in $loadMs ms, memory +$grewMb MB (PSS)")
        recognizer = r
        loadedLanguage = language
        return r
    }

    override fun close() {
        recognizer?.release()
        recognizer = null
        loadedLanguage = null
    }
}
