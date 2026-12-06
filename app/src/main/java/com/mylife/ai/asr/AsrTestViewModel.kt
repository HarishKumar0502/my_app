package com.mylife.ai.asr

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mylife.ai.MyLifeApp
import com.mylife.ai.voice.VoiceDiagnostics
import com.mylife.ai.wake.FridayService
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class EngineRun(val engineId: String, val result: AsrResult, val score: Score?)

/**
 * The in-app speech recognition test: record the 10 spec commands once in the owner's voice, run every
 * available offline engine on the same recordings, and score what Friday understood.
 * Recordings stay in the app's private storage until deleted.
 */
class AsrTestViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MyLifeApp
    private val dir = File(app.filesDir, "asr_test").apply { mkdirs() }
    private val recorder = PcmRecorder()

    val engines: List<AsrEngine> = AsrEngines.all(app, app.models)

    private val _recorded = MutableStateFlow(loadRecorded())
    val recorded: StateFlow<Map<Int, Float>> = _recorded.asStateFlow()

    private val _recordingId = MutableStateFlow<Int?>(null)
    val recordingId: StateFlow<Int?> = _recordingId.asStateFlow()
    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level.asStateFlow()

    private val _results = MutableStateFlow<Map<Int, List<EngineRun>>>(emptyMap())
    val results: StateFlow<Map<Int, List<EngineRun>>> = _results.asStateFlow()

    private val _running = MutableStateFlow<String?>(null)
    val running: StateFlow<String?> = _running.asStateFlow()

    val language = MutableStateFlow("ta-IN")
    private var recordJob: Job? = null

    private fun file(id: Int) = File(dir, "cmd$id.wav")

    private fun loadRecorded(): Map<Int, Float> = AsrTestSuite.commands.mapNotNull { c ->
        val f = file(c.id)
        if (f.exists()) c.id to ((f.length() - 44) / 2f / PcmRecorder.SAMPLE_RATE) else null
    }.toMap()

    fun toggleRecord(id: Int) {
        if (_recordingId.value == id) { recorder.stop(); return }
        if (_recordingId.value != null) return
        FridayService.pause(app) // only one microphone user at a time
        _recordingId.value = id
        recordJob = viewModelScope.launch {
            try {
                val samples = recorder.record(8000) { _level.value = it }
                PcmRecorder.saveWav(samples, file(id))
                _recorded.value = loadRecorded()
                _results.update { it - id }
            } catch (e: Exception) {
                VoiceDiagnostics.log("test recording failed: ${e.message}")
            } finally {
                _recordingId.value = null
                _level.value = 0f
                FridayService.resume(app)
            }
        }
    }

    fun deleteAll() {
        dir.listFiles()?.forEach { it.delete() }
        _recorded.value = emptyMap()
        _results.value = emptyMap()
    }

    /** Runs every ready engine on every recording, one at a time (fair timing, bounded memory). */
    fun runAll() {
        if (_running.value != null) return
        viewModelScope.launch {
            try {
                for (engine in engines) {
                    if (engine.unavailableReason() != null) continue
                    for (c in AsrTestSuite.commands) {
                        val f = file(c.id)
                        if (!f.exists()) continue
                        _running.value = "${engine.title}: command ${c.id}"
                        val samples = PcmRecorder.loadWav(f)
                        val res = runCatching { engine.transcribe(samples, PcmRecorder.SAMPLE_RATE, language.value) }
                            .getOrElse { AsrResult("", 0, it.message ?: it.javaClass.simpleName) }
                        val score = if (res.error == null) AsrTestSuite.score(c, res.text) else null
                        _results.update { m ->
                            m + (c.id to (m[c.id].orEmpty().filterNot { it.engineId == engine.id } + EngineRun(engine.id, res, score)))
                        }
                    }
                    if (engine is AutoCloseable) runCatching { engine.close() }
                }
            } finally {
                _running.value = null
            }
        }
    }

    /** Markdown report to paste into docs/FRIDAY_VOICE_TEST_REPORT.md. */
    fun report(): String = buildString {
        appendLine("## On-device recognition test")
        VoiceDiagnostics.environment.value.forEach { appendLine("- $it") }
        appendLine("- Engine language setting: ${language.value}")
        appendLine()
        engines.forEach { e ->
            val runs = _results.value.values.flatten().filter { it.engineId == e.id }
            val ok = runs.count { it.score?.intentCorrect == true }
            val kept = runs.count { it.score?.englishWordsKept == true }
            val avg = runs.filter { it.result.error == null }.map { it.result.millis }.average().takeIf { !it.isNaN() }
            appendLine("### ${e.title}")
            appendLine(e.unavailableReason()?.let { "Not run: $it" }
                ?: "Intent correct: $ok/${runs.size} · English words kept: $kept/${runs.size} · avg time: ${avg?.toInt() ?: "-"} ms")
            appendLine()
            appendLine("| # | Said | Recognized | Understood as | Intent | EN kept | ms |")
            appendLine("|---|---|---|---|---|---|---|")
            AsrTestSuite.commands.forEach { c ->
                val r = _results.value[c.id]?.firstOrNull { it.engineId == e.id } ?: return@forEach
                appendLine(
                    "| ${c.id} | ${c.prompt} | ${r.result.error?.let { "ERROR: $it" } ?: r.result.text} | " +
                        "${r.score?.parsed ?: "-"} | ${mark(r.score?.intentCorrect)} | ${mark(r.score?.englishWordsKept)} | ${r.result.millis} |"
                )
            }
            appendLine()
        }
        appendLine("Recordings: ${_recorded.value.size}/10 (owner's voice, kept on the phone only).")
    }

    private fun mark(b: Boolean?) = when (b) { true -> "✓"; false -> "✗"; null -> "-" }

    override fun onCleared() {
        recorder.stop()
        engines.filterIsInstance<AutoCloseable>().forEach { runCatching { it.close() } }
    }
}
