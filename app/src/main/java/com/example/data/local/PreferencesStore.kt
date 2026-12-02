package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ReaderFontChoice
import com.example.ui.theme.ReaderThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.cadenceDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "cadence_reader_prefs"
)

enum class CodeBlockBehavior(val label: String, val shortLabel: String) {
    SKIP("Skip code blocks silently", "Skip Code"),
    ANNOUNCE("Announce 'Code block skipped'", "Announce"),
    READ("Read code blocks aloud", "Read Code")
}

enum class SpeechEngineMode(val displayName: String) {
    KOKORO_OFFLINE_NEURAL("Kokoro-82M Offline Neural"),
    SYSTEM_LOCAL_NEURAL("Device Local Neural TTS")
}

enum class HardwareAccelerator(val displayName: String, val subtitle: String) {
    AUTO("Auto (S26 Smart Route)", "Balances Oryon CPU XNNPACK with NNAPI/NPU fallback"),
    NNAPI_NPU("Hexagon NPU / NNAPI", "Delegates compatible quantized ops to hardware accelerator"),
    XNNPACK_CPU("Oryon CPU (XNNPACK)", "Low-latency multi-threaded SIMD for dynamic TTS shapes")
}

enum class KokoroModelTier(
    val displayName: String,
    val fileName: String,
    val downloadUrl: String,
    val approxSizeMb: Int,
    val badge: String
) {
    STUDIO_FP32(
        displayName = "Kokoro-82M Studio FP32",
        fileName = "kokoro_v1_fp32.onnx",
        downloadUrl = "https://huggingface.co/onnx-community/Kokoro-82M-v1.0-ONNX/resolve/main/onnx/model.onnx",
        approxSizeMb = 326,
        badge = "Best Fidelity"
    ),
    FAST_INT8(
        displayName = "Kokoro-82M Quantized INT8",
        fileName = "kokoro_v1_int8.onnx",
        downloadUrl = "https://huggingface.co/onnx-community/Kokoro-82M-v1.0-ONNX/resolve/main/onnx/model_quantized.onnx",
        approxSizeMb = 92,
        badge = "Fastest NPU/CPU"
    )
}

data class ReaderPreferences(
    val themeMode: ReaderThemeMode = ReaderThemeMode.OBSIDIAN_OLED,
    val fontChoice: ReaderFontChoice = ReaderFontChoice.LITERATA_SERIF,
    val fontSizeSp: Float = 19f,
    val lineHeightMultiplier: Float = 1.65f,
    val focusModeEnabled: Boolean = true,
    val autoScrollEnabled: Boolean = true,
    val codeBlockBehavior: CodeBlockBehavior = CodeBlockBehavior.ANNOUNCE,
    val playbackSpeed: Float = 1.15f,
    val engineMode: SpeechEngineMode = SpeechEngineMode.KOKORO_OFFLINE_NEURAL,
    val hardwareAccelerator: HardwareAccelerator = HardwareAccelerator.AUTO,
    val kokoroTier: KokoroModelTier = KokoroModelTier.STUDIO_FP32,
    val selectedKokoroVoiceId: String = "af_heart",
    val selectedSystemVoiceName: String = "",
    val hasSeenVoiceOnboarding: Boolean = false
)

class PreferencesStore(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val FONT_CHOICE = stringPreferencesKey("font_choice")
        val FONT_SIZE_SP = floatPreferencesKey("font_size_sp")
        val LINE_HEIGHT = floatPreferencesKey("line_height")
        val FOCUS_MODE = booleanPreferencesKey("focus_mode")
        val AUTO_SCROLL = booleanPreferencesKey("auto_scroll")
        val CODE_BEHAVIOR = stringPreferencesKey("code_behavior")
        val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
        val ENGINE_MODE = stringPreferencesKey("engine_mode")
        val ACCELERATOR = stringPreferencesKey("accelerator")
        val KOKORO_TIER = stringPreferencesKey("kokoro_tier")
        val KOKORO_VOICE = stringPreferencesKey("kokoro_voice")
        val SYSTEM_VOICE = stringPreferencesKey("system_voice")
        val SEEN_ONBOARDING = booleanPreferencesKey("seen_voice_onboarding")
    }

    val preferencesFlow: Flow<ReaderPreferences> = context.cadenceDataStore.data.map { prefs ->
        ReaderPreferences(
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ReaderThemeMode.valueOf(it) }.getOrNull() }
                ?: ReaderThemeMode.OBSIDIAN_OLED,
            fontChoice = prefs[Keys.FONT_CHOICE]?.let { runCatching { ReaderFontChoice.valueOf(it) }.getOrNull() }
                ?: ReaderFontChoice.LITERATA_SERIF,
            fontSizeSp = prefs[Keys.FONT_SIZE_SP] ?: 19f,
            lineHeightMultiplier = prefs[Keys.LINE_HEIGHT] ?: 1.65f,
            focusModeEnabled = prefs[Keys.FOCUS_MODE] ?: true,
            autoScrollEnabled = prefs[Keys.AUTO_SCROLL] ?: true,
            codeBlockBehavior = prefs[Keys.CODE_BEHAVIOR]?.let { runCatching { CodeBlockBehavior.valueOf(it) }.getOrNull() }
                ?: CodeBlockBehavior.ANNOUNCE,
            playbackSpeed = (prefs[Keys.PLAYBACK_SPEED] ?: 1.15f).coerceIn(0.5f, 3.0f),
            engineMode = prefs[Keys.ENGINE_MODE]?.let { runCatching { SpeechEngineMode.valueOf(it) }.getOrNull() }
                ?: SpeechEngineMode.KOKORO_OFFLINE_NEURAL,
            hardwareAccelerator = prefs[Keys.ACCELERATOR]?.let { runCatching { HardwareAccelerator.valueOf(it) }.getOrNull() }
                ?: HardwareAccelerator.AUTO,
            kokoroTier = prefs[Keys.KOKORO_TIER]?.let { runCatching { KokoroModelTier.valueOf(it) }.getOrNull() }
                ?: KokoroModelTier.STUDIO_FP32,
            selectedKokoroVoiceId = prefs[Keys.KOKORO_VOICE] ?: "af_heart",
            selectedSystemVoiceName = prefs[Keys.SYSTEM_VOICE] ?: "",
            hasSeenVoiceOnboarding = prefs[Keys.SEEN_ONBOARDING] ?: false
        )
    }

    suspend fun updateTheme(mode: ReaderThemeMode) {
        context.cadenceDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun updateFontChoice(choice: ReaderFontChoice) {
        context.cadenceDataStore.edit { it[Keys.FONT_CHOICE] = choice.name }
    }

    suspend fun updateFontSize(sizeSp: Float) {
        context.cadenceDataStore.edit { it[Keys.FONT_SIZE_SP] = sizeSp.coerceIn(14f, 28f) }
    }

    suspend fun updateLineHeight(multiplier: Float) {
        context.cadenceDataStore.edit { it[Keys.LINE_HEIGHT] = multiplier.coerceIn(1.35f, 2.1f) }
    }

    suspend fun updateFocusMode(enabled: Boolean) {
        context.cadenceDataStore.edit { it[Keys.FOCUS_MODE] = enabled }
    }

    suspend fun updateAutoScroll(enabled: Boolean) {
        context.cadenceDataStore.edit { it[Keys.AUTO_SCROLL] = enabled }
    }

    suspend fun updateCodeBlockBehavior(behavior: CodeBlockBehavior) {
        context.cadenceDataStore.edit { it[Keys.CODE_BEHAVIOR] = behavior.name }
    }

    suspend fun updatePlaybackSpeed(speed: Float) {
        context.cadenceDataStore.edit { it[Keys.PLAYBACK_SPEED] = speed.coerceIn(0.5f, 3.0f) }
    }

    suspend fun updateEngineMode(mode: SpeechEngineMode) {
        context.cadenceDataStore.edit { it[Keys.ENGINE_MODE] = mode.name }
    }

    suspend fun updateHardwareAccelerator(accelerator: HardwareAccelerator) {
        context.cadenceDataStore.edit { it[Keys.ACCELERATOR] = accelerator.name }
    }

    suspend fun updateKokoroTier(tier: KokoroModelTier) {
        context.cadenceDataStore.edit { it[Keys.KOKORO_TIER] = tier.name }
    }

    suspend fun updateKokoroVoice(voiceId: String) {
        context.cadenceDataStore.edit { it[Keys.KOKORO_VOICE] = voiceId }
    }

    suspend fun updateSystemVoice(voiceName: String) {
        context.cadenceDataStore.edit { it[Keys.SYSTEM_VOICE] = voiceName }
    }

    suspend fun markVoiceOnboardingSeen() {
        context.cadenceDataStore.edit { it[Keys.SEEN_ONBOARDING] = true }
    }
}
