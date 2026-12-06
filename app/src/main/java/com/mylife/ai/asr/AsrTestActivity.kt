package com.mylife.ai.asr

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.mylife.ai.models.DownloadState
import com.mylife.ai.MyLifeApp
import com.mylife.ai.ui.FridayTheme
import com.mylife.ai.ui.Hud
import com.mylife.ai.ui.HudPanel
import com.mylife.ai.voice.VoiceDiagnostics
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

/** SETUP → Speech recognition test & diagnostics. */
class AsrTestActivity : ComponentActivity() {
    private val vm: AsrTestViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        VoiceDiagnostics.snapshot(this)
        setContent { FridayTheme { AsrTestScreen(vm) } }
    }
}

@Composable
private fun AsrTestScreen(vm: AsrTestViewModel) {
    val context = LocalContext.current
    val app = context.applicationContext as MyLifeApp
    val scope = rememberCoroutineScope()
    val recorded by vm.recorded.collectAsState()
    val recordingId by vm.recordingId.collectAsState()
    val level by vm.level.collectAsState()
    val results by vm.results.collectAsState()
    val running by vm.running.collectAsState()
    val lang by vm.language.collectAsState()
    val env by VoiceDiagnostics.environment.collectAsState()
    val events by VoiceDiagnostics.events.collectAsState()
    val download by app.models.state.collectAsState()
    val modelsVersion = app.models.version.collectAsState().value
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val micOk = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    LaunchedEffect(Unit) { if (!micOk) micPermission.launch(Manifest.permission.RECORD_AUDIO) }

    fun copy(label: String, text: String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
    }
    fun share(text: String) {
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share report"))
    }

    LazyColumn(
        Modifier.fillMaxSize().background(Hud.Background).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "t$modelsVersion") { Text("SPEECH TEST", style = Hud.title) }

        item {
            HudPanel(title = "Phone speech setup") {
                env.forEach { Text(it, color = Hud.Text, fontSize = 13.sp) }
                Row {
                    TextButton(onClick = { VoiceDiagnostics.snapshot(context) }) { Text("Refresh") }
                    TextButton(onClick = { share(VoiceDiagnostics.report()) }) { Text("Share diagnostics") }
                    TextButton(onClick = VoiceDiagnostics::clear) { Text("Clear log") }
                }
            }
        }

        item {
            HudPanel(title = "Engines (all offline)") {
                vm.engines.forEach { e ->
                    val why = e.unavailableReason()
                    Text(e.title, color = Hud.Text)
                    Text(why ?: "READY", style = Hud.label.copy(color = if (why == null) Hud.Ok else Hud.TextDim))
                    if (e is ModelBackedEngine && !app.models.isInstalled(e.model)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${e.model.approxMb} MB", style = Hud.label, modifier = Modifier.weight(1f))
                            TextButton(
                                onClick = { scope.launch { app.models.download(e.model) } },
                                enabled = download !is DownloadState.Running,
                            ) { Text("Download") }
                        }
                        val d = download
                        if (d is DownloadState.Running && d.kind == e.model) {
                            LinearProgressIndicator(progress = { d.percent / 100f }, modifier = Modifier.fillMaxWidth(), color = Hud.Cyan)
                        }
                        if (d is DownloadState.Failed && d.kind == e.model) Text("Failed: ${d.message}", color = Hud.Danger, fontSize = 12.sp)
                    }
                }
                Text("Language hint for engines", style = Hud.label)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(lang == "ta-IN", { vm.language.value = "ta-IN" }, { Text("Tamil") })
                    FilterChip(lang == "en-IN", { vm.language.value = "en-IN" }, { Text("English (India)") })
                }
            }
        }

        item {
            HudPanel(title = "1 · Record the 10 commands") {
                Text(
                    "Tap Record, say the sentence naturally (as you would talk to Friday), tap Stop. " +
                        "Recordings stay inside Friday on this phone; delete them any time.",
                    color = Hud.TextDim, fontSize = 12.sp,
                )
                if (recordingId != null) LinearProgressIndicator(progress = { level }, modifier = Modifier.fillMaxWidth(), color = Hud.Amber)
            }
        }

        items(AsrTestSuite.commands, key = { it.id }) { c ->
            HudPanel {
                Text("${c.id}. ${c.prompt}", color = Hud.Text, fontSize = 15.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        recorded[c.id]?.let { "RECORDED %.1f s".format(it) } ?: "NOT RECORDED",
                        style = Hud.label.copy(color = if (recorded[c.id] != null) Hud.Ok else Hud.TextDim),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = { vm.toggleRecord(c.id) },
                        enabled = micOk && running == null && (recordingId == null || recordingId == c.id),
                    ) { Text(if (recordingId == c.id) "Stop" else if (recorded[c.id] != null) "Re-record" else "Record") }
                }
                results[c.id]?.forEach { r ->
                    val e = vm.engines.firstOrNull { it.id == r.engineId }
                    Column(Modifier.padding(top = 6.dp)) {
                        Text(e?.title ?: r.engineId, style = Hud.label.copy(color = Hud.Amber))
                        Text(r.result.error?.let { "ERROR: $it" } ?: "“${r.result.text}”",
                            color = if (r.result.error != null) Hud.Danger else Hud.Cyan)
                        r.score?.let { s ->
                            Text(
                                "${if (s.intentCorrect) "✓" else "✗"} ${s.parsed}   ·   EN words ${if (s.englishWordsKept) "✓" else "✗"}   ·   ${r.result.millis} ms",
                                color = if (s.intentCorrect) Hud.Ok else Hud.Danger, fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
        }

        item {
            HudPanel(title = "2 · Run & report") {
                if (running != null) {
                    Text("Running: $running", color = Hud.Amber)
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Hud.Amber)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = vm::runAll, enabled = running == null && recorded.isNotEmpty()) { Text("Run all engines") }
                    OutlinedButton(onClick = { share(vm.report() + "\n\n" + VoiceDiagnostics.report()) }, enabled = results.isNotEmpty()) {
                        Text("Share report")
                    }
                }
                Row {
                    TextButton(onClick = { copy("Friday speech report", vm.report() + "\n\n" + VoiceDiagnostics.report()) }) { Text("Copy report") }
                    TextButton(onClick = vm::deleteAll) { Text("Delete my recordings", color = Hud.Danger) }
                }
                Text("Send the report back to Claude to fill docs/FRIDAY_VOICE_TEST_REPORT.md.", color = Hud.TextDim, fontSize = 12.sp)
            }
        }

        item { Text("RECOGNIZER EVENTS (LAST ${minOf(events.size, 40)})", style = Hud.label) }
        items(events.takeLast(40).reversed()) { Text(it, color = Hud.TextDim, fontSize = 11.sp, fontFamily = Hud.mono) }
    }
}
