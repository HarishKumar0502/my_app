package com.mylife.ai.llm

import android.content.Context
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.mylife.ai.assistant.FallbackUnderstanding
import com.mylife.ai.models.ModelStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * On-device language model (MediaPipe LLM Inference). Runs only when the rule parser does not understand,
 * and unloads after two idle minutes to give the RAM back. Its output is either intent JSON, which still
 * goes through IntentValidator, or a short spoken answer.
 */
class LocalLlm(
    private val context: Context,
    private val models: ModelStore,
    private val enabled: () -> Boolean,
) : FallbackUnderstanding {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()
    private var engine: LlmInference? = null
    private var loadedFile: File? = null
    private var unloadJob: Job? = null

    fun isReady(): Boolean = enabled() && models.activeLlm() != null

    override suspend fun toIntentJson(utterance: String): String? {
        if (!enabled()) return null
        val file = models.activeLlm() ?: return null
        return lock.withLock {
            withContext(Dispatchers.Default) {
                val llm = load(file)
                val answer = llm.generateResponse(prompt(file.name, utterance))
                scheduleUnload()
                clean(answer)
            }
        }
    }

    private fun load(file: File): LlmInference {
        engine?.let { if (loadedFile == file) return it }
        engine?.close()
        val options = LlmInference.LlmInferenceOptions.builder()
            .setModelPath(file.absolutePath)
            .setMaxTokens(512)
            .build()
        return LlmInference.createFromOptions(context, options).also { engine = it; loadedFile = file }
    }

    private fun scheduleUnload() {
        unloadJob?.cancel()
        unloadJob = scope.launch {
            delay(120_000)
            lock.withLock { engine?.close(); engine = null; loadedFile = null }
        }
    }

    private fun clean(raw: String): String = raw
        .replace("<|im_end|>", "")
        .replace("<end_of_turn>", "")
        .trim()
        .take(600)

    private fun prompt(fileName: String, user: String): String {
        val system = SYSTEM_PROMPT
        return if (fileName.contains("gemma", ignoreCase = true)) {
            "<start_of_turn>user\n$system\n\nUser: $user<end_of_turn>\n<start_of_turn>model\n"
        } else {
            "<|im_start|>system\n$system<|im_end|>\n<|im_start|>user\n$user<|im_end|>\n<|im_start|>assistant\n"
        }
    }

    private companion object {
        val SYSTEM_PROMPT = """
            You are Friday, a friendly offline phone assistant. The user speaks Tamil, English or Tanglish.
            If the user asks for one of these actions, answer with ONLY one JSON object and nothing else:
            {"intent":"add_task","params":{"title":"...","due":"YYYY-MM-DDTHH:MM"}}
            {"intent":"list_tasks","params":{"scope":"today|tomorrow|week|all"}}
            {"intent":"set_alarm","params":{"hour":"0-23","minute":"0-59"}}
            {"intent":"play_media","params":{"query":"song name","app":"youtube"}}
            {"intent":"open_app","params":{"app":"app name"}}
            {"intent":"flashlight","params":{"state":"on|off"}}
            {"intent":"volume","params":{"direction":"up|down|mute"}}
            {"intent":"tell_time","params":{}}
            Otherwise reply in plain words, in the same language style as the user (Tanglish if they used Tanglish),
            in at most two short sentences. Never invent facts about the user's tasks.
        """.trimIndent()
    }
}
