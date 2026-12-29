package com.example.data

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "StudyMateAiService"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

class StudyMateAiService {

    private val systemTutorPrompt = content {
        text(
            "You are AI StudyMate, a warm, encouraging, crystal-clear personal AI learning companion for students. " +
                "Break complex concepts down into intuitive explanations, concise bullet points, and memorable examples. " +
                "Never use filler or robotic disclaimers."
        )
    }

    private fun createChatModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = systemTutorPrompt,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            }
        )

    private val primaryChatModel by lazy {
        createChatModel(PRIMARY_MODEL, ThinkingLevel.LOW)
    }

    private val fallbackChatModel by lazy {
        createChatModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL)
    }

    private val summarySchema = Schema.obj(
        properties = mapOf(
            "summary" to Schema.string(description = "Clear, structured study summary covering main ideas (3-6 concise paragraphs or bullet lines)."),
            "keyConcepts" to Schema.array(
                items = Schema.string(description = "Concise 1-4 word concept term"),
                description = "Up to 8 core concepts from the document."
            ),
            "extractedExcerpt" to Schema.string(description = "Important clean study text excerpt (max 3000 chars) capturing core definitions and facts.")
        )
    )

    private val quizSchema = Schema.obj(
        properties = mapOf(
            "questions" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "question" to Schema.string(description = "Clear multiple choice question"),
                        "options" to Schema.array(
                            items = Schema.string(description = "Answer choice text"),
                            description = "Exactly 4 distinct answer choices"
                        ),
                        "correctIndex" to Schema.integer(description = "Zero-based index of the correct option (0..3)"),
                        "explanation" to Schema.string(description = "Short, helpful explanation of why the answer is right"),
                        "subtopic" to Schema.string(description = "Concise 1-4 word subtopic tested by this question")
                    )
                )
            )
        )
    )

    private val flashcardSchema = Schema.obj(
        properties = mapOf(
            "cards" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "front" to Schema.string(description = "Prompt or question for the front of the flashcard"),
                        "back" to Schema.string(description = "Clear, memorable answer for the back of the flashcard")
                    )
                )
            )
        )
    )

    private fun jsonConfig(schema: Schema, level: ThinkingLevel, maxTokens: Int = 6144) =
        generationConfig {
            responseMimeType = "application/json"
            responseSchema = schema
            maxOutputTokens = maxTokens
            thinkingConfig = thinkingConfig { thinkingLevel = level }
        }

    private val primarySummaryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = jsonConfig(summarySchema, ThinkingLevel.LOW, 6144)
        )
    }
    private val fallbackSummaryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = jsonConfig(summarySchema, ThinkingLevel.MINIMAL, 6144)
        )
    }

    private val primaryQuizModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = jsonConfig(quizSchema, ThinkingLevel.LOW, 8192)
        )
    }
    private val fallbackQuizModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = jsonConfig(quizSchema, ThinkingLevel.MINIMAL, 8192)
        )
    }

    private val primaryFlashcardModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = jsonConfig(flashcardSchema, ThinkingLevel.LOW, 6144)
        )
    }
    private val fallbackFlashcardModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = jsonConfig(flashcardSchema, ThinkingLevel.MINIMAL, 6144)
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out; failing over to $FALLBACK_MODEL", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model transient error; failing over to $FALLBACK_MODEL", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun streamChatReply(
        historyMessages: List<ChatMessage>,
        userMessage: String,
        documentContext: StudyDocument?,
        onChunk: (String) -> Unit
    ): Result<String> {
        return try {
            val formattedHistory: List<Content> = historyMessages.takeLast(12).map { msg ->
                content(role = if (msg.role == "model") "model" else "user") {
                    text(msg.content)
                }
            }
            val contextualPrompt = if (documentContext != null) {
                buildString {
                    appendLine("Study Document Context: \"${documentContext.title}\"")
                    if (!documentContext.summary.isNullOrBlank()) {
                        appendLine("Summary: ${documentContext.summary}")
                    }
                    if (!documentContext.extractedText.isNullOrBlank()) {
                        appendLine("Excerpt: ${documentContext.extractedText.take(6000)}")
                    }
                    appendLine()
                    append("Student question: $userMessage")
                }
            } else {
                userMessage
            }

            val fullReply = runWithFallback(primaryChatModel, fallbackChatModel) { model ->
                val chat = model.startChat(history = formattedHistory)
                val builder = StringBuilder()
                chat.sendMessageStream(contextualPrompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        builder.append(delta)
                        onChunk(builder.toString())
                    }
                }
                builder.toString()
            }

            if (fullReply.isBlank()) {
                Result.failure(IllegalStateException("AI StudyMate returned an empty response."))
            } else {
                Result.success(fullReply)
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Chat generation timed out", e)
            Result.failure(Exception("Response timed out. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Chat generation failed", e)
            Result.failure(e)
        }
    }

    suspend fun processDocumentContent(
        title: String,
        rawText: String?,
        pdfBytes: ByteArray?
    ): Result<GeneratedDocumentSummary> {
        return try {
            val prompt = content {
                text(
                    "Analyze the following study document titled \"$title\" for a student. " +
                        "Produce a clear study summary, up to 8 key concepts, and a clean extracted excerpt of core definitions/facts."
                )
                if (pdfBytes != null && pdfBytes.isNotEmpty()) {
                    inlineData(pdfBytes, "application/pdf")
                } else if (!rawText.isNullOrBlank()) {
                    text(rawText.take(24_000))
                }
            }

            val jsonString = runWithFallback(primarySummaryModel, fallbackSummaryModel) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }
            val json = JSONObject(jsonString)
            val summary = json.optString("summary", "").take(19_000)
            val excerpt = json.optString("extractedExcerpt", rawText.orEmpty().take(3_000)).take(30_000)
            val conceptsJson = json.optJSONArray("keyConcepts")
            val concepts = if (conceptsJson != null) {
                (0 until conceptsJson.length())
                    .mapNotNull { conceptsJson.optString(it).trim().takeIf(String::isNotBlank) }
                    .take(12)
            } else {
                emptyList()
            }
            if (summary.isBlank()) {
                Result.failure(IllegalStateException("Could not generate a summary from this document."))
            } else {
                Result.success(GeneratedDocumentSummary(summary, concepts, excerpt))
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Document processing timed out", e)
            Result.failure(Exception("Document analysis timed out. Try a smaller file or shorter notes."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Document processing failed", e)
            Result.failure(e)
        }
    }

    suspend fun generateQuiz(
        topic: String,
        sourceContext: String? = null,
        questionCount: Int = 5
    ): Result<List<QuizQuestion>> {
        return try {
            val prompt = buildString {
                appendLine("Create $questionCount challenging, fair multiple-choice quiz questions for a student on the topic: \"$topic\".")
                if (!sourceContext.isNullOrBlank()) {
                    appendLine("Base questions on this study material:")
                    appendLine(sourceContext.take(10_000))
                }
                append("Each question must have exactly 4 distinct options and a concise subtopic tag.")
            }
            val jsonString = runWithFallback(primaryQuizModel, fallbackQuizModel) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }
            val root = JSONObject(jsonString)
            val arr = root.getJSONArray("questions")
            val questions = (0 until arr.length()).mapNotNull { idx ->
                val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
                val optsArr = obj.optJSONArray("options") ?: return@mapNotNull null
                val opts = (0 until optsArr.length()).map { optsArr.optString(it) }
                if (opts.size < 2) return@mapNotNull null
                QuizQuestion(
                    question = obj.optString("question"),
                    options = opts.take(4),
                    correctIndex = obj.optInt("correctIndex", 0).coerceIn(0, opts.size.coerceAtMost(4) - 1),
                    explanation = obj.optString("explanation"),
                    subtopic = obj.optString("subtopic", topic).ifBlank { topic }
                )
            }
            if (questions.isEmpty()) {
                Result.failure(IllegalStateException("Could not generate quiz questions. Try a more specific topic."))
            } else {
                Result.success(questions)
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Quiz generation timed out", e)
            Result.failure(Exception("Quiz generation timed out. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Quiz generation failed", e)
            Result.failure(e)
        }
    }

    suspend fun generateFlashcards(
        topic: String,
        sourceContext: String? = null,
        cardCount: Int = 6
    ): Result<List<GeneratedFlashcard>> {
        return try {
            val prompt = buildString {
                appendLine("Create $cardCount high-retention study flashcards for the topic: \"$topic\".")
                if (!sourceContext.isNullOrBlank()) {
                    appendLine("Use this study material:")
                    appendLine(sourceContext.take(10_000))
                }
                append("Keep the front a crisp question/prompt and the back a clear, memorable answer.")
            }
            val jsonString = runWithFallback(primaryFlashcardModel, fallbackFlashcardModel) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }
            val root = JSONObject(jsonString)
            val arr = root.getJSONArray("cards")
            val cards = (0 until arr.length()).mapNotNull { idx ->
                val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
                val front = obj.optString("front").trim()
                val back = obj.optString("back").trim()
                if (front.isBlank() || back.isBlank()) null else GeneratedFlashcard(front, back)
            }
            if (cards.isEmpty()) {
                Result.failure(IllegalStateException("Could not generate flashcards for this topic."))
            } else {
                Result.success(cards)
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Flashcard generation timed out", e)
            Result.failure(Exception("Flashcard generation timed out. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Flashcard generation failed", e)
            Result.failure(e)
        }
    }
}
