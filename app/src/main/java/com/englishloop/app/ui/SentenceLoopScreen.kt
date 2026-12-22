package com.englishloop.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.englishloop.app.model.SentenceItem
import com.englishloop.app.tts.LoopPlaybackState
import com.englishloop.app.tts.SentenceLoopPlayer
import com.englishloop.app.tts.VoiceOption

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SentenceLoopScreen(
    sentences: List<SentenceItem>,
    playbackState: LoopPlaybackState,
    onAddSentence: (english: String, meaning: String) -> Unit,
    onDeleteSentence: (SentenceItem) -> Unit,
    onPlaySingle: (SentenceItem) -> Unit,
    onPlayAll: () -> Unit,
    onStop: () -> Unit,
    onRepeatCountChange: (Int) -> Unit,
    onGapSecondsChange: (Int) -> Unit,
    onSpeechRateChange: (Float) -> Unit,
    onSelectVoice: (String) -> Unit,
    onPreviewVoice: (String) -> Unit,
    onOpenVoiceSettings: () -> Unit
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var showVoiceDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "English Loop",
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Listen, repeat & memorize",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    if (playbackState.isPlaying) {
                        FilledTonalButton(
                            onClick = onStop,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            ),
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = "Stop", modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Stop")
                        }
                    } else if (sentences.isNotEmpty()) {
                        FilledTonalButton(
                            onClick = onPlayAll,
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            Icon(Icons.Default.Repeat, contentDescription = "Play All", modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Play All")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Sentence")
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            playbackState.errorMessage?.let { error ->
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        )
                    ) {
                        Text(
                            text = error,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            item {
                AnimatedVisibility(visible = playbackState.isPlaying) {
                    NowPlayingCard(
                        playbackState = playbackState,
                        onStop = onStop
                    )
                }
            }

            item {
                LoopSettingsCard(
                    playbackState = playbackState,
                    onRepeatCountChange = onRepeatCountChange,
                    onGapSecondsChange = onGapSecondsChange,
                    onSpeechRateChange = onSpeechRateChange,
                    onOpenVoicePicker = { showVoiceDialog = true }
                )
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Your Sentences (${sentences.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (sentences.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "No sentences yet",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Tap the + button to add an English sentence and hear it on repeat.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(sentences, key = { it.id }) { item ->
                    val isCurrent = playbackState.isPlaying && playbackState.currentSentenceId == item.id
                    SentenceCard(
                        item = item,
                        isPlayingThis = isCurrent,
                        onPlay = { onPlaySingle(item) },
                        onStop = onStop,
                        onDelete = { onDeleteSentence(item) }
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        AddSentenceDialog(
            onDismiss = { showAddDialog = false },
            onSave = { english, meaning ->
                onAddSentence(english, meaning)
                showAddDialog = false
            }
        )
    }

    if (showVoiceDialog) {
        VoicePickerDialog(
            voices = playbackState.availableVoices,
            selectedVoiceName = playbackState.selectedVoiceName,
            isUsingGoogleEngine = playbackState.isUsingGoogleEngine,
            onSelectVoice = { name ->
                onSelectVoice(name)
                showVoiceDialog = false
            },
            onPreviewVoice = onPreviewVoice,
            onOpenVoiceSettings = onOpenVoiceSettings,
            onDismiss = { showVoiceDialog = false }
        )
    }
}

@Composable
private fun NowPlayingCard(
    playbackState: LoopPlaybackState,
    onStop: () -> Unit
) {
    val repeatLabel = if (playbackState.totalRepeats == SentenceLoopPlayer.INFINITE_LOOP) {
        "Repeat ${playbackState.currentRepeat} / ∞"
    } else {
        "Repeat ${playbackState.currentRepeat} / ${playbackState.totalRepeats}"
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = repeatLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                TextButton(onClick = onStop) {
                    Text("Stop")
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = playbackState.currentSentenceText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

@Composable
private fun LoopSettingsCard(
    playbackState: LoopPlaybackState,
    onRepeatCountChange: (Int) -> Unit,
    onGapSecondsChange: (Int) -> Unit,
    onSpeechRateChange: (Float) -> Unit,
    onOpenVoicePicker: () -> Unit
) {
    val repeatOptions = listOf(
        3 to "3x",
        5 to "5x",
        10 to "10x",
        20 to "20x",
        SentenceLoopPlayer.INFINITE_LOOP to "∞ Loop"
    )
    val gapOptions = listOf(1, 2, 3, 5)
    val speedOptions = listOf(
        0.75f to "0.75x Slow",
        0.9f to "0.9x Clear",
        1.0f to "1.0x Natural",
        1.15f to "1.15x Fast"
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (playbackState.isUsingGoogleEngine) {
                            "Natural Voice (Google Speech)"
                        } else {
                            "Natural Voice"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = playbackState.selectedVoiceLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onOpenVoicePicker,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("Change")
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

            Text(
                text = "Repeat Count",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                repeatOptions.forEach { (value, label) ->
                    FilterChip(
                        selected = playbackState.totalRepeats == value,
                        onClick = { onRepeatCountChange(value) },
                        label = { Text(label) }
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = "Pause Between Repeats (for speaking along)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                gapOptions.forEach { seconds ->
                    FilterChip(
                        selected = playbackState.gapSeconds == seconds,
                        onClick = { onGapSecondsChange(seconds) },
                        label = { Text("${seconds}s") }
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = "Voice Speed",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                speedOptions.forEach { (rate, label) ->
                    FilterChip(
                        selected = playbackState.speechRate == rate,
                        onClick = { onSpeechRateChange(rate) },
                        label = { Text(label) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SentenceCard(
    item: SentenceItem,
    isPlayingThis: Boolean,
    onPlay: () -> Unit,
    onStop: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        border = if (isPlayingThis) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.englishText,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                if (item.meaningText.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = item.meaningText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Heard ${item.practicedCount}x",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            Spacer(Modifier.width(8.dp))

            IconButton(
                onClick = { if (isPlayingThis) onStop() else onPlay() }
            ) {
                Icon(
                    imageVector = if (isPlayingThis) Icons.Default.Stop else Icons.Default.PlayArrow,
                    contentDescription = if (isPlayingThis) "Stop" else "Play Loop",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
            }

            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Delete",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun AddSentenceDialog(
    onDismiss: () -> Unit,
    onSave: (english: String, meaning: String) -> Unit
) {
    var englishText by remember { mutableStateOf("") }
    var meaningText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Sentence") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = englishText,
                    onValueChange = { englishText = it },
                    label = { Text("English Sentence *") },
                    placeholder = { Text("e.g. How have you been lately?") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = meaningText,
                    onValueChange = { meaningText = it },
                    label = { Text("Hindi Meaning / Note (Optional)") },
                    placeholder = { Text("e.g. Aajkal aap kaise ho?") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(englishText.trim(), meaningText.trim()) },
                enabled = englishText.trim().isNotEmpty()
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun VoicePickerDialog(
    voices: List<VoiceOption>,
    selectedVoiceName: String?,
    isUsingGoogleEngine: Boolean,
    onSelectVoice: (String) -> Unit,
    onPreviewVoice: (String) -> Unit,
    onOpenVoiceSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Choose Natural Voice")
                Text(
                    text = if (isUsingGoogleEngine) {
                        "Tap play to test a voice. Online HD voices sound most human."
                    } else {
                        "Tap play to test available English voices."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            if (voices.isEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "No extra voices listed on this device yet.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Tap 'Download HD Voices' below to install Google Speech natural English voices.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(voices, key = { it.name }) { voice ->
                        val isSelected = voice.name == selectedVoiceName
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectVoice(voice.name) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = { onSelectVoice(voice.name) }
                                )
                                Text(
                                    text = voice.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { onPreviewVoice(voice.name) }) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = "Test Voice",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        },
        dismissButton = {
            TextButton(onClick = onOpenVoiceSettings) {
                Text("Download HD Voices")
            }
        }
    )
}

