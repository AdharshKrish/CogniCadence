package com.example.data.local

import kotlinx.coroutines.flow.Flow

class CadenceRepository(
    private val dao: CadenceDao,
    val preferencesStore: PreferencesStore
) {
    val skills: Flow<List<SkillEntity>> = dao.observeSkills()
    val allDocuments: Flow<List<StudyDocumentEntity>> = dao.observeAllDocuments()
    val preferences: Flow<ReaderPreferences> = preferencesStore.preferencesFlow

    fun observeDocumentsForSkill(skillId: Long): Flow<List<StudyDocumentEntity>> =
        dao.observeDocumentsForSkill(skillId)

    fun observeDocument(docId: Long): Flow<StudyDocumentEntity?> =
        dao.observeDocument(docId)

    fun observeBookmarks(docId: Long): Flow<List<BookmarkEntity>> =
        dao.observeBookmarksForDocument(docId)

    suspend fun getDocumentById(docId: Long): StudyDocumentEntity? =
        dao.getDocumentById(docId)

    suspend fun createSkill(
        name: String,
        topicTag: String,
        description: String,
        gemUrl: String,
        accentHex: Long
    ): Long {
        val cleanUrl = gemUrl.trim().ifBlank { "https://gemini.google.com/app" }
        return dao.insertSkill(
            SkillEntity(
                name = name.trim(),
                topicTag = topicTag.trim().ifBlank { "Study Track" },
                description = description.trim(),
                gemUrl = cleanUrl,
                accentHex = accentHex
            )
        )
    }

    suspend fun updateSkill(skill: SkillEntity) = dao.updateSkill(skill)

    suspend fun deleteSkill(skillId: Long) = dao.deleteSkill(skillId)

    suspend fun createDocument(
        title: String,
        rawContent: String,
        sourceType: SourceType,
        sourceOrigin: String = "",
        skillId: Long? = null
    ): Long {
        val cleaned = rawContent.trim()
        val words = cleaned.split(Regex("\\s+")).count { it.isNotBlank() }
        return dao.insertDocument(
            StudyDocumentEntity(
                skillId = skillId,
                title = title.trim().ifBlank { "Untitled Study Session" },
                sourceType = sourceType.name,
                sourceOrigin = sourceOrigin,
                rawContent = cleaned,
                wordCount = words
            )
        )
    }

    suspend fun appendToDocument(docId: Long, sectionHeader: String, appendedText: String) {
        val existing = dao.getDocumentById(docId) ?: return
        val combined = buildString {
            append(existing.rawContent.trimEnd())
            append("\n\n## ")
            append(sectionHeader)
            append("\n\n")
            append(appendedText.trim())
        }
        val words = combined.split(Regex("\\s+")).count { it.isNotBlank() }
        dao.updateDocumentContent(docId, combined, words)
    }

    suspend fun saveProgress(
        docId: Long,
        sentenceIndex: Int,
        wordOffset: Int,
        progressFraction: Float
    ) {
        dao.updateReadingProgress(
            docId = docId,
            sentenceIndex = sentenceIndex,
            wordOffset = wordOffset,
            progress = progressFraction.coerceIn(0f, 1f)
        )
    }

    suspend fun assignDocumentToSkill(docId: Long, skillId: Long?) =
        dao.assignDocumentToSkill(docId, skillId)

    suspend fun deleteDocument(docId: Long) = dao.deleteDocument(docId)

    suspend fun addBookmark(documentId: Long, sentenceIndex: Int, excerpt: String, note: String = "") {
        dao.insertBookmark(
            BookmarkEntity(
                documentId = documentId,
                sentenceIndex = sentenceIndex,
                excerpt = excerpt.take(240),
                note = note
            )
        )
    }

    suspend fun deleteBookmark(bookmarkId: Long) = dao.deleteBookmark(bookmarkId)

    suspend fun seedStarterCurriculumIfEmpty() {
        if (dao.getSkillCount() > 0) return

        val cyberSkillId = dao.insertSkill(
            SkillEntity(
                name = "Cybersecurity & AI Tutor",
                topicTag = "Gemini Gem",
                description = "Structured offensive & defensive security curriculum paired with applied AI security modules.",
                gemUrl = "https://gemini.google.com/app",
                accentHex = 0xFFF5A623
            )
        )

        val aiSkillId = dao.insertSkill(
            SkillEntity(
                name = "Deep Learning Architecture",
                topicTag = "Curriculum",
                description = "Transformers, attention math, quantization, and on-device NPU inference systems.",
                gemUrl = "https://gemini.google.com/app",
                accentHex = 0xFF38BDF8
            )
        )

        createDocument(
            title = "Module 1: Kerberos Authentication & Golden Ticket Attacks",
            sourceType = SourceType.GEMINI,
            sourceOrigin = "Gemini Skill Session",
            skillId = cyberSkillId,
            rawContent = """
                # Kerberos Authentication & Active Directory Trust
                
                Welcome to Module One. Listening while reading locks complex security protocols into long-term memory because your visual cortex and auditory pathways process the architecture simultaneously. Tap any word on this page to jump straight to that concept in real time.
                
                ## Why Kerberos Replaced NTLM
                
                In enterprise Windows networks, Kerberos solves a fundamental cryptographic problem: how do two machines prove their identity across an untrusted network without ever sending a raw password over the wire? Instead of transmitting credentials repeatedly, Kerberos relies on a trusted third party called the Key Distribution Center, or KDC, running on the Domain Controller.
                
                > Key intuition: Think of Kerberos like a theme park wristband. You show your ID once at the front gate, receive a tamper-proof ticket, and present short-lived ride passes to individual services without pulling out your passport again.
                
                ## The Three-Step Ticket Exchange
                
                - Step 1: The client encrypts a current timestamp with its own password hash and sends an Authentication Service Request to the KDC.
                - Step 2: The KDC verifies the timestamp and replies with a Ticket Granting Ticket (TGT), encrypted using the secret key of the KRBTGT service account.
                - Step 3: When you access a file server or SQL database, you present your TGT to request a Service Ticket (TGS) scoped exclusively to that target service.
                
                ## Inspecting Tickets in a Defensive Lab
                
                Security analysts audit cached tickets and Kerberoasting indicators using native administrative commands:
                
                ```powershell
                # List active Kerberos tickets in the current logon session
                klist tickets
                
                # Inspect Service Principal Names across the domain
                setspn -T corp.local -Q */*
                ```
                
                ## Defending Against Golden Ticket Persistence
                
                If an attacker compromises the Domain Controller and extracts the NTLM or AES-256 hash of the KRBTGT account, they can forge valid Ticket Granting Tickets offline for any user with Domain Admin privileges. That is why incident response playbooks mandate resetting the KRBTGT password twice, separated by at least ten hours, to invalidate both the current and previous key versions across the forest.
            """.trimIndent()
        )

        createDocument(
            title = "Transformer Self-Attention & On-Device INT8 Quantization",
            sourceType = SourceType.GEMINI,
            sourceOrigin = "Gemini Skill Session",
            skillId = aiSkillId,
            rawContent = """
                # How Attention Scales on Mobile Silicon
                
                Modern neural networks — from large language models to offline speech synthesizers like Kokoro — rely on attention layers to weigh relationships between tokens across an entire sequence.
                
                ## Queries, Keys, and Values Explained Simply
                
                Every token projects into three vectors: a Query asking what context it needs, a Key advertising what information it holds, and a Value carrying the actual semantic payload. By computing the scaled dot product between every Query and Key, the model dynamically routes meaning across long sentences, capturing natural emphasis, pauses, and technical phrasing.
                
                ```python
                import math, torch
                
                def scaled_dot_product_attention(q, k, v):
                    scores = torch.matmul(q, k.transpose(-2, -1)) / math.sqrt(q.size(-1))
                    weights = torch.softmax(scores, dim=-1)
                    return torch.matmul(weights, v)
                ```
                
                ## Why INT8 Quantization Unlocks Real-Time Mobile Audio
                
                Full-precision FP32 neural weights consume four bytes per parameter and saturate mobile memory bandwidth. Converting weights to INT8 shrinks an eighty-two million parameter voice model from over three hundred megabytes down to roughly ninety megabytes while accelerating matrix multiplication on modern Snapdragon Oryon cores and Hexagon NPUs. Try adjusting the playback speed below or tapping any sentence above to experience instant offline seeking.
            """.trimIndent()
        )
    }
}
