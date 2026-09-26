package com.voiceflow.offline

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewModelScope
import com.voiceflow.offline.data.SessionEntity
import com.voiceflow.offline.data.VoiceFlowRepository
import com.voiceflow.offline.service.FloatingMicService
import com.voiceflow.offline.service.TextInsertionController
import com.voiceflow.offline.speech.OfflineSpeechEngine
import com.voiceflow.offline.speech.SpeechState
import com.voiceflow.offline.speech.VoiceLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repository = (application as VoiceFlowApplication).repository
        setContent {
            VoiceFlowTheme {
                VoiceFlowScreen(repository)
            }
        }
    }
}

class VoiceFlowViewModel(
    private val repository: VoiceFlowRepository,
) : ViewModel() {
    private val _text = MutableStateFlow("")
    val text = _text.asStateFlow()
    private val _language = MutableStateFlow(VoiceLanguage.BENGALI)
    val language = _language.asStateFlow()
    private val _listening = MutableStateFlow(false)
    val listening = _listening.asStateFlow()
    private val _status = MutableStateFlow("Ready to listen")
    val status = _status.asStateFlow()
    val sessions = repository.sessions
    private var engine: OfflineSpeechEngine? = null

    fun setText(value: String) {
        _text.value = value
    }

    fun setLanguage(value: VoiceLanguage) {
        _language.value = value
    }

    fun toggleListening(context: android.content.Context) {
        if (_listening.value) {
            engine?.stop()
            engine = null
            _listening.value = false
            _status.value = "Session saved locally"
            viewModelScope.launch { repository.save(_text.value, _language.value.label) }
            return
        }
        engine = OfflineSpeechEngine(
            context = context,
            onText = { transcript ->
                _text.value = VoicePunctuationNormalizer.append(
                    current = _text.value,
                    incoming = transcript,
                    language = _language.value,
                )
            },
            onState = { state ->
                when (state) {
                    SpeechState.Loading -> {
                        _status.value = "Loading offline model…"
                    }
                    SpeechState.Listening -> {
                        _listening.value = true
                        _status.value = "Listening continuously"
                    }
                    SpeechState.Processing -> {
                        _status.value = "Processing locally…"
                    }
                    SpeechState.Stopped -> {
                        _listening.value = false
                        _status.value = "Ready to listen"
                    }
                    is SpeechState.Error -> _status.value = state.message
                }
            },
        ).also { it.start(_language.value) }
        _listening.value = true
    }

    override fun onCleared() {
        engine?.stop()
        super.onCleared()
    }
}

class VoiceFlowViewModelFactory(
    private val repository: VoiceFlowRepository,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        VoiceFlowViewModel(repository) as T
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VoiceFlowScreen(repository: VoiceFlowRepository) {
    val context = LocalContext.current
    val viewModel: VoiceFlowViewModel = viewModel(
        factory = VoiceFlowViewModelFactory(repository),
    )
    val text by viewModel.text.collectAsState()
    val language by viewModel.language.collectAsState()
    val listening by viewModel.listening.collectAsState()
    val status by viewModel.status.collectAsState()
    val sessions by viewModel.sessions.collectAsState(initial = emptyList())
    var showHistory by remember { mutableStateOf(false) }
    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) Toast.makeText(context, "Microphone permission is required", Toast.LENGTH_SHORT).show()
    }

    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = { Text("VoiceFlow Offline") },
                actions = {
                    IconButton(onClick = { showHistory = !showHistory }) {
                        Icon(Icons.Default.History, contentDescription = "Local history")
                    }
                    AssistChip(
                        onClick = {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_ACCESSIBILITY_SETTINGS,
                                ),
                            )
                        },
                        label = { Text("Private") },
                        leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 18.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(status, style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (listening) "Your voice stays on this device" else "No cloud, no account, no data trail",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VoiceLanguage.values().forEach { option ->
                    FilterChip(
                        selected = language == option,
                        onClick = { viewModel.setLanguage(option) },
                        label = { Text(option.label) },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = text,
                onValueChange = viewModel::setText,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp),
                label = { Text("New session") },
                placeholder = { Text("Speak naturally. Your words will appear here…") },
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(onClick = {
                    val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("VoiceFlow", text))
                    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                }) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy")
                }
                IconButton(onClick = {
                    TextInsertionController.insert(context, text)
                }) {
                    Icon(Icons.Default.Send, contentDescription = "Insert into focused app")
                }
                IconButton(onClick = { viewModel.setText("") }) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Clear")
                }
                Spacer(Modifier.weight(1f))
                Button(onClick = {
                    if (ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO,
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    } else {
                        viewModel.toggleListening(context)
                    }
                }) {
                    Icon(Icons.Default.Mic, contentDescription = null)
                    Text(if (listening) "Stop" else "Listen")
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (Settings.canDrawOverlays(context)) {
                        FloatingMicService.start(context, language.tag)
                    } else {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}"),
                            ),
                        )
                    }
                },
            ) {
                Text("Enable floating microphone")
            }
            if (showHistory) {
                Spacer(Modifier.height(16.dp))
                Text("Local history", style = MaterialTheme.typography.titleLarge)
                sessions.forEach { session ->
                    HistoryRow(session = session, onClick = { viewModel.setText(session.transcript) })
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun HistoryRow(session: SessionEntity, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        onClick = onClick,
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(session.transcript, maxLines = 2)
            Text(
                "${session.language} · ${java.text.DateFormat.getDateTimeInstance().format(session.createdAt)}",
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun VoiceFlowTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = androidx.compose.material3.lightColorScheme(
            primary = androidx.compose.ui.graphics.Color(0xFF4B5FD6),
            secondary = androidx.compose.ui.graphics.Color(0xFF10B981),
            background = androidx.compose.ui.graphics.Color(0xFFF7F8FC),
        ),
        content = content,
    )
}