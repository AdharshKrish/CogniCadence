package com.example.audio

import android.content.Context
import com.example.data.local.KokoroModelTier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

data class KokoroVoiceSpec(
    val id: String,
    val displayName: String,
    val accent: String,
    val styleTag: String,
    val downloadUrl: String
)

data class VoicePackState(
    val installedTiers: Set<KokoroModelTier> = emptySet(),
    val installedVoices: Set<String> = emptySet(),
    val hasPhonemeDictionary: Boolean = false,
    val dictionaryEntryCount: Int = 0,
    val isDownloading: Boolean = false,
    val activeDownloadLabel: String = "",
    val progressFraction: Float = 0f,
    val downloadedMb: Float = 0f,
    val totalMb: Float = 0f,
    val speedMbps: Float = 0f,
    val errorMessage: String? = null,
    val totalStorageUsedMb: Float = 0f
) {
    fun isReadyForTier(tier: KokoroModelTier, voiceId: String): Boolean =
        tier in installedTiers && voiceId in installedVoices

    val hasAnyReadyModel: Boolean
        get() = installedTiers.isNotEmpty() && installedVoices.isNotEmpty()
}

class VoicePackManager(context: Context) {

    companion object {
        private const val BASE_VOICE_URL =
            "https://huggingface.co/onnx-community/Kokoro-82M-v1.0-ONNX/resolve/main/voices/"
        private const val TOKENIZER_URL =
            "https://huggingface.co/onnx-community/Kokoro-82M-v1.0-ONNX/resolve/main/tokenizer.json"

        private val US_GOLD_URLS = listOf(
            "https://raw.githubusercontent.com/hexgrad/misaki/main/misaki/data/us_gold.json",
            "https://huggingface.co/datasets/hexgrad/misaki/resolve/main/us_gold.json"
        )
        private val US_SILVER_URLS = listOf(
            "https://raw.githubusercontent.com/hexgrad/misaki/main/misaki/data/us_silver.json",
            "https://huggingface.co/datasets/hexgrad/misaki/resolve/main/us_silver.json"
        )

        val CATALOG_VOICES: List<KokoroVoiceSpec> = listOf(
            KokoroVoiceSpec("af_heart", "Heart", "US Female", "Warm & Studio Natural (Top Rated)", "${BASE_VOICE_URL}af_heart.bin"),
            KokoroVoiceSpec("af_bella", "Bella", "US Female", "Expressive Audiobook Narrator", "${BASE_VOICE_URL}af_bella.bin"),
            KokoroVoiceSpec("am_adam", "Adam", "US Male", "Deep & Authoritative Lecture", "${BASE_VOICE_URL}am_adam.bin"),
            KokoroVoiceSpec("am_michael", "Michael", "US Male", "Crisp Technical Explainer", "${BASE_VOICE_URL}am_michael.bin"),
            KokoroVoiceSpec("bf_emma", "Emma", "UK Female", "Clear Academic Briefing", "${BASE_VOICE_URL}bf_emma.bin"),
            KokoroVoiceSpec("bm_george", "George", "UK Male", "Documentary Storytelling", "${BASE_VOICE_URL}bm_george.bin")
        )
    }

    private val modelsDir: File = File(context.filesDir, "kokoro_models").apply { mkdirs() }
    private val voicesDir: File = File(modelsDir, "voices").apply { mkdirs() }
    private val lexiconDir: File = File(modelsDir, "lexicon").apply { mkdirs() }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _state = MutableStateFlow(VoicePackState())
    val state: StateFlow<VoicePackState> = _state.asStateFlow()

    init {
        refreshInstalledAssets()
        scope.launch {
            if (_state.value.hasPhonemeDictionary) {
                loadLexiconIntoPhonemizer()
            } else if (_state.value.hasAnyReadyModel) {
                // Self-heal existing installations that downloaded Kokoro weights before Misaki lexicon support
                ensurePhonemeAssetsInstalled()
            }
        }
    }

    fun getModelFile(tier: KokoroModelTier): File = File(modelsDir, tier.fileName)

    fun getVoiceFile(voiceId: String): File = File(voicesDir, "$voiceId.bin")

    fun getTokenizerFile(): File = File(lexiconDir, "tokenizer.json")

    fun getUsGoldFile(): File = File(lexiconDir, "us_gold.json")

    fun getUsSilverFile(): File = File(lexiconDir, "us_silver.json")

    fun refreshInstalledAssets() {
        val tiers = KokoroModelTier.entries.filter { tier ->
            val file = getModelFile(tier)
            file.exists() && file.length() > 10_000_000L
        }.toSet()

        val voices = CATALOG_VOICES.filter { spec ->
            val file = getVoiceFile(spec.id)
            file.exists() && file.length() > 100_000L
        }.map { it.id }.toSet()

        val hasDict = getUsGoldFile().exists() && getUsGoldFile().length() > 50_000L

        val totalBytes = (modelsDir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L) +
            (voicesDir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L) +
            (lexiconDir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L)

        _state.update {
            it.copy(
                installedTiers = tiers,
                installedVoices = voices,
                hasPhonemeDictionary = hasDict,
                dictionaryEntryCount = KokoroPhonemizer.loadedDictionarySize,
                totalStorageUsedMb = totalBytes / (1024f * 1024f)
            )
        }
    }

    fun downloadPhonemeDictionaryNow(onComplete: () -> Unit = {}) {
        if (_state.value.isDownloading) return
        activeJob = scope.launch {
            _state.update {
                it.copy(isDownloading = true, errorMessage = null, progressFraction = 0f)
            }
            try {
                downloadLexiconAssets()
                loadLexiconIntoPhonemizer()
                refreshInstalledAssets()
                _state.update {
                    it.copy(isDownloading = false, activeDownloadLabel = "", progressFraction = 1f)
                }
                onComplete()
            } catch (_: CancellationException) {
                _state.update { it.copy(isDownloading = false, activeDownloadLabel = "") }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isDownloading = false,
                        activeDownloadLabel = "",
                        errorMessage = e.message ?: "Failed to download Misaki phoneme dictionary."
                    )
                }
            }
        }
    }

    private fun ensurePhonemeAssetsInstalled() {
        if (_state.value.isDownloading) return
        runCatching {
            downloadLexiconAssets()
            loadLexiconIntoPhonemizer()
            refreshInstalledAssets()
        }
    }

    fun loadLexiconIntoPhonemizer() {
        KokoroPhonemizer.ensureAssetsLoaded(
            tokenizerFile = getTokenizerFile().takeIf { it.exists() },
            goldFile = getUsGoldFile().takeIf { it.exists() },
            silverFile = getUsSilverFile().takeIf { it.exists() }
        )
        _state.update {
            it.copy(
                hasPhonemeDictionary = getUsGoldFile().exists() && getUsGoldFile().length() > 50_000L,
                dictionaryEntryCount = KokoroPhonemizer.loadedDictionarySize
            )
        }
    }

    fun downloadStarterVoicePack(
        tier: KokoroModelTier,
        voiceIds: List<String> = listOf("af_heart", "am_adam"),
        onComplete: () -> Unit = {}
    ) {
        if (_state.value.isDownloading) return

        activeJob = scope.launch {
            _state.update {
                it.copy(
                    isDownloading = true,
                    errorMessage = null,
                    progressFraction = 0f,
                    downloadedMb = 0f,
                    totalMb = tier.approxSizeMb.toFloat()
                )
            }
            try {
                val modelFile = getModelFile(tier)
                if (!modelFile.exists() || modelFile.length() < 10_000_000L) {
                    downloadFileWithProgress(
                        url = tier.downloadUrl,
                        destination = modelFile,
                        label = "Downloading ${tier.displayName}..."
                    )
                }

                // Install official Kokoro tokenizer.json + Misaki English Gold/Silver dictionaries (~5 MB)
                downloadLexiconAssets()

                for (voiceId in voiceIds) {
                    val spec = CATALOG_VOICES.firstOrNull { it.id == voiceId } ?: continue
                    val voiceFile = getVoiceFile(spec.id)
                    if (!voiceFile.exists() || voiceFile.length() < 100_000L) {
                        downloadFileWithProgress(
                            url = spec.downloadUrl,
                            destination = voiceFile,
                            label = "Installing voice: ${spec.displayName}..."
                        )
                    }
                }

                loadLexiconIntoPhonemizer()
                refreshInstalledAssets()
                _state.update {
                    it.copy(
                        isDownloading = false,
                        activeDownloadLabel = "",
                        progressFraction = 1f,
                        errorMessage = null
                    )
                }
                onComplete()
            } catch (_: CancellationException) {
                refreshInstalledAssets()
                _state.update {
                    it.copy(isDownloading = false, activeDownloadLabel = "", progressFraction = 0f)
                }
            } catch (e: Exception) {
                refreshInstalledAssets()
                _state.update {
                    it.copy(
                        isDownloading = false,
                        activeDownloadLabel = "",
                        errorMessage = e.message ?: "Voice pack download failed. Check network connection."
                    )
                }
            }
        }
    }

    private fun downloadLexiconAssets() {
        val tokFile = getTokenizerFile()
        if (!tokFile.exists() || tokFile.length() < 500L) {
            downloadFileWithProgress(
                url = TOKENIZER_URL,
                destination = tokFile,
                label = "Installing Kokoro tokenizer table..."
            )
        }

        val goldFile = getUsGoldFile()
        if (!goldFile.exists() || goldFile.length() < 50_000L) {
            downloadWithMirrors(
                urls = US_GOLD_URLS,
                destination = goldFile,
                label = "Installing Misaki US Gold dictionary..."
            )
        }

        val silverFile = getUsSilverFile()
        if (!silverFile.exists() || silverFile.length() < 50_000L) {
            runCatching {
                downloadWithMirrors(
                    urls = US_SILVER_URLS,
                    destination = silverFile,
                    label = "Installing Misaki US Silver dictionary..."
                )
            }
        }
    }

    private fun downloadWithMirrors(urls: List<String>, destination: File, label: String) {
        var lastError: Exception? = null
        for (url in urls) {
            try {
                downloadFileWithProgress(url, destination, label)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IOException("Failed to download $label")
    }

    fun downloadSingleVoice(voiceSpec: KokoroVoiceSpec, onComplete: () -> Unit = {}) {
        if (_state.value.isDownloading) return

        activeJob = scope.launch {
            _state.update { it.copy(isDownloading = true, errorMessage = null, progressFraction = 0f) }
            try {
                downloadFileWithProgress(
                    url = voiceSpec.downloadUrl,
                    destination = getVoiceFile(voiceSpec.id),
                    label = "Downloading ${voiceSpec.displayName} voice..."
                )
                refreshInstalledAssets()
                _state.update { it.copy(isDownloading = false, activeDownloadLabel = "") }
                onComplete()
            } catch (_: CancellationException) {
                _state.update { it.copy(isDownloading = false, activeDownloadLabel = "") }
            } catch (e: Exception) {
                _state.update {
                    it.copy(isDownloading = false, errorMessage = e.message ?: "Voice download failed.")
                }
            }
        }
    }

    fun cancelDownload() {
        activeJob?.cancel()
        activeJob = null
    }

    fun deleteTier(tier: KokoroModelTier) {
        getModelFile(tier).delete()
        File(modelsDir, "${tier.fileName}.part").delete()
        refreshInstalledAssets()
    }

    fun deleteAllModels() {
        cancelDownload()
        modelsDir.listFiles()?.forEach { if (it.isFile) it.delete() }
        voicesDir.listFiles()?.forEach { if (it.isFile) it.delete() }
        lexiconDir.listFiles()?.forEach { if (it.isFile) it.delete() }
        refreshInstalledAssets()
    }

    private fun downloadFileWithProgress(url: String, destination: File, label: String) {
        val partFile = File(destination.parentFile, "${destination.name}.part")
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Cadence-Android/1.0")
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Download failed with HTTP ${response.code}")
            }
            val body = response.body ?: throw IOException("Empty download stream")
            val totalBytes = body.contentLength().coerceAtLeast(1L)

            body.byteStream().use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var bytesReadTotal = 0L
                    val startTimeNs = System.nanoTime()
                    var lastEmitNs = startTimeNs

                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        bytesReadTotal += read

                        val nowNs = System.nanoTime()
                        if (nowNs - lastEmitNs >= 120_000_000L) {
                            val elapsedSec = ((nowNs - startTimeNs) / 1_000_000_000f).coerceAtLeast(0.05f)
                            val mbDownloaded = bytesReadTotal / (1024f * 1024f)
                            val mbTotal = totalBytes / (1024f * 1024f)
                            _state.update {
                                it.copy(
                                    activeDownloadLabel = label,
                                    progressFraction = (bytesReadTotal.toFloat() / totalBytes).coerceIn(0f, 1f),
                                    downloadedMb = mbDownloaded,
                                    totalMb = mbTotal,
                                    speedMbps = mbDownloaded / elapsedSec
                                )
                            }
                            lastEmitNs = nowNs
                        }
                    }
                    output.flush()
                }
            }
        }

        if (destination.exists()) destination.delete()
        if (!partFile.renameTo(destination)) {
            throw IOException("Failed to finalize downloaded file ${destination.name}")
        }
    }
}
