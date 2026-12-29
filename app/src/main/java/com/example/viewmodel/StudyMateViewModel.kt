package com.example.viewmodel

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ChatMessage
import com.example.data.DocumentStatus
import com.example.data.Flashcard
import com.example.data.GeneratedFlashcard
import com.example.data.NoteCategory
import com.example.data.QuizQuestion
import com.example.data.QuizResult
import com.example.data.SavedNote
import com.example.data.StudyDocument
import com.example.data.StudyMateAiService
import com.example.data.StudyMateRepository
import com.example.data.UiState
import com.example.data.UserProfile
import com.example.data.WeakTopic
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ActiveQuizState(
    val topic: String,
    val documentId: String?,
    val questions: List<QuizQuestion>,
    val currentIndex: Int = 0,
    val selectedOptionIndex: Int? = null,
    val answers: List<Int> = emptyList(),
    val finished: Boolean = false
)

class StudyMateViewModel(
    val uid: String,
    private val firebaseUser: FirebaseUser,
    private val repository: StudyMateRepository,
    private val aiService: StudyMateAiService = StudyMateAiService()
) : ViewModel() {

    private fun <T> Flow<T>.toUiStateFlow(): StateFlow<UiState<T>> =
        this.map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val fsError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                val rootError = fsError ?: error
                emit(UiState.Error(rootError.message ?: "Unable to sync study data."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = UiState.Loading
            )

    val profileState: StateFlow<UiState<UserProfile?>> = repository.observeProfile(uid).toUiStateFlow()
    val documentsState: StateFlow<UiState<List<StudyDocument>>> = repository.observeDocuments(uid).toUiStateFlow()
    val chatState: StateFlow<UiState<List<ChatMessage>>> = repository.observeChatMessages(uid).toUiStateFlow()
    val notesState: StateFlow<UiState<List<SavedNote>>> = repository.observeNotes(uid).toUiStateFlow()
    val quizzesState: StateFlow<UiState<List<QuizResult>>> = repository.observeQuizzes(uid).toUiStateFlow()
    val flashcardsState: StateFlow<UiState<List<Flashcard>>> = repository.observeFlashcards(uid).toUiStateFlow()
    val weakTopicsState: StateFlow<UiState<List<WeakTopic>>> = repository.observeWeakTopics(uid).toUiStateFlow()

    private val _welcomeBanner = MutableStateFlow<String?>(null)
    val welcomeBanner: StateFlow<String?> = _welcomeBanner.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _isProcessingDocument = MutableStateFlow(false)
    val isProcessingDocument: StateFlow<Boolean> = _isProcessingDocument.asStateFlow()

    private val _chatStreamingText = MutableStateFlow<String?>(null)
    val chatStreamingText: StateFlow<String?> = _chatStreamingText.asStateFlow()

    private val _isChatSending = MutableStateFlow(false)
    val isChatSending: StateFlow<Boolean> = _isChatSending.asStateFlow()

    private val _selectedChatDocId = MutableStateFlow<String?>(null)
    val selectedChatDocId: StateFlow<String?> = _selectedChatDocId.asStateFlow()

    private val _activeQuiz = MutableStateFlow<ActiveQuizState?>(null)
    val activeQuiz: StateFlow<ActiveQuizState?> = _activeQuiz.asStateFlow()

    private val _isGeneratingQuiz = MutableStateFlow(false)
    val isGeneratingQuiz: StateFlow<Boolean> = _isGeneratingQuiz.asStateFlow()

    private val _isGeneratingFlashcards = MutableStateFlow(false)
    val isGeneratingFlashcards: StateFlow<Boolean> = _isGeneratingFlashcards.asStateFlow()

    private var profileInitJob: kotlinx.coroutines.Job? = null

    init {
        initializeUserProfile()
    }

    private fun initializeUserProfile() {
        profileInitJob = viewModelScope.launch {
            repository.ensureUserProfile(firebaseUser)
                .onSuccess { isNewUser ->
                    if (isNewUser) {
                        val firstName = firebaseUser.displayName
                            ?.trim()
                            ?.substringBefore(" ")
                            ?.ifBlank { "Student" }
                            ?: "Student"
                        _welcomeBanner.value = "Welcome to AI StudyMate, $firstName!"
                    }
                }
                .onFailure { error ->
                    _snackbarMessage.value = error.localizedMessage ?: "Unable to sync your profile."
                }
        }
    }

    fun dismissWelcomeBanner() {
        _welcomeBanner.value = null
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun selectChatDocument(docId: String?) {
        _selectedChatDocId.value = docId
    }

    fun updateStudyGoal(goal: String) {
        viewModelScope.launch {
            profileInitJob?.join()
            repository.updateStudyGoal(goal)
                .onSuccess { _snackbarMessage.value = "Study goal updated." }
                .onFailure { _snackbarMessage.value = it.localizedMessage ?: "Could not update study goal." }
        }
    }

    fun updateDarkMode(enabled: Boolean) {
        viewModelScope.launch {
            profileInitJob?.join()
            repository.updateDarkMode(enabled)
                .onFailure { _snackbarMessage.value = it.localizedMessage ?: "Could not save theme setting." }
        }
    }

    fun processUploadedFile(contentResolver: ContentResolver, uri: Uri) {
        if (_isProcessingDocument.value) return
        viewModelScope.launch {
            _isProcessingDocument.value = true
            try {
                val (fileName, fileSize, mimeType, bytes) = withContext(Dispatchers.IO) {
                    var name = "study_document.pdf"
                    var size = 0L
                    contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (cursor.moveToFirst()) {
                            if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                            if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
                        }
                    }
                    val type = contentResolver.getType(uri) ?: "application/pdf"
                    val data = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                    FilePayload(name, if (size > 0L) size else data.size.toLong(), type, data)
                }

                if (bytes.isEmpty()) {
                    _snackbarMessage.value = "Could not read the selected file."
                    return@launch
                }
                if (bytes.size > 18 * 1024 * 1024) {
                    _snackbarMessage.value = "Please select a file smaller than 18 MB."
                    return@launch
                }

                val isPdf = mimeType.contains("pdf", ignoreCase = true) || fileName.endsWith(".pdf", true)
                val cleanTitle = fileName.substringBeforeLast(".").replace('_', ' ').replace('-', ' ')
                    .trim().ifBlank { "Study Document" }
                val estimatedPages = if (isPdf) (bytes.size / 65_000L).coerceIn(1L, 500L) else 1L

                val createResult = repository.createDocument(
                    title = cleanTitle,
                    fileName = fileName,
                    pageCount = estimatedPages,
                    fileSizeBytes = fileSize,
                    status = DocumentStatus.PROCESSING
                )
                val docId = createResult.getOrNull() ?: run {
                    _snackbarMessage.value = createResult.exceptionOrNull()?.localizedMessage ?: "Failed to create document record."
                    return@launch
                }

                val aiResult = aiService.processDocumentContent(
                    title = cleanTitle,
                    rawText = if (isPdf) null else String(bytes, Charsets.UTF_8),
                    pdfBytes = if (isPdf) bytes else null
                )
                aiResult.onSuccess { generated ->
                    repository.updateDocumentProcessing(
                        docId = docId,
                        status = DocumentStatus.READY,
                        summary = generated.summary,
                        extractedText = generated.extractedExcerpt,
                        keyConcepts = generated.keyConcepts
                    )
                    repository.addStudyMinutes(5L)
                    _snackbarMessage.value = "Analyzed \"$cleanTitle\" and extracted key concepts!"
                }.onFailure { err ->
                    repository.updateDocumentProcessing(
                        docId = docId,
                        status = DocumentStatus.ERROR,
                        summary = err.localizedMessage ?: "AI processing failed."
                    )
                    _snackbarMessage.value = err.localizedMessage ?: "AI processing failed for this document."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _snackbarMessage.value = e.localizedMessage ?: "Unable to process file."
            } finally {
                _isProcessingDocument.value = false
            }
        }
    }

    fun processPastedNotes(title: String, contentText: String) {
        if (_isProcessingDocument.value || contentText.isBlank()) return
        viewModelScope.launch {
            _isProcessingDocument.value = true
            try {
                val safeTitle = title.trim().ifBlank { "Study Notes" }
                val bytesLen = contentText.toByteArray(Charsets.UTF_8).size.toLong()
                val createResult = repository.createDocument(
                    title = safeTitle,
                    fileName = "${safeTitle.lowercase().replace(Regex("[^a-z0-9]+"), "_")}.txt",
                    pageCount = (contentText.length / 2000L + 1L).coerceIn(1L, 100L),
                    fileSizeBytes = bytesLen,
                    status = DocumentStatus.PROCESSING
                )
                val docId = createResult.getOrNull() ?: run {
                    _snackbarMessage.value = "Failed to save study material."
                    return@launch
                }

                aiService.processDocumentContent(
                    title = safeTitle,
                    rawText = contentText,
                    pdfBytes = null
                ).onSuccess { generated ->
                    repository.updateDocumentProcessing(
                        docId = docId,
                        status = DocumentStatus.READY,
                        summary = generated.summary,
                        extractedText = contentText.take(30_000),
                        keyConcepts = generated.keyConcepts
                    )
                    repository.addStudyMinutes(4L)
                    _snackbarMessage.value = "Summary and key concepts generated!"
                }.onFailure { err ->
                    repository.updateDocumentProcessing(
                        docId = docId,
                        status = DocumentStatus.READY,
                        summary = null,
                        extractedText = contentText.take(30_000)
                    )
                    _snackbarMessage.value = err.localizedMessage ?: "Notes saved, but AI summary failed."
                }
            } finally {
                _isProcessingDocument.value = false
            }
        }
    }

    fun deleteDocument(docId: String) {
        viewModelScope.launch {
            repository.deleteDocument(docId)
                .onSuccess { _snackbarMessage.value = "Document removed." }
                .onFailure { _snackbarMessage.value = it.localizedMessage ?: "Could not delete document." }
        }
    }

    fun saveSummaryAsNote(title: String, content: String, sourceDocTitle: String?, category: NoteCategory = NoteCategory.SUMMARY) {
        viewModelScope.launch {
            repository.saveNote(title, content, category, sourceDocTitle)
                .onSuccess {
                    _snackbarMessage.value = if (category == NoteCategory.SUMMARY) "Summary saved to Notes." else "Note saved."
                }
                .onFailure { _snackbarMessage.value = it.localizedMessage ?: "Could not save note." }
        }
    }

    fun deleteNote(noteId: String) {
        viewModelScope.launch {
            repository.deleteNote(noteId)
                .onSuccess { _snackbarMessage.value = "Note deleted." }
                .onFailure { _snackbarMessage.value = it.localizedMessage ?: "Could not delete note." }
        }
    }

    fun sendChatMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isBlank() || _isChatSending.value) return
        viewModelScope.launch {
            _isChatSending.value = true
            _chatStreamingText.value = ""
            try {
                val docs = (documentsState.value as? UiState.Success)?.data.orEmpty()
                val contextDoc = docs.firstOrNull { it.id == _selectedChatDocId.value }
                val history = (chatState.value as? UiState.Success)?.data.orEmpty()

                repository.addChatMessage(
                    role = "user",
                    content = trimmed,
                    documentId = contextDoc?.id,
                    documentTitle = contextDoc?.title
                ).onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Could not save your message."
                }

                val replyResult = aiService.streamChatReply(
                    historyMessages = history,
                    userMessage = trimmed,
                    documentContext = contextDoc,
                    onChunk = { partial -> _chatStreamingText.value = partial }
                )

                replyResult.onSuccess { reply ->
                    repository.addChatMessage(
                        role = "model",
                        content = reply,
                        documentId = contextDoc?.id,
                        documentTitle = contextDoc?.title
                    ).onFailure { err ->
                        _snackbarMessage.value = err.localizedMessage ?: "Could not save AI reply."
                    }
                    repository.addStudyMinutes(2L)
                }.onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "AI tutor could not respond."
                }
            } finally {
                _chatStreamingText.value = null
                _isChatSending.value = false
            }
        }
    }

    fun clearChatHistory() {
        viewModelScope.launch {
            val msgs = (chatState.value as? UiState.Success)?.data.orEmpty()
            if (msgs.isEmpty()) return@launch
            repository.clearChatHistory(msgs.map { it.id })
                .onSuccess { _snackbarMessage.value = "Chat history cleared." }
                .onFailure { _snackbarMessage.value = it.localizedMessage ?: "Could not clear chat history." }
        }
    }

    fun startAiQuiz(topic: String, document: StudyDocument? = null) {
        if (_isGeneratingQuiz.value || topic.isBlank()) return
        viewModelScope.launch {
            _isGeneratingQuiz.value = true
            try {
                val sourceContext = document?.let {
                    listOfNotNull(it.summary, it.extractedText).joinToString("\n\n")
                }
                val result = aiService.generateQuiz(topic.trim(), sourceContext, 5)
                result.onSuccess { questions ->
                    _activeQuiz.value = ActiveQuizState(
                        topic = topic.trim(),
                        documentId = document?.id,
                        questions = questions
                    )
                }.onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Failed to generate quiz."
                }
            } finally {
                _isGeneratingQuiz.value = false
            }
        }
    }

    fun selectQuizOption(optionIndex: Int) {
        val state = _activeQuiz.value ?: return
        if (state.selectedOptionIndex != null || state.finished) return
        _activeQuiz.value = state.copy(selectedOptionIndex = optionIndex)
    }

    fun advanceQuiz() {
        val state = _activeQuiz.value ?: return
        val selected = state.selectedOptionIndex ?: return
        val updatedAnswers = state.answers + selected
        if (state.currentIndex + 1 < state.questions.size) {
            _activeQuiz.value = state.copy(
                currentIndex = state.currentIndex + 1,
                selectedOptionIndex = null,
                answers = updatedAnswers
            )
        } else {
            val correctCount = state.questions.indices.count { i ->
                updatedAnswers.getOrNull(i) == state.questions[i].correctIndex
            }
            val subtopicStats = mutableMapOf<String, Pair<Int, Int>>()
            state.questions.forEachIndexed { idx, q ->
                val isRight = updatedAnswers.getOrNull(idx) == q.correctIndex
                val prev = subtopicStats[q.subtopic] ?: (0 to 0)
                subtopicStats[q.subtopic] = (prev.first + if (isRight) 1 else 0) to (prev.second + 1)
            }
            val weakSubtopics = subtopicStats.filter { (_, pair) -> pair.first < pair.second }.keys.toList()

            _activeQuiz.value = state.copy(
                answers = updatedAnswers,
                selectedOptionIndex = null,
                finished = true
            )

            viewModelScope.launch {
                repository.recordQuizResult(
                    topic = state.topic,
                    documentId = state.documentId,
                    score = correctCount,
                    totalQuestions = state.questions.size,
                    weakSubtopics = weakSubtopics
                ).onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Could not save quiz score."
                }
                weakSubtopics.forEach { sub ->
                    val stats = subtopicStats[sub] ?: (0 to 1)
                    val subAccuracy = ((stats.first.toDouble() / stats.second.toDouble()) * 100.0).toInt()
                    repository.recordWeakTopic(sub, state.topic, subAccuracy)
                }
                repository.addStudyMinutes(5L)
            }
        }
    }

    fun closeQuiz() {
        _activeQuiz.value = null
    }

    fun generateFlashcardsForTopic(topic: String, document: StudyDocument? = null) {
        if (_isGeneratingFlashcards.value || topic.isBlank()) return
        viewModelScope.launch {
            _isGeneratingFlashcards.value = true
            try {
                val context = document?.let {
                    listOfNotNull(it.summary, it.extractedText).joinToString("\n\n")
                }
                aiService.generateFlashcards(topic.trim(), context, 6)
                    .onSuccess { cards ->
                        repository.addFlashcards(topic.trim(), cards)
                            .onSuccess {
                                repository.addStudyMinutes(3L)
                                _snackbarMessage.value = "Created ${cards.size} flashcards for \"${topic.trim()}\"!"
                            }
                            .onFailure { _snackbarMessage.value = it.localizedMessage ?: "Failed to save flashcards." }
                    }
                    .onFailure { err ->
                        _snackbarMessage.value = err.localizedMessage ?: "Could not generate flashcards."
                    }
            } finally {
                _isGeneratingFlashcards.value = false
            }
        }
    }

    fun addCustomFlashcard(deckTitle: String, front: String, back: String) {
        if (front.isBlank() || back.isBlank()) return
        viewModelScope.launch {
            repository.addFlashcards(
                deckTitle.trim().ifBlank { "My Cards" },
                listOf(GeneratedFlashcard(front.trim(), back.trim()))
            ).onSuccess {
                _snackbarMessage.value = "Flashcard added."
            }.onFailure {
                _snackbarMessage.value = it.localizedMessage ?: "Could not add flashcard."
            }
        }
    }

    fun reviewFlashcard(card: Flashcard, mastered: Boolean) {
        viewModelScope.launch {
            repository.updateFlashcardReview(card.id, mastered, card.reviewCount)
        }
    }

    fun deleteFlashcard(cardId: String) {
        viewModelScope.launch {
            repository.deleteFlashcard(cardId)
        }
    }

    fun toggleWeakTopicResolved(topic: WeakTopic) {
        viewModelScope.launch {
            repository.setWeakTopicResolved(topic.id, !topic.resolved)
                .onSuccess {
                    _snackbarMessage.value = if (!topic.resolved) "Marked \"${topic.topic}\" as mastered!" else "Reopened for review."
                }
        }
    }

    private data class FilePayload(
        val name: String,
        val size: Long,
        val mimeType: String,
        val bytes: ByteArray
    )
}
