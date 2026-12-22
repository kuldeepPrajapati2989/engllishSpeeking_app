package com.englishloop.app

import android.os.Bundle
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        repository = SentenceRepository(this)
        sentences = repository.loadSentences()

        loopPlayer = SentenceLoopPlayer(
            context = this,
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
                    },
                    onGapSecondsChange = { seconds ->
                        loopPlayer.setGapSeconds(seconds)
                    },
                    onSpeechRateChange = { rate ->
                        loopPlayer.setSpeechRate(rate)
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        loopPlayer.release()
        super.onDestroy()
    }
}
