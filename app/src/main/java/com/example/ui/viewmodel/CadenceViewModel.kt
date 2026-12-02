package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.KokoroOnnxEngine
import com.example.audio.LocalSystemVoice
import com.example.audio.PlaybackController
import com.example.audio.PlaybackState
import com.example.audio.SystemNeuralTtsEngine
import com.example.audio.VoicePackManager
import com.example.audio.VoicePackSpecHelper
import com.example.audio.VoicePackState
import com.example.data.ingestion.ContentIngestor
import com.example.data.ingestion.DocumentParser
import com.example.data.ingestion.ParsedDocument
import com.example.data.local.BookmarkEntity
import com.example.data.local.CadenceDatabase
import com.example.data.local.CadenceRepository
import com.example.data.local.CodeBlockBehavior
import com.example.data.local.HardwareAccelerator
import com.example.data.local.KokoroModelTier
import com.example.data.local.PreferencesStore
import com.example.data.local.ReaderPreferences
import com.example.data.local.SkillEntity
import com.example.data.local.SourceType
import com.example.data.local.SpeechEngineMode
import com.example.data.local.StudyDocumentEntity
import com.example.ui.theme.ReaderFontChoice
import com.example.ui.theme.ReaderThemeMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface IngestionUiState {
    data object Idle : IngestionUiState
    data class Loading(val label: String) : IngestionUiState
    data class Error(val message: String) : IngestionUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
class CadenceViewModel(application: Application) : AndroidViewModel(application) {

    private val database = CadenceDatabase.getInstance(application)
    private val preferencesStore = PreferencesStore(application)
    private val repository = CadenceRepository(database.cadenceDao(), preferencesStore)
    private val contentIngestor = ContentIngestor(application)

    val voicePackManager = VoicePackManager(application)
    private val kokoroEngine = KokoroOnnxEngine(voicePackManager)
    private val systemTtsEngine = SystemNeuralTtsEngine(application)

    val playbackController = PlaybackController(
        context = application,
        voicePackManager = voicePackManager,
        kokoroEngine = kokoroEngine,
        systemTtsEngine = systemTtsEngine
    )

    val skills: StateFlow<List<SkillEntity>> = repository.skills
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val documents: StateFlow<List<StudyDocumentEntity>> = repository.allDocuments
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val preferences: StateFlow<ReaderPreferences> = repository.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ReaderPreferences())

    val voicePackState: StateFlow<VoicePackState> = voicePackManager.state
    val playbackState: StateFlow<PlaybackState> = playbackController.state
    val systemVoices: StateFlow<List<LocalSystemVoice>> = systemTtsEngine.availableVoices

    private val _ingestionState = MutableStateFlow<IngestionUiState>(IngestionUiState.Idle)
    val ingestionState: StateFlow<IngestionUiState> = _ingestionState.asStateFlow()

    private val _activeDocumentId = MutableStateFlow<Long?>(null)
    val activeDocument: StateFlow<StudyDocumentEntity?> = _activeDocumentId
        .flatMapLatest { id -> if (id != null) repository.observeDocument(id) else flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val activeBookmarks: StateFlow<List<BookmarkEntity>> = _activeDocumentId
        .flatMapLatest { id -> if (id != null) repository.observeBookmarks(id) else flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _parsedDocument = MutableStateFlow<ParsedDocument?>(null)
    val parsedDocument: StateFlow<ParsedDocument?> = _parsedDocument.asStateFlow()

    private val _selectedGeminiSkillId = MutableStateFlow<Long?>(null)
    val selectedGeminiSkillId: StateFlow<Long?> = _selectedGeminiSkillId.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _pendingOpenDocId = MutableStateFlow<Long?>(null)
    val pendingOpenDocId: StateFlow<Long?> = _pendingOpenDocId.asStateFlow()

    init {
        viewModelScope.launch {
            repository.seedStarterCurriculumIfEmpty()
        }

        viewModelScope.launch {
            preferences.collectLatest { prefs ->
                playbackController.updatePreferences(prefs)
            }
        }

        viewModelScope.launch {
            skills.collectLatest { list ->
                if (_selectedGeminiSkillId.value == null && list.isNotEmpty()) {
                    _selectedGeminiSkillId.value = list.first().id
                }
            }
        }

        playbackController.setProgressSaver { docId, sentenceIndex, wordOffset, progress ->
            viewModelScope.launch {
                repository.saveProgress(docId, sentenceIndex, wordOffset, progress)
            }
        }
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun clearIngestionError() {
        if (_ingestionState.value is IngestionUiState.Error) {
            _ingestionState.value = IngestionUiState.Idle
        }
    }

    fun consumePendingOpenDoc() {
        _pendingOpenDocId.value = null
    }

    fun selectGeminiSkill(skillId: Long?) {
        _selectedGeminiSkillId.value = skillId
    }

    fun openDocumentForReading(docId: Long) {
        _activeDocumentId.value = docId
        viewModelScope.launch {
            val entity = repository.getDocumentById(docId) ?: return@launch
            val parsed = DocumentParser.parse(entity.id, entity.title, entity.rawContent)
            _parsedDocument.value = parsed
            playbackController.loadDocument(
                document = parsed,
                startSentenceIndex = entity.lastSentenceIndex,
                startWordOffset = entity.lastWordOffset
            )
        }
    }

    fun importUrl(rawUrl: String, skillId: Long?, onCreated: (Long) -> Unit) {
        viewModelScope.launch {
            _ingestionState.value = IngestionUiState.Loading("Fetching & cleaning web article...")
            val result = contentIngestor.fetchUrlArticle(rawUrl)
            result.fold(
                onSuccess = { ingested ->
                    val id = repository.createDocument(
                        title = ingested.title,
                        rawContent = ingested.markdownContent,
                        sourceType = SourceType.URL,
                        sourceOrigin = ingested.sourceOrigin,
                        skillId = skillId
                    )
                    _ingestionState.value = IngestionUiState.Idle
                    onCreated(id)
                },
                onFailure = { error ->
                    _ingestionState.value = IngestionUiState.Error(
                        error.message ?: "Unable to load article from this URL."
                    )
                }
            )
        }
    }

    fun importPastedText(
        title: String,
        body: String,
        skillId: Long?,
        sourceType: SourceType = SourceType.TEXT,
        sourceOrigin: String = "Pasted Study Notes",
        onCreated: (Long) -> Unit
    ) {
        if (body.isBlank()) {
            _ingestionState.value = IngestionUiState.Error("Please paste or enter text to read.")
            return
        }
        viewModelScope.launch {
            val inferredTitle = title.trim().ifBlank {
                body.trim().lineSequence().firstOrNull()?.trimStart('#', '-', '>', ' ')?.take(56)
                    ?: "Study Passage"
            }
            val id = repository.createDocument(
                title = inferredTitle,
                rawContent = body,
                sourceType = sourceType,
                sourceOrigin = sourceOrigin,
                skillId = skillId
            )
            _ingestionState.value = IngestionUiState.Idle
            onCreated(id)
        }
    }

    fun importDocumentUri(uri: Uri, skillId: Long?, onCreated: (Long) -> Unit) {
        viewModelScope.launch {
            val mime = getApplication<Application>().contentResolver.getType(uri).orEmpty()
            val name = contentIngestor.resolveDisplayName(uri).orEmpty()
            val isPdf = mime.contains("pdf", ignoreCase = true) || name.endsWith(".pdf", ignoreCase = true)
            val isDocx = mime.contains("wordprocessingml", ignoreCase = true) ||
                name.endsWith(".docx", ignoreCase = true)

            _ingestionState.value = IngestionUiState.Loading(
                if (isPdf) "Extracting PDF text offline..." else "Extracting Word (.docx) document offline..."
            )

            val result = when {
                isPdf -> contentIngestor.extractPdfDocument(uri)
                isDocx -> contentIngestor.extractDocxDocument(uri)
                else -> Result.failure(IllegalArgumentException("Unsupported file type. Choose a PDF or .docx file."))
            }

            result.fold(
                onSuccess = { ingested ->
                    val id = repository.createDocument(
                        title = ingested.title,
                        rawContent = ingested.markdownContent,
                        sourceType = if (isPdf) SourceType.PDF else SourceType.DOCX,
                        sourceOrigin = ingested.sourceOrigin,
                        skillId = skillId
                    )
                    _ingestionState.value = IngestionUiState.Idle
                    onCreated(id)
                },
                onFailure = { error ->
                    _ingestionState.value = IngestionUiState.Error(
                        error.message ?: "Failed to read document offline."
                    )
                }
            )
        }
    }

    fun captureGeminiResponse(
        markdownText: String,
        sessionTitle: String?,
        skillId: Long?,
        appendToDocId: Long? = null,
        onCreated: (Long) -> Unit
    ) {
        val cleaned = markdownText.trim()
        if (cleaned.length < 12) {
            _statusBanner.value = "No Gemini response detected on screen yet. Ask a question or copy text first."
            return
        }
        if (appendToDocId != null) {
            viewModelScope.launch {
                val sectionTitle = sessionTitle?.takeIf { it.isNotBlank() } ?: "Follow-Up Explanation"
                repository.appendToDocument(appendToDocId, sectionTitle, cleaned)
                _statusBanner.value = "Appended Gemini response to session."
                onCreated(appendToDocId)
            }
            return
        }
        val title = sessionTitle?.takeIf { it.isNotBlank() }
            ?: cleaned.lineSequence()
                .map { it.trim().trimStart('#', '-', '*', '>', ' ') }
                .firstOrNull { it.length >= 6 }
                ?.take(62)
            ?: "Gemini Study Capture"

        importPastedText(
            title = title,
            body = cleaned,
            skillId = skillId ?: _selectedGeminiSkillId.value,
            sourceType = SourceType.GEMINI,
            sourceOrigin = "Gemini Portal Capture",
            onCreated = onCreated
        )
    }

    fun handleIncomingShareText(sharedText: String) {
        val trimmed = sharedText.trim()
        if (trimmed.isBlank()) return

        val urlCandidate = Regex("https?://\\S+").find(trimmed)?.value
        if (urlCandidate != null && trimmed.length <= urlCandidate.length + 40) {
            importUrl(urlCandidate, _selectedGeminiSkillId.value) { docId ->
                _pendingOpenDocId.value = docId
            }
        } else {
            importPastedText(
                title = "",
                body = trimmed,
                skillId = _selectedGeminiSkillId.value,
                sourceType = SourceType.GEMINI,
                sourceOrigin = "Shared to Cadence"
            ) { docId ->
                _pendingOpenDocId.value = docId
            }
        }
    }

    fun createSkill(
        name: String,
        topicTag: String,
        description: String,
        gemUrl: String,
        accentHex: Long
    ) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val id = repository.createSkill(name, topicTag, description, gemUrl, accentHex)
            _selectedGeminiSkillId.value = id
            _statusBanner.value = "Skill \"$name\" created."
        }
    }

    fun deleteSkill(skillId: Long) {
        viewModelScope.launch {
            repository.deleteSkill(skillId)
            if (_selectedGeminiSkillId.value == skillId) {
                _selectedGeminiSkillId.value = skills.value.firstOrNull { it.id != skillId }?.id
            }
        }
    }

    fun deleteDocument(docId: Long) {
        viewModelScope.launch {
            if (playbackState.value.documentId == docId) {
                playbackController.pause()
            }
            repository.deleteDocument(docId)
        }
    }

    fun toggleBookmarkAtCurrentSentence() {
        val doc = _parsedDocument.value ?: return
        val sIdx = playbackState.value.currentSentenceIndex
        val sentence = doc.sentences.getOrNull(sIdx) ?: return
        val existing = activeBookmarks.value.firstOrNull { it.sentenceIndex == sIdx }
        viewModelScope.launch {
            if (existing != null) {
                repository.deleteBookmark(existing.id)
                _statusBanner.value = "Bookmark removed."
            } else {
                repository.addBookmark(doc.documentId, sIdx, sentence.text)
                _statusBanner.value = "Passage bookmarked."
            }
        }
    }

    fun deleteBookmark(bookmarkId: Long) {
        viewModelScope.launch { repository.deleteBookmark(bookmarkId) }
    }

    // Reader Comfort & Engine Preference Updates
    fun setThemeMode(mode: ReaderThemeMode) = viewModelScope.launch {
        preferencesStore.updateTheme(mode)
    }

    fun setFontChoice(choice: ReaderFontChoice) = viewModelScope.launch {
        preferencesStore.updateFontChoice(choice)
    }

    fun setFontSize(sizeSp: Float) = viewModelScope.launch {
        preferencesStore.updateFontSize(sizeSp)
    }

    fun setLineHeight(multiplier: Float) = viewModelScope.launch {
        preferencesStore.updateLineHeight(multiplier)
    }

    fun setFocusMode(enabled: Boolean) = viewModelScope.launch {
        preferencesStore.updateFocusMode(enabled)
    }

    fun setAutoScroll(enabled: Boolean) = viewModelScope.launch {
        preferencesStore.updateAutoScroll(enabled)
    }

    fun setCodeBlockBehavior(behavior: CodeBlockBehavior) = viewModelScope.launch {
        preferencesStore.updateCodeBlockBehavior(behavior)
    }

    fun setPlaybackSpeed(speed: Float) = viewModelScope.launch {
        preferencesStore.updatePlaybackSpeed(speed)
    }

    fun setEngineMode(mode: SpeechEngineMode) = viewModelScope.launch {
        preferencesStore.updateEngineMode(mode)
    }

    fun setHardwareAccelerator(accelerator: HardwareAccelerator) = viewModelScope.launch {
        preferencesStore.updateHardwareAccelerator(accelerator)
    }

    fun setKokoroTier(tier: KokoroModelTier) = viewModelScope.launch {
        preferencesStore.updateKokoroTier(tier)
    }

    fun selectKokoroVoice(voiceId: String) = viewModelScope.launch {
        preferencesStore.updateKokoroVoice(voiceId)
    }

    fun selectSystemVoice(voiceName: String) = viewModelScope.launch {
        preferencesStore.updateSystemVoice(voiceName)
        systemTtsEngine.selectVoiceByName(voiceName)
    }

    fun markOnboardingSeen() = viewModelScope.launch {
        preferencesStore.markVoiceOnboardingSeen()
    }

    fun startVoicePackDownload(tier: KokoroModelTier) {
        viewModelScope.launch {
            preferencesStore.updateKokoroTier(tier)
            preferencesStore.updateEngineMode(SpeechEngineMode.KOKORO_OFFLINE_NEURAL)
            preferencesStore.markVoiceOnboardingSeen()
        }
        voicePackManager.downloadStarterVoicePack(
            tier = tier,
            voiceIds = VoicePackSpecHelper.DEFAULT_STARTER_VOICES
        ) {
            _statusBanner.value = "${tier.displayName} installed & ready offline!"
        }
    }

    override fun onCleared() {
        super.onCleared()
        playbackController.release()
    }
}
