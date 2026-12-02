package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.local.SkillEntity
import com.example.data.local.StudyDocumentEntity
import com.example.ui.components.readClipboardText
import org.json.JSONObject

private const val CHROME_MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 15; SM-S948B) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36"

private val GEMINI_EXTRACT_JS = """
(function() {
  try {
    var sel = window.getSelection ? window.getSelection().toString().trim() : '';
    if (sel && sel.length > 24) {
      return JSON.stringify({ title: document.title || 'Gemini Selection', text: sel });
    }
    var selectors = [
      'model-response .markdown',
      'message-content .markdown',
      'model-response',
      '[data-message-author-role="model"]',
      '.response-content',
      'article',
      'main'
    ];
    var target = null;
    for (var i = 0; i < selectors.length; i++) {
      var nodes = document.querySelectorAll(selectors[i]);
      if (nodes && nodes.length > 0) {
        target = nodes[nodes.length - 1];
        if ((target.innerText || '').trim().length > 20) break;
      }
    }
    if (!target) {
      return JSON.stringify({ title: '', text: '' });
    }
    function nodeToMd(node) {
      if (!node) return '';
      if (node.nodeType === 3) return node.nodeValue || '';
      if (node.nodeType !== 1) return '';
      var tag = node.tagName.toLowerCase();
      if (tag === 'script' || tag === 'style' || tag === 'button' || tag === 'svg') return '';
      if (tag === 'pre') {
        var code = node.innerText || '';
        return '\n```\n' + code.trim() + '\n```\n\n';
      }
      var inner = '';
      for (var c = 0; c < node.childNodes.length; c++) {
        inner += nodeToMd(node.childNodes[c]);
      }
      if (tag === 'h1') return '\n# ' + inner.trim() + '\n\n';
      if (tag === 'h2' || tag === 'h3' || tag === 'h4') return '\n## ' + inner.trim() + '\n\n';
      if (tag === 'li') return '\n- ' + inner.trim();
      if (tag === 'blockquote') return '\n> ' + inner.trim() + '\n\n';
      if (tag === 'p' || tag === 'div') return inner.trim() ? (inner.trim() + '\n\n') : '';
      return inner;
    }
    var md = nodeToMd(target).replace(/\n{3,}/g, '\n\n').trim();
    if (md.length < 20) md = (target.innerText || '').trim();
    return JSON.stringify({ title: document.title || 'Gemini Tutor Session', text: md });
  } catch (e) {
    return JSON.stringify({ title: '', text: '' });
  }
})();
""".trimIndent()

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GeminiPortalScreen(
    skills: List<SkillEntity>,
    documents: List<StudyDocumentEntity>,
    selectedSkillId: Long?,
    onSelectSkill: (Long?) -> Unit,
    onCaptureToReader: (markdown: String, title: String?, skillId: Long?, appendToDocId: Long?) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activeSkill = remember(skills, selectedSkillId) {
        skills.firstOrNull { it.id == selectedSkillId }
    }
    val skillSessions = remember(documents, selectedSkillId) {
        documents.filter { it.skillId == selectedSkillId }
    }
    val targetUrl = activeSkill?.gemUrl?.ifBlank { "https://gemini.google.com/app" }
        ?: "https://gemini.google.com/app"

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var currentUrl by remember { mutableStateOf(targetUrl) }
    var showSkillMenu by remember { mutableStateOf(false) }
    var showHelperDialog by remember { mutableStateOf(false) }
    var appendTargetDocId by remember(selectedSkillId) { mutableStateOf<Long?>(null) }

    LaunchedEffect(targetUrl) {
        val wv = webViewRef
        if (wv != null && wv.url != targetUrl && targetUrl.startsWith("http")) {
            wv.loadUrl(targetUrl)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            CookieManager.getInstance().flush()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Top Hybrid Portal Control Strip
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 2.dp
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = { webViewRef?.takeIf { it.canGoBack() }?.goBack() },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Web back"
                        )
                    }

                    // Active Skill Switcher Pill
                    Box(modifier = Modifier.weight(1f)) {
                        Surface(
                            onClick = { showSkillMenu = true },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("gemini_skill_selector")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = activeSkill?.name ?: "Gemini Workspace",
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = showSkillMenu,
                            onDismissRequest = { showSkillMenu = false }
                        ) {
                            skills.forEach { skill ->
                                DropdownMenuItem(
                                    text = { Text(skill.name) },
                                    onClick = {
                                        showSkillMenu = false
                                        onSelectSkill(skill.id)
                                        webViewRef?.loadUrl(skill.gemUrl.ifBlank { "https://gemini.google.com/app" })
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Gemini Home (New Chat)") },
                                onClick = {
                                    showSkillMenu = false
                                    appendTargetDocId = null
                                    webViewRef?.loadUrl("https://gemini.google.com/app")
                                }
                            )
                            if (skillSessions.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (appendTargetDocId == null) "Mode: New Topic Session ✓" else "Mode: New Topic Session",
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                    },
                                    onClick = {
                                        appendTargetDocId = null
                                        showSkillMenu = false
                                    }
                                )
                                skillSessions.take(4).forEach { doc ->
                                    val isAppendTarget = appendTargetDocId == doc.id
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = "Append -> ${doc.title.take(26)}" + if (isAppendTarget) " ✓" else "",
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        onClick = {
                                            appendTargetDocId = doc.id
                                            showSkillMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    IconButton(
                        onClick = { webViewRef?.reload() },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Reload Gemini")
                    }

                    IconButton(
                        onClick = { showHelperDialog = true },
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("gemini_bridge_help_button")
                    ) {
                        Icon(Icons.Rounded.HelpOutline, contentDescription = "Sign-in & Chrome bridge help")
                    }
                }

                if (loadProgress in 1..99) {
                    LinearProgressIndicator(
                        progress = { loadProgress / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                    )
                }
            }
        }

        // Main WebView + Floating Capture Overlay
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("gemini_webview"),
                factory = { ctx ->
                    WebView(ctx).apply {
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)

                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true
                            cacheMode = WebSettings.LOAD_DEFAULT
                            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            userAgentString = CHROME_MOBILE_UA
                            setSupportMultipleWindows(false)
                            builtInZoomControls = false
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                loadProgress = newProgress
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                url?.let { currentUrl = it }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                CookieManager.getInstance().flush()
                            }
                        }

                        loadUrl(targetUrl)
                        webViewRef = this
                    }
                }
            )

            // Dual Floating Bridge Controls (1-Tap Extract Latest Response + 1-Tap Clipboard)
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = {
                        val clip = readClipboardText(context)
                        if (!clip.isNullOrBlank()) {
                            onCaptureToReader(clip, null, selectedSkillId, appendTargetDocId)
                        } else {
                            onCaptureToReader("", null, selectedSkillId, appendTargetDocId)
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shadowElevation = 6.dp,
                    modifier = Modifier.testTag("gemini_paste_capture_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentPaste,
                            contentDescription = "Read copied Gemini answer",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Paste",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                ExtendedFloatingActionButton(
                    onClick = {
                        val wv = webViewRef
                        if (wv != null) {
                            wv.evaluateJavascript(GEMINI_EXTRACT_JS) { rawJson ->
                                val parsed = decodeJsStringResult(rawJson)
                                onCaptureToReader(parsed.second, parsed.first, selectedSkillId, appendTargetDocId)
                            }
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    icon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
                    text = { Text(if (appendTargetDocId != null) "Append & Read" else "Read in Cadence") },
                    modifier = Modifier.testTag("gemini_extract_reader_fab")
                )
            }
        }
    }

    if (showHelperDialog) {
        AlertDialog(
            onDismissRequest = { showHelperDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Hybrid Gemini Bridge") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Cadence uses your existing Jio Gemini Pro web session with zero API costs. Tap \"Read in Cadence\" at any time to pull the latest response (or highlighted text) straight into the synchronized offline audio reader.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "Google Sign-In Tip: If your Google account enforces Passkeys or blocks embedded sign-in (403 disallowed_useragent), open Gemini in Chrome or the Gemini app, then copy or Share any response directly to Cadence.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showHelperDialog = false
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl.ifBlank { targetUrl }))
                        runCatching { context.startActivity(intent) }
                    }
                ) {
                    Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open in Chrome")
                }
            },
            dismissButton = {
                TextButton(onClick = { showHelperDialog = false }) { Text("Got It") }
            }
        )
    }
}

private fun decodeJsStringResult(rawResult: String?): Pair<String?, String> {
    if (rawResult.isNullOrBlank() || rawResult == "null") return null to ""
    return runCatching {
        // evaluateJavascript returns a JSON-encoded string literal; unquote via JSONObject trick
        val unescaped = JSONObject("{\"v\":$rawResult}").getString("v")
        val payload = JSONObject(unescaped)
        val title = payload.optString("title").takeIf { it.isNotBlank() }
        val text = payload.optString("text", "")
        title to text
    }.getOrDefault(null to "")
}
