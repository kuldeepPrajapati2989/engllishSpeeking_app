package com.englishloop.app.tts

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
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
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

data class VoiceOption(
    val name: String,
    val displayName: String,
    val localeTag: String,
    val isNetworkRequired: Boolean,
    val isHighQuality: Boolean,
    val score: Int
)

data class LoopPlaybackState(
    val isTtsReady: Boolean = false,
    val isPlaying: Boolean = false,
    val isLoadingAudio: Boolean = false,
    val isPlaylistMode: Boolean = false,
    val currentSentenceId: String? = null,
    val currentSentenceText: String = "",
    val currentRepeat: Int = 0,
    val totalRepeats: Int = 5, // -1 means infinite
    val gapSeconds: Int = 2,
    val speechRate: Float = 1.0f,
    val availableVoices: List<VoiceOption> = emptyList(),
    val selectedVoiceName: String? = null,
    val selectedVoiceLabel: String = "Default English",
    val isUsingGoogleEngine: Boolean = false,
    val useGeminiVoice: Boolean = false,
    val hasGeminiApiKey: Boolean = false,
    val geminiVoiceName: String = "Kore",
    val errorMessage: String? = null
)

/**
 * Plays repeated sentences using either Gemini AI Speech Generation (with local WAV caching)
 * or Android's built-in TextToSpeech (preferring Google's HD/Neural voices).
 */
class SentenceLoopPlayer(
    context: Context,
    initialRepeatCount: Int = 5,
    initialGapSeconds: Int = 2,
    initialSpeechRate: Float = 1.0f,
    private var preferredVoiceName: String? = null,
    initialUseGeminiVoice: Boolean = false,
    initialGeminiApiKey: String = "",
    initialGeminiVoiceName: String = "Kore",
    private val onSentencePracticed: (String) -> Unit
) : TextToSpeech.OnInitListener {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val geminiSynthesizer = GeminiVoiceSynthesizer(appContext)

    private var tts: TextToSpeech? = null
    private var activeMediaPlayer: MediaPlayer? = null
    private var tryingGoogleEngine = false
    private var triedDefaultFallback = false
    private var loopJob: Job? = null
    private var voiceMap: Map<String, Voice> = emptyMap()
    private var geminiApiKey: String = initialGeminiApiKey.trim()

    private val _state = MutableStateFlow(
        LoopPlaybackState(
            totalRepeats = initialRepeatCount,
            gapSeconds = initialGapSeconds,
            speechRate = initialSpeechRate,
            useGeminiVoice = initialUseGeminiVoice,
            hasGeminiApiKey = initialGeminiApiKey.trim().isNotEmpty(),
            geminiVoiceName = initialGeminiVoiceName
        )
    )
    val state: StateFlow<LoopPlaybackState> = _state.asStateFlow()

    private val pendingUtterances = mutableMapOf<String, (Boolean) -> Unit>()

    init {
        initializeTtsEngine()
    }

    private fun initializeTtsEngine() {
        val hasGoogleTts = isEngineInstalled(GOOGLE_TTS_PACKAGE)
        if (hasGoogleTts) {
            tryingGoogleEngine = true
            tts = TextToSpeech(appContext, this, GOOGLE_TTS_PACKAGE)
        } else {
            tryingGoogleEngine = false
            triedDefaultFallback = true
            tts = TextToSpeech(appContext, this)
        }
    }

    private fun isEngineInstalled(packageName: String): Boolean {
        return try {
            val intent = Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)
            val services = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.packageManager.queryIntentServices(
                    intent,
                    PackageManager.ResolveInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                appContext.packageManager.queryIntentServices(intent, 0)
            }
            services.any { it.serviceInfo?.packageName == packageName }
        } catch (_: Exception) {
            false
        }
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            if (tryingGoogleEngine && !triedDefaultFallback) {
                triedDefaultFallback = true
                tryingGoogleEngine = false
                tts?.shutdown()
                tts = TextToSpeech(appContext, this)
                return
            }
            _state.update {
                it.copy(
                    isTtsReady = false,
                    errorMessage = if (it.useGeminiVoice && it.hasGeminiApiKey) null else "Could not initialize Text-to-Speech engine."
                )
            }
            return
        }

        val engine = tts ?: return
        engine.setPitch(1.0f)

        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit

            override fun onDone(utteranceId: String?) {
                utteranceId?.let { id ->
                    scope.launch {
                        pendingUtterances.remove(id)?.invoke(true)
                    }
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                utteranceId?.let { id ->
                    scope.launch {
                        pendingUtterances.remove(id)?.invoke(false)
                    }
                }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                utteranceId?.let { id ->
                    scope.launch {
                        pendingUtterances.remove(id)?.invoke(false)
                    }
                }
            }
        })

        val languageReady = configureBestAvailableVoice(engine)
        if (!languageReady) {
            _state.update {
                it.copy(
                    isTtsReady = false,
                    errorMessage = if (it.useGeminiVoice && it.hasGeminiApiKey) null else "English TTS voice is not installed on this device."
                )
            }
            return
        }

        _state.update {
            it.copy(
                isTtsReady = true,
                isUsingGoogleEngine = tryingGoogleEngine,
                errorMessage = null
            )
        }
    }

    fun refreshVoices() {
        val engine = tts ?: return
        if (_state.value.isTtsReady) {
            configureBestAvailableVoice(engine)
        }
    }

    private fun configureBestAvailableVoice(engine: TextToSpeech): Boolean {
        val allVoices = try {
            engine.voices.orEmpty()
        } catch (_: Exception) {
            emptySet()
        }

        val isOnline = isNetworkAvailable()
        val englishVoices = allVoices.filter { voice ->
            val locale = voice.locale ?: return@filter false
            val notInstalled = voice.features.orEmpty()
                .contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
            locale.language.equals("en", ignoreCase = true) && !notInstalled
        }

        if (englishVoices.isEmpty()) {
            val result = engine.setLanguage(Locale.US)
            val fallback = if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.ENGLISH)
            } else {
                result
            }
            val supported = fallback != TextToSpeech.LANG_MISSING_DATA &&
                fallback != TextToSpeech.LANG_NOT_SUPPORTED
            if (supported) {
                _state.update {
                    it.copy(
                        availableVoices = emptyList(),
                        selectedVoiceLabel = "System English"
                    )
                }
            }
            return supported
        }

        voiceMap = englishVoices.associateBy { it.name }
        val rankedOptions = buildRankedVoiceOptions(englishVoices, isOnline)

        val preferred = preferredVoiceName?.let { savedName ->
            rankedOptions.firstOrNull { option ->
                option.name == savedName && (isOnline || !option.isNetworkRequired)
            }
        }
        val bestOption = preferred ?: rankedOptions.first()
        val chosenVoice = voiceMap[bestOption.name]

        if (chosenVoice != null) {
            engine.voice = chosenVoice
            preferredVoiceName = bestOption.name
        } else {
            engine.setLanguage(Locale.US)
        }

        _state.update {
            it.copy(
                availableVoices = rankedOptions,
                selectedVoiceName = bestOption.name,
                selectedVoiceLabel = bestOption.displayName
            )
        }
        return true
    }

    private fun buildRankedVoiceOptions(
        voices: List<Voice>,
        isOnline: Boolean
    ): List<VoiceOption> {
        data class ScoredVoice(
            val voice: Voice,
            val score: Int,
            val accentLabel: String,
            val qualityBadge: String,
            val modeBadge: String,
            val isHighQuality: Boolean
        )

        val scored = voices.map { voice ->
            val nameLower = voice.name.lowercase(Locale.ROOT)
            val isNetwork = voice.isNetworkConnectionRequired
            val isHigh = voice.quality >= Voice.QUALITY_HIGH
            val isVeryHigh = voice.quality >= Voice.QUALITY_VERY_HIGH

            var score = when {
                isVeryHigh -> 500
                isHigh -> 350
                voice.quality >= Voice.QUALITY_NORMAL -> 150
                else -> 0
            }

            if (nameLower.contains("neural") ||
                nameLower.contains("wavenet") ||
                nameLower.contains("natural") ||
                nameLower.contains("studio")
            ) {
                score += 180
            }

            if (isNetwork) {
                score += if (isOnline) 260 else -450
            } else if (isHigh) {
                score += 120
            }

            val country = voice.locale?.country?.uppercase(Locale.ROOT).orEmpty()
            val accentLabel = when (country) {
                "US" -> "US English"
                "GB" -> "UK English"
                "IN" -> "Indian English"
                "AU" -> "Australian English"
                else -> "English"
            }
            score += when (country) {
                "US" -> 40
                "GB" -> 35
                "IN" -> 30
                "AU" -> 25
                else -> 10
            }

            val qualityBadge = when {
                isVeryHigh -> "Natural HD"
                isHigh -> "HD"
                else -> "Standard"
            }
            val modeBadge = if (isNetwork) "Online" else "Offline"

            ScoredVoice(
                voice = voice,
                score = score,
                accentLabel = accentLabel,
                qualityBadge = qualityBadge,
                modeBadge = modeBadge,
                isHighQuality = isHigh
            )
        }.sortedByDescending { it.score }

        val groupTotals = scored.groupingBy {
            Triple(it.accentLabel, it.qualityBadge, it.modeBadge)
        }.eachCount()
        val groupCounters = mutableMapOf<Triple<String, String, String>, Int>()

        return scored.map { entry ->
            val key = Triple(entry.accentLabel, entry.qualityBadge, entry.modeBadge)
            val totalInGroup = groupTotals[key] ?: 1
            val number = (groupCounters[key] ?: 0) + 1
            groupCounters[key] = number

            val suffix = if (totalInGroup > 1) " #$number" else ""
            val displayName = "${entry.accentLabel} • ${entry.qualityBadge}$suffix (${entry.modeBadge})"

            VoiceOption(
                name = entry.voice.name,
                displayName = displayName,
                localeTag = entry.voice.locale?.toLanguageTag().orEmpty(),
                isNetworkRequired = entry.voice.isNetworkConnectionRequired,
                isHighQuality = entry.isHighQuality,
                score = entry.score
            )
        }
    }

    private fun isNetworkAvailable(): Boolean {
        return try {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: Exception) {
            false
        }
    }

    fun setGeminiConfig(enabled: Boolean, apiKey: String, voiceName: String) {
        geminiApiKey = apiKey.trim()
        _state.update {
            it.copy(
                useGeminiVoice = enabled,
                hasGeminiApiKey = geminiApiKey.isNotEmpty(),
                geminiVoiceName = voiceName,
                errorMessage = null
            )
        }
    }

    fun selectVoice(voiceName: String) {
        val engine = tts ?: return
        val voice = voiceMap[voiceName] ?: return
        val option = _state.value.availableVoices.firstOrNull { it.name == voiceName }
        engine.voice = voice
        preferredVoiceName = voiceName
        _state.update {
            it.copy(
                selectedVoiceName = voiceName,
                selectedVoiceLabel = option?.displayName ?: voiceName,
                errorMessage = null
            )
        }
    }

    fun previewVoice(voiceName: String) {
        if (!_state.value.isTtsReady) return
        stop()
        selectVoice(voiceName)
        loopJob = scope.launch {
            speakWithDeviceTts(
                text = "Hello! Let's practice speaking English naturally together.",
                rate = _state.value.speechRate
            )
        }
    }

    fun previewGeminiVoice(voiceName: String, apiKey: String) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            _state.update { it.copy(errorMessage = "Please enter your free Gemini API key first.") }
            return
        }
        stop()
        setGeminiConfig(enabled = true, apiKey = cleanKey, voiceName = voiceName)
        loopJob = scope.launch {
            _state.update { it.copy(isLoadingAudio = true, errorMessage = null) }
            val result = geminiSynthesizer.getOrFetchWav(
                text = "Hello! Let's practice speaking English naturally together.",
                voiceName = voiceName,
                apiKey = cleanKey
            )
            _state.update { it.copy(isLoadingAudio = false) }
            when (result) {
                is GeminiSynthResult.Success -> playWavAndWait(result.wavFile, _state.value.speechRate)
                is GeminiSynthResult.Failure -> _state.update { it.copy(errorMessage = result.message) }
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
        releaseActiveMediaPlayer()
        _state.update {
            it.copy(
                isPlaying = false,
                isLoadingAudio = false,
                isPlaylistMode = false,
                currentSentenceId = null,
                currentSentenceText = "",
                currentRepeat = 0
            )
        }
    }

    private fun releaseActiveMediaPlayer() {
        try {
            activeMediaPlayer?.apply {
                if (isPlaying) stop()
                release()
            }
        } catch (_: Exception) {
            // Ignore state errors on release
        } finally {
            activeMediaPlayer = null
        }
    }

    private fun startLoop(sentences: List<SentenceItem>, playlistMode: Boolean) {
        val currentState = _state.value
        val canUseGemini = currentState.useGeminiVoice && geminiApiKey.isNotEmpty()
        if (!canUseGemini && !currentState.isTtsReady) {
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

                    speakSentenceOnce(sentence.englishText, _state.value.speechRate)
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

    private suspend fun speakSentenceOnce(text: String, rate: Float) {
        val snapshot = _state.value
        if (snapshot.useGeminiVoice && geminiApiKey.isNotEmpty()) {
            _state.update { it.copy(isLoadingAudio = true) }
            val result = geminiSynthesizer.getOrFetchWav(
                text = text,
                voiceName = snapshot.geminiVoiceName,
                apiKey = geminiApiKey
            )
            _state.update { it.copy(isLoadingAudio = false) }

            when (result) {
                is GeminiSynthResult.Success -> {
                    val played = playWavAndWait(result.wavFile, rate)
                    if (played) return
                }
                is GeminiSynthResult.Failure -> {
                    _state.update {
                        it.copy(errorMessage = "${result.message} (Switched to phone voice)")
                    }
                }
            }
        }

        if (_state.value.isTtsReady) {
            val spokenOk = speakWithDeviceTts(text, rate)
            if (!spokenOk) {
                val fallbackOffline = _state.value.availableVoices
                    .firstOrNull { !it.isNetworkRequired }
                if (fallbackOffline != null && fallbackOffline.name != _state.value.selectedVoiceName) {
                    selectVoice(fallbackOffline.name)
                    speakWithDeviceTts(text, rate)
                }
            }
        }
    }

    private suspend fun playWavAndWait(wavFile: File, rate: Float): Boolean =
        suspendCancellableCoroutine { continuation ->
            releaseActiveMediaPlayer()
            val player = MediaPlayer()
            activeMediaPlayer = player

            try {
                player.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                player.setDataSource(wavFile.absolutePath)
                player.setOnCompletionListener {
                    releaseActiveMediaPlayer()
                    if (continuation.isActive) continuation.resume(true)
                }
                player.setOnErrorListener { _, _, _ ->
                    releaseActiveMediaPlayer()
                    if (continuation.isActive) continuation.resume(false)
                    true
                }
                continuation.invokeOnCancellation {
                    releaseActiveMediaPlayer()
                }

                player.prepare()
                player.start()
                if (rate != 1.0f) {
                    try {
                        player.playbackParams = PlaybackParams().setSpeed(rate)
                    } catch (_: Exception) {
                        // Some devices may ignore non-1.0f speed on certain audio codecs
                    }
                }
            } catch (_: Exception) {
                releaseActiveMediaPlayer()
                if (continuation.isActive) continuation.resume(false)
            }
        }

    private suspend fun speakWithDeviceTts(text: String, rate: Float): Boolean =
        suspendCancellableCoroutine { continuation ->
            val engine = tts
            if (engine == null) {
                if (continuation.isActive) continuation.resume(false)
                return@suspendCancellableCoroutine
            }

            val utteranceId = UUID.randomUUID().toString()
            pendingUtterances[utteranceId] = { success ->
                if (continuation.isActive) {
                    continuation.resume(success)
                }
            }

            continuation.invokeOnCancellation {
                pendingUtterances.remove(utteranceId)
                engine.stop()
            }

            engine.setSpeechRate(rate)
            engine.setPitch(1.0f)
            val params = Bundle()
            val speakResult = engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
            if (speakResult == TextToSpeech.ERROR) {
                pendingUtterances.remove(utteranceId)
                if (continuation.isActive) continuation.resume(false)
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
        private const val GOOGLE_TTS_PACKAGE = "com.google.android.tts"
    }
}
