package com.englishloop.app.tts

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.englishloop.app.model.SentenceItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

data class LoopPlaybackState(
    val isTtsReady: Boolean = false,
    val isPlaying: Boolean = false,
    val isPlaylistMode: Boolean = false,
    val currentSentenceId: String? = null,
    val currentSentenceText: String = "",
    val currentRepeat: Int = 0,
    val totalRepeats: Int = 5, // -1 means infinite
    val gapSeconds: Int = 2,
    val speechRate: Float = 0.9f,
    val errorMessage: String? = null
)

/**
 * Wraps Android TextToSpeech to repeat sentences in a controlled loop
 * with configurable repeat count, pause gap, and speech rate.
 */
class SentenceLoopPlayer(
    context: Context,
    private val onSentencePracticed: (String) -> Unit
) : TextToSpeech.OnInitListener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var loopJob: Job? = null

    private val _state = MutableStateFlow(LoopPlaybackState())
    val state: StateFlow<LoopPlaybackState> = _state.asStateFlow()

    private val pendingUtterances = mutableMapOf<String, () -> Unit>()

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val engine = tts ?: return
            val result = engine.setLanguage(Locale.US)
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                // Fallback to default English if US voice data isn't installed
                val fallback = engine.setLanguage(Locale.ENGLISH)
                if (fallback == TextToSpeech.LANG_MISSING_DATA || fallback == TextToSpeech.LANG_NOT_SUPPORTED) {
                    _state.update {
                        it.copy(
                            isTtsReady = false,
                            errorMessage = "English TTS voice is not installed on this device."
                        )
                    }
                    return
                }
            }

            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit

                override fun onDone(utteranceId: String?) {
                    utteranceId?.let { id ->
                        scope.launch {
                            pendingUtterances.remove(id)?.invoke()
                        }
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    utteranceId?.let { id ->
                        scope.launch {
                            pendingUtterances.remove(id)?.invoke()
                        }
                    }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    utteranceId?.let { id ->
                        scope.launch {
                            pendingUtterances.remove(id)?.invoke()
                        }
                    }
                }
            })

            _state.update { it.copy(isTtsReady = true, errorMessage = null) }
        } else {
            _state.update {
                it.copy(
                    isTtsReady = false,
                    errorMessage = "Could not initialize Text-to-Speech engine."
                )
            }
        }
    }

    fun setRepeatCount(count: Int) {
        _state.update { it.copy(totalRepeats = count) }
    }

    fun setGapSeconds(seconds: Int) {
        _state.update { it.copy(gapSeconds = seconds) }
    }

    fun setSpeechRate(rate: Float) {
        _state.update { it.copy(speechRate = rate) }
    }

    fun playSingle(sentence: SentenceItem) {
        startLoop(listOf(sentence), playlistMode = false)
    }

    fun playAll(sentences: List<SentenceItem>) {
        if (sentences.isEmpty()) return
        startLoop(sentences, playlistMode = true)
    }

    fun stop() {
        loopJob?.cancel()
        loopJob = null
        pendingUtterances.clear()
        tts?.stop()
        _state.update {
            it.copy(
                isPlaying = false,
                isPlaylistMode = false,
                currentSentenceId = null,
                currentSentenceText = "",
                currentRepeat = 0
            )
        }
    }

    private fun startLoop(sentences: List<SentenceItem>, playlistMode: Boolean) {
        if (!_state.value.isTtsReady) {
            _state.update { it.copy(errorMessage = "Voice engine is still loading, please wait...") }
            return
        }

        stop()

        loopJob = scope.launch {
            _state.update {
                it.copy(
                    isPlaying = true,
                    isPlaylistMode = playlistMode,
                    errorMessage = null
                )
            }

            var index = 0
            while (isActive) {
                val sentence = sentences[index]
                val targetRepeats = _state.value.totalRepeats
                var repeat = 1

                while (isActive && (targetRepeats == INFINITE_LOOP || repeat <= targetRepeats)) {
                    _state.update {
                        it.copy(
                            currentSentenceId = sentence.id,
                            currentSentenceText = sentence.englishText,
                            currentRepeat = repeat
                        )
                    }

                    speakAndWait(sentence.englishText, _state.value.speechRate)
                    onSentencePracticed(sentence.id)

                    if (!isActive) break

                    val shouldPause = targetRepeats == INFINITE_LOOP || repeat < targetRepeats || playlistMode
                    if (shouldPause && _state.value.gapSeconds > 0) {
                        delay(_state.value.gapSeconds * 1000L)
                    }
                    repeat++
                }

                if (!playlistMode) break
                index = (index + 1) % sentences.size
            }

            stop()
        }
    }

    private suspend fun speakAndWait(text: String, rate: Float) =
        suspendCancellableCoroutine<Unit> { continuation ->
            val engine = tts
            if (engine == null) {
                if (continuation.isActive) continuation.resume(Unit)
                return@suspendCancellableCoroutine
            }

            val utteranceId = UUID.randomUUID().toString()
            pendingUtterances[utteranceId] = {
                if (continuation.isActive) {
                    continuation.resume(Unit)
                }
            }

            continuation.invokeOnCancellation {
                pendingUtterances.remove(utteranceId)
                engine.stop()
            }

            engine.setSpeechRate(rate)
            val params = Bundle()
            val speakResult = engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
            if (speakResult == TextToSpeech.ERROR) {
                pendingUtterances.remove(utteranceId)
                if (continuation.isActive) continuation.resume(Unit)
            }
        }

    fun release() {
        stop()
        tts?.shutdown()
        tts = null
        scope.cancel()
    }

    companion object {
        const val INFINITE_LOOP = -1
    }
}
