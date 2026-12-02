package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import com.example.data.ingestion.ParsedDocument
import com.example.data.ingestion.WordSpan
import com.example.data.local.CodeBlockBehavior
import com.example.data.local.ReaderPreferences
import com.example.data.local.SpeechEngineMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlaybackState(
    val documentId: Long? = null,
    val isPlaying: Boolean = false,
    val isSynthesizing: Boolean = false,
    val currentSentenceIndex: Int = 0,
    val currentWordStart: Int = -1,
    val currentWordEnd: Int = -1,
    val totalSentences: Int = 0,
    val activeEngineLabel: String = "Device Local Neural TTS",
    val kokoroTelemetry: KokoroTelemetry = KokoroTelemetry(),
    val statusNote: String? = null
)

class PlaybackController(
    context: Context,
    val voicePackManager: VoicePackManager,
    val kokoroEngine: KokoroOnnxEngine,
    val systemTtsEngine: SystemNeuralTtsEngine
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var currentDoc: ParsedDocument? = null
    private var currentPrefs: ReaderPreferences = ReaderPreferences()
    private var speakJob: Job? = null
    private var prefetchJob: Job? = null
    private var onProgressSave: ((docId: Long, sentenceIndex: Int, wordOffset: Int, progress: Float) -> Unit)? = null

    private var focusRequest: AudioFocusRequest? = null

    fun setProgressSaver(saver: (docId: Long, sentenceIndex: Int, wordOffset: Int, progress: Float) -> Unit) {
        onProgressSave = saver
    }

    fun updatePreferences(prefs: ReaderPreferences) {
        val speedChanged = currentPrefs.playbackSpeed != prefs.playbackSpeed
        val engineChanged = currentPrefs.engineMode != prefs.engineMode ||
            currentPrefs.selectedKokoroVoiceId != prefs.selectedKokoroVoiceId ||
            currentPrefs.selectedSystemVoiceName != prefs.selectedSystemVoiceName ||
            currentPrefs.kokoroTier != prefs.kokoroTier ||
            currentPrefs.hardwareAccelerator != prefs.hardwareAccelerator

        currentPrefs = prefs
        if (prefs.selectedSystemVoiceName.isNotBlank()) {
            systemTtsEngine.selectVoiceByName(prefs.selectedSystemVoiceName)
        }

        val activeLabel = resolveActiveEngineLabel(prefs)
        _state.update { it.copy(activeEngineLabel = activeLabel) }

        // Real-time speed or voice switch: restart seamlessly from active word
        if (_state.value.isPlaying && (speedChanged || engineChanged)) {
            val sIdx = _state.value.currentSentenceIndex
            val wOffset = _state.value.currentWordStart.coerceAtLeast(0)
            playFrom(sIdx, wOffset)
        }
    }

    fun loadDocument(document: ParsedDocument, startSentenceIndex: Int, startWordOffset: Int = 0) {
        if (currentDoc?.documentId != document.documentId) {
            pause()
        }
        currentDoc = document
        val safeIdx = startSentenceIndex.coerceIn(0, (document.sentences.size - 1).coerceAtLeast(0))
        _state.update {
            it.copy(
                documentId = document.documentId,
                isPlaying = false,
                isSynthesizing = false,
                currentSentenceIndex = safeIdx,
                currentWordStart = startWordOffset,
                currentWordEnd = -1,
                totalSentences = document.sentences.size,
                activeEngineLabel = resolveActiveEngineLabel(currentPrefs),
                statusNote = null
            )
        }
    }

    fun togglePlayPause() {
        if (_state.value.isPlaying) {
            pause()
        } else {
            val doc = currentDoc ?: return
            if (doc.sentences.isEmpty()) return
            val sIdx = _state.value.currentSentenceIndex.coerceIn(0, doc.sentences.lastIndex)
            val wordOffset = _state.value.currentWordStart.coerceAtLeast(0)
            playFrom(sIdx, wordOffset)
        }
    }

    fun playFrom(sentenceIndex: Int, localCharOffset: Int = 0) {
        val doc = currentDoc ?: return
        if (doc.sentences.isEmpty()) return

        val safeIdx = sentenceIndex.coerceIn(0, doc.sentences.lastIndex)
        requestAudioFocus()
        cancelCurrentUtterance()

        _state.update {
            it.copy(
                isPlaying = true,
                currentSentenceIndex = safeIdx,
                currentWordStart = localCharOffset,
                currentWordEnd = -1,
                statusNote = null
            )
        }

        speakSentenceInternal(doc, safeIdx, localCharOffset)
    }

    fun seekToWord(sentenceIndex: Int, wordStartOffset: Int) {
        playFrom(sentenceIndex, wordStartOffset)
    }

    fun seekToSentence(sentenceIndex: Int) {
        val doc = currentDoc ?: return
        if (doc.sentences.isEmpty()) return
        val safeIdx = sentenceIndex.coerceIn(0, doc.sentences.lastIndex)
        if (_state.value.isPlaying) {
            playFrom(safeIdx, 0)
        } else {
            _state.update {
                it.copy(
                    currentSentenceIndex = safeIdx,
                    currentWordStart = 0,
                    currentWordEnd = -1
                )
            }
            persistProgress(doc, safeIdx, 0)
        }
    }

    fun nextSentence() {
        val doc = currentDoc ?: return
        val next = (_state.value.currentSentenceIndex + 1).coerceAtMost((doc.sentences.size - 1).coerceAtLeast(0))
        seekToSentence(next)
    }

    fun previousSentence() {
        val prev = (_state.value.currentSentenceIndex - 1).coerceAtLeast(0)
        seekToSentence(prev)
    }

    fun skipSeconds(deltaSeconds: Int) {
        val doc = currentDoc ?: return
        if (doc.sentences.isEmpty()) return
        val wordsTarget = ((deltaSeconds * 165f * currentPrefs.playbackSpeed) / 60f).toInt()
        var idx = _state.value.currentSentenceIndex
        var accumulated = 0
        if (wordsTarget > 0) {
            while (idx < doc.sentences.lastIndex && accumulated < wordsTarget) {
                accumulated += doc.sentences[idx].wordCount
                idx++
            }
        } else {
            val targetBack = -wordsTarget
            while (idx > 0 && accumulated < targetBack) {
                idx--
                accumulated += doc.sentences[idx].wordCount
            }
        }
        seekToSentence(idx)
    }

    fun previewVoiceSample(sampleText: String = "Welcome to Cadence. Offline neural speech lets you listen, highlight, and jump to any sentence instantaneously.") {
        cancelCurrentUtterance()
        val prefs = currentPrefs
        val useKokoro = prefs.engineMode == SpeechEngineMode.KOKORO_OFFLINE_NEURAL &&
            kokoroEngine.isModelReady(prefs.kokoroTier, prefs.selectedKokoroVoiceId)

        val previewWords = Regex("\\S+").findAll(sampleText).map {
            WordSpan(it.value, it.range.first, it.range.last + 1, it.value.length.toFloat())
        }.toList()

        speakJob = scope.launch {
            if (useKokoro) {
                runCatching {
                    kokoroEngine.speakSentence(
                        text = sampleText,
                        words = previewWords,
                        tier = prefs.kokoroTier,
                        voiceId = prefs.selectedKokoroVoiceId,
                        speed = prefs.playbackSpeed,
                        accelerator = prefs.hardwareAccelerator,
                        onWordHighlight = { _, _ -> },
                        onFinished = {}
                    )
                    _state.update { it.copy(kokoroTelemetry = kokoroEngine.telemetry) }
                }.onFailure {
                    systemTtsEngine.speak(sampleText, previewWords, 0, prefs.playbackSpeed, { _, _ -> }, {})
                }
            } else {
                systemTtsEngine.speak(sampleText, previewWords, 0, prefs.playbackSpeed, { _, _ -> }, {})
            }
        }
    }

    fun pause() {
        cancelCurrentUtterance()
        abandonAudioFocus()
        val doc = currentDoc
        if (doc != null) {
            persistProgress(
                doc,
                _state.value.currentSentenceIndex,
                _state.value.currentWordStart.coerceAtLeast(0)
            )
        }
        _state.update { it.copy(isPlaying = false, isSynthesizing = false) }
    }

    private fun speakSentenceInternal(doc: ParsedDocument, sentenceIndex: Int, charOffset: Int) {
        if (sentenceIndex !in doc.sentences.indices) {
            pause()
            return
        }

        val sentence = doc.sentences[sentenceIndex]
        val prefs = currentPrefs

        // Handle code blocks per user study preference
        if (sentence.isCodeBlock) {
            when (prefs.codeBlockBehavior) {
                CodeBlockBehavior.SKIP -> {
                    val next = sentenceIndex + 1
                    if (next < doc.sentences.size) {
                        _state.update { it.copy(currentSentenceIndex = next, currentWordStart = 0, currentWordEnd = -1) }
                        speakSentenceInternal(doc, next, 0)
                    } else {
                        pause()
                    }
                    return
                }
                CodeBlockBehavior.ANNOUNCE -> {
                    val announcement = if (sentence.codeLanguage.isNotBlank()) {
                        "${sentence.codeLanguage} code block skipped."
                    } else {
                        "Code block skipped."
                    }
                    dispatchAudioText(
                        doc = doc,
                        sentenceIndex = sentenceIndex,
                        spokenText = announcement,
                        words = listOf(WordSpan(announcement, 0, announcement.length, 4f)),
                        charOffset = 0,
                        isAnnouncement = true
                    )
                    return
                }
                CodeBlockBehavior.READ -> {
                    // Proceed normally
                }
            }
        }

        val safeOffset = charOffset.coerceIn(0, sentence.text.length)
        val slicedText = sentence.text.substring(safeOffset).ifBlank { sentence.text }
        val effectiveBaseOffset = if (slicedText == sentence.text) 0 else safeOffset

        persistProgress(doc, sentenceIndex, effectiveBaseOffset)
        dispatchAudioText(
            doc = doc,
            sentenceIndex = sentenceIndex,
            spokenText = slicedText,
            words = sentence.words,
            charOffset = effectiveBaseOffset,
            isAnnouncement = false
        )
    }

    private fun dispatchAudioText(
        doc: ParsedDocument,
        sentenceIndex: Int,
        spokenText: String,
        words: List<WordSpan>,
        charOffset: Int,
        isAnnouncement: Boolean
    ) {
        val prefs = currentPrefs
        val useKokoro = prefs.engineMode == SpeechEngineMode.KOKORO_OFFLINE_NEURAL &&
            kokoroEngine.isModelReady(prefs.kokoroTier, prefs.selectedKokoroVoiceId)

        val onAdvance: () -> Unit = {
            scope.launch {
                if (_state.value.isPlaying && currentDoc?.documentId == doc.documentId) {
                    val next = sentenceIndex + 1
                    if (next < doc.sentences.size) {
                        _state.update {
                            it.copy(
                                currentSentenceIndex = next,
                                currentWordStart = 0,
                                currentWordEnd = -1
                            )
                        }
                        speakSentenceInternal(doc, next, 0)
                    } else {
                        persistProgress(doc, doc.sentences.lastIndex, 0)
                        pause()
                    }
                }
            }
        }

        val onWord: (Int, Int) -> Unit = { start, end ->
            if (!isAnnouncement) {
                _state.update {
                    it.copy(
                        isSynthesizing = false,
                        currentSentenceIndex = sentenceIndex,
                        currentWordStart = start,
                        currentWordEnd = end
                    )
                }
            }
        }

        if (useKokoro) {
            val slicedWords = words.filter { it.localEnd > charOffset }.map {
                it.copy(
                    localStart = (it.localStart - charOffset).coerceAtLeast(0),
                    localEnd = (it.localEnd - charOffset).coerceAtLeast(0)
                )
            }
            _state.update {
                it.copy(
                    isSynthesizing = true,
                    activeEngineLabel = resolveActiveEngineLabel(prefs)
                )
            }
            speakJob = scope.launch {
                try {
                    // Kick off background prefetch of next sentence while current sentence plays
                    val nextSentence = doc.sentences.getOrNull(sentenceIndex + 1)
                    if (nextSentence != null && !nextSentence.isCodeBlock) {
                        prefetchJob?.cancel()
                        prefetchJob = scope.launch {
                            kokoroEngine.prefetchSentence(
                                text = nextSentence.text,
                                tier = prefs.kokoroTier,
                                voiceId = prefs.selectedKokoroVoiceId,
                                speed = prefs.playbackSpeed,
                                accelerator = prefs.hardwareAccelerator
                            )
                        }
                    }

                    kokoroEngine.speakSentence(
                        text = spokenText,
                        words = slicedWords,
                        tier = prefs.kokoroTier,
                        voiceId = prefs.selectedKokoroVoiceId,
                        speed = prefs.playbackSpeed,
                        accelerator = prefs.hardwareAccelerator,
                        onWordHighlight = { s, e -> onWord(charOffset + s, charOffset + e) },
                        onFinished = onAdvance
                    )
                    _state.update { it.copy(kokoroTelemetry = kokoroEngine.telemetry) }
                } catch (e: Exception) {
                    // Automatic seamless fallback to System Neural TTS if ONNX execution encounters an issue
                    _state.update {
                        it.copy(
                            isSynthesizing = false,
                            statusNote = "Kokoro fallback: ${e.message?.take(60) ?: "Using device neural voice"}"
                        )
                    }
                    systemTtsEngine.speak(
                        text = spokenText,
                        words = words,
                        charBaseOffset = charOffset,
                        speed = prefs.playbackSpeed,
                        onWordHighlight = onWord,
                        onFinished = onAdvance
                    )
                }
            }
        } else {
            _state.update {
                it.copy(
                    isSynthesizing = false,
                    activeEngineLabel = resolveActiveEngineLabel(prefs)
                )
            }
            systemTtsEngine.speak(
                text = spokenText,
                words = words,
                charBaseOffset = charOffset,
                speed = prefs.playbackSpeed,
                onWordHighlight = onWord,
                onFinished = onAdvance
            )
        }
    }

    private fun resolveActiveEngineLabel(prefs: ReaderPreferences): String {
        val kokoroReady = kokoroEngine.isModelReady(prefs.kokoroTier, prefs.selectedKokoroVoiceId)
        return if (prefs.engineMode == SpeechEngineMode.KOKORO_OFFLINE_NEURAL && kokoroReady) {
            val voice = VoicePackManager.CATALOG_VOICES
                .firstOrNull { it.id == prefs.selectedKokoroVoiceId }?.displayName ?: "Heart"
            "Kokoro-82M · $voice"
        } else {
            systemTtsEngine.activeVoiceLabel.value
        }
    }

    private fun persistProgress(doc: ParsedDocument, sentenceIndex: Int, wordOffset: Int) {
        val total = doc.sentences.size.coerceAtLeast(1)
        val fraction = ((sentenceIndex + 1).toFloat() / total).coerceIn(0f, 1f)
        onProgressSave?.invoke(doc.documentId, sentenceIndex, wordOffset, fraction)
    }

    private fun cancelCurrentUtterance() {
        speakJob?.cancel()
        speakJob = null
        prefetchJob?.cancel()
        prefetchJob = null
        kokoroEngine.stopPlayback()
        systemTtsEngine.stop()
    }

    private fun requestAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setOnAudioFocusChangeListener { change ->
                    if (change == AudioManager.AUDIOFOCUS_LOSS ||
                        change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                    ) {
                        pause()
                    }
                }
                .build()
            focusRequest = req
            audioManager.requestAudioFocus(req)
        }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            focusRequest = null
        }
    }

    fun release() {
        pause()
        kokoroEngine.releaseSession()
        systemTtsEngine.shutdown()
    }
}
