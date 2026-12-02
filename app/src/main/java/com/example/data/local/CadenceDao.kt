package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CadenceDao {

    // Skills
    @Query("SELECT * FROM skills ORDER BY createdAt DESC")
    fun observeSkills(): Flow<List<SkillEntity>>

    @Query("SELECT COUNT(*) FROM skills")
    suspend fun getSkillCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSkill(skill: SkillEntity): Long

    @Update
    suspend fun updateSkill(skill: SkillEntity)

    @Query("DELETE FROM skills WHERE id = :skillId")
    suspend fun deleteSkill(skillId: Long)

    // Study Documents & Chat Sessions
    @Query("SELECT * FROM study_documents ORDER BY updatedAt DESC")
    fun observeAllDocuments(): Flow<List<StudyDocumentEntity>>

    @Query("SELECT * FROM study_documents WHERE skillId = :skillId ORDER BY updatedAt DESC")
    fun observeDocumentsForSkill(skillId: Long): Flow<List<StudyDocumentEntity>>

    @Query("SELECT * FROM study_documents WHERE id = :docId")
    fun observeDocument(docId: Long): Flow<StudyDocumentEntity?>

    @Query("SELECT * FROM study_documents WHERE id = :docId")
    suspend fun getDocumentById(docId: Long): StudyDocumentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(document: StudyDocumentEntity): Long

    @Query(
        "UPDATE study_documents SET lastSentenceIndex = :sentenceIndex, " +
            "lastWordOffset = :wordOffset, progressFraction = :progress, " +
            "updatedAt = :updatedAt WHERE id = :docId"
    )
    suspend fun updateReadingProgress(
        docId: Long,
        sentenceIndex: Int,
        wordOffset: Int,
        progress: Float,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE study_documents SET rawContent = :content, wordCount = :wordCount, updatedAt = :updatedAt WHERE id = :docId")
    suspend fun updateDocumentContent(
        docId: Long,
        content: String,
        wordCount: Int,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE study_documents SET skillId = :skillId WHERE id = :docId")
    suspend fun assignDocumentToSkill(docId: Long, skillId: Long?)

    @Query("DELETE FROM study_documents WHERE id = :docId")
    suspend fun deleteDocument(docId: Long)

    // Bookmarks
    @Query("SELECT * FROM bookmarks WHERE documentId = :docId ORDER BY sentenceIndex ASC")
    fun observeBookmarksForDocument(docId: Long): Flow<List<BookmarkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBookmark(bookmark: BookmarkEntity): Long

    @Query("DELETE FROM bookmarks WHERE id = :bookmarkId")
    suspend fun deleteBookmark(bookmarkId: Long)
}
