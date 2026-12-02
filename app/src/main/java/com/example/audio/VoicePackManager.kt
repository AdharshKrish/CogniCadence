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
    }

    fun getModelFile(tier: KokoroModelTier): File = File(modelsDir, tier.fileName)

    fun getVoiceFile(voiceId: String): File = File(voicesDir, "$voiceId.bin")

    fun refreshInstalledAssets() {
        val tiers = KokoroModelTier.entries.filter { tier ->
            val file = getModelFile(tier)
            file.exists() && file.length() > 10_000_000L
        }.toSet()

        val voices = CATALOG_VOICES.filter { spec ->
            val file = getVoiceFile(spec.id)
            file.exists() && file.length() > 100_000L
        }.map { it.id }.toSet()

        val totalBytes = (modelsDir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L) +
            (voicesDir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L)

        _state.update {
            it.copy(
                installedTiers = tiers,
                installedVoices = voices,
                totalStorageUsedMb = totalBytes / (1024f * 1024f)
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
