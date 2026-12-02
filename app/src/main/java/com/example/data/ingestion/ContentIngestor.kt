package com.example.data.ingestion

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

data class IngestedContent(
    val title: String,
    val markdownContent: String,
    val sourceOrigin: String
)

class ContentIngestor(private val context: Context) {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    @Volatile
    private var pdfBoxInitialized = false

    suspend fun fetchUrlArticle(rawUrl: String): Result<IngestedContent> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedUrl = normalizeUrl(rawUrl)
            val request = Request.Builder()
                .url(normalizedUrl)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 15; Pixel 9 Pro) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/132.0.0.0 Mobile Safari/537.36"
                )
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .build()

            val html = httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Server returned HTTP ${response.code}")
                }
                response.body?.string() ?: throw IOException("Empty response body")
            }

            val doc = Jsoup.parse(html, normalizedUrl)
            val title = doc.selectFirst("meta[property=og:title]")?.attr("content")?.takeIf { it.isNotBlank() }
                ?: doc.selectFirst("h1")?.text()?.takeIf { it.isNotBlank() }
                ?: doc.title().takeIf { it.isNotBlank() }
                ?: normalizedUrl

            // Strip non-reading chrome
            doc.select(
                "script, style, noscript, iframe, nav, footer, header, aside, form, " +
                    "button, svg, .sidebar, .nav, .navbar, .menu, .footer, .cookie, " +
                    ".advertisement, .ads, .comments, [role=navigation], [role=banner], " +
                    "[role=complementary], [aria-hidden=true]"
            ).remove()

            val mainRoot = doc.selectFirst("article")
                ?: doc.selectFirst("main")
                ?: doc.selectFirst("[role=main]")
                ?: doc.selectFirst(".post-content, .article-content, .entry-content, .markdown-body")
                ?: doc.body()
                ?: throw IOException("Could not parse HTML body")

            val markdown = extractStructuredMarkdown(mainRoot)
            if (markdown.isBlank()) {
                throw IOException("No readable article text found at this URL.")
            }

            IngestedContent(
                title = title.trim(),
                markdownContent = markdown,
                sourceOrigin = normalizedUrl
            )
        }
    }

    suspend fun extractPdfDocument(uri: Uri): Result<IngestedContent> = withContext(Dispatchers.IO) {
        runCatching {
            if (!pdfBoxInitialized) {
                PDFBoxResourceLoader.init(context.applicationContext)
                pdfBoxInitialized = true
            }

            val displayName = resolveDisplayName(uri) ?: "Imported PDF"
            val title = displayName.substringBeforeLast('.')

            val inputStream = context.contentResolver.openInputStream(uri)
                ?: throw IOException("Could not open selected PDF file.")

            val extractedMarkdown = inputStream.use { stream ->
                PDDocument.load(stream).use { pdf ->
                    if (pdf.isEncrypted) {
                        throw IOException("This PDF is password-protected and cannot be read offline.")
                    }
                    val totalPages = pdf.numberOfPages
                    val stripper = PDFTextStripper().apply {
                        sortByPosition = true
                    }
                    val builder = StringBuilder()
                    val maxPages = totalPages.coerceAtMost(250)
                    for (page in 1..maxPages) {
                        stripper.startPage = page
                        stripper.endPage = page
                        val pageText = stripper.getText(pdf)
                            .replace("\r\n", "\n")
                            .replace(Regex("(?<![.\n?!:])\n(?=[a-z])"), " ")
                            .replace(Regex("\n{3,}"), "\n\n")
                            .trim()

                        if (pageText.isNotBlank()) {
                            if (maxPages > 1) {
                                builder.append("## Page $page\n\n")
                            }
                            builder.append(pageText).append("\n\n")
                        }
                    }
                    builder.toString().trim()
                }
            }

            if (extractedMarkdown.isBlank()) {
                throw IOException("No selectable text found in this PDF (it may be an image-only scan).")
            }

            IngestedContent(
                title = title,
                markdownContent = extractedMarkdown,
                sourceOrigin = displayName
            )
        }
    }

    suspend fun extractDocxDocument(uri: Uri): Result<IngestedContent> = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = resolveDisplayName(uri) ?: "Imported Word Document"
            val title = displayName.substringBeforeLast('.')

            val inputStream = context.contentResolver.openInputStream(uri)
                ?: throw IOException("Could not open selected Word document.")

            val extractedMarkdown = inputStream.use { rawStream ->
                var documentXmlBytes: ByteArray? = null
                ZipInputStream(rawStream).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        if (entry.name == "word/document.xml") {
                            documentXmlBytes = zip.readBytes()
                            break
                        }
                        entry = zip.nextEntry
                    }
                }
                val xmlBytes = documentXmlBytes
                    ?: throw IOException("Invalid .docx archive (word/document.xml not found).")

                parseWordDocumentXml(xmlBytes)
            }

            if (extractedMarkdown.isBlank()) {
                throw IOException("No readable paragraphs found inside this Word document.")
            }

            IngestedContent(
                title = title,
                markdownContent = extractedMarkdown,
                sourceOrigin = displayName
            )
        }
    }

    private fun parseWordDocumentXml(xmlBytes: ByteArray): String {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newPullParser()
        parser.setInput(xmlBytes.inputStream().bufferedReader(Charsets.UTF_8))

        val output = StringBuilder()
        val currentParagraph = StringBuilder()
        var isHeading1 = false
        var isHeading2 = false
        var isBullet = false
        var inParagraph = false

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name
                    when {
                        tag == "w:p" || tag.endsWith(":p") -> {
                            inParagraph = true
                            currentParagraph.clear()
                            isHeading1 = false
                            isHeading2 = false
                            isBullet = false
                        }
                        tag == "w:pStyle" || tag.endsWith(":pStyle") -> {
                            val styleVal = parser.getAttributeValue(null, "w:val")
                                ?: parser.getAttributeValue(null, "val")
                                ?: ""
                            if (styleVal.equals("Title", ignoreCase = true) ||
                                styleVal.equals("Heading1", ignoreCase = true)
                            ) {
                                isHeading1 = true
                            } else if (styleVal.startsWith("Heading", ignoreCase = true)) {
                                isHeading2 = true
                            }
                        }
                        tag == "w:numPr" || tag.endsWith(":numPr") -> {
                            isBullet = true
                        }
                        tag == "w:br" || tag.endsWith(":br") -> {
                            if (inParagraph) currentParagraph.append(' ')
                        }
                        tag == "w:tab" || tag.endsWith(":tab") -> {
                            if (inParagraph) currentParagraph.append(' ')
                        }
                        tag == "w:t" || tag.endsWith(":t") -> {
                            if (inParagraph) {
                                currentParagraph.append(parser.nextText())
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name
                    if (tag == "w:p" || tag.endsWith(":p")) {
                        val line = currentParagraph.toString().replace(Regex("\\s+"), " ").trim()
                        if (line.isNotBlank()) {
                            when {
                                isHeading1 -> output.append("# ").append(line).append("\n\n")
                                isHeading2 -> output.append("## ").append(line).append("\n\n")
                                isBullet -> output.append("- ").append(line).append("\n")
                                else -> output.append(line).append("\n\n")
                            }
                        }
                        inParagraph = false
                    }
                }
            }
            eventType = parser.next()
        }

        return output.toString().trim()
    }

    private fun extractStructuredMarkdown(root: Element): String {
        val blocks = mutableListOf<String>()
        val seenTexts = HashSet<String>()

        val elements = root.select("h1, h2, h3, h4, p, li, blockquote, pre")
        for (el in elements) {
            // Skip elements nested inside pre or blockquote already captured
            if (el.tagName() != "pre" && el.parents().any { it.tagName() == "pre" }) continue
            if (el.tagName() == "p" && el.parents().any { it.tagName() == "blockquote" || it.tagName() == "li" }) continue

            val raw = if (el.tagName() == "pre") el.wholeText().trimEnd() else el.text().trim()
            if (raw.length < 3) continue
            if (!seenTexts.add(raw)) continue

            val formatted = when (el.tagName().lowercase()) {
                "h1" -> "# $raw"
                "h2", "h3", "h4" -> "## $raw"
                "blockquote" -> "> $raw"
                "li" -> "- $raw"
                "pre" -> "```\n$raw\n```"
                else -> raw
            }
            blocks.add(formatted)
        }

        return blocks.joinToString("\n\n")
    }

    private fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
        require(trimmed.isNotBlank()) { "Please enter a web URL." }
        val withScheme = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
        return withScheme
    }

    fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }
}
