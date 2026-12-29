package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.Flashcard
import com.example.data.NoteCategory
import com.example.data.QuizResult
import com.example.data.SavedNote
import com.example.data.StudyDocument
import com.example.data.StudyToolsSegment
import com.example.data.WeakTopic
import com.example.viewmodel.ActiveQuizState

@Composable
fun StudyToolsScreen(
    selectedSegment: StudyToolsSegment,
    onSelectSegment: (StudyToolsSegment) -> Unit,
    documents: List<StudyDocument>,
    quizzes: List<QuizResult>,
    activeQuiz: ActiveQuizState?,
    isGeneratingQuiz: Boolean,
    flashcards: List<Flashcard>,
    isGeneratingFlashcards: Boolean,
    notes: List<SavedNote>,
    weakTopics: List<WeakTopic>,
    onStartQuiz: (String, StudyDocument?) -> Unit,
    onSelectQuizOption: (Int) -> Unit,
    onAdvanceQuiz: () -> Unit,
    onCloseQuiz: () -> Unit,
    onGenerateFlashcards: (String, StudyDocument?) -> Unit,
    onAddCustomFlashcard: (String, String, String) -> Unit,
    onReviewFlashcard: (Flashcard, Boolean) -> Unit,
    onDeleteFlashcard: (String) -> Unit,
    onSaveNote: (String, String, String?, NoteCategory) -> Unit,
    onDeleteNote: (String) -> Unit,
    onToggleWeakTopicResolved: (WeakTopic) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            StudyToolsSegment.entries.forEachIndexed { index, segment ->
                SegmentedButton(
                    selected = selectedSegment == segment,
                    onClick = { onSelectSegment(segment) },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = StudyToolsSegment.entries.size
                    ),
                    modifier = Modifier.testTag("study_segment_${segment.name.lowercase()}")
                ) {
                    Text(segment.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        when (selectedSegment) {
            StudyToolsSegment.QUIZ -> QuizSection(
                documents = documents,
                quizzes = quizzes,
                activeQuiz = activeQuiz,
                isGenerating = isGeneratingQuiz,
                onStartQuiz = onStartQuiz,
                onSelectOption = onSelectQuizOption,
                onAdvance = onAdvanceQuiz,
                onCloseQuiz = onCloseQuiz
            )

            StudyToolsSegment.FLASHCARDS -> FlashcardsSection(
                documents = documents,
                flashcards = flashcards,
                isGenerating = isGeneratingFlashcards,
                onGenerate = onGenerateFlashcards,
                onAddCustom = onAddCustomFlashcard,
                onReview = onReviewFlashcard,
                onDelete = onDeleteFlashcard
            )

            StudyToolsSegment.NOTES -> NotesAndTopicsSection(
                notes = notes,
                weakTopics = weakTopics,
                onSaveNote = onSaveNote,
                onDeleteNote = onDeleteNote,
                onToggleResolved = onToggleWeakTopicResolved,
                onPracticeTopic = { topic ->
                    onSelectSegment(StudyToolsSegment.QUIZ)
                    onStartQuiz(topic, null)
                }
            )
        }
    }
}

@Composable
private fun QuizSection(
    documents: List<StudyDocument>,
    quizzes: List<QuizResult>,
    activeQuiz: ActiveQuizState?,
    isGenerating: Boolean,
    onStartQuiz: (String, StudyDocument?) -> Unit,
    onSelectOption: (Int) -> Unit,
    onAdvance: () -> Unit,
    onCloseQuiz: () -> Unit
) {
    var topicInput by remember { mutableStateOf("") }
    var selectedDoc by remember { mutableStateOf<StudyDocument?>(null) }

    if (activeQuiz != null) {
        if (activeQuiz.finished) {
            val score = activeQuiz.questions.indices.count { i ->
                activeQuiz.answers.getOrNull(i) == activeQuiz.questions[i].correctIndex
            }
            val pct = ((score.toDouble() / activeQuiz.questions.size.toDouble()) * 100).toInt()
            val weak = activeQuiz.questions.indices
                .filter { i -> activeQuiz.answers.getOrNull(i) != activeQuiz.questions[i].correctIndex }
                .map { activeQuiz.questions[it].subtopic }
                .distinct()

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "$pct%",
                                style = MaterialTheme.typography.displayLarge.copy(
                                    color = MaterialTheme.colorScheme.primary
                                )
                            )
                            Text(
                                text = "You scored $score out of ${activeQuiz.questions.size}",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = "Topic: ${activeQuiz.topic}",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                            if (weak.isNotEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            "Added to Weak Topics:",
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                        Text(
                                            weak.joinToString(" • "),
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        )
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onCloseQuiz,
                                    modifier = Modifier.weight(1f)
                                ) { Text("Done") }
                                Button(
                                    onClick = { onStartQuiz(activeQuiz.topic, null) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Outlined.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Retry")
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val q = activeQuiz.questions[activeQuiz.currentIndex]
            val selected = activeQuiz.selectedOptionIndex
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Question ${activeQuiz.currentIndex + 1} of ${activeQuiz.questions.size}",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    color = MaterialTheme.colorScheme.primary
                                )
                            )
                            TextButton(onClick = onCloseQuiz) { Text("Exit") }
                        }
                        LinearProgressIndicator(
                            progress = { (activeQuiz.currentIndex + 1).toFloat() / activeQuiz.questions.size.toFloat() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                    }
                }
                item {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text(
                                text = q.question,
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                            )
                            q.options.forEachIndexed { idx, opt ->
                                val isChosen = selected == idx
                                val isCorrect = idx == q.correctIndex
                                val bgColor = when {
                                    selected == null -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                    isCorrect -> MaterialTheme.colorScheme.tertiaryContainer
                                    isChosen && !isCorrect -> MaterialTheme.colorScheme.errorContainer
                                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                }
                                Surface(
                                    onClick = { onSelectOption(idx) },
                                    enabled = selected == null,
                                    shape = RoundedCornerShape(14.dp),
                                    color = bgColor,
                                    border = if (isChosen || (selected != null && isCorrect)) {
                                        BorderStroke(
                                            1.5.dp,
                                            if (isCorrect) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error
                                        )
                                    } else null,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = opt,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = if (isChosen || (selected != null && isCorrect)) {
                                                FontWeight.SemiBold
                                            } else FontWeight.Normal
                                        ),
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                                    )
                                }
                            }
                            if (selected != null) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = q.explanation,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                                Button(
                                    onClick = onAdvance,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                ) {
                                    Text(
                                        if (activeQuiz.currentIndex + 1 < activeQuiz.questions.size) "Next Question"
                                        else "Finish & Save Score"
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Generate an AI Quiz", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                    OutlinedTextField(
                        value = topicInput,
                        onValueChange = { if (it.length <= 120) topicInput = it },
                        label = { Text("Quiz Topic") },
                        placeholder = { Text("e.g., Newton's Laws, Cell Division") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (documents.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            documents.forEach { doc ->
                                FilterChip(
                                    selected = selectedDoc?.id == doc.id,
                                    onClick = {
                                        if (selectedDoc?.id == doc.id) {
                                            selectedDoc = null
                                        } else {
                                            selectedDoc = doc
                                            if (topicInput.isBlank()) topicInput = doc.title
                                        }
                                    },
                                    label = { Text(doc.title.take(18)) }
                                )
                            }
                        }
                    }
                    Button(
                        onClick = { onStartQuiz(topicInput, selectedDoc) },
                        enabled = topicInput.isNotBlank() && !isGenerating,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("generate_quiz_button")
                    ) {
                        if (isGenerating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Generating 5 questions...")
                        } else {
                            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Start AI Quiz")
                        }
                    }
                }
            }
        }

        if (quizzes.isNotEmpty()) {
            item {
                Text("Recent Quiz Results", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
            }
            items(quizzes, key = { it.id }) { q ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(q.topic, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                            Text(
                                "${q.score}/${q.totalQuestions} correct" +
                                    if (q.weakSubtopics.isNotEmpty()) " • Review: ${q.weakSubtopics.first()}" else "",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (q.percentage >= 70) MaterialTheme.colorScheme.tertiaryContainer
                            else MaterialTheme.colorScheme.errorContainer
                        ) {
                            Text(
                                "${q.percentage}%",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    color = if (q.percentage >= 70) MaterialTheme.colorScheme.onTertiaryContainer
                                    else MaterialTheme.colorScheme.onErrorContainer
                                ),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FlashcardsSection(
    documents: List<StudyDocument>,
    flashcards: List<Flashcard>,
    isGenerating: Boolean,
    onGenerate: (String, StudyDocument?) -> Unit,
    onAddCustom: (String, String, String) -> Unit,
    onReview: (Flashcard, Boolean) -> Unit,
    onDelete: (String) -> Unit
) {
    var topicInput by remember { mutableStateOf("") }
    var cardIndex by remember(flashcards.size) { mutableIntStateOf(0) }
    var showBack by remember(cardIndex, flashcards.size) { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Create Flashcards", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                        TextButton(onClick = { showAddDialog = true }) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Custom")
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = topicInput,
                            onValueChange = { if (it.length <= 120) topicInput = it },
                            placeholder = { Text("Topic (e.g., Mitosis)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                val doc = documents.firstOrNull { it.title.equals(topicInput.trim(), true) }
                                onGenerate(topicInput, doc)
                                topicInput = ""
                            },
                            enabled = topicInput.isNotBlank() && !isGenerating,
                            modifier = Modifier.height(54.dp)
                        ) {
                            if (isGenerating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Text("Generate")
                            }
                        }
                    }
                }
            }
        }

        if (flashcards.isNotEmpty()) {
            val safeIndex = cardIndex.coerceIn(0, flashcards.lastIndex)
            val card = flashcards[safeIndex]
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = if (showBack) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .clickable { showBack = !showBack }
                ) {
                    Box(modifier = Modifier.fillMaxSize().padding(20.dp)) {
                        Text(
                            text = "${card.deckTitle} • ${safeIndex + 1}/${flashcards.size}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier.align(Alignment.TopStart)
                        )
                        Icon(
                            Icons.Outlined.Flip,
                            contentDescription = "Tap to flip card",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .size(20.dp)
                                .align(Alignment.TopEnd)
                        )
                        AnimatedContent(
                            targetState = showBack,
                            label = "flashcard_flip",
                            modifier = Modifier.align(Alignment.Center)
                        ) { flipped ->
                            Text(
                                text = if (flipped) card.back else card.front,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = if (flipped) FontWeight.Medium else FontWeight.Bold
                                ),
                                textAlign = TextAlign.Center
                            )
                        }
                        Text(
                            text = if (showBack) "ANSWER • Tap to see prompt" else "QUESTION • Tap to reveal answer",
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            onReview(card, false)
                            cardIndex = (safeIndex + 1) % flashcards.size
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Review Again") }
                    Button(
                        onClick = {
                            onReview(card, true)
                            cardIndex = (safeIndex + 1) % flashcards.size
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Got It!") }
                }
            }

            item {
                Text("All Saved Flashcards (${flashcards.size})", style = MaterialTheme.typography.titleSmall)
            }
            items(flashcards, key = { it.id }) { itemCard ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(itemCard.front, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${itemCard.deckTitle} • ${if (itemCard.mastered) "Mastered" else "Learning"}",
                                style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                            )
                        }
                        IconButton(onClick = { onDelete(itemCard.id) }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete flashcard", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var deck by remember { mutableStateOf("") }
        var front by remember { mutableStateOf("") }
        var back by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Add Custom Flashcard") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(deck, { deck = it }, label = { Text("Deck Title") }, singleLine = true)
                    OutlinedTextField(front, { front = it }, label = { Text("Front (Question)") }, minLines = 2)
                    OutlinedTextField(back, { back = it }, label = { Text("Back (Answer)") }, minLines = 2)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAddCustom(deck, front, back)
                        showAddDialog = false
                    },
                    enabled = front.isNotBlank() && back.isNotBlank()
                ) { Text("Save Card") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun NotesAndTopicsSection(
    notes: List<SavedNote>,
    weakTopics: List<WeakTopic>,
    onSaveNote: (String, String, String?, NoteCategory) -> Unit,
    onDeleteNote: (String) -> Unit,
    onToggleResolved: (WeakTopic) -> Unit,
    onPracticeTopic: (String) -> Unit
) {
    var showNewNote by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Saved Notes & Summaries", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                Button(onClick = { showNewNote = true }) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("New Note")
                }
            }
        }

        if (notes.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Save summaries from uploaded PDFs, AI chat replies, or write your own study notes here.",
                        style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(notes, key = { it.id }) { note ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(note.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                                Text(
                                    note.category + (note.sourceDocTitle?.let { " • $it" } ?: ""),
                                    style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.primary)
                                )
                            }
                            IconButton(onClick = { onDeleteNote(note.id) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete note", modifier = Modifier.size(18.dp))
                            }
                        }
                        Text(
                            note.content,
                            style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                            maxLines = 5,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            Text("Weak Topics Tracker", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
        }

        if (weakTopics.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                        Text(
                            "No weak topics tracked yet. Quiz results will automatically populate topics to focus on.",
                            style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                        )
                    }
                }
            }
        } else {
            items(weakTopics, key = { it.id }) { wt ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (wt.resolved) Icons.Outlined.CheckCircle else Icons.Outlined.WarningAmber,
                                contentDescription = null,
                                tint = if (wt.resolved) MaterialTheme.colorScheme.tertiary else Color(0xFFD97706)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(wt.topic, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                                Text(
                                    "Accuracy ${wt.accuracyPercent}% • Missed ${wt.missCount}x",
                                    style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { onToggleResolved(wt) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (wt.resolved) "Reopen" else "Mark Mastered")
                            }
                            Button(
                                onClick = { onPracticeTopic(wt.topic) },
                                modifier = Modifier.weight(1f)
                            ) { Text("Practice Quiz") }
                        }
                    }
                }
            }
        }
    }

    if (showNewNote) {
        var title by remember { mutableStateOf("") }
        var body by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewNote = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("New Study Note") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(title, { title = it }, label = { Text("Title") }, singleLine = true)
                    OutlinedTextField(body, { body = it }, label = { Text("Note Content") }, minLines = 4)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveNote(title, body, null, NoteCategory.NOTE)
                        showNewNote = false
                    },
                    enabled = body.isNotBlank()
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showNewNote = false }) { Text("Cancel") } }
        )
    }
}
