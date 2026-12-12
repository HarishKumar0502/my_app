package com.mylife.ai.models

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/** A model file Friday can download once, then use offline. Models are never inside the APK. */
enum class ModelKind(
    val title: String,
    val url: String,
    val approxMb: Int,
    val zipped: Boolean,
    val folder: String,
    /** For multi-file models: file names under [url] (a folder URL), saved into [folder]. */
    val parts: List<String> = emptyList(),
) {
    WAKE_WORD(
        "Wake word \"Hey Friday\" (Vosk, Indian English)",
        "https://alphacephei.com/vosk/models/vosk-model-small-en-in-0.4.zip", 36, true, "vosk-model-small-en-in-0.4"
    ),
    VOICEPRINT(
        "Voice lock (Vosk speaker model)",
        "https://alphacephei.com/vosk/models/vosk-model-spk-0.4.zip", 14, true, "vosk-model-spk-0.4"
    ),
    LLM_SMALL(
        "Local AI: Qwen2.5 0.5B (4 GB phones)",
        "https://huggingface.co/litert-community/Qwen2.5-0.5B-Instruct/resolve/main/Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
        522, false, "Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task"
    ),
    /** 4-bit Qwen3 0.6B in LiteRT-LM format: smallest and newest; loads through MediaPipe 0.10.35+. Not yet phone-tested. */
    LLM_TINY(
        "Local AI: Qwen3 0.6B 4-bit (347 MB, lightest, experimental)",
        "https://huggingface.co/litert-community/Qwen3-0.6B-int4/resolve/main/qwen3_0.6b_nothink_q4_block32_ekv1280.litertlm",
        347, false, "qwen3_0.6b_nothink_q4_block32_ekv1280.litertlm"
    ),
    LLM_LARGE(
        "Local AI: Qwen2.5 1.5B (6 GB+ phones, smarter)",
        "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
        1524, false, "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task"
    ),

    // Offline speech recognition candidates (sherpa-onnx), compared in SETUP -> Speech test.
    ASR_INDIC_TA(
        "IndicConformer Tamil 120M (AI4Bharat, MIT)",
        "https://huggingface.co/csndhanasekar/sherpa-onnx-indicconformer-ta-int8/resolve/main/",
        131, false, "asr-indicconformer-ta", listOf("model.int8.onnx", "tokens.txt"),
    ),
    ASR_WHISPER_SMALL(
        "Whisper small multilingual (OpenAI, MIT)",
        "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-small/resolve/main/",
        358, false, "asr-whisper-small", listOf("small-encoder.int8.onnx", "small-decoder.int8.onnx", "small-tokens.txt"),
    ),
    ASR_OMNI_300M(
        "Omnilingual ASR 300M (Meta, Apache-2.0)",
        "https://huggingface.co/csukuangfj/sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-int8-2025-11-12/resolve/main/",
        349, false, "asr-omnilingual-300m", listOf("model.int8.onnx", "tokens.txt"),
    ),
}

sealed class DownloadState {
    data object Idle : DownloadState()
    data class Running(val kind: ModelKind, val percent: Int) : DownloadState()
    data class Failed(val kind: ModelKind, val message: String) : DownloadState()
}

class ModelStore(private val context: Context) {
    private val root = File(context.filesDir, "models").apply { mkdirs() }

    private val _state = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val state: StateFlow<DownloadState> = _state.asStateFlow()

    /** Bumped after any install/remove so screens refresh. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    fun path(kind: ModelKind): File = File(root, kind.folder)

    fun isInstalled(kind: ModelKind): Boolean {
        val f = path(kind)
        if (kind.parts.isNotEmpty()) return kind.parts.all { File(f, it).isFile && File(f, it).length() > 0 }
        return if (kind.zipped) f.isDirectory && (f.list()?.isNotEmpty() == true) else f.isFile && f.length() > 1_000_000
    }

    /** User-imported model (.task file picked from storage), e.g. a Gemma model downloaded in the browser. */
    val importedLlm: File get() = File(root, "imported-model.task")

    /** The LLM file to use: imported first, then the larger, then the smaller download. */
    fun activeLlm(): File? = listOf(importedLlm, path(ModelKind.LLM_LARGE), path(ModelKind.LLM_SMALL), path(ModelKind.LLM_TINY))
        .firstOrNull { it.isFile && it.length() > 1_000_000 }

    suspend fun download(kind: ModelKind): Boolean = withContext(Dispatchers.IO) {
        _state.value = DownloadState.Running(kind, 0)
        try {
            if (kind.parts.isNotEmpty()) {
                val dir = path(kind).apply { mkdirs() }
                kind.parts.forEachIndexed { i, name ->
                    val dest = File(dir, name)
                    if (dest.isFile && dest.length() > 0) return@forEachIndexed
                    val tmp = File(dir, "$name.part")
                    fetch(kind.url + name, tmp) { pct ->
                        _state.value = DownloadState.Running(kind, (i * 100 + pct) / kind.parts.size)
                    }
                    if (!tmp.renameTo(dest)) error("could not save $name")
                }
            } else {
                val tmp = File(root, kind.folder + ".part")
                try {
                    fetch(kind.url, tmp) { _state.value = DownloadState.Running(kind, it) }
                    if (kind.zipped) unzip(tmp, root) else {
                        path(kind).delete()
                        if (!tmp.renameTo(path(kind))) error("could not save file")
                    }
                } finally {
                    tmp.delete()
                }
            }
            _state.value = DownloadState.Idle
            _version.value++
            true
        } catch (e: Exception) {
            _state.value = DownloadState.Failed(kind, e.message ?: e.javaClass.simpleName)
            false
        }
    }

    /** Downloads one URL (following redirects) into [dest], reporting 0..100. */
    private fun fetch(url: String, dest: File, onPercent: (Int) -> Unit) {
        var conn = URL(url).openConnection() as HttpURLConnection
        var redirects = 0
        while (conn.responseCode in 300..399 && redirects < 5) {
            val next = conn.getHeaderField("Location") ?: break
            val nextUrl = URL(conn.url, next)
            conn.disconnect()
            conn = nextUrl.openConnection() as HttpURLConnection
            redirects++
        }
        if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
        val total = conn.contentLengthLong
        try {
            conn.inputStream.use { input ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastPct = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val pct = if (total > 0) (done * 100 / total).toInt() else 0
                        if (pct != lastPct) { lastPct = pct; onPercent(pct) }
                    }
                }
            }
            if (total > 0 && dest.length() != total) error("download incomplete")
        } catch (e: Exception) {
            dest.delete()
            throw e
        }
    }

    suspend fun importLlm(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)!!.use { input ->
                importedLlm.outputStream().use { input.copyTo(it, 64 * 1024) }
            }
            _version.value++
            true
        }.getOrElse { importedLlm.delete(); false }
    }

    fun remove(kind: ModelKind) {
        path(kind).deleteRecursively()
        _version.value++
    }

    fun removeImported() {
        importedLlm.delete()
        _version.value++
    }

    /** Unzips with a path check, so a bad archive cannot write outside the models folder. */
    private fun unzip(zip: File, into: File) {
        val base = into.canonicalPath + File.separator
        ZipInputStream(zip.inputStream().buffered()).use { zin ->
            while (true) {
                val entry = zin.nextEntry ?: break
                val out = File(into, entry.name)
                if (!out.canonicalPath.startsWith(base)) error("bad zip entry")
                if (entry.isDirectory) out.mkdirs() else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { zin.copyTo(it) }
                }
            }
        }
    }
}
