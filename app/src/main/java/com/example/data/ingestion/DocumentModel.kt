package com.example.data.ingestion

import java.text.BreakIterator
import java.util.Locale

enum class BlockKind {
    HEADING_1,
    HEADING_2,
    PARAGRAPH,
    BULLET,
    QUOTE,
    CODE_BLOCK
}

data class WordSpan(
    val text: String,
    val localStart: Int,
    val localEnd: Int,
    val weight: Float
)

data class SpeechSentence(
    val globalIndex: Int,
    val blockIndex: Int,
    val text: String,
    val blockStartChar: Int,
    val blockEndChar: Int,
    val words: List<WordSpan>,
    val isCodeBlock: Boolean,
    val codeLanguage: String = ""
) {
    val wordCount: Int get() = words.size.coerceAtLeast(1)
}

data class ContentBlock(
    val blockIndex: Int,
    val kind: BlockKind,
    val displayText: String,
    val codeLanguage: String = "",
    val sentenceIndices: List<Int>
)

data class ParsedDocument(
    val documentId: Long,
    val title: String,
    val blocks: List<ContentBlock>,
    val sentences: List<SpeechSentence>,
    val totalWords: Int
) {
    fun findSentenceForBlockOffset(blockIndex: Int, charOffset: Int): Pair<Int, Int>? {
        val block = blocks.getOrNull(blockIndex) ?: return null
        if (block.sentenceIndices.isEmpty()) return null

        for (sIdx in block.sentenceIndices) {
            val sentence = sentences[sIdx]
            if (charOffset in sentence.blockStartChar..sentence.blockEndChar) {
                val localOffset = (charOffset - sentence.blockStartChar)
                    .coerceIn(0, sentence.text.length)
                // Snap to start of tapped word for clean natural audio resume
                val snappedWordStart = sentence.words
                    .firstOrNull { localOffset <= it.localEnd }
                    ?.localStart
                    ?: 0
                return sIdx to snappedWordStart
            }
        }
        val firstSentence = block.sentenceIndices.first()
        return firstSentence to 0
    }

    fun estimateRemainingSeconds(fromSentenceIndex: Int, speed: Float): Int {
        if (sentences.isEmpty()) return 0
        val safeStart = fromSentenceIndex.coerceIn(0, sentences.lastIndex)
        var remainingWords = 0
        for (i in safeStart..sentences.lastIndex) {
            if (!sentences[i].isCodeBlock) {
                remainingWords += sentences[i].wordCount
            }
        }
        val wordsPerSecond = (165f * speed.coerceIn(0.5f, 3.0f)) / 60f
        return (remainingWords / wordsPerSecond).toInt().coerceAtLeast(0)
    }
}

object DocumentParser {

    private val inlineLinkRegex = Regex("\\[([^\\]]+)]\\([^)]+\\)")
    private val boldItalicRegex = Regex("(\\*\\*|__|\\*|_|~~)")
    private val inlineCodeRegex = Regex("`([^`]+)`")
    private val wordRegex = Regex("\\S+")

    fun parse(documentId: Long, title: String, rawText: String): ParsedDocument {
        val lines = rawText.replace("\r\n", "\n").split("\n")
        val blocks = mutableListOf<ContentBlock>()
        val sentences = mutableListOf<SpeechSentence>()

        var i = 0
        val paragraphBuffer = StringBuilder()

        fun flushParagraph() {
            val text = cleanInlineMarkdown(paragraphBuffer.toString().trim())
            paragraphBuffer.clear()
            if (text.isNotBlank()) {
                addBlock(BlockKind.PARAGRAPH, text, "", blocks, sentences)
            }
        }

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            // Fenced code blocks
            if (trimmed.startsWith("```")) {
                flushParagraph()
                val lang = trimmed.removePrefix("```").trim()
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    codeLines.add(lines[i])
                    i++
                }
                val codeText = codeLines.joinToString("\n").trimEnd()
                if (codeText.isNotBlank()) {
                    addBlock(BlockKind.CODE_BLOCK, codeText, lang, blocks, sentences)
                }
                i++
                continue
            }

            if (trimmed.isEmpty()) {
                flushParagraph()
                i++
                continue
            }

            // Headings
            if (trimmed.startsWith("# ")) {
                flushParagraph()
                val heading = cleanInlineMarkdown(trimmed.removePrefix("# ").trim())
                if (heading.isNotBlank()) {
                    addBlock(BlockKind.HEADING_1, heading, "", blocks, sentences)
                }
                i++
                continue
            }

            if (trimmed.startsWith("## ") || trimmed.startsWith("### ") || trimmed.startsWith("#### ")) {
                flushParagraph()
                val heading = cleanInlineMarkdown(trimmed.trimStart('#').trim())
                if (heading.isNotBlank()) {
                    addBlock(BlockKind.HEADING_2, heading, "", blocks, sentences)
                }
                i++
                continue
            }

            // Blockquote
            if (trimmed.startsWith("> ")) {
                flushParagraph()
                val quote = cleanInlineMarkdown(trimmed.removePrefix("> ").trim())
                if (quote.isNotBlank()) {
                    addBlock(BlockKind.QUOTE, quote, "", blocks, sentences)
                }
                i++
                continue
            }

            // Bullet items
            if (trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ")) {
                flushParagraph()
                val item = cleanInlineMarkdown(trimmed.substring(2).trim())
                if (item.isNotBlank()) {
                    addBlock(BlockKind.BULLET, item, "", blocks, sentences)
                }
                i++
                continue
            }

            // Numbered list items
            if (Regex("^\\d+\\.\\s+.*").matches(trimmed)) {
                flushParagraph()
                val item = cleanInlineMarkdown(trimmed)
                if (item.isNotBlank()) {
                    addBlock(BlockKind.BULLET, item, "", blocks, sentences)
                }
                i++
                continue
            }

            // Regular prose line
            if (paragraphBuffer.isNotEmpty()) {
                paragraphBuffer.append(' ')
            }
            paragraphBuffer.append(trimmed)
            i++
        }
        flushParagraph()

        // Fallback if empty
        if (blocks.isEmpty() && rawText.isNotBlank()) {
            addBlock(BlockKind.PARAGRAPH, rawText.trim(), "", blocks, sentences)
        }

        val totalWords = sentences.sumOf { if (it.isCodeBlock) 0 else it.wordCount }
        return ParsedDocument(
            documentId = documentId,
            title = title,
            blocks = blocks,
            sentences = sentences,
            totalWords = totalWords
        )
    }

    private fun addBlock(
        kind: BlockKind,
        displayText: String,
        codeLanguage: String,
        blocks: MutableList<ContentBlock>,
        sentences: MutableList<SpeechSentence>
    ) {
        val blockIdx = blocks.size
        val sentenceIds = mutableListOf<Int>()

        if (kind == BlockKind.CODE_BLOCK) {
            val sIdx = sentences.size
            val words = extractWords(displayText)
            sentences.add(
                SpeechSentence(
                    globalIndex = sIdx,
                    blockIndex = blockIdx,
                    text = displayText,
                    blockStartChar = 0,
                    blockEndChar = displayText.length,
                    words = words,
                    isCodeBlock = true,
                    codeLanguage = codeLanguage
                )
            )
            sentenceIds.add(sIdx)
        } else {
            val iterator = BreakIterator.getSentenceInstance(Locale.US)
            iterator.setText(displayText)
            var start = iterator.first()
            var end = iterator.next()

            while (end != BreakIterator.DONE) {
                val rawSlice = displayText.substring(start, end)
                val trimmedStartOffset = rawSlice.indexOfFirst { !it.isWhitespace() }
                val trimmedEndOffset = rawSlice.indexOfLast { !it.isWhitespace() }
                if (trimmedStartOffset >= 0 && trimmedEndOffset >= trimmedStartOffset) {
                    val actualStart = start + trimmedStartOffset
                    val actualEnd = start + trimmedEndOffset + 1
                    val sentenceText = displayText.substring(actualStart, actualEnd)
                    if (sentenceText.isNotBlank()) {
                        val sIdx = sentences.size
                        sentences.add(
                            SpeechSentence(
                                globalIndex = sIdx,
                                blockIndex = blockIdx,
                                text = sentenceText,
                                blockStartChar = actualStart,
                                blockEndChar = actualEnd,
                                words = extractWords(sentenceText),
                                isCodeBlock = false
                            )
                        )
                        sentenceIds.add(sIdx)
                    }
                }
                start = end
                end = iterator.next()
            }

            if (sentenceIds.isEmpty() && displayText.isNotBlank()) {
                val sIdx = sentences.size
                sentences.add(
                    SpeechSentence(
                        globalIndex = sIdx,
                        blockIndex = blockIdx,
                        text = displayText,
                        blockStartChar = 0,
                        blockEndChar = displayText.length,
                        words = extractWords(displayText),
                        isCodeBlock = false
                    )
                )
                sentenceIds.add(sIdx)
            }
        }

        blocks.add(
            ContentBlock(
                blockIndex = blockIdx,
                kind = kind,
                displayText = displayText,
                codeLanguage = codeLanguage,
                sentenceIndices = sentenceIds
            )
        )
    }

    private fun extractWords(sentenceText: String): List<WordSpan> {
        return wordRegex.findAll(sentenceText).map { match ->
            val word = match.value
            val punctuationBoost = when {
                word.endsWith(".") || word.endsWith("?") || word.endsWith("!") -> 2.8f
                word.endsWith(",") || word.endsWith(";") || word.endsWith(":") -> 1.8f
                else -> 0f
            }
            val phoneticLength = word.count { it.isLetterOrDigit() }.coerceAtLeast(2).toFloat()
            WordSpan(
                text = word,
                localStart = match.range.first,
                localEnd = match.range.last + 1,
                weight = phoneticLength + punctuationBoost
            )
        }.toList()
    }

    private fun cleanInlineMarkdown(input: String): String {
        return input
            .replace(inlineLinkRegex, "$1")
            .replace(inlineCodeRegex, "$1")
            .replace(boldItalicRegex, "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
