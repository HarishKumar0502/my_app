package com.mylife.ai

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.mylife.ai.asr.AsrTestActivity
import com.mylife.ai.data.NoteEntity
import com.mylife.ai.phone.CallMonitor
import com.mylife.ai.data.TaskEntity
import com.mylife.ai.models.DownloadState
import com.mylife.ai.models.ModelKind
import com.mylife.ai.ui.ArcReactor
import com.mylife.ai.ui.EnrollState
import com.mylife.ai.ui.FridayTheme
import com.mylife.ai.ui.Hud
import com.mylife.ai.ui.HudPanel
import com.mylife.ai.ui.MainViewModel
import com.mylife.ai.ui.OrbState
import com.mylife.ai.wake.FridayService
import java.text.DateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { FridayTheme { FridayScreen(vm) } }
    }

    override fun onResume() {
        super.onResume()
        // Android 14+ only lets a microphone service start while the app is on screen, so (re)start it here.
        val micOk = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (vm.settings.wakeEnabled.value && micOk && vm.models.isInstalled(ModelKind.WAKE_WORD) && !FridayService.isRunning) {
            FridayService.start(this)
        }
    }
}

private fun Context.micGranted() =
    ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

@Composable
private fun FridayScreen(vm: MainViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val navColors = NavigationBarItemDefaults.colors(
        selectedIconColor = Hud.Cyan, selectedTextColor = Hud.Cyan, indicatorColor = Hud.Panel,
        unselectedIconColor = Hud.TextDim, unselectedTextColor = Hud.TextDim,
    )
    Scaffold(
        containerColor = Hud.Background,
        bottomBar = {
            NavigationBar(containerColor = Hud.Background) {
                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Filled.GraphicEq, null) }, label = { Text("FRIDAY", fontFamily = Hud.mono) }, colors = navColors)
                NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Filled.Checklist, null) }, label = { Text("TASKS", fontFamily = Hud.mono) }, colors = navColors)
                NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Filled.Tune, null) }, label = { Text("SETUP", fontFamily = Hud.mono) }, colors = navColors)
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().background(Hud.Background)) {
            when (tab) {
                0 -> AssistantTab(vm)
                1 -> TasksTab(vm)
                else -> SetupTab(vm)
            }
        }
    }
}

@Composable
private fun AssistantTab(vm: MainViewModel) {
    val context = LocalContext.current
    val chat by vm.chat.collectAsState()
    val state by vm.session.state.collectAsState()
    val level by vm.session.level.collectAsState()
    val heard by vm.session.heard.collectAsState()
    val wake by vm.wakeStatus.collectAsState()
    var typed by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.startListening()
    }
    LaunchedEffect(chat.size) { if (chat.isNotEmpty()) listState.animateScrollToItem(chat.size - 1) }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.size(52.dp))
            Column(Modifier.weight(1f)) {
                Text("F.R.I.D.A.Y", style = Hud.title)
                Text(
                    "WAKE: ${wakeLabel(wake)}  ·  AI: ${if (vm.localAiReady) "LOCAL MODEL" else "RULES"}",
                    style = Hud.label,
                )
            }
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
            ArcReactor(
                state, level,
                Modifier.size(210.dp).clickable {
                    when {
                        state == OrbState.LISTENING || state == OrbState.SPEAKING -> vm.stopVoice()
                        context.micGranted() -> vm.startListening()
                        else -> micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
            )
        }
        Text(
            when (state) {
                OrbState.LISTENING -> if (heard.isBlank()) "LISTENING…" else "“$heard”"
                OrbState.THINKING -> "PROCESSING…"
                OrbState.SPEAKING -> "RESPONDING"
                OrbState.IDLE -> "TAP THE CORE OR SAY \"HEY FRIDAY\""
            },
            style = Hud.label.copy(color = if (state == OrbState.IDLE) Hud.TextDim else Hud.Cyan, fontSize = 12.sp),
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp),
        )
        HudPanel(Modifier.weight(1f), title = "Comms log") {
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(chat) { line ->
                    if (line.fromUser) {
                        Text("› ${line.text}", color = Hud.Text, fontSize = 15.sp)
                    } else {
                        Row {
                            Text("FRIDAY ", style = Hud.label.copy(color = Hud.Amber))
                            Text(line.text, color = Hud.Cyan, fontSize = 15.sp)
                        }
                    }
                }
            }
        }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                typed, { typed = it }, Modifier.weight(1f),
                placeholder = { Text("YouTube la Anirudh song podu", color = Hud.TextDim) },
                singleLine = true,
            )
            IconButton(onClick = { vm.submit(typed); typed = "" }) {
                Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = Hud.Cyan)
            }
        }
    }
}

private fun wakeLabel(status: String) = when {
    status == FridayService.STATUS_LISTENING -> "ACTIVE"
    status == FridayService.STATUS_LOADING -> "LOADING"
    status == FridayService.STATUS_AWAKE -> "AWAKE"
    status.startsWith("error") -> "ERROR"
    status == FridayService.STATUS_OFF -> "OFF"
    else -> status.uppercase()
}

@Composable
private fun TasksTab(vm: MainViewModel) {
    val tasks by vm.tasks.collectAsState()
    var query by remember { mutableStateOf("") }
    val notes by vm.notes.collectAsState()
    val shown = tasks.filter { query.isBlank() || it.title.contains(query, ignoreCase = true) }
    val shownNotes = notes.filter { query.isBlank() || it.text.contains(query, ignoreCase = true) }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("MISSIONS", style = Hud.title)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search tasks, notes & history") }, singleLine = true)
        Spacer(Modifier.height(8.dp))
        if (shown.isEmpty()) Text("Task edhuvum illa. Friday-kitta sollunga: \"naalaiku morning meeting task add pannu\"", color = Hud.TextDim)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown, key = { "t${it.id}" }) { TaskRow(it, vm) }
            if (shownNotes.isNotEmpty()) item(key = "notes-title") { Text("NOTES (${shownNotes.size})", style = Hud.label) }
            items(shownNotes, key = { "n${it.id}" }) { NoteRow(it, vm) }
        }
    }
}

@Composable
private fun TaskRow(task: TaskEntity, vm: MainViewModel) {
    HudPanel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(task.completed, { vm.toggleDone(task) })
            Column(Modifier.weight(1f)) {
                Text(
                    task.title, color = if (task.completed) Hud.TextDim else Hud.Text, fontSize = 16.sp,
                    textDecoration = if (task.completed) TextDecoration.LineThrough else null,
                )
                val due = task.dueAt?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)) }
                Text(
                    listOfNotNull(task.category, task.priority.takeIf { it != "normal" }, task.repeat.takeIf { it != "none" }, due)
                        .joinToString(" · ").uppercase(Locale.ROOT),
                    style = Hud.label,
                )
            }
            IconButton(onClick = { vm.delete(task) }) { Icon(Icons.Filled.Delete, "Delete", tint = Hud.TextDim) }
        }
    }
}

@Composable
private fun NoteRow(note: NoteEntity, vm: MainViewModel) {
    HudPanel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(note.text, color = Hud.Text, fontSize = 15.sp)
                Text(
                    (if (note.source == "call") "CALL NOTE · " else "NOTE · ") +
                        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(note.createdAt)),
                    style = Hud.label,
                )
            }
            IconButton(onClick = { vm.deleteNote(note) }) { Icon(Icons.Filled.Delete, "Delete note", tint = Hud.TextDim) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SetupTab(vm: MainViewModel) {
    val context = LocalContext.current
    val log by vm.actionLog.collectAsState()
    val lang by vm.settings.speechLanguage.collectAsState()
    val engine by vm.settings.speechEngine.collectAsState()
    val wakeOn by vm.settings.wakeEnabled.collectAsState()
    val wakeStatus by vm.wakeStatus.collectAsState()
    val voiceLock by vm.settings.voiceLock.collectAsState()
    val threshold by vm.settings.voiceThreshold.collectAsState()
    val lastScore by vm.lastVoiceScore.collectAsState()
    val enroll by vm.enroll.collectAsState()
    val ttsVoice by vm.settings.ttsVoice.collectAsState()
    val rate by vm.settings.ttsRate.collectAsState()
    val pitch by vm.settings.ttsPitch.collectAsState()
    val voices by vm.voices.collectAsState()
    val llmOn by vm.settings.llmEnabled.collectAsState()
    val download by vm.models.state.collectAsState()
    // Read so the screen refreshes after a model is installed or removed.
    val modelsVersion = vm.models.version.collectAsState().value
    var confirmErase by remember { mutableStateOf(false) }

    val simplePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val callPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        FridayService.resume(context) // lets the running service start watching calls
    }
    val announceCalls by vm.settings.announceCalls.collectAsState()
    val importModel = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importModel) }
    LaunchedEffect(Unit) { vm.refreshVoices() }

    fun open(intent: Intent) = runCatching { context.startActivity(intent) }

    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "title-$modelsVersion") { Text("SYSTEMS", style = Hud.title) }

        item {
            HudPanel(title = "1 · Permissions") {
                SetupButton("Microphone", context.micGranted()) { simplePermission.launch(Manifest.permission.RECORD_AUDIO) }
                if (Build.VERSION.SDK_INT >= 33) {
                    SetupButton("Notifications", null) { simplePermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
                }
                SetupButton("Display over other apps (open Friday from anywhere)", Settings.canDrawOverlays(context)) {
                    open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                }
                if (Build.VERSION.SDK_INT >= 34) {
                    val fsi = context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
                    SetupButton("Full-screen on lock screen", fsi) {
                        open(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}")))
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    SetupButton("On-time reminders (exact alarms)", null) {
                        open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")))
                    }
                }
                SetupButton("Battery: set Friday to \"No restrictions\"", null) {
                    open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
                Hint("Xiaomi, Vivo, Oppo, Realme phones stop background listening unless battery is set to \"No restrictions\" and auto-start is allowed.")
            }
        }

        item {
            HudPanel(title = "2 · \"Hey Friday\" wake word") {
                ModelRow(vm, ModelKind.WAKE_WORD, download)
                ModelRow(vm, ModelKind.VOICEPRINT, download)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Listen for \"Hey Friday\" (also when locked)", color = Hud.Text, modifier = Modifier.weight(1f))
                    Switch(
                        checked = wakeOn,
                        enabled = vm.models.isInstalled(ModelKind.WAKE_WORD) && context.micGranted(),
                        onCheckedChange = vm::setWake,
                    )
                }
                Text("STATUS: ${wakeStatus.uppercase()}", style = Hud.label.copy(color = if (wakeStatus.startsWith("error")) Hud.Danger else Hud.Cyan))
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Voice lock: wake only for my voice", color = Hud.Text, modifier = Modifier.weight(1f))
                    Switch(voiceLock, vm.settings::setVoiceLock)
                }
                Text(
                    when (val e = enroll) {
                        is EnrollState.Recording -> "Ippo \"Hey Friday\" sollunga… ${e.done}/${e.total}"
                        EnrollState.Saved -> "Unga voice save aachu ✓"
                        is EnrollState.Failed -> e.message
                        EnrollState.Idle -> if (vm.voiceEnrolled) "Voice trained ✓" else "Voice innum train pannala."
                    },
                    color = if (enroll is EnrollState.Failed) Hud.Danger else Hud.Text,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = vm::enrollVoice, enabled = context.micGranted()) { Text("Train my voice") }
                    if (vm.voiceEnrolled) TextButton(onClick = vm::clearVoice) { Text("Reset") }
                }
                Text("Strictness: ${"%.2f".format(threshold)}" + (lastScore?.let { "   ·   last match: ${"%.2f".format(it)}" } ?: ""), style = Hud.label)
                Slider(threshold, vm.settings::setVoiceThreshold, valueRange = 0.30f..0.85f)
                Hint("If Friday ignores you, lower the strictness a little. If other people can wake it, raise it. " +
                    "Voice lock reduces false wakes; it is not a security lock like a fingerprint.")
                Hint("Over the lock screen Friday can answer, add tasks, set reminders, torch, volume and time. " +
                    "Opening YouTube or other apps asks for your fingerprint/PIN first (an Android rule).")
            }
        }

        item {
            HudPanel(title = "Calls") {
                val callsGranted = CallMonitor.canWatch(context) && CallMonitor.canAnswer(context)
                SetupButton("Calls: know when it rings, answer/decline by voice", callsGranted) {
                    callPermissions.launch(arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Announce incoming calls", color = Hud.Text, modifier = Modifier.weight(1f))
                    Switch(announceCalls, vm.settings::setAnnounceCalls, enabled = callsGranted)
                }
                Hint("While it rings, say \"Hey Friday, call edu\" to answer or \"call cut pannu\" to decline. " +
                    "After a call: \"call note: ...\" saves a note on this phone.")
                Hint("Android limits: apps cannot hear or talk into the call itself, cannot see who is calling without " +
                    "call-log access, and Friday never answers a call on its own. \"Hey Friday\" pauses during a call.")
            }
        }

        item {
            HudPanel(title = "3 · Speech recognition") {
                Text("Language", style = Hud.label)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(lang == "ta-IN", { vm.settings.setSpeechLanguage("ta-IN") }, { Text("தமிழ் + Tanglish") })
                    FilterChip(lang == "en-IN", { vm.settings.setSpeechLanguage("en-IN") }, { Text("English (India)") })
                }
                Text("Engine", style = Hud.label)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(engine == "offline", { vm.settings.setSpeechEngine("offline") }, { Text("Offline (default)") })
                    FilterChip(engine == "best", { vm.settings.setSpeechEngine("best") }, { Text("Google online") })
                }
                Hint(
                    if (engine == "best") "ONLINE: Google's speech service may send your audio to Google. Temporary option until an offline Tamil engine passes the speech test."
                    else "Audio stays on the phone (Android 12+ on-device recognizer). If your phone has no offline Tamil pack, use the Speech test below to compare offline engines."
                )
                OutlinedButton(onClick = { open(Intent(context, AsrTestActivity::class.java)) }) {
                    Text("Speech test & diagnostics")
                }
            }
        }

        item {
            HudPanel(title = "4 · Friday's voice") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(ttsVoice.isEmpty(), { vm.settings.setTtsVoice("") }, { Text("Auto") })
                    voices.take(10).forEach { v ->
                        FilterChip(
                            ttsVoice == v.name, { vm.settings.setTtsVoice(v.name) },
                            { Text("${v.locale.displayLanguage} ${v.locale.country} · ${v.name.takeLast(10)}") },
                        )
                    }
                }
                Text("Speed ${"%.1f".format(rate)}", style = Hud.label)
                Slider(rate, vm.settings::setTtsRate, valueRange = 0.6f..1.6f)
                Text("Pitch ${"%.1f".format(pitch)}", style = Hud.label)
                Slider(pitch, vm.settings::setTtsPitch, valueRange = 0.6f..1.5f)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = vm::testVoice) { Text("Test voice") }
                    OutlinedButton(onClick = {
                        open(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }) { Text("Install Tamil voice") }
                }
                Hint("Tamil-script replies use a Tamil voice; Tanglish replies use the Indian-English voice. Google's \"Speech Services\" voices sound the most natural.")
            }
        }

        item {
            HudPanel(title = "5 · Local AI (on this phone)") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Use local AI for questions and chat", color = Hud.Text, modifier = Modifier.weight(1f))
                    Switch(llmOn, vm.settings::setLlmEnabled)
                }
                Text("ACTIVE MODEL: ${vm.activeModelName ?: "none"}", style = Hud.label.copy(color = Hud.Cyan))
                ModelRow(vm, ModelKind.LLM_TINY, download)
                ModelRow(vm, ModelKind.LLM_SMALL, download)
                ModelRow(vm, ModelKind.LLM_LARGE, download)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { importModel.launch(arrayOf("*/*")) }) { Text("Import .task model") }
                    if (vm.models.importedLlm.exists()) TextButton(onClick = vm::removeImported) { Text("Remove imported") }
                }
                Hint("Runs fully offline once downloaded. Download on Wi-Fi. The 0.5B model suits 4 GB phones; 1.5B is smarter but needs 6 GB+. " +
                    "You can also import a MediaPipe .task model (for example Gemma 3 1B, after accepting its license on Hugging Face). " +
                    "Small models make mistakes, especially in Tamil; actions they suggest still pass Friday's safety checks.")
            }
        }

        item {
            HudPanel(title = "Privacy") {
                Text("Tasks, notes you asked for, your voiceprint and the AI models stay on this phone. No accounts, no API keys.", color = Hud.Text)
                Hint("Conversations are never saved. The chat and the action log below live in memory only and are cleared when a conversation ends or the app closes.")
                Hint("Internet is used only to download models, and by the Google speech service if you choose \"Google online\".")
                TextButton(onClick = { confirmErase = true }) { Text("Erase all my local data", color = Hud.Danger) }
            }
        }
        item { Text("ACTION LOG · THIS SESSION, NOT SAVED (${log.size})", style = Hud.label) }
        items(log) { entry ->
            Text(
                "${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(entry.at))}  ${entry.message}",
                style = Hud.label.copy(letterSpacing = 0.sp, color = Hud.TextDim),
            )
        }
    }

    if (confirmErase) AlertDialog(
        onDismissRequest = { confirmErase = false },
        title = { Text("Erase everything?") },
        text = { Text("All tasks, reminders and the action log will be deleted from this phone. This cannot be undone.") },
        confirmButton = { TextButton(onClick = { vm.eraseAll(); confirmErase = false }) { Text("Erase") } },
        dismissButton = { TextButton(onClick = { confirmErase = false }) { Text("Cancel") } },
    )
}

@Composable
private fun SetupButton(label: String, granted: Boolean?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            when (granted) { true -> "✓"; false -> "✗"; null -> "•" },
            color = when (granted) { true -> Hud.Ok; false -> Hud.Danger; null -> Hud.TextDim },
            modifier = Modifier.width(22.dp),
        )
        Text(label, color = Hud.Text, modifier = Modifier.weight(1f))
        if (granted != true) TextButton(onClick = onClick) { Text("ALLOW", fontFamily = Hud.mono) }
    }
}

@Composable
private fun ModelRow(vm: MainViewModel, kind: ModelKind, download: DownloadState) {
    val installed = vm.models.isInstalled(kind)
    Column(Modifier.padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(kind.title, color = Hud.Text)
                Text(if (installed) "INSTALLED" else "${kind.approxMb} MB DOWNLOAD", style = Hud.label.copy(color = if (installed) Hud.Ok else Hud.TextDim))
            }
            val busy = download is DownloadState.Running
            if (installed) TextButton(onClick = { vm.removeModel(kind) }) { Text("Remove", color = Hud.TextDim) }
            else TextButton(onClick = { vm.download(kind) }, enabled = !busy) { Text("Download") }
        }
        when (download) {
            is DownloadState.Running -> if (download.kind == kind) {
                LinearProgressIndicator(progress = { download.percent / 100f }, modifier = Modifier.fillMaxWidth(), color = Hud.Cyan)
            }
            is DownloadState.Failed -> if (download.kind == kind) Text("Failed: ${download.message}", color = Hud.Danger, fontSize = 12.sp)
            DownloadState.Idle -> Unit
        }
    }
}

@Composable
private fun Hint(text: String) = Text(text, color = Hud.TextDim, fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
