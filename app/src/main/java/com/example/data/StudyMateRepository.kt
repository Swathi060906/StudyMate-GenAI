package com.example.data

import android.content.Context
import com.example.R
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class StudyMateRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Please sign in with Google to access AI StudyMate.")
    }

    private fun userDoc(uid: String) = db.collection("users").document(uid)

    private fun <T> observeSubcollection(
        uid: String,
        collectionName: String,
        orderByField: String = "createdAt",
        direction: Query.Direction = Query.Direction.DESCENDING,
        clazz: Class<T>
    ): Flow<List<T>> = flow {
        val currentUid = requireUserId()
        require(currentUid == uid) { "Authenticated user mismatch." }
        val path = "users/$uid/$collectionName"
        emitAll(
            userDoc(uid).collection(collectionName)
                .orderBy(orderByField, direction)
                .snapshots()
                .map { snap ->
                    snap.toObjects(clazz, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsError ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeProfile(uid: String): Flow<UserProfile?> = flow {
        val currentUid = requireUserId()
        require(currentUid == uid) { "Authenticated user mismatch." }
        val path = "users/$uid"
        emitAll(
            userDoc(uid)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsError ?: error, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeDocuments(uid: String): Flow<List<StudyDocument>> =
        observeSubcollection(uid, "documents", "createdAt", Query.Direction.DESCENDING, StudyDocument::class.java)

    fun observeChatMessages(uid: String): Flow<List<ChatMessage>> =
        observeSubcollection(uid, "chatMessages", "createdAt", Query.Direction.ASCENDING, ChatMessage::class.java)

    fun observeNotes(uid: String): Flow<List<SavedNote>> =
        observeSubcollection(uid, "notes", "createdAt", Query.Direction.DESCENDING, SavedNote::class.java)

    fun observeQuizzes(uid: String): Flow<List<QuizResult>> =
        observeSubcollection(uid, "quizzes", "createdAt", Query.Direction.DESCENDING, QuizResult::class.java)

    fun observeFlashcards(uid: String): Flow<List<Flashcard>> =
        observeSubcollection(uid, "flashcards", "createdAt", Query.Direction.DESCENDING, Flashcard::class.java)

    fun observeWeakTopics(uid: String): Flow<List<WeakTopic>> =
        observeSubcollection(uid, "weakTopics", "updatedAt", Query.Direction.DESCENDING, WeakTopic::class.java)

    /**
     * Checks whether the authenticated Google user has an existing StudyMate profile.
     * Creates a new profile for first-time students or updates login metadata for returning users.
     * Returns true if this is a brand-new user.
     */
    suspend fun ensureUserProfile(user: FirebaseUser): Result<Boolean> {
        val uid = user.uid
        val path = "users/$uid"
        return try {
            require(uid.isNotBlank()) { "Missing authenticated user ID." }
            val ref = userDoc(uid)
            val snap = ref.get().await()
            val fullName = (user.displayName?.takeIf { it.isNotBlank() }
                ?: user.email?.substringBefore("@")
                ?: "Student").take(120)
            val email = (user.email?.takeIf { it.isNotBlank() } ?: "$uid@google.account").take(254)
            val photoUrl = user.photoUrl?.toString()?.take(1000)

            if (!snap.exists()) {
                val payload = mapOf<String, Any?>(
                    "userId" to uid,
                    "fullName" to fullName,
                    "email" to email,
                    "photoUrl" to photoUrl,
                    "darkMode" to false,
                    "onboardingComplete" to true,
                    "streakDays" to 1L,
                    "totalStudyMinutes" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                    "lastLoginAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                ref.set(payload).await()
                Result.success(true)
            } else {
                val existingStreak = (snap.data?.get("streakDays") as? Number)?.toLong() ?: 1L
                val lastLoginTs = snap.getTimestamp("lastLoginAt")?.toDate()
                val nextStreak = if (lastLoginTs != null) {
                    val calNow = java.util.Calendar.getInstance()
                    val calLast = java.util.Calendar.getInstance().apply { time = lastLoginTs }
                    val todayKey = calNow.get(java.util.Calendar.YEAR) * 1000 + calNow.get(java.util.Calendar.DAY_OF_YEAR)
                    val lastKey = calLast.get(java.util.Calendar.YEAR) * 1000 + calLast.get(java.util.Calendar.DAY_OF_YEAR)
                    when {
                        todayKey == lastKey -> existingStreak.coerceAtLeast(1L)
                        todayKey - lastKey == 1 -> (existingStreak + 1L).coerceAtMost(10_000L)
                        else -> 1L
                    }
                } else existingStreak.coerceAtLeast(1L)

                val updates = mapOf<String, Any?>(
                    "fullName" to fullName,
                    "email" to email,
                    "photoUrl" to photoUrl,
                    "streakDays" to nextStreak,
                    "updatedAt" to FieldValue.serverTimestamp(),
                    "lastLoginAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                ref.update(updates).await()
                Result.success(false)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateDarkMode(enabled: Boolean): Result<Unit> {
        var path = "users/unknown"
        return try {
            val uid = requireUserId()
            path = "users/$uid"
            userDoc(uid).update(
                mapOf(
                    "darkMode" to enabled,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateStudyGoal(studyGoal: String): Result<Unit> {
        var path = "users/unknown"
        return try {
            val uid = requireUserId()
            path = "users/$uid"
            val trimmed = studyGoal.trim().take(200)
            userDoc(uid).update(
                mapOf(
                    "studyGoal" to trimmed,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun addStudyMinutes(minutes: Long): Result<Unit> {
        var path = "users/unknown"
        return try {
            val uid = requireUserId()
            path = "users/$uid"
            val safeMinutes = minutes.coerceIn(1L, 240L)
            userDoc(uid).update(
                mapOf(
                    "totalStudyMinutes" to FieldValue.increment(safeMinutes),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun createDocument(
        title: String,
        fileName: String,
        pageCount: Long,
        fileSizeBytes: Long,
        status: DocumentStatus
    ): Result<String> {
        var path = "users/unknown/documents"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("documents").document()
            path = ref.path
            val payload = mapOf<String, Any?>(
                "userId" to uid,
                "title" to title.trim().take(200).ifBlank { "Untitled Document" },
                "fileName" to fileName.trim().take(255).ifBlank { "document.pdf" },
                "pageCount" to pageCount.coerceIn(0L, 2000L),
                "fileSizeBytes" to fileSizeBytes.coerceIn(0L, 104_857_600L),
                "keyConcepts" to emptyList<String>(),
                "status" to status.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            ref.set(payload).await()
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateDocumentProcessing(
        docId: String,
        status: DocumentStatus,
        summary: String? = null,
        extractedText: String? = null,
        keyConcepts: List<String> = emptyList()
    ): Result<Unit> {
        var path = "users/unknown/documents/$docId"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("documents").document(docId)
            path = ref.path
            val updates = mapOf<String, Any?>(
                "status" to status.name,
                "summary" to summary?.take(19_500),
                "extractedText" to extractedText?.take(390_000),
                "keyConcepts" to keyConcepts.take(20),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            ref.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteDocument(docId: String): Result<Unit> {
        var path = "users/unknown/documents/$docId"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("documents").document(docId)
            path = ref.path
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun addChatMessage(
        role: String,
        content: String,
        documentId: String? = null,
        documentTitle: String? = null
    ): Result<Unit> {
        var path = "users/unknown/chatMessages"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("chatMessages").document()
            path = ref.path
            val normalizedRole = if (role == "model") "model" else "user"
            val payload = mapOf<String, Any?>(
                "userId" to uid,
                "documentId" to documentId?.take(128),
                "documentTitle" to documentTitle?.take(200),
                "role" to normalizedRole,
                "content" to content.trim().take(19_500).ifBlank { "..." },
                "createdAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            ref.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun clearChatHistory(messageIds: List<String>): Result<Unit> {
        var path = "users/unknown/chatMessages"
        return try {
            val uid = requireUserId()
            path = "users/$uid/chatMessages"
            val col = userDoc(uid).collection("chatMessages")
            messageIds.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { id -> batch.delete(col.document(id)) }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun saveNote(
        title: String,
        content: String,
        category: NoteCategory,
        sourceDocTitle: String? = null
    ): Result<Unit> {
        var path = "users/unknown/notes"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("notes").document()
            path = ref.path
            val payload = mapOf<String, Any?>(
                "userId" to uid,
                "title" to title.trim().take(200).ifBlank { "Study Note" },
                "content" to content.trim().take(19_500).ifBlank { "Empty note" },
                "category" to category.name,
                "sourceDocTitle" to sourceDocTitle?.take(200),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            ref.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteNote(noteId: String): Result<Unit> {
        var path = "users/unknown/notes/$noteId"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("notes").document(noteId)
            path = ref.path
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun recordQuizResult(
        topic: String,
        documentId: String?,
        score: Int,
        totalQuestions: Int,
        weakSubtopics: List<String>
    ): Result<Unit> {
        var path = "users/unknown/quizzes"
        return try {
            val uid = requireUserId()
            val safeTotal = totalQuestions.coerceIn(1, 1000)
            val safeScore = score.coerceIn(0, safeTotal)
            val percentage = ((safeScore.toDouble() / safeTotal.toDouble()) * 100.0).toInt().coerceIn(0, 100)
            val ref = userDoc(uid).collection("quizzes").document()
            path = ref.path
            val payload = mapOf<String, Any?>(
                "userId" to uid,
                "topic" to topic.trim().take(200).ifBlank { "General Quiz" },
                "documentId" to documentId?.take(128),
                "score" to safeScore.toLong(),
                "totalQuestions" to safeTotal.toLong(),
                "percentage" to percentage.toLong(),
                "weakSubtopics" to weakSubtopics.distinct().take(20),
                "createdAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            ref.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun addFlashcards(deckTitle: String, cards: List<GeneratedFlashcard>): Result<Unit> {
        var path = "users/unknown/flashcards"
        return try {
            val uid = requireUserId()
            val safeDeck = deckTitle.trim().take(200).ifBlank { "General Deck" }
            val col = userDoc(uid).collection("flashcards")
            path = col.path
            val batch = db.batch()
            cards.take(30).forEach { card ->
                val docRef = col.document()
                val payload = mapOf(
                    "userId" to uid,
                    "deckTitle" to safeDeck,
                    "front" to card.front.trim().take(1950).ifBlank { "Prompt" },
                    "back" to card.back.trim().take(3950).ifBlank { "Answer" },
                    "mastered" to false,
                    "reviewCount" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                batch.set(docRef, payload)
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateFlashcardReview(cardId: String, mastered: Boolean, currentReviewCount: Long): Result<Unit> {
        var path = "users/unknown/flashcards/$cardId"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("flashcards").document(cardId)
            path = ref.path
            ref.update(
                mapOf(
                    "mastered" to mastered,
                    "reviewCount" to (currentReviewCount + 1L).coerceAtMost(100_000L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteFlashcard(cardId: String): Result<Unit> {
        var path = "users/unknown/flashcards/$cardId"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("flashcards").document(cardId)
            path = ref.path
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun recordWeakTopic(topic: String, subject: String?, accuracyPercent: Int): Result<Unit> {
        var path = "users/unknown/weakTopics"
        return try {
            val uid = requireUserId()
            val slug = topic.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(80).ifBlank { "topic" }
            val ref = userDoc(uid).collection("weakTopics").document("wt_$slug")
            path = ref.path
            val snap = ref.get().await()
            if (!snap.exists()) {
                val payload = mapOf<String, Any?>(
                    "userId" to uid,
                    "topic" to topic.trim().take(200),
                    "subject" to subject?.trim()?.take(120),
                    "accuracyPercent" to accuracyPercent.coerceIn(0, 100).toLong(),
                    "missCount" to 1L,
                    "recommendation" to "Revisit core definitions and try a quick 5-question quiz on $topic.",
                    "resolved" to false,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                ref.set(payload).await()
            } else {
                val existingMisses = (snap.data?.get("missCount") as? Number)?.toLong() ?: 0L
                ref.update(
                    mapOf(
                        "accuracyPercent" to accuracyPercent.coerceIn(0, 100).toLong(),
                        "missCount" to (existingMisses + 1L).coerceAtMost(10_000L),
                        "resolved" to false,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun setWeakTopicResolved(topicId: String, resolved: Boolean): Result<Unit> {
        var path = "users/unknown/weakTopics/$topicId"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("weakTopics").document(topicId)
            path = ref.path
            ref.update(
                mapOf(
                    "resolved" to resolved,
                    "accuracyPercent" to if (resolved) 90L else 50L,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }
}
