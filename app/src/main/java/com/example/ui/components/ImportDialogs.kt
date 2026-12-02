package com.example.ui.components

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.audio.VoicePackState
import com.example.data.local.KokoroModelTier
import com.example.data.local.SkillEntity
import com.example.ui.viewmodel.IngestionUiState
import java.util.Locale

@Composable
fun VoicePackOnboardingDialog(
    voicePackState: VoicePackState,
    onDownloadTier: (KokoroModelTier) -> Unit,
    onCancelDownload: () -> Unit,
    onDismissSkip: () -> Unit
) {
    var selectedTier by remember { mutableStateOf(KokoroModelTier.STUDIO_FP32) }

    AlertDialog(
        onDismissRequest = { if (!voicePackState.isDownloading) onDismissSkip() },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Memory,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Offline Studio Voice Pack",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "Kokoro-82M v1.0 · On-Device ONNX",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Download Kokoro-82M neural speech weights once for human-like offline narration with zero network latency on your Galaxy S26.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                KokoroModelTier.entries.forEach { tier ->
                    val isSelected = selectedTier == tier
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(enabled = !voicePackState.isDownloading) { selectedTier = tier }
                            .testTag("onboarding_tier_${tier.name.lowercase()}"),
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = tier.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer
                                    ) {
                                        Text(
                                            text = tier.badge,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "~${tier.approxSizeMb} MB + Heart & Adam studio voices",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                if (voicePackState.isDownloading) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = voicePackState.activeDownloadLabel.ifBlank { "Preparing download..." },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        LinearProgressIndicator(
                            progress = { voicePackState.progressFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                        Text(
                            text = String.format(
                                Locale.US,
                                "%.1f / %.0f MB · %.1f MB/s",
                                voicePackState.downloadedMb,
                                voicePackState.totalMb,
                                voicePackState.speedMbps
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                voicePackState.errorMessage?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            if (voicePackState.isDownloading) {
                OutlinedButton(
                    onClick = onCancelDownload,
                    modifier = Modifier.testTag("onboarding_cancel_download")
                ) {
                    Text("Cancel")
                }
            } else {
                Button(
                    onClick = { onDownloadTier(selectedTier) },
                    modifier = Modifier.testTag("onboarding_download_button")
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Download Now")
                }
            }
        },
        dismissButton = {
            if (!voicePackState.isDownloading) {
                TextButton(
                    onClick = onDismissSkip,
                    modifier = Modifier.testTag("onboarding_skip_button")
                ) {
                    Text("Use Device Voice")
                }
            }
        }
    )
}

@Composable
fun ImportUrlDialog(
    skills: List<SkillEntity>,
    initialSkillId: Long?,
    ingestionState: IngestionUiState,
    onDismiss: () -> Unit,
    onImport: (url: String, skillId: Long?) -> Unit
) {
    var urlText by remember { mutableStateOf("") }
    var selectedSkillId by remember { mutableStateOf(initialSkillId) }
    val context = LocalContext.current

    AlertDialog(
        onDismissRequest = { if (ingestionState !is IngestionUiState.Loading) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Language, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.width(10.dp))
                Text("Import Web Article", style = MaterialTheme.typography.titleLarge)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Paste any documentation page, blog post, or research article URL. Cadence strips ads and navigation chrome on-device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = urlText,
                    onValueChange = { urlText = it },
                    label = { Text("Article URL") },
                    placeholder = { Text("https://owasp.org/...") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("url_input_field"),
                    trailingIcon = {
                        TextButton(onClick = {
                            val clip = readClipboardText(context)
                            if (!clip.isNullOrBlank()) urlText = clip.trim()
                        }) {
                            Text("Paste")
                        }
                    }
                )

                if (skills.isNotEmpty()) {
                    SkillPickerChipRow(
                        skills = skills,
                        selectedSkillId = selectedSkillId,
                        onSelect = { selectedSkillId = it }
                    )
                }

                when (ingestionState) {
                    is IngestionUiState.Loading -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(ingestionState.label, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    is IngestionUiState.Error -> {
                        Text(
                            text = ingestionState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    IngestionUiState.Idle -> Unit
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onImport(urlText, selectedSkillId) },
                enabled = urlText.isNotBlank() && ingestionState !is IngestionUiState.Loading,
                modifier = Modifier.testTag("confirm_url_import_button")
            ) {
                Text("Load & Read")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = ingestionState !is IngestionUiState.Loading
            ) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun PasteTextDialog(
    skills: List<SkillEntity>,
    initialSkillId: Long?,
    onDismiss: () -> Unit,
    onCreate: (title: String, body: String, skillId: Long?) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var selectedSkillId by remember { mutableStateOf(initialSkillId) }
    val context = LocalContext.current

    val wordCount = remember(body) {
        body.trim().split(Regex("\\s+")).count { it.isNotBlank() }
    }
    val estMinutes = (wordCount / 170f).coerceAtLeast(if (wordCount > 0) 0.5f else 0f)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Paste Study Text", style = MaterialTheme.typography.titleLarge)
                TextButton(
                    onClick = {
                        val clip = readClipboardText(context)
                        if (!clip.isNullOrBlank()) body = clip
                    },
                    modifier = Modifier.testTag("paste_clipboard_button")
                ) {
                    Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Clipboard")
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Session Title (optional)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("paste_title_field")
                )

                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("Paragraphs, Markdown, or Gemini Answer") },
                    placeholder = { Text("Paste long study notes, chapters, or explanations here...") },
                    minLines = 6,
                    maxLines = 10,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 140.dp, max = 240.dp)
                        .testTag("paste_body_field")
                )

                if (wordCount > 0) {
                    Text(
                        text = String.format(Locale.US, "%d words · ~%.1f min listen", wordCount, estMinutes),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }

                if (skills.isNotEmpty()) {
                    SkillPickerChipRow(
                        skills = skills,
                        selectedSkillId = selectedSkillId,
                        onSelect = { selectedSkillId = it }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(title, body, selectedSkillId) },
                enabled = body.isNotBlank(),
                modifier = Modifier.testTag("confirm_paste_button")
            ) {
                Text("Open in Reader")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun CreateSkillDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, topicTag: String, description: String, gemUrl: String, accentHex: Long) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var topicTag by remember { mutableStateOf("Gemini Gem") }
    var description by remember { mutableStateOf("") }
    var gemUrl by remember { mutableStateOf("https://gemini.google.com/app") }
    var selectedAccent by remember { mutableLongStateOf(0xFFF5A623L) }

    val accentChoices = listOf(
        0xFFF5A623L,
        0xFF38BDF8L,
        0xFF34D399L,
        0xFFA78BFAL,
        0xFFFB7185L
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text("New Learning Skill", style = MaterialTheme.typography.titleLarge)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Skill / Gem Name") },
                    placeholder = { Text("e.g., Cloud Security Red Team") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("skill_name_input")
                )
                OutlinedTextField(
                    value = topicTag,
                    onValueChange = { topicTag = it },
                    label = { Text("Category Tag") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = gemUrl,
                    onValueChange = { gemUrl = it },
                    label = { Text("Gemini Gem URL (optional)") },
                    placeholder = { Text("https://gemini.google.com/gem/...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Curriculum Focus") },
                    placeholder = { Text("Modules, goals, or tutor persona notes") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Accent", style = MaterialTheme.typography.labelMedium)
                    accentChoices.forEach { hex ->
                        val isChosen = selectedAccent == hex
                        Box(
                            modifier = Modifier
                                .size(if (isChosen) 30.dp else 24.dp)
                                .clip(CircleShape)
                                .background(Color(hex))
                                .clickable { selectedAccent = hex },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isChosen) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.65f))
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name, topicTag, description, gemUrl, selectedAccent) },
                enabled = name.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(selectedAccent), contentColor = Color.Black),
                modifier = Modifier.testTag("confirm_create_skill_button")
            ) {
                Text("Create Skill")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun SkillPickerChipRow(
    skills: List<SkillEntity>,
    selectedSkillId: Long?,
    onSelect: (Long?) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "Assign to Skill",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedSkillId == null,
                onClick = { onSelect(null) },
                label = { Text("General") }
            )
            skills.forEach { skill ->
                FilterChip(
                    selected = selectedSkillId == skill.id,
                    onClick = { onSelect(skill.id) },
                    label = { Text(skill.name) }
                )
            }
        }
    }
}

fun readClipboardText(context: Context): String? {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    val clip = cm.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()
}
