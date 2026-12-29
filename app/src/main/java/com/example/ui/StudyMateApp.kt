package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.attemptAutoSignIn
import com.example.auth.signOutUser
import com.example.data.StudyDocument
import com.example.data.StudyMateRepository
import com.example.data.StudyTab
import com.example.data.StudyToolsSegment
import com.example.data.UiState
import com.example.ui.components.LearningProgressDialog
import com.example.ui.components.MyProfileDialog
import com.example.ui.components.ProfileDialogType
import com.example.ui.components.ProfileDropdownButton
import com.example.ui.components.SettingsDialog
import com.example.ui.screens.AiChatScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.DocumentsScreen
import com.example.ui.screens.LoginScreen
import com.example.ui.screens.StudyToolsScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.StudyMateViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth

@Composable
fun StudyMateAppRoot() {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences("studymate_prefs", android.content.Context.MODE_PRIVATE)
    }
    var darkTheme by remember { mutableStateOf(prefs.getBoolean("dark_mode", false)) }
    val setPersistedDarkTheme: (Boolean) -> Unit = { enabled ->
        darkTheme = enabled
        prefs.edit().putBoolean("dark_mode", enabled).apply()
    }

    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    // Observe Firebase Auth session changes continuously
    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose {
            Firebase.auth.removeAuthStateListener(listener)
        }
    }

    // Attempt silent auto sign-in once on startup for returning authorized Google accounts
    LaunchedEffect(Unit) {
        if (currentUser == null) {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                scope = scope,
                onAuthSuccess = { user -> currentUser = user },
                onUnauthenticated = { /* Stay on LoginScreen */ }
            )
        }
    }

    MyApplicationTheme(darkTheme = darkTheme) {
        val activeUser = currentUser
        if (activeUser == null) {
            LoginScreen(
                onAuthSuccess = { user -> currentUser = user }
            )
        } else {
            // key(uid) completely isolates ViewModels, Firestore listeners, and state per user account
            key(activeUser.uid) {
                AuthenticatedStudyMateShell(
                    firebaseUser = activeUser,
                    darkTheme = darkTheme,
                    onToggleDarkTheme = setPersistedDarkTheme,
                    onSignOut = {
                        signOutUser(
                            credentialManager = credentialManager,
                            scope = scope,
                            onComplete = { currentUser = null }
                        )
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatedStudyMateShell(
    firebaseUser: FirebaseUser,
    darkTheme: Boolean,
    onToggleDarkTheme: (Boolean) -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val uid = firebaseUser.uid

    val studyViewModel: StudyMateViewModel = viewModel(
        key = uid,
        factory = viewModelFactory {
            initializer {
                StudyMateViewModel(
                    uid = uid,
                    firebaseUser = firebaseUser,
                    repository = StudyMateRepository(context)
                )
            }
        }
    )

    val profileState by studyViewModel.profileState.collectAsStateWithLifecycle()
    val documentsState by studyViewModel.documentsState.collectAsStateWithLifecycle()
    val chatState by studyViewModel.chatState.collectAsStateWithLifecycle()
    val notesState by studyViewModel.notesState.collectAsStateWithLifecycle()
    val quizzesState by studyViewModel.quizzesState.collectAsStateWithLifecycle()
    val flashcardsState by studyViewModel.flashcardsState.collectAsStateWithLifecycle()
    val weakTopicsState by studyViewModel.weakTopicsState.collectAsStateWithLifecycle()

    val welcomeBanner by studyViewModel.welcomeBanner.collectAsStateWithLifecycle()
    val snackbarMessage by studyViewModel.snackbarMessage.collectAsStateWithLifecycle()
    val isProcessingDoc by studyViewModel.isProcessingDocument.collectAsStateWithLifecycle()
    val chatStreamingText by studyViewModel.chatStreamingText.collectAsStateWithLifecycle()
    val isChatSending by studyViewModel.isChatSending.collectAsStateWithLifecycle()
    val selectedChatDocId by studyViewModel.selectedChatDocId.collectAsStateWithLifecycle()
    val activeQuiz by studyViewModel.activeQuiz.collectAsStateWithLifecycle()
    val isGeneratingQuiz by studyViewModel.isGeneratingQuiz.collectAsStateWithLifecycle()
    val isGeneratingFlashcards by studyViewModel.isGeneratingFlashcards.collectAsStateWithLifecycle()

    val profile = (profileState as? UiState.Success)?.data
    val documents = (documentsState as? UiState.Success)?.data.orEmpty()
    val chatMessages = (chatState as? UiState.Success)?.data.orEmpty()
    val notes = (notesState as? UiState.Success)?.data.orEmpty()
    val quizzes = (quizzesState as? UiState.Success)?.data.orEmpty()
    val flashcards = (flashcardsState as? UiState.Success)?.data.orEmpty()
    val weakTopics = (weakTopicsState as? UiState.Success)?.data.orEmpty()

    // Sync persisted per-user darkMode setting from Firestore when profile loads
    LaunchedEffect(profile?.darkMode) {
        val remoteDark = profile?.darkMode
        if (remoteDark != null && remoteDark != darkTheme) {
            onToggleDarkTheme(remoteDark)
        }
    }

    val fullName = profile?.fullName?.takeIf { it.isNotBlank() }
        ?: firebaseUser.displayName?.takeIf { it.isNotBlank() }
        ?: firebaseUser.email?.substringBefore("@")
        ?: "Student"
    val firstName = fullName.trim().substringBefore(" ").ifBlank { "Student" }
    val email = profile?.email?.takeIf { it.isNotBlank() }
        ?: firebaseUser.email
        ?: ""
    val photoUrl = profile?.photoUrl ?: firebaseUser.photoUrl?.toString()

    var currentTab by rememberSaveable { mutableStateOf(StudyTab.DASHBOARD) }
    var toolsSegment by rememberSaveable { mutableStateOf(StudyToolsSegment.QUIZ) }
    var selectedDoc by remember { mutableStateOf<StudyDocument?>(null) }
    var activeDialog by remember { mutableStateOf(ProfileDialogType.NONE) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            studyViewModel.clearSnackbar()
        }
    }

    // Back button returns from secondary tabs/dialogs back to Dashboard
    BackHandler(enabled = activeDialog != ProfileDialogType.NONE || selectedDoc != null || currentTab != StudyTab.DASHBOARD) {
        when {
            activeDialog != ProfileDialogType.NONE -> activeDialog = ProfileDialogType.NONE
            selectedDoc != null -> selectedDoc = null
            currentTab != StudyTab.DASHBOARD -> currentTab = StudyTab.DASHBOARD
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 720.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                modifier = Modifier.size(32.dp),
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primary
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Outlined.AutoAwesome,
                                        contentDescription = "AI StudyMate",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "AI StudyMate",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    },
                    actions = {
                        ProfileDropdownButton(
                            fullName = fullName,
                            email = email,
                            photoUrl = photoUrl,
                            onSelectDialog = { activeDialog = it },
                            onSignOut = onSignOut
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        StudyTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = tabIcon(tab, selected),
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        StudyTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = tabIcon(tab, selected),
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    when (currentTab) {
                        StudyTab.DASHBOARD -> DashboardScreen(
                            firstName = firstName,
                            profile = profile,
                            documents = documents,
                            quizzes = quizzes,
                            flashcards = flashcards,
                            weakTopics = weakTopics,
                            welcomeBanner = welcomeBanner,
                            onDismissWelcomeBanner = studyViewModel::dismissWelcomeBanner,
                            onNavigateTab = { tab, seg ->
                                currentTab = tab
                                if (seg != null) toolsSegment = seg
                            },
                            onOpenDocument = { doc ->
                                selectedDoc = doc
                                currentTab = StudyTab.DOCUMENTS
                            },
                            onOpenProgress = { activeDialog = ProfileDialogType.MY_PROGRESS }
                        )

                        StudyTab.DOCUMENTS -> DocumentsScreen(
                            documents = documents,
                            isProcessing = isProcessingDoc,
                            selectedDocument = selectedDoc,
                            onSelectDocument = { selectedDoc = it },
                            onUploadUri = studyViewModel::processUploadedFile,
                            onProcessPastedNotes = studyViewModel::processPastedNotes,
                            onSaveSummaryAsNote = studyViewModel::saveSummaryAsNote,
                            onStartChatWithDoc = { doc ->
                                studyViewModel.selectChatDocument(doc.id)
                                currentTab = StudyTab.CHAT
                            },
                            onStartQuizForDoc = { doc ->
                                toolsSegment = StudyToolsSegment.QUIZ
                                currentTab = StudyTab.TOOLS
                                studyViewModel.startAiQuiz(doc.title, doc)
                            },
                            onGenerateFlashcardsForDoc = { doc ->
                                toolsSegment = StudyToolsSegment.FLASHCARDS
                                currentTab = StudyTab.TOOLS
                                studyViewModel.generateFlashcardsForTopic(doc.title, doc)
                            },
                            onDeleteDocument = studyViewModel::deleteDocument
                        )

                        StudyTab.CHAT -> AiChatScreen(
                            messages = chatMessages,
                            documents = documents,
                            selectedDocId = selectedChatDocId,
                            streamingText = chatStreamingText,
                            isSending = isChatSending,
                            onSelectDoc = studyViewModel::selectChatDocument,
                            onSendMessage = studyViewModel::sendChatMessage,
                            onSaveReplyAsNote = studyViewModel::saveSummaryAsNote,
                            onClearChat = studyViewModel::clearChatHistory
                        )

                        StudyTab.TOOLS -> StudyToolsScreen(
                            selectedSegment = toolsSegment,
                            onSelectSegment = { toolsSegment = it },
                            documents = documents,
                            quizzes = quizzes,
                            activeQuiz = activeQuiz,
                            isGeneratingQuiz = isGeneratingQuiz,
                            flashcards = flashcards,
                            isGeneratingFlashcards = isGeneratingFlashcards,
                            notes = notes,
                            weakTopics = weakTopics,
                            onStartQuiz = studyViewModel::startAiQuiz,
                            onSelectQuizOption = studyViewModel::selectQuizOption,
                            onAdvanceQuiz = studyViewModel::advanceQuiz,
                            onCloseQuiz = studyViewModel::closeQuiz,
                            onGenerateFlashcards = studyViewModel::generateFlashcardsForTopic,
                            onAddCustomFlashcard = studyViewModel::addCustomFlashcard,
                            onReviewFlashcard = studyViewModel::reviewFlashcard,
                            onDeleteFlashcard = studyViewModel::deleteFlashcard,
                            onSaveNote = studyViewModel::saveSummaryAsNote,
                            onDeleteNote = studyViewModel::deleteNote,
                            onToggleWeakTopicResolved = studyViewModel::toggleWeakTopicResolved
                        )
                    }
                }
            }
        }
    }

    when (activeDialog) {
        ProfileDialogType.MY_PROFILE -> MyProfileDialog(
            uid = uid,
            fullName = fullName,
            email = email,
            isEmailVerified = firebaseUser.isEmailVerified,
            photoUrl = photoUrl,
            profile = profile,
            documentsCount = documents.size,
            onSaveGoal = studyViewModel::updateStudyGoal,
            onSignOut = {
                activeDialog = ProfileDialogType.NONE
                onSignOut()
            },
            onDismiss = { activeDialog = ProfileDialogType.NONE }
        )

        ProfileDialogType.MY_PROGRESS -> LearningProgressDialog(
            profile = profile,
            documents = documents,
            quizzes = quizzes,
            flashcards = flashcards,
            weakTopics = weakTopics,
            onDismiss = { activeDialog = ProfileDialogType.NONE }
        )

        ProfileDialogType.SETTINGS -> SettingsDialog(
            email = email,
            darkTheme = darkTheme,
            onToggleDarkTheme = { enabled ->
                onToggleDarkTheme(enabled)
                studyViewModel.updateDarkMode(enabled)
            },
            onClearChat = studyViewModel::clearChatHistory,
            onSignOut = {
                activeDialog = ProfileDialogType.NONE
                onSignOut()
            },
            onDismiss = { activeDialog = ProfileDialogType.NONE }
        )

        ProfileDialogType.NONE -> Unit
    }
}

private fun tabIcon(tab: StudyTab, selected: Boolean) = when (tab) {
    StudyTab.DASHBOARD -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
    StudyTab.DOCUMENTS -> if (selected) Icons.Filled.Description else Icons.Outlined.Description
    StudyTab.CHAT -> if (selected) Icons.Filled.Forum else Icons.Outlined.Forum
    StudyTab.TOOLS -> if (selected) Icons.Filled.School else Icons.Outlined.School
}
