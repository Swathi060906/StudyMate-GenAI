package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class StudyTab(val label: String) {
    DASHBOARD("Home"),
    DOCUMENTS("Docs"),
    CHAT("AI Chat"),
    TOOLS("Study"),
}

enum class StudyToolsSegment(val label: String) {
    QUIZ("Quiz"),
    FLASHCARDS("Flashcards"),
    NOTES("Notes & Topics"),
}

enum class DocumentStatus {
    PROCESSING,
    READY,
    ERROR;

    companion object {
        fun safeValueOf(raw: String?): DocumentStatus =
            entries.firstOrNull { it.name == raw } ?: READY
    }
}

enum class NoteCategory {
    SUMMARY,
    NOTE;

    companion object {
        fun safeValueOf(raw: String?): NoteCategory =
            entries.firstOrNull { it.name == raw } ?: NOTE
    }
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val fullName: String = "",
    val email: String = "",
    val photoUrl: String? = null,
    val studyGoal: String? = null,
    val darkMode: Boolean = false,
    val onboardingComplete: Boolean = true,
    val streakDays: Long = 1L,
    val totalStudyMinutes: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
    @ServerTimestamp val lastLoginAt: Timestamp? = null
) {
    val firstName: String
        get() = fullName.trim().substringBefore(" ").ifBlank { "Student" }
}

@Keep
@IgnoreExtraProperties
data class StudyDocument(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val fileName: String = "",
    val pageCount: Long = 1L,
    val fileSizeBytes: Long = 0L,
    val extractedText: String? = null,
    val summary: String? = null,
    val keyConcepts: List<String> = emptyList(),
    val status: String = DocumentStatus.READY.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val documentId: String? = null,
    val documentTitle: String? = null,
    val role: String = "user",
    val content: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SavedNote(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val content: String = "",
    val category: String = NoteCategory.NOTE.name,
    val sourceDocTitle: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class QuizResult(
    @DocumentId val id: String = "",
    val userId: String = "",
    val topic: String = "",
    val documentId: String? = null,
    val score: Long = 0L,
    val totalQuestions: Long = 1L,
    val percentage: Long = 0L,
    val weakSubtopics: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Flashcard(
    @DocumentId val id: String = "",
    val userId: String = "",
    val deckTitle: String = "",
    val front: String = "",
    val back: String = "",
    val mastered: Boolean = false,
    val reviewCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class WeakTopic(
    @DocumentId val id: String = "",
    val userId: String = "",
    val topic: String = "",
    val subject: String? = null,
    val accuracyPercent: Long = 0L,
    val missCount: Long = 1L,
    val recommendation: String? = null,
    val resolved: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class GeneratedDocumentSummary(
    val summary: String,
    val keyConcepts: List<String>,
    val extractedExcerpt: String
)

data class QuizQuestion(
    val question: String,
    val options: List<String>,
    val correctIndex: Int,
    val explanation: String,
    val subtopic: String
)

data class GeneratedFlashcard(
    val front: String,
    val back: String
)
