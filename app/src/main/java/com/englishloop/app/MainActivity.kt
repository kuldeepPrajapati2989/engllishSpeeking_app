package com.englishloop.app

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.englishloop.app.data.SentenceRepository
import com.englishloop.app.model.SentenceItem
import com.englishloop.app.tts.SentenceLoopPlayer
import com.englishloop.app.ui.SentenceLoopScreen
import com.englishloop.app.ui.theme.EnglishLoopTheme

class MainActivity : ComponentActivity() {

    private lateinit var repository: SentenceRepository
    private lateinit var loopPlayer: SentenceLoopPlayer
    private var sentences by mutableStateOf<List<SentenceItem>>(emptyList())
    private var savedGeminiApiKey by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        repository = SentenceRepository(this)
        sentences = repository.loadSentences()
        savedGeminiApiKey = repository.getGeminiApiKey()

        loopPlayer = SentenceLoopPlayer(
            context = this,
            initialRepeatCount = repository.getRepeatCount(),
            initialGapSeconds = repository.getGapSeconds(),
            initialSpeechRate = repository.getSpeechRate(),
            preferredVoiceName = repository.getSelectedVoiceName(),
            initialUseGeminiVoice = repository.getUseGeminiVoice(),
            initialGeminiApiKey = savedGeminiApiKey,
            initialGeminiVoiceName = repository.getGeminiVoiceName(),
            onSentencePracticed = { practicedId ->
                sentences = sentences.map { item ->
                    if (item.id == practicedId) {
                        item.copy(practicedCount = item.practicedCount + 1)
                    } else {
                        item
                    }
                }
                repository.saveSentences(sentences)
            }
        )

        setContent {
            EnglishLoopTheme {
                val playbackState by loopPlayer.state.collectAsState()

                SentenceLoopScreen(
                    sentences = sentences,
                    playbackState = playbackState,
                    savedGeminiApiKey = savedGeminiApiKey,
                    onAddSentence = { english, meaning ->
                        val newItem = SentenceItem(
                            englishText = english,
                            meaningText = meaning
                        )
                        sentences = listOf(newItem) + sentences
                        repository.saveSentences(sentences)
                    },
                    onDeleteSentence = { target ->
                        if (playbackState.currentSentenceId == target.id) {
                            loopPlayer.stop()
                        }
                        sentences = sentences.filterNot { it.id == target.id }
                        repository.saveSentences(sentences)
                    },
                    onPlaySingle = { item ->
                        loopPlayer.playSingle(item)
                    },
                    onPlayAll = {
                        loopPlayer.playAll(sentences)
                    },
                    onStop = {
                        loopPlayer.stop()
                    },
                    onRepeatCountChange = { count ->
                        loopPlayer.setRepeatCount(count)
                        repository.saveRepeatCount(count)
                    },
                    onGapSecondsChange = { seconds ->
                        loopPlayer.setGapSeconds(seconds)
                        repository.saveGapSeconds(seconds)
                    },
                    onSpeechRateChange = { rate ->
                        loopPlayer.setSpeechRate(rate)
                        repository.saveSpeechRate(rate)
                    },
                    onSelectVoice = { voiceName ->
                        loopPlayer.selectVoice(voiceName)
                        repository.saveSelectedVoiceName(voiceName)
                    },
                    onPreviewVoice = { voiceName ->
                        loopPlayer.previewVoice(voiceName)
                        repository.saveSelectedVoiceName(voiceName)
                    },
                    onOpenVoiceSettings = {
                        openTtsVoiceSettings()
                    },
                    onSaveGeminiConfig = { enabled, apiKey, voiceName ->
                        val cleanKey = apiKey.trim()
                        savedGeminiApiKey = cleanKey
                        repository.saveUseGeminiVoice(enabled)
                        repository.saveGeminiApiKey(cleanKey)
                        repository.saveGeminiVoiceName(voiceName)
                        loopPlayer.setGeminiConfig(enabled, cleanKey, voiceName)
                    },
                    onPreviewGeminiVoice = { voiceName, apiKey ->
                        val cleanKey = apiKey.trim()
                        if (cleanKey.isNotEmpty()) {
                            savedGeminiApiKey = cleanKey
                            repository.saveUseGeminiVoice(true)
                            repository.saveGeminiApiKey(cleanKey)
                            repository.saveGeminiVoiceName(voiceName)
                        }
                        loopPlayer.previewGeminiVoice(voiceName, cleanKey)
                    },
                    onGetGeminiApiKey = {
                        openBrowserUrl("https://aistudio.google.com/apikey")
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::loopPlayer.isInitialized) {
            loopPlayer.refreshVoices()
        }
    }

    private fun openBrowserUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Visit $url to get a free Gemini API key.", Toast.LENGTH_LONG).show()
        }
    }

    private fun openTtsVoiceSettings() {
        val candidates = listOf(
            Intent("com.android.settings.TTS_SETTINGS"),
            Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA),
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        )
        for (intent in candidates) {
            try {
                startActivity(intent)
                return
            } catch (_: ActivityNotFoundException) {
                // Try next settings intent
            }
        }
        Toast.makeText(
            this,
            "Open Phone Settings → Text-to-Speech to download HD English voices.",
            Toast.LENGTH_LONG
        ).show()
    }

    override fun onDestroy() {
        loopPlayer.release()
        super.onDestroy()
    }
}
