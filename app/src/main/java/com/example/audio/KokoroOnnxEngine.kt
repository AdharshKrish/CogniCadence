package com.example.audio

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.data.ingestion.WordSpan
import com.example.data.local.HardwareAccelerator
import com.example.data.local.KokoroModelTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer

data class KokoroTelemetry(
    val activeProvider: String = "Not Loaded",
    val lastRtf: Float? = null,
    val lastLatencyMs: Long? = null
)

class KokoroOnnxEngine(private val voicePackManager: VoicePackManager) {

    companion object {
        private const val SAMPLE_RATE = 24000
        private const val STYLE_DIM = 256
    }

    private var ortEnv: OrtEnvironment? = null
    private var ortSession: OrtSession? = null
    private var loadedTier: KokoroModelTier? = null
    private var loadedAccelerator: HardwareAccelerator? = null

    private var cachedVoiceId: String? = null
    private var cachedVoiceFloats: FloatArray? = null

    @Volatile
    private var activeTrack: AudioTrack? = null

    @Volatile
    private var prefetchedKey: String? = null

    @Volatile
    private var prefetchedSamples: FloatArray? = null

    @Volatile
    var telemetry: KokoroTelemetry = KokoroTelemetry()
        private set

    fun isModelReady(tier: KokoroModelTier, voiceId: String): Boolean =
        voicePackManager.state.value.isReadyForTier(tier, voiceId)

    @Synchronized
    private fun ensureSession(tier: KokoroModelTier, accelerator: HardwareAccelerator): OrtSession {
        if (ortSession != null && loadedTier == tier && loadedAccelerator == accelerator) {
            return ortSession!!
        }
        releaseSession()

        val modelFile = voicePackManager.getModelFile(tier)
        require(modelFile.exists()) { "Kokoro model file not downloaded." }

        val env = ortEnv ?: OrtEnvironment.getEnvironment().also { ortEnv = it }
        var activeProviderName = "XNNPACK Multi-Core CPU"

        val sessionOptions = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            val coreThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
            setIntraOpNumThreads(coreThreads)
            addConfigEntry("session.intra_op.allow_spinning", "1")

            when (accelerator) {
                HardwareAccelerator.NNAPI_NPU -> {
                    runCatching {
                        addNnapi()
                        activeProviderName = "Hexagon NPU / NNAPI + CPU"
                    }.onFailure {
                        activeProviderName = "XNNPACK CPU (NNAPI Fallback)"
                    }
                }
                HardwareAccelerator.AUTO -> {
                    if (tier == KokoroModelTier.FAST_INT8) {
                        runCatching {
                            addNnapi()
                            activeProviderName = "Auto: NNAPI/NPU + Oryon CPU"
                        }.onFailure {
                            activeProviderName = "Auto: Oryon Multi-Core CPU"
                        }
                    } else {
                        activeProviderName = "Auto: Oryon Multi-Core CPU ($coreThreads threads)"
                    }
                }
                HardwareAccelerator.XNNPACK_CPU -> {
                    activeProviderName = "Oryon Multi-Core CPU ($coreThreads threads)"
                }
            }
        }

        val session = env.createSession(modelFile.absolutePath, sessionOptions)
        ortSession = session
        loadedTier = tier
        loadedAccelerator = accelerator
        telemetry = telemetry.copy(activeProvider = activeProviderName)
        return session
    }

    private fun loadVoiceEmbedding(voiceId: String, tokenCount: Int): FloatArray {
        val allFloats = if (cachedVoiceId == voiceId && cachedVoiceFloats != null) {
            cachedVoiceFloats!!
        } else {
            val voiceFile: File = voicePackManager.getVoiceFile(voiceId)
            require(voiceFile.exists()) { "Voice pack $voiceId not installed." }
            val bytes = voiceFile.readBytes()
            val floatCount = bytes.size / 4
            val floats = FloatArray(floatCount)
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(floats)
            cachedVoiceId = voiceId
            cachedVoiceFloats = floats
            floats
        }

        val maxStyleIndex = (allFloats.size / STYLE_DIM - 1).coerceAtLeast(0)
        val styleRow = tokenCount.coerceIn(0, maxStyleIndex)
        val offset = styleRow * STYLE_DIM
        return allFloats.copyOfRange(offset, offset + STYLE_DIM)
    }

    private fun buildCacheKey(
        text: String,
        tier: KokoroModelTier,
        voiceId: String,
        speed: Float
    ): String = "${tier.name}|$voiceId|${"%.2f".format(speed)}|$text"

    private fun synthesizePcm(
        text: String,
        tier: KokoroModelTier,
        voiceId: String,
        speed: Float,
        accelerator: HardwareAccelerator
    ): FloatArray {
        voicePackManager.loadLexiconIntoPhonemizer()
        val env = ortEnv ?: OrtEnvironment.getEnvironment().also { ortEnv = it }
        val session = ensureSession(tier, accelerator)

        val tokenIds = KokoroPhonemizer.textToTokenIds(text)
        val styleVector = loadVoiceEmbedding(voiceId, (tokenIds.size - 2).coerceAtLeast(1))
        val speedArray = floatArrayOf(speed.coerceIn(0.5f, 3.0f))

        val startNs = System.nanoTime()
        val audioSamples: FloatArray = OnnxTensor.createTensor(
            env,
            LongBuffer.wrap(tokenIds),
            longArrayOf(1L, tokenIds.size.toLong())
        ).use { idsTensor ->
            OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(styleVector),
                longArrayOf(1L, STYLE_DIM.toLong())
            ).use { styleTensor ->
                OnnxTensor.createTensor(
                    env,
                    FloatBuffer.wrap(speedArray),
                    longArrayOf(1L)
                ).use { speedTensor ->
                    val inputs = mapOf(
                        "input_ids" to idsTensor,
                        "style" to styleTensor,
                        "speed" to speedTensor
                    )
                    session.run(inputs).use { result ->
                        val raw = result[0].value
                        when (raw) {
                            is Array<*> -> (raw.firstOrNull() as? FloatArray) ?: FloatArray(0)
                            is FloatArray -> raw
                            else -> FloatArray(0)
                        }
                    }
                }
            }
        }
        val inferMs = (System.nanoTime() - startNs) / 1_000_000L
        val audioSec = (audioSamples.size.toFloat() / SAMPLE_RATE).coerceAtLeast(0.01f)
        telemetry = telemetry.copy(
            lastLatencyMs = inferMs,
            lastRtf = (inferMs / 1000f) / audioSec
        )
        return audioSamples
    }

    suspend fun prefetchSentence(
        text: String,
        tier: KokoroModelTier,
        voiceId: String,
        speed: Float,
        accelerator: HardwareAccelerator
    ) = withContext(Dispatchers.Default) {
        if (!isModelReady(tier, voiceId) || text.isBlank()) return@withContext
        val key = buildCacheKey(text, tier, voiceId, speed)
        if (prefetchedKey == key && prefetchedSamples != null) return@withContext
        runCatching {
            val samples = synthesizePcm(text, tier, voiceId, speed, accelerator)
            if (currentCoroutineContext().isActive && samples.isNotEmpty()) {
                prefetchedKey = key
                prefetchedSamples = samples
            }
        }
    }

    suspend fun speakSentence(
        text: String,
        words: List<WordSpan>,
        tier: KokoroModelTier,
        voiceId: String,
        speed: Float,
        accelerator: HardwareAccelerator,
        onWordHighlight: (localStart: Int, localEnd: Int) -> Unit,
        onFinished: () -> Unit
    ) = withContext(Dispatchers.Default) {
        val key = buildCacheKey(text, tier, voiceId, speed)
        val audioSamples = if (prefetchedKey == key && prefetchedSamples != null) {
            val cached = prefetchedSamples!!
            prefetchedKey = null
            prefetchedSamples = null
            cached
        } else {
            synthesizePcm(text, tier, voiceId, speed, accelerator)
        }

        if (audioSamples.isEmpty() || !currentCoroutineContext().isActive) {
            onFinished()
            return@withContext
        }

        playPcmWithWordSync(audioSamples, words, onWordHighlight)
        if (currentCoroutineContext().isActive) {
            onFinished()
        }
    }

    private suspend fun playPcmWithWordSync(
        samples: FloatArray,
        words: List<WordSpan>,
        onWordHighlight: (Int, Int) -> Unit
    ) = withContext(Dispatchers.IO) {
        stopPlayback()

        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_FLOAT
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuf * 2, samples.size * 4))
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

        activeTrack = track

        val totalWeight = words.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(1f)
        val wordSampleThresholds = mutableListOf<Pair<Int, WordSpan>>()
        var cumulative = 0f
        for (word in words) {
            val startFrame = ((cumulative / totalWeight) * samples.size).toInt()
            wordSampleThresholds.add(startFrame to word)
            cumulative += word.weight
        }

        try {
            track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
            track.play()

            var lastWordIdx = -1
            while (currentCoroutineContext().isActive) {
                val head = track.playbackHeadPosition
                if (head >= samples.size - 128) break

                // Emit word highlight corresponding to exact playback head sample
                var activeIdx = 0
                for (idx in wordSampleThresholds.indices) {
                    if (head >= wordSampleThresholds[idx].first) {
                        activeIdx = idx
                    } else {
                        break
                    }
                }
                if (activeIdx != lastWordIdx && activeIdx in words.indices) {
                    lastWordIdx = activeIdx
                    val span = words[activeIdx]
                    onWordHighlight(span.localStart, span.localEnd)
                }
                delay(24L)
            }
        } finally {
            runCatching {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.stop()
                }
                track.release()
            }
            if (activeTrack === track) {
                activeTrack = null
            }
        }
    }

    fun stopPlayback() {
        val track = activeTrack
        activeTrack = null
        if (track != null) {
            runCatching {
                track.pause()
                track.flush()
                track.stop()
                track.release()
            }
        }
    }

    @Synchronized
    fun releaseSession() {
        stopPlayback()
        runCatching { ortSession?.close() }
        ortSession = null
        loadedTier = null
        loadedAccelerator = null
    }
}
