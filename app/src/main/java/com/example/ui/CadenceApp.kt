package com.example.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.ui.components.CreateSkillDialog
import com.example.ui.components.ImportUrlDialog
import com.example.ui.components.PasteTextDialog
import com.example.ui.components.VoicePackOnboardingDialog
import com.example.ui.screens.GeminiPortalScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.ReaderScreen
import com.example.ui.screens.SkillsScreen
import com.example.ui.screens.VoiceEngineScreen
import com.example.ui.theme.CadenceTheme
import com.example.ui.viewmodel.CadenceViewModel
import com.example.ui.viewmodel.IngestionUiState
import kotlinx.serialization.Serializable

@Serializable
sealed interface CadenceRoute {
    @Serializable
    data object Library : CadenceRoute

    @Serializable
    data object Skills : CadenceRoute

    @Serializable
    data object Gemini : CadenceRoute

    @Serializable
    data object Voice : CadenceRoute

    @Serializable
    data class Reader(val documentId: Long) : CadenceRoute
}

private data class TopTab(
    val route: CadenceRoute,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val TOP_TABS = listOf(
    TopTab(CadenceRoute.Library, "Library", Icons.Rounded.LibraryBooks, Icons.Outlined.LibraryBooks, "nav_tab_library"),
    TopTab(CadenceRoute.Skills, "Skills", Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome, "nav_tab_skills"),
    TopTab(CadenceRoute.Gemini, "Gemini", Icons.Rounded.Public, Icons.Outlined.Public, "nav_tab_gemini"),
    TopTab(CadenceRoute.Voice, "Voice", Icons.Rounded.GraphicEq, Icons.Outlined.GraphicEq, "nav_tab_voice")
)

@Composable
fun CadenceApp(viewModel: CadenceViewModel) {
    val skills by viewModel.skills.collectAsStateWithLifecycle()
    val documents by viewModel.documents.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val voicePackState by viewModel.voicePackState.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val systemVoices by viewModel.systemVoices.collectAsStateWithLifecycle()
    val ingestionState by viewModel.ingestionState.collectAsStateWithLifecycle()
    val activeDocument by viewModel.activeDocument.collectAsStateWithLifecycle()
    val parsedDocument by viewModel.parsedDocument.collectAsStateWithLifecycle()
    val activeBookmarks by viewModel.activeBookmarks.collectAsStateWithLifecycle()
    val selectedGeminiSkillId by viewModel.selectedGeminiSkillId.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val pendingOpenDocId by viewModel.pendingOpenDocId.collectAsStateWithLifecycle()

    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    var showUrlDialog by remember { mutableStateOf(false) }
    var showPasteDialog by remember { mutableStateOf(false) }
    var showCreateSkillDialog by remember { mutableStateOf(false) }
    var pasteTargetSkillId by remember { mutableStateOf<Long?>(null) }

    fun navigateToReader(docId: Long) {
        viewModel.openDocumentForReading(docId)
        navController.navigate(CadenceRoute.Reader(docId))
    }

    fun navigateToTab(route: CadenceRoute) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    // Zero-permission Android Storage Access Framework document picker for PDF & Word (.docx)
    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importDocumentUri(uri, selectedGeminiSkillId) { docId ->
                navigateToReader(docId)
            }
        }
    }

    LaunchedEffect(statusBanner) {
        statusBanner?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusBanner()
        }
    }

    LaunchedEffect(ingestionState) {
        if (ingestionState is IngestionUiState.Error && !showUrlDialog) {
            snackbarHostState.showSnackbar((ingestionState as IngestionUiState.Error).message)
            viewModel.clearIngestionError()
        }
    }

    LaunchedEffect(pendingOpenDocId) {
        pendingOpenDocId?.let { id ->
            viewModel.consumePendingOpenDoc()
            navigateToReader(id)
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestRoute = navBackStackEntry?.destination?.route.orEmpty()
    val isReaderActive = currentDestRoute.contains("Reader")

    CadenceTheme(themeMode = preferences.themeMode) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavRail = maxWidth >= 600.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = if (isReaderActive) WindowInsets(0, 0, 0, 0) else WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                bottomBar = {
                    if (!isReaderActive && !useNavRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            tonalElevation = 0.dp
                        ) {
                            TOP_TABS.forEach { tab ->
                                val selected = currentDestRoute.contains(tab.route::class.simpleName.orEmpty())
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateToTab(tab.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = { Text(tab.label) },
                                    modifier = Modifier.testTag(tab.testTag)
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (!isReaderActive && useNavRail) {
                        NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                            TOP_TABS.forEach { tab ->
                                val selected = currentDestRoute.contains(tab.route::class.simpleName.orEmpty())
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateToTab(tab.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = { Text(tab.label) },
                                    modifier = Modifier.testTag(tab.testTag)
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        NavHost(
                            navController = navController,
                            startDestination = CadenceRoute.Library
                        ) {
                            composable<CadenceRoute.Library> {
                                LibraryScreen(
                                    documents = documents,
                                    skills = skills,
                                    preferences = preferences,
                                    voicePackState = voicePackState,
                                    onOpenDocument = { navigateToReader(it) },
                                    onDeleteDocument = { viewModel.deleteDocument(it) },
                                    onOpenGeminiPortal = { navigateToTab(CadenceRoute.Gemini) },
                                    onOpenUrlImport = {
                                        viewModel.clearIngestionError()
                                        showUrlDialog = true
                                    },
                                    onOpenPasteImport = {
                                        pasteTargetSkillId = selectedGeminiSkillId
                                        showPasteDialog = true
                                    },
                                    onPickFileImport = {
                                        documentPickerLauncher.launch(
                                            arrayOf(
                                                "application/pdf",
                                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                                            )
                                        )
                                    },
                                    onOpenVoiceSettings = { navigateToTab(CadenceRoute.Voice) }
                                )
                            }

                            composable<CadenceRoute.Skills> {
                                SkillsScreen(
                                    skills = skills,
                                    documents = documents,
                                    onCreateSkillClick = { showCreateSkillDialog = true },
                                    onDeleteSkill = { viewModel.deleteSkill(it) },
                                    onLaunchSkillInGemini = { skillId ->
                                        viewModel.selectGeminiSkill(skillId)
                                        navigateToTab(CadenceRoute.Gemini)
                                    },
                                    onAddTopicSessionForSkill = { skillId ->
                                        pasteTargetSkillId = skillId
                                        showPasteDialog = true
                                    },
                                    onOpenDocument = { navigateToReader(it) }
                                )
                            }

                            composable<CadenceRoute.Gemini> {
                                GeminiPortalScreen(
                                    skills = skills,
                                    documents = documents,
                                    selectedSkillId = selectedGeminiSkillId,
                                    onSelectSkill = { viewModel.selectGeminiSkill(it) },
                                    onCaptureToReader = { markdown, title, skillId, appendToDocId ->
                                        viewModel.captureGeminiResponse(markdown, title, skillId, appendToDocId) { docId ->
                                            navigateToReader(docId)
                                        }
                                    }
                                )
                            }

                            composable<CadenceRoute.Voice> {
                                VoiceEngineScreen(
                                    preferences = preferences,
                                    voicePackState = voicePackState,
                                    systemVoices = systemVoices,
                                    kokoroTelemetry = playbackState.kokoroTelemetry,
                                    onEngineModeChange = { viewModel.setEngineMode(it) },
                                    onAcceleratorChange = { viewModel.setHardwareAccelerator(it) },
                                    onSelectTier = { viewModel.setKokoroTier(it) },
                                    onDownloadTierPack = { viewModel.startVoicePackDownload(it) },
                                    onDownloadVoice = { spec ->
                                        viewModel.voicePackManager.downloadSingleVoice(spec) {
                                            viewModel.selectKokoroVoice(spec.id)
                                        }
                                    },
                                    onSelectKokoroVoice = { viewModel.selectKokoroVoice(it) },
                                    onSelectSystemVoice = { viewModel.selectSystemVoice(it) },
                                    onDownloadDictionary = { viewModel.voicePackManager.downloadPhonemeDictionaryNow() },
                                    onCancelDownload = { viewModel.voicePackManager.cancelDownload() },
                                    onDeleteTier = { viewModel.voicePackManager.deleteTier(it) },
                                    onPreviewVoice = { viewModel.playbackController.previewVoiceSample() }
                                )
                            }

                            composable<CadenceRoute.Reader> { entry ->
                                val route = entry.toRoute<CadenceRoute.Reader>()
                                LaunchedEffect(route.documentId) {
                                    if (parsedDocument?.documentId != route.documentId) {
                                        viewModel.openDocumentForReading(route.documentId)
                                    }
                                }
                                ReaderScreen(
                                    documentEntity = activeDocument,
                                    parsedDocument = parsedDocument,
                                    playbackState = playbackState,
                                    preferences = preferences,
                                    bookmarks = activeBookmarks,
                                    onBack = {
                                        viewModel.playbackController.pause()
                                        navController.popBackStack()
                                    },
                                    onTogglePlayPause = { viewModel.playbackController.togglePlayPause() },
                                    onPrevSentence = { viewModel.playbackController.previousSentence() },
                                    onNextSentence = { viewModel.playbackController.nextSentence() },
                                    onRewind10 = { viewModel.playbackController.skipSeconds(-10) },
                                    onForward10 = { viewModel.playbackController.skipSeconds(10) },
                                    onSeekToSentence = { viewModel.playbackController.seekToSentence(it) },
                                    onTapWord = { sentenceIdx, wordOffset ->
                                        viewModel.playbackController.seekToWord(sentenceIdx, wordOffset)
                                    },
                                    onToggleBookmark = { viewModel.toggleBookmarkAtCurrentSentence() },
                                    onDeleteBookmark = { viewModel.deleteBookmark(it) },
                                    onOpenVoiceEngine = {
                                        viewModel.playbackController.pause()
                                        navigateToTab(CadenceRoute.Voice)
                                    },
                                    onThemeChange = { viewModel.setThemeMode(it) },
                                    onFontChange = { viewModel.setFontChoice(it) },
                                    onFontSizeChange = { viewModel.setFontSize(it) },
                                    onLineHeightChange = { viewModel.setLineHeight(it) },
                                    onFocusModeChange = { viewModel.setFocusMode(it) },
                                    onAutoScrollChange = { viewModel.setAutoScroll(it) },
                                    onCodeBehaviorChange = { viewModel.setCodeBlockBehavior(it) },
                                    onSpeedChange = { viewModel.setPlaybackSpeed(it) }
                                )
                            }
                        }
                    }
                }
            }

            // First-Launch Offline Voice Pack Setup Prompt
            if (!preferences.hasSeenVoiceOnboarding && !voicePackState.hasAnyReadyModel) {
                VoicePackOnboardingDialog(
                    voicePackState = voicePackState,
                    onDownloadTier = { tier -> viewModel.startVoicePackDownload(tier) },
                    onCancelDownload = { viewModel.voicePackManager.cancelDownload() },
                    onDismissSkip = { viewModel.markOnboardingSeen() }
                )
            }

            if (showUrlDialog) {
                ImportUrlDialog(
                    skills = skills,
                    initialSkillId = selectedGeminiSkillId,
                    ingestionState = ingestionState,
                    onDismiss = {
                        viewModel.clearIngestionError()
                        showUrlDialog = false
                    },
                    onImport = { url, skillId ->
                        viewModel.importUrl(url, skillId) { docId ->
                            showUrlDialog = false
                            navigateToReader(docId)
                        }
                    }
                )
            }

            if (showPasteDialog) {
                PasteTextDialog(
                    skills = skills,
                    initialSkillId = pasteTargetSkillId ?: selectedGeminiSkillId,
                    onDismiss = { showPasteDialog = false },
                    onCreate = { title, body, skillId ->
                        showPasteDialog = false
                        viewModel.importPastedText(title, body, skillId) { docId ->
                            navigateToReader(docId)
                        }
                    }
                )
            }

            if (showCreateSkillDialog) {
                CreateSkillDialog(
                    onDismiss = { showCreateSkillDialog = false },
                    onCreate = { name, tag, desc, gemUrl, accentHex ->
                        showCreateSkillDialog = false
                        viewModel.createSkill(name, tag, desc, gemUrl, accentHex)
                    }
                )
            }
        }
    }
}
