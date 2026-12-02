package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class SourceType(val label: String) {
    GEMINI("Gemini Skill"),
    URL("Web Article"),
    TEXT("Pasted Text"),
    PDF("PDF Document"),
    DOCX("Word Doc")
}

@Entity(tableName = "skills")
data class SkillEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val topicTag: String,
    val description: String,
    val gemUrl: String = "https://gemini.google.com/app",
    val accentHex: Long = 0xFFF5A623,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "study_documents",
    foreignKeys = [
        ForeignKey(
            entity = SkillEntity::class,
            parentColumns = ["id"],
            childColumns = ["skillId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("skillId")]
)
data class StudyDocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val skillId: Long? = null,
    val title: String,
    val sourceType: String = SourceType.TEXT.name,
    val sourceOrigin: String = "",
    val rawContent: String,
    val wordCount: Int,
    val lastSentenceIndex: Int = 0,
    val lastWordOffset: Int = 0,
    val progressFraction: Float = 0f,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val parsedSourceType: SourceType
        get() = runCatching { SourceType.valueOf(sourceType) }.getOrDefault(SourceType.TEXT)
}

@Entity(
    tableName = "bookmarks",
    foreignKeys = [
        ForeignKey(
            entity = StudyDocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("documentId")]
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val documentId: Long,
    val sentenceIndex: Int,
    val excerpt: String,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis()
)
