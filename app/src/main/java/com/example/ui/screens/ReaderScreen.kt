package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.PlaybackState
import com.example.data.ingestion.BlockKind
import com.example.data.ingestion.ContentBlock
import com.example.data.ingestion.ParsedDocument
import com.example.data.local.BookmarkEntity
import com.example.data.local.CodeBlockBehavior
import com.example.data.local.ReaderPreferences
import com.example.data.local.StudyDocumentEntity
import com.example.ui.components.BookmarksSheet
import com.example.ui.components.ReaderComfortSheet
import com.example.ui.components.SpeedControlSheet
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalReaderPalette
import com.example.ui.theme.ReaderFontChoice
import com.example.ui.theme.ReaderPalette
import com.example.ui.theme.ReaderThemeMode
import com.example.ui.theme.toFontFamily
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun ReaderScreen(
    documentEntity: StudyDocumentEntity?,
    parsedDocument: ParsedDocument?,
    playbackState: PlaybackState,
    preferences: ReaderPreferences,
    bookmarks: List<BookmarkEntity>,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevSentence: () -> Unit,
    onNextSentence: () -> Unit,
    onRewind10: () -> Unit,
    onForward10: () -> Unit,
    onSeekToSentence: (Int) -> Unit,
    onTapWord: (sentenceIndex: Int, wordOffset: Int) -> Unit,
    onToggleBookmark: () -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onOpenVoiceEngine: () -> Unit,
    onThemeChange: (ReaderThemeMode) -> Unit,
    onFontChange: (ReaderFontChoice) -> Unit,
    onFontSizeChange: (Float) -> Unit,
    onLineHeightChange: (Float) -> Unit,
    onFocusModeChange: (Boolean) -> Unit,
    onAutoScrollChange: (Boolean) -> Unit,
    onCodeBehaviorChange: (CodeBlockBehavior) -> Unit,
    onSpeedChange: (Float) -> Unit
) {
    BackHandler { onBack() }

    val palette = LocalReaderPalette.current
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    var showComfortSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showBookmarksSheet by remember { mutableStateOf(false) }
    var userScrolledAway by remember { mutableStateOf(false) }

    val activeSentence = remember(parsedDocument, playbackState.currentSentenceIndex) {
        parsedDocument?.sentences?.getOrNull(playbackState.currentSentenceIndex)
    }
    val activeBlockIndex = activeSentence?.blockIndex ?: -1

    val isCurrentBookmarked = remember(bookmarks, playbackState.currentSentenceIndex) {
        bookmarks.any { it.sentenceIndex == playbackState.currentSentenceIndex }
    }

    // Track manual user scrolls so auto-scroll never fights the user's thumb
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && playbackState.isPlaying) {
            userScrolledAway = true
        }
    }

    // Smoothly keep the active paragraph in the comfortable upper-third visual zone
    LaunchedEffect(activeBlockIndex, playbackState.isPlaying, preferences.autoScrollEnabled) {
        if (activeBlockIndex >= 0 && preferences.autoScrollEnabled && !userScrolledAway) {
            // Item 0 is the editorial header, so content blocks start at index 1
            listState.animateScrollToItem(
                index = (activeBlockIndex + 1).coerceAtLeast(0),
                scrollOffset = -150
            )
        }
    }

    val remainingSeconds by remember(parsedDocument, playbackState.currentSentenceIndex, preferences.playbackSpeed) {
        derivedStateOf {
            parsedDocument?.estimateRemainingSeconds(
                playbackState.currentSentenceIndex,
                preferences.playbackSpeed
            ) ?: 0
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvasBackground)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Subtle Editorial Top Bar
            Surface(
                color = palette.canvasBackground.copy(alpha = 0.95f),
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("reader_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back to library",
                            tint = palette.inkPrimary
                        )
                    }

                    Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                        Text(
                            text = documentEntity?.title ?: parsedDocument?.title ?: "Loading...",
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${documentEntity?.parsedSourceType?.label ?: "Study"} · Tap any word to seek",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(
                        onClick = { showBookmarksSheet = true },
                        modifier = Modifier.testTag("reader_bookmarks_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bookmarks,
                            contentDescription = "Saved passages",
                            tint = if (bookmarks.isNotEmpty()) palette.accent else palette.inkSecondary
                        )
                    }

                    IconButton(
                        onClick = { showComfortSheet = true },
                        modifier = Modifier.testTag("reader_comfort_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TextFields,
                            contentDescription = "Typography and reading comfort",
                            tint = palette.inkPrimary
                        )
                    }
                }
            }

            // Editorial Reading Canvas
            if (parsedDocument == null) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = palette.accent)
                }
            } else {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 680.dp)
                            .testTag("reader_canvas_list"),
                        contentPadding = PaddingValues(
                            start = 22.dp,
                            end = 22.dp,
                            top = 12.dp,
                            bottom = 220.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        // Document Title Header inside the flow
                        item(key = "header") {
                            Column(
                                modifier = Modifier.padding(bottom = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = parsedDocument.title,
                                    style = MaterialTheme.typography.headlineMedium.copy(
                                        fontFamily = preferences.fontChoice.toFontFamily(),
                                        lineHeight = 32.sp
                                    ),
                                    color = palette.inkPrimary
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = palette.surface
                                    ) {
                                        Text(
                                            text = "${parsedDocument.totalWords} words · ${formatDuration(remainingSeconds)} left",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.secondaryAccent,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = palette.surface,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { onOpenVoiceEngine() }
                                    ) {
                                        Text(
                                            text = playbackState.activeEngineLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.accent,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Structured Reading Blocks with Dual Word/Sentence Highlighting & Tap-to-Seek
                        items(parsedDocument.blocks, key = { it.blockIndex }) { block ->
                            val isActiveBlock = block.blockIndex == activeBlockIndex
                            val targetAlpha = if (preferences.focusModeEnabled && playbackState.isPlaying && !isActiveBlock) {
                                0.46f
                            } else {
                                1f
                            }
                            val blockAlpha by animateFloatAsState(targetValue = targetAlpha, label = "focusAlpha")

                            ReaderBlockView(
                                block = block,
                                parsedDocument = parsedDocument,
                                isActiveBlock = isActiveBlock,
                                activeSentenceIndex = playbackState.currentSentenceIndex,
                                activeWordStart = playbackState.currentWordStart,
                                activeWordEnd = playbackState.currentWordEnd,
                                preferences = preferences,
                                palette = palette,
                                modifier = Modifier.alpha(blockAlpha),
                                onCharTapped = { charOffset ->
                                    val target = parsedDocument.findSentenceForBlockOffset(block.blockIndex, charOffset)
                                    if (target != null) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        userScrolledAway = false
                                        onTapWord(target.first, target.second)
                                    }
                                }
                            )
                        }
                    }

                    // Floating "Return to Audio" Pill when user scrolls manually
                    this@Column.AnimatedVisibility(
                        visible = userScrolledAway && playbackState.isPlaying && activeBlockIndex >= 0,
                        enter = fadeIn() + slideInVertically { it / 2 },
                        exit = fadeOut() + slideOutVertically { it / 2 },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 186.dp)
                    ) {
                        Surface(
                            onClick = {
                                userScrolledAway = false
                                coroutineScope.launch {
                                    listState.animateScrollToItem(
                                        index = (activeBlockIndex + 1).coerceAtLeast(0),
                                        scrollOffset = -150
                                    )
                                }
                            },
                            shape = RoundedCornerShape(24.dp),
                            color = palette.accent,
                            shadowElevation = 8.dp,
                            modifier = Modifier.testTag("return_to_audio_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MyLocation,
                                    contentDescription = null,
                                    tint = Color.Black,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Return to Audio",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.Black
                                )
                            }
                        }
                    }
                }
            }
        }

        // Ergonomic Floating Thumb-Zone Audio Console
        AudioControlDeck(
            playbackState = playbackState,
            preferences = preferences,
            remainingSeconds = remainingSeconds,
            isBookmarked = isCurrentBookmarked,
            palette = palette,
            onTogglePlayPause = {
                userScrolledAway = false
                onTogglePlayPause()
            },
            onPrevSentence = onPrevSentence,
            onNextSentence = onNextSentence,
            onRewind10 = onRewind10,
            onForward10 = onForward10,
            onSeekToSentence = { idx ->
                userScrolledAway = false
                onSeekToSentence(idx)
            },
            onOpenSpeed = { showSpeedSheet = true },
            onToggleBookmark = onToggleBookmark,
            onOpenVoiceEngine = onOpenVoiceEngine,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }

    if (showComfortSheet) {
        ReaderComfortSheet(
            preferences = preferences,
            onDismiss = { showComfortSheet = false },
            onThemeChange = onThemeChange,
            onFontChange = onFontChange,
            onFontSizeChange = onFontSizeChange,
            onLineHeightChange = onLineHeightChange,
            onFocusModeChange = onFocusModeChange,
            onAutoScrollChange = onAutoScrollChange,
            onCodeBehaviorChange = onCodeBehaviorChange
        )
    }

    if (showSpeedSheet) {
        SpeedControlSheet(
            currentSpeed = preferences.playbackSpeed,
            onDismiss = { showSpeedSheet = false },
            onSpeedChange = onSpeedChange
        )
    }

    if (showBookmarksSheet) {
        BookmarksSheet(
            bookmarks = bookmarks,
            onDismiss = { showBookmarksSheet = false },
            onJumpToSentence = { idx ->
                userScrolledAway = false
                onSeekToSentence(idx)
            },
            onDeleteBookmark = onDeleteBookmark
        )
    }
}

@Composable
private fun ReaderBlockView(
    block: ContentBlock,
    parsedDocument: ParsedDocument,
    isActiveBlock: Boolean,
    activeSentenceIndex: Int,
    activeWordStart: Int,
    activeWordEnd: Int,
    preferences: ReaderPreferences,
    palette: ReaderPalette,
    modifier: Modifier = Modifier,
    onCharTapped: (Int) -> Unit
) {
    if (block.kind == BlockKind.CODE_BLOCK) {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable { onCharTapped(0) },
            shape = RoundedCornerShape(14.dp),
            color = palette.codeBackground,
            border = BorderStroke(
                width = if (isActiveBlock) 1.5.dp else 1.dp,
                color = if (isActiveBlock) palette.accent else palette.outline
            )
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Code,
                            contentDescription = null,
                            tint = palette.secondaryAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = block.codeLanguage.ifBlank { "code" }.uppercase(Locale.US),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.secondaryAccent
                        )
                    }
                    Text(
                        text = preferences.codeBlockBehavior.shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkDimmed
                    )
                }
                Text(
                    text = block.displayText,
                    style = TextStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = (preferences.fontSizeSp - 5f).coerceIn(12f, 16f).sp,
                        lineHeight = (preferences.fontSizeSp - 1f).coerceIn(18f, 24f).sp,
                        color = palette.codeInk
                    ),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                )
            }
        }
        return
    }

    val fontFamily = preferences.fontChoice.toFontFamily()
    val baseStyle = when (block.kind) {
        BlockKind.HEADING_1 -> TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = (preferences.fontSizeSp + 5f).sp,
            lineHeight = ((preferences.fontSizeSp + 5f) * 1.3f).sp,
            color = palette.inkPrimary
        )
        BlockKind.HEADING_2 -> TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = (preferences.fontSizeSp + 2.5f).sp,
            lineHeight = ((preferences.fontSizeSp + 2.5f) * 1.35f).sp,
            color = palette.inkPrimary
        )
        BlockKind.QUOTE -> TextStyle(
            fontFamily = fontFamily,
            fontStyle = FontStyle.Italic,
            fontSize = preferences.fontSizeSp.sp,
            lineHeight = (preferences.fontSizeSp * preferences.lineHeightMultiplier).sp,
            color = palette.inkPrimary
        )
        BlockKind.BULLET, BlockKind.PARAGRAPH -> TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = preferences.fontSizeSp.sp,
            lineHeight = (preferences.fontSizeSp * preferences.lineHeightMultiplier).sp,
            color = palette.inkPrimary
        )
        BlockKind.CODE_BLOCK -> TextStyle.Default
    }

    val annotated = remember(
        block.displayText,
        isActiveBlock,
        activeSentenceIndex,
        activeWordStart,
        activeWordEnd,
        palette
    ) {
        buildAnnotatedString {
            append(block.displayText)
            if (isActiveBlock) {
                val sentence = parsedDocument.sentences.getOrNull(activeSentenceIndex)
                if (sentence != null && sentence.blockIndex == block.blockIndex) {
                    val sStart = sentence.blockStartChar.coerceIn(0, block.displayText.length)
                    val sEnd = sentence.blockEndChar.coerceIn(sStart, block.displayText.length)
                    if (sEnd > sStart) {
                        addStyle(
                            style = SpanStyle(background = palette.sentenceHighlightBg),
                            start = sStart,
                            end = sEnd
                        )
                    }

                    if (activeWordStart >= 0 && activeWordEnd > activeWordStart) {
                        val wStart = (sentence.blockStartChar + activeWordStart)
                            .coerceIn(sStart, block.displayText.length)
                        val wEnd = (sentence.blockStartChar + activeWordEnd)
                            .coerceIn(wStart, block.displayText.length)
                        if (wEnd > wStart) {
                            addStyle(
                                style = SpanStyle(
                                    background = palette.wordHighlightBg,
                                    color = palette.wordHighlightInk,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                start = wStart,
                                end = wEnd
                            )
                        }
                    }
                }
            }
        }
    }

    var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }

    val textContent: @Composable (Modifier) -> Unit = { textModifier ->
        Text(
            text = annotated,
            style = baseStyle,
            onTextLayout = { textLayoutResult = it },
            modifier = textModifier.pointerInput(block.blockIndex) {
                detectTapGestures { offset ->
                    val layout = textLayoutResult ?: return@detectTapGestures
                    val charOffset = layout.getOffsetForPosition(offset)
                    onCharTapped(charOffset)
                }
            }
        )
    }

    when (block.kind) {
        BlockKind.QUOTE -> {
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.surface.copy(alpha = 0.6f))
                    .padding(vertical = 12.dp, horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(44.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(palette.accent)
                )
                textContent(Modifier.weight(1f))
            }
        }
        BlockKind.BULLET -> {
            Row(
                modifier = modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = "•",
                    style = baseStyle.copy(color = palette.accent, fontWeight = FontWeight.Bold),
                    modifier = Modifier.padding(top = 1.dp)
                )
                textContent(Modifier.weight(1f))
            }
        }
        else -> {
            textContent(modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun AudioControlDeck(
    playbackState: PlaybackState,
    preferences: ReaderPreferences,
    remainingSeconds: Int,
    isBookmarked: Boolean,
    palette: ReaderPalette,
    onTogglePlayPause: () -> Unit,
    onPrevSentence: () -> Unit,
    onNextSentence: () -> Unit,
    onRewind10: () -> Unit,
    onForward10: () -> Unit,
    onSeekToSentence: (Int) -> Unit,
    onOpenSpeed: () -> Unit,
    onToggleBookmark: () -> Unit,
    onOpenVoiceEngine: () -> Unit,
    modifier: Modifier = Modifier
) {
    val totalSentences = playbackState.totalSentences.coerceAtLeast(1)
    val currentSentence = playbackState.currentSentenceIndex.coerceIn(0, totalSentences - 1)
    var isCompact by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .navigationBarsPadding(),
        shape = RoundedCornerShape(24.dp),
        color = palette.surfaceElevated.copy(alpha = 0.97f),
        border = BorderStroke(1.dp, palette.outline),
        shadowElevation = 12.dp
    ) {
        if (isCompact) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    onClick = onTogglePlayPause,
                    shape = CircleShape,
                    color = palette.accent,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("reader_compact_play_pause")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playbackState.isPlaying) "Pause audio" else "Play audio",
                            tint = Color.Black,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Sentence ${currentSentence + 1} / $totalSentences",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.inkPrimary
                    )
                    Text(
                        text = "${formatDuration(remainingSeconds)} left · ${String.format(Locale.US, "%.2fx", preferences.playbackSpeed)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent
                    )
                }

                Surface(
                    onClick = onOpenSpeed,
                    shape = RoundedCornerShape(10.dp),
                    color = palette.surface
                ) {
                    Text(
                        text = String.format(Locale.US, "%.2fx", preferences.playbackSpeed),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }

                IconButton(
                    onClick = { isCompact = false },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("reader_expand_deck_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ExpandLess,
                        contentDescription = "Expand audio controls",
                        tint = palette.inkPrimary
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Live Scrubber Row with Collapse Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Sentence ${currentSentence + 1} / $totalSentences",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkSecondary
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${formatDuration(remainingSeconds)} left @ ${String.format(Locale.US, "%.2fx", preferences.playbackSpeed)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.accent
                        )
                        IconButton(
                            onClick = { isCompact = true },
                            modifier = Modifier
                                .size(32.dp)
                                .testTag("reader_collapse_deck_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ExpandMore,
                                contentDescription = "Minimize audio controls",
                                tint = palette.inkSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

            Slider(
                value = currentSentence.toFloat(),
                onValueChange = { onSeekToSentence(it.toInt()) },
                valueRange = 0f..(totalSentences - 1).coerceAtLeast(1).toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = palette.accent,
                    activeTrackColor = palette.accent,
                    inactiveTrackColor = palette.outline
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
                    .testTag("reader_sentence_scrubber")
            )

            // Main Transport Controls (all >= 48dp accessible touch targets)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onPrevSentence,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("reader_prev_sentence")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "Previous sentence",
                        tint = palette.inkPrimary
                    )
                }

                IconButton(
                    onClick = onRewind10,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("reader_rewind_10")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Replay10,
                        contentDescription = "Rewind 10 seconds",
                        tint = palette.inkPrimary
                    )
                }

                // Tactile Play / Pause Primary Button
                Surface(
                    onClick = onTogglePlayPause,
                    shape = CircleShape,
                    color = palette.accent,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .size(58.dp)
                        .testTag("reader_play_pause_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (playbackState.isSynthesizing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(26.dp),
                                strokeWidth = 2.5.dp,
                                color = Color.Black
                            )
                        } else {
                            Icon(
                                imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (playbackState.isPlaying) "Pause audio" else "Play audio",
                                tint = Color.Black,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onForward10,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("reader_forward_10")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Forward10,
                        contentDescription = "Forward 10 seconds",
                        tint = palette.inkPrimary
                    )
                }

                IconButton(
                    onClick = onNextSentence,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("reader_next_sentence")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next sentence",
                        tint = palette.inkPrimary
                    )
                }
            }

            // Bottom Utility Chips Row (Speed, Voice Engine, Bookmark)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = onOpenSpeed,
                    shape = RoundedCornerShape(10.dp),
                    color = palette.surface,
                    modifier = Modifier.testTag("reader_speed_pill")
                ) {
                    Text(
                        text = String.format(Locale.US, "%.2fx", preferences.playbackSpeed),
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.accent,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }

                Surface(
                    onClick = onOpenVoiceEngine,
                    shape = RoundedCornerShape(10.dp),
                    color = palette.surface,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                        .testTag("reader_voice_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = palette.secondaryAccent,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = playbackState.activeEngineLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onToggleBookmark,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("reader_bookmark_toggle")
                ) {
                    Icon(
                        imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        contentDescription = "Bookmark current sentence",
                        tint = if (isBookmarked) palette.accent else palette.inkSecondary
                    )
                }
            }
        }
        }
    }
}

private fun formatDuration(totalSeconds: Int): String {
    if (totalSeconds <= 0) return "<1m"
    val mins = totalSeconds / 60
    val secs = totalSeconds % 60
    return if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
}
