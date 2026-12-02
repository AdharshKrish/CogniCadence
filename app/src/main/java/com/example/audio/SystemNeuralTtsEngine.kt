package com.example.audio

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.example.data.ingestion.WordSpan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

data class LocalSystemVoice(
    val name: String,
    val displayLabel: String,
    val localeTag: String,
    val qualityScore: Int,
    val isOffline: Boolean
)

class SystemNeuralTtsEngine(context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var tts: TextToSpeech? = null

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _availableVoices = MutableStateFlow<List<LocalSystemVoice>>(emptyList())
    val availableVoices: StateFlow<List<LocalSystemVoice>> = _availableVoices.asStateFlow()

    private val _activeVoiceLabel = MutableStateFlow("Default Local Neural Voice")
    val activeVoiceLabel: StateFlow<String> = _activeVoiceLabel.asStateFlow()

    private var activeUtteranceId: String? = null
    private var activeRangeStartFired = false
    private var fallbackHighlightJob: Job? = null
    private var onWordHighlightCallback: ((Int, Int) -> Unit)? = null
    private var onSentenceDoneCallback: (() -> Unit)? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                configureEngine()
                _isReady.value = true
            }
        }
    }

    private fun configureEngine() {
        val engine = tts ?: return
        engine.language = Locale.US

        val offlineEnglishVoices = runCatching {
            engine.voices
                ?.filter { voice ->
                    voice.locale.language.equals("en", ignoreCase = true) &&
                        !voice.isNetworkConnectionRequired
                }
                ?.sortedByDescending { voice ->
                    val nameBonus = when {
                        voice.name.contains("neural", ignoreCase = true) -> 200
                        voice.name.contains("local", ignoreCase = true) -> 80
                        voice.name.contains("tpf", ignoreCase = true) ||
                            voice.name.contains("sfg", ignoreCase = true) -> 60
                        else -> 0
                    }
                    voice.quality + nameBonus - voice.latency / 10
                }
                .orEmpty()
        }.getOrDefault(emptyList())

        val mapped = offlineEnglishVoices.map { voice ->
            LocalSystemVoice(
                name = voice.name,
                displayLabel = formatVoiceLabel(voice),
                localeTag = voice.locale.toLanguageTag(),
                qualityScore = voice.quality,
                isOffline = !voice.isNetworkConnectionRequired
            )
        }
        _availableVoices.value = mapped

        offlineEnglishVoices.firstOrNull()?.let { best ->
            runCatching { engine.voice = best }
            _activeVoiceLabel.value = formatVoiceLabel(best)
        }

        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                // Speech started
            }

            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                if (utteranceId == activeUtteranceId) {
                    activeRangeStartFired = true
                    fallbackHighlightJob?.cancel()
                    onWordHighlightCallback?.invoke(start, end)
                }
            }

            override fun onDone(utteranceId: String?) {
                if (utteranceId == activeUtteranceId) {
                    fallbackHighlightJob?.cancel()
                    onSentenceDoneCallback?.invoke()
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId == activeUtteranceId) {
                    fallbackHighlightJob?.cancel()
                    onSentenceDoneCallback?.invoke()
                }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                if (utteranceId == activeUtteranceId) {
                    fallbackHighlightJob?.cancel()
                    onSentenceDoneCallback?.invoke()
                }
            }
        })
    }

    fun selectVoiceByName(voiceName: String) {
        if (voiceName.isBlank()) return
        val engine = tts ?: return
        val target = runCatching {
            engine.voices?.firstOrNull { it.name == voiceName }
        }.getOrNull() ?: return
        runCatching {
            engine.voice = target
            _activeVoiceLabel.value = formatVoiceLabel(target)
        }
    }

    fun speak(
        text: String,
        words: List<WordSpan>,
        charBaseOffset: Int,
        speed: Float,
        onWordHighlight: (localStart: Int, localEnd: Int) -> Unit,
        onFinished: () -> Unit
    ) {
        val engine = tts
        val utteranceId = UUID.randomUUID().toString()
        activeUtteranceId = utteranceId
        activeRangeStartFired = false
        fallbackHighlightJob?.cancel()

        onWordHighlightCallback = { start, end ->
            onWordHighlight(charBaseOffset + start, charBaseOffset + end)
        }
        onSentenceDoneCallback = onFinished

        if (engine == null || !_isReady.value) {
            // Smooth fallback simulation if device has no TTS engine installed (e.g. minimal emulator)
            startTimedFallbackHighlight(words, charBaseOffset, speed, onWordHighlight, callFinish = true, onFinished = onFinished)
            return
        }

        engine.setSpeechRate(speed.coerceIn(0.5f, 3.0f))
        val params = Bundle()
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        if (result == TextToSpeech.ERROR) {
            startTimedFallbackHighlight(words, charBaseOffset, speed, onWordHighlight, callFinish = true, onFinished = onFinished)
            return
        }

        // Start a gentle backup highlighter only if onRangeStart doesn't fire within 350ms
        // (older OEM voices sometimes omit onRangeStart)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            startTimedFallbackHighlight(words, charBaseOffset, speed, onWordHighlight, callFinish = false, onFinished = {})
        } else {
            fallbackHighlightJob = scope.launch {
                delay(420L)
                if (!activeRangeStartFired && activeUtteranceId == utteranceId) {
                    runWordTimer(words, charBaseOffset, speed, onWordHighlight)
                }
            }
        }
    }

    private fun startTimedFallbackHighlight(
        words: List<WordSpan>,
        charBaseOffset: Int,
        speed: Float,
        onWordHighlight: (Int, Int) -> Unit,
        callFinish: Boolean,
        onFinished: () -> Unit
    ) {
        val id = activeUtteranceId
        fallbackHighlightJob = scope.launch {
            runWordTimer(words, charBaseOffset, speed, onWordHighlight)
            if (callFinish && activeUtteranceId == id) {
                onFinished()
            }
        }
    }

    private suspend fun runWordTimer(
        words: List<WordSpan>,
        charBaseOffset: Int,
        speed: Float,
        onWordHighlight: (Int, Int) -> Unit
    ) {
        val relevantWords = words.filter { it.localEnd > charBaseOffset }
        val msPerWeight = (58f / speed.coerceIn(0.5f, 3.0f)).toLong().coerceAtLeast(18L)
        for (word in relevantWords) {
            onWordHighlight(word.localStart, word.localEnd)
            delay((word.weight * msPerWeight).toLong().coerceIn(80L, 950L))
        }
    }

    fun stop() {
        activeUtteranceId = null
        fallbackHighlightJob?.cancel()
        fallbackHighlightJob = null
        runCatching { tts?.stop() }
    }

    fun shutdown() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
    }

    private fun formatVoiceLabel(voice: Voice): String {
        val region = voice.locale.displayCountry.ifBlank { voice.locale.country }
        val quality = when {
            voice.quality >= Voice.QUALITY_VERY_HIGH -> "HD Neural"
            voice.quality >= Voice.QUALITY_HIGH -> "High Quality"
            else -> "Standard"
        }
        val shortCode = voice.name.substringAfterLast("-").take(10)
        return "Local $quality ($region · $shortCode)"
    }
}
