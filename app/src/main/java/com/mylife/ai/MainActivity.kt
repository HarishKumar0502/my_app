package com.mylife.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.mylife.ai.data.TaskEntity
import com.mylife.ai.ui.MainViewModel
import java.text.DateFormat
import java.util.Date

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val scheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = scheme) { MyLifeScreen(vm) }
        }
    }
}

@Composable
private fun MyLifeScreen(vm: MainViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Scaffold(bottomBar = {
        NavigationBar {
            NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Filled.RecordVoiceOver, null) }, label = { Text("Assistant") })
            NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Filled.Checklist, null) }, label = { Text("Tasks") })
            NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Filled.Shield, null) }, label = { Text("Setup & privacy") })
        }
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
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
    val listening by vm.listening.collectAsState()
    var typed by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.startListening()
    }
    LaunchedEffect(chat.size) { if (chat.isNotEmpty()) listState.animateScrollToItem(chat.size - 1) }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("MyLife AI", style = MaterialTheme.typography.headlineMedium)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(chat) { line ->
                Card(
                    Modifier.fillMaxWidth(if (line.fromUser) 1f else 0.9f),
                    colors = CardDefaults.cardColors(
                        containerColor = if (line.fromUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                    )
                ) { Text(line.text, Modifier.padding(12.dp)) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.Center) {
            LargeFloatingActionButton(
                onClick = {
                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    if (granted) vm.startListening() else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                },
                containerColor = if (listening) Color(0xFFD32F2F) else MaterialTheme.colorScheme.primaryContainer
            ) { Icon(Icons.Filled.Mic, contentDescription = "Speak", Modifier.size(36.dp)) }
        }
        Text(
            if (listening) "Kekkuren… (microphone ON)" else "Mic button press panni pesunga",
            Modifier.align(Alignment.CenterHorizontally), style = MaterialTheme.typography.bodySmall
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(typed, { typed = it }, Modifier.weight(1f), placeholder = { Text("Or type: naalaiku gym task add pannu") }, singleLine = true)
            IconButton(onClick = { vm.submit(typed); typed = "" }) { Icon(Icons.Filled.Send, "Send") }
        }
    }
}

@Composable
private fun TasksTab(vm: MainViewModel) {
    val tasks by vm.tasks.collectAsState()
    var query by remember { mutableStateOf("") }
    val shown = tasks.filter { query.isBlank() || it.title.contains(query, ignoreCase = true) }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search tasks & history") }, singleLine = true)
        Spacer(Modifier.padding(4.dp))
        if (shown.isEmpty()) Text("Task edhuvum illa. Assistant-kitta sollunga: \"naalaiku morning meeting task add pannu\"")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(shown, key = { it.id }) { TaskRow(it, vm) }
        }
    }
}

@Composable
private fun TaskRow(task: TaskEntity, vm: MainViewModel) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(task.completed, { vm.toggleDone(task) })
            Column(Modifier.weight(1f)) {
                Text(task.title, textDecoration = if (task.completed) TextDecoration.LineThrough else null,
                    style = MaterialTheme.typography.titleMedium)
                val due = task.dueAt?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)) }
                Text(listOfNotNull(task.category, task.priority.takeIf { it != "normal" }, task.repeat.takeIf { it != "none" }, due).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = { vm.delete(task) }) { Icon(Icons.Filled.Delete, "Delete") }
        }
    }
}

@Composable
private fun SetupTab(vm: MainViewModel) {
    val context = LocalContext.current
    val log by vm.actionLog.collectAsState()
    val lang by vm.speechLanguage.collectAsState()
    var confirmErase by remember { mutableStateOf(false) }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Setup", style = MaterialTheme.typography.headlineSmall) }
        item {
            Text("Microphone: you press the mic button, MyLife listens once, then stops. " +
                "Wake word \"Hey MyLife\" with an always-on notification comes in milestone 2.")
        }
        item {
            Text(
                if (vm.speechMayUseNetwork) "Note: on this Android version the system speech recognizer may use the network. Typing always stays offline. Milestone 2 adds fully offline whisper.cpp."
                else "Speech recognition uses the phone's on-device recognizer (audio stays on the phone).",
                style = MaterialTheme.typography.bodySmall
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(lang == "en-IN", { vm.speechLanguage.value = "en-IN" }, { Text("English / Tanglish") })
                FilterChip(lang == "ta-IN", { vm.speechLanguage.value = "ta-IN" }, { Text("தமிழ்") })
            }
        }
        if (Build.VERSION.SDK_INT >= 33) item {
            Button(onClick = { notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Allow reminder notifications") }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) item {
            OutlinedButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")))
            }) { Text("Allow on-time reminders (exact alarms)") }
        }
        item {
            OutlinedButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }) { Text("Battery optimization settings") }
            Text("Some phones (Xiaomi, Vivo, Oppo, Realme) delay reminders unless MyLife AI is set to \"No restrictions\".",
                style = MaterialTheme.typography.bodySmall)
        }
        item { Text("Privacy", style = MaterialTheme.typography.headlineSmall) }
        item { Text("All tasks and the action log are stored only on this phone. No cloud AI, no accounts, no API keys.") }
        item {
            TextButton(onClick = { confirmErase = true }) { Text("Erase all my local data", color = MaterialTheme.colorScheme.error) }
        }
        item { Text("Action log (last ${log.size})", style = MaterialTheme.typography.titleMedium) }
        items(log) { entry ->
            Text("${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(entry.at))}  ${entry.message}",
                style = MaterialTheme.typography.bodySmall)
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
