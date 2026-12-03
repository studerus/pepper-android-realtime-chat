package ch.fhnw.pepper_realtime.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.res.stringResource
import coil.compose.AsyncImage
import ch.fhnw.pepper_realtime.R
import ch.fhnw.pepper_realtime.manager.ApiKeyManager
import ch.fhnw.pepper_realtime.network.RealtimeApiProvider
import ch.fhnw.pepper_realtime.ui.ChatViewModel
import ch.fhnw.pepper_realtime.ui.compose.games.DrawingCanvasDialog
import ch.fhnw.pepper_realtime.ui.compose.games.MemoryGameDialog
import ch.fhnw.pepper_realtime.ui.compose.games.MelodyPlayerDialog
import ch.fhnw.pepper_realtime.ui.compose.games.QuizDialog
import ch.fhnw.pepper_realtime.ui.compose.games.TicTacToeDialog
import ch.fhnw.pepper_realtime.ui.compose.settings.SettingsScreen
import ch.fhnw.pepper_realtime.ui.compose.dashboard.DashboardOverlay
import ch.fhnw.pepper_realtime.ui.settings.SettingsViewModel
import ch.fhnw.pepper_realtime.tools.ToolRegistry
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: ChatViewModel,
    micConnected: Boolean,
    micCapturing: Boolean,
    settingsViewModel: SettingsViewModel,
    keyManager: ApiKeyManager,
    toolRegistry: ToolRegistry,
    onNewChat: () -> Unit,
    onExit: () -> Unit,
    onInterrupt: () -> Unit,
    onStatusClick: () -> Unit,
    onMicToggle: () -> Unit,
    onVideoToggle: () -> Unit = {}
) {
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    // Observe ViewModel states using StateFlow
    val isInterruptVisible by viewModel.isInterruptFabVisible.collectAsStateWithLifecycle()
    val statusText by viewModel.statusText.collectAsStateWithLifecycle()
    val userWantsMicOn by viewModel.userWantsMicOn.collectAsStateWithLifecycle()
    val messages by viewModel.messageList.collectAsStateWithLifecycle()
    val partialSpeechResult by viewModel.partialSpeechResult.collectAsStateWithLifecycle()
    val isWarmingUp by viewModel.isWarmingUp.collectAsStateWithLifecycle()
    val navigationState by viewModel.navigationState.collectAsStateWithLifecycle()
    val dashboardState by viewModel.dashboardState.collectAsStateWithLifecycle()
    val quizState by viewModel.quizState.collectAsStateWithLifecycle()
    val ticTacToeState by viewModel.ticTacToeState.collectAsStateWithLifecycle()
    val memoryState by viewModel.memoryGameState.collectAsStateWithLifecycle()
    val drawingState by viewModel.drawingGameState.collectAsStateWithLifecycle()
    val melodyPlayerState by viewModel.melodyPlayerState.collectAsStateWithLifecycle()
    val faceManagementState by viewModel.faceManagementState.collectAsStateWithLifecycle()
    val eventRulesState by viewModel.eventRulesState.collectAsStateWithLifecycle()
    val perceptionSettingsState by viewModel.perceptionSettingsState.collectAsStateWithLifecycle()
    val isVideoStreamActive by viewModel.isVideoStreamActive.collectAsStateWithLifecycle()
    val videoPreviewFrame by viewModel.videoPreviewFrame.collectAsStateWithLifecycle()
    val settingsState by settingsViewModel.settingsState.collectAsStateWithLifecycle()
    
    // Determine if Google provider is active (for video streaming button)
    val isGoogleProvider = settingsState.apiProvider.contains("GOOGLE", ignoreCase = true)
    
    // Local State for Image Overlay
    var overlayImageUrl by remember { mutableStateOf<String?>(null) }
    var showExitDialog by remember { mutableStateOf(false) }

    if (showExitDialog) {
        AlertDialog(
            onDismissRequest = { showExitDialog = false },
            title = { Text(stringResource(R.string.exit_confirmation_title)) },
            text = { Text(stringResource(R.string.exit_confirmation_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showExitDialog = false
                        onExit()
                    }
                ) {
                    Text(stringResource(R.string.exit_confirmation_yes))
                }
            },
            dismissButton = {
                TextButton(onClick = { showExitDialog = false }) {
                    Text(stringResource(R.string.exit_confirmation_no))
                }
            }
        )
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.width(360.dp),
                drawerContainerColor = ChatColors.Background
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    SettingsScreen(
                        viewModel = settingsViewModel,
                        apiKeyManager = keyManager,
                        toolRegistry = toolRegistry,
                        onSettingsChanged = {}
                    )
                }
            }
        },
        gesturesEnabled = !drawingState.isVisible
    ) {
        Scaffold(
            contentWindowInsets = WindowInsets(0.dp),
            topBar = {
                CenterAlignedTopAppBar(
                    windowInsets = WindowInsets(0.dp),
                    title = { Text(stringResource(R.string.main_title)) },
                    modifier = Modifier.shadow(4.dp),
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = Color.White,
                        titleContentColor = Color(0xFF1F2937),
                        actionIconContentColor = Color(0xFF1F2937),
                        navigationIconContentColor = Color(0xFF1F2937)
                    ),
                    actions = {
                        IconButton(onClick = { viewModel.toggleEventRules() }) {
                            Icon(
                                Icons.Default.Bolt,
                                contentDescription = "Event Rules",
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        IconButton(onClick = { viewModel.toggleNavigationOverlay() }) {
                            Icon(
                                Icons.Default.LocationOn,
                                contentDescription = stringResource(R.string.content_desc_navigation_status),
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        IconButton(onClick = { viewModel.toggleDashboard() }) {
                            Icon(
                                Icons.Default.Face,
                                contentDescription = stringResource(R.string.content_desc_perception_dashboard),
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        IconButton(onClick = onNewChat) {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.content_desc_new_chat),
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        IconButton(onClick = {
                            scope.launch { drawerState.open() }
                            settingsViewModel.beginEditing()
                        }) {
                            Icon(
                                Icons.Default.Build,
                                contentDescription = stringResource(R.string.content_desc_settings),
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        IconButton(onClick = { showExitDialog = true }) {
                            Icon(
                                Icons.AutoMirrored.Filled.ExitToApp,
                                contentDescription = stringResource(R.string.content_desc_exit),
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                )
            },
            floatingActionButton = {
                if (isInterruptVisible) {
                    FloatingActionButton(
                        onClick = onInterrupt,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.content_desc_interrupt))
                    }
                }
            }
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize()) {
                // Main Chat Content (with innerPadding for TopAppBar)
                ChatScreen(
                    messages = messages,
                    partialSpeechResult = partialSpeechResult,
                    onImageClick = { url -> overlayImageUrl = url },
                    modifier = Modifier.padding(innerPadding),
                    bottomPadding = 90.dp // Extra space for StatusCapsule to prevent overlap
                )

                // Derive robot states from status text
                val isSpeaking = statusText.contains("Speaking", ignoreCase = true) || 
                                 statusText.contains("Sprechen", ignoreCase = true) ||
                                 statusText.contains("Tap to interrupt", ignoreCase = true)
                val isListening = statusText.contains("Listening", ignoreCase = true) || 
                                  statusText.contains("Zuhören", ignoreCase = true)
                val isThinking = statusText.contains("Thinking", ignoreCase = true) || 
                                 statusText.contains("Denken", ignoreCase = true)
                val isRobotSpeakingOrThinking = isSpeaking || isThinking

                // Status Capsule + Microphone Button - positioned at bottom center
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Status Capsule (shows robot state, tap to interrupt during speaking)
                    StatusCapsule(
                        statusText = statusText,
                        isSpeaking = isSpeaking,
                        isListening = isListening,
                        onClick = onStatusClick
                    )
                    
                    // Microphone Button (always visible when there's status)
                    if (statusText.isNotEmpty()) {
                        MicrophoneButton(
                            userWantsMicOn = userWantsMicOn,
                            connected = micConnected,
                            capturing = micCapturing,
                            onClick = onMicToggle
                        )
                    }
                    
                    // Video Button (only visible for Google provider)
                    if (statusText.isNotEmpty() && isGoogleProvider) {
                        VideoButton(
                            isStreaming = isVideoStreamActive,
                            proactiveVideo = settingsState.googleProactiveVideo &&
                                RealtimeApiProvider.isGemini4LiveModel(settingsState.model),
                            isPaused = isRobotSpeakingOrThinking,
                            onClick = onVideoToggle
                        )
                    }
                }

                // ---------------- Video Preview Overlay ----------------
                // Positioned at top-right corner when video streaming is active
                if (isGoogleProvider) {
                    VideoPreview(
                        frame = videoPreviewFrame,
                        isVisible = isVideoStreamActive,
                        onDismiss = onVideoToggle,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 80.dp, end = 16.dp) // Below TopAppBar
                    )
                }

                // ---------------- Overlays & Dialogs ----------------

                // 1. Dashboard (with integrated Face Management and Settings)
                DashboardOverlay(
                    state = dashboardState,
                    faceState = faceManagementState,
                    faceService = viewModel.localFaceRecognitionService,
                    settingsState = perceptionSettingsState,
                    onClose = { viewModel.hideDashboard() },
                    onRefreshFaces = { viewModel.refreshFaceList() },
                    quietMic = {
                        val restore = viewModel.userWantsMicOn.value
                        if (restore) onMicToggle()
                        val release: () -> Unit = {
                            if (restore && !viewModel.userWantsMicOn.value) onMicToggle()
                        }
                        release
                    },
                    onDeleteFace = { name -> viewModel.deleteFace(name) },
                    onUpdateSettings = { settings -> viewModel.updatePerceptionSettings(settings) },
                    onRefreshSettings = { viewModel.refreshPerceptionSettings() }
                )

                // 2. Navigation / Map
                NavigationOverlay(
                    state = navigationState,
                    onClose = { viewModel.hideNavigationOverlay() }
                )

                // 3. Event Rules
                EventRulesOverlay(
                    state = eventRulesState,
                    onClose = { viewModel.hideEventRules() },
                    onAddRule = { rule -> viewModel.addEventRule(rule) },
                    onUpdateRule = { rule -> viewModel.updateEventRule(rule) },
                    onDeleteRule = { ruleId -> viewModel.deleteEventRule(ruleId) },
                    onToggleRule = { ruleId -> viewModel.toggleEventRuleEnabled(ruleId) },
                    onResetDefaults = { viewModel.resetEventRulesToDefaults() },
                    onSetEditingRule = { rule -> viewModel.setEditingRule(rule) },
                    onExport = { viewModel.exportEventRules() },
                    onImport = { json -> viewModel.importEventRules(json) }
                )

                // 5. Games
                // Quiz
                if (quizState.isVisible) {
                    QuizDialog(
                        modifier = Modifier.padding(innerPadding),
                        question = quizState.question,
                        options = quizState.options,
                        correctAnswer = quizState.correctAnswer,
                        onClose = { viewModel.cancelQuiz() },
                        onAnswered = { selectedOption ->
                            viewModel.onQuizAnswerSelected(selectedOption)
                        },
                        onDismiss = {
                            viewModel.dismissQuiz()
                        }
                    )
                }
                
                // TicTacToe
                if (ticTacToeState.isVisible) {
                    TicTacToeDialog(
                        gameState = viewModel.ticTacToeGameState,
                        onUserMove = { pos -> viewModel.onTicTacToeUserMove(pos) },
                        onDismiss = { viewModel.dismissTicTacToeGame() }
                    )
                }

                // Memory
                if (memoryState.isVisible) {
                    MemoryGameDialog(
                        modifier = Modifier.padding(innerPadding),
                        state = memoryState,
                        onCardClick = { id -> viewModel.onMemoryCardClick(id) },
                        onDismiss = { viewModel.dismissMemoryGame() }
                    )
                }

                // Drawing Canvas
                if (drawingState.isVisible) {
                    DrawingCanvasDialog(
                        state = drawingState,
                        onDrawingChanged = viewModel::onDrawingChanged,
                        onClear = viewModel::clearDrawingCanvas,
                        onDismiss = { viewModel.dismissDrawingGame() }
                    )
                }

                // Melody Player
                if (melodyPlayerState.isVisible) {
                    MelodyPlayerDialog(
                        state = melodyPlayerState,
                        onDismiss = { viewModel.dismissMelodyPlayer() }
                    )
                }

                // 6. Image Overlay (Full Screen)
                overlayImageUrl?.let { url ->
                    Dialog(
                        onDismissRequest = { overlayImageUrl = null },
                        properties = DialogProperties(usePlatformDefaultWidth = false)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.9f))
                                .clickable { overlayImageUrl = null }
                        ) {
                            AsyncImage(
                                model = url,
                                contentDescription = stringResource(R.string.content_desc_full_screen_image),
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit
                            )
                            IconButton(
                                onClick = { overlayImageUrl = null },
                                modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.content_desc_close), tint = Color.White)
                            }
                        }
                    }
                }
                
                // 7. Warmup Indicator (shown when isWarmingUp is true)
                if (isWarmingUp) {
                     Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.White.copy(alpha = 0.8f))
                            .clickable(enabled = false) {}, // Block interaction
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = ChatColors.Primary)
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = stringResource(R.string.please_wait),
                                style = MaterialTheme.typography.titleLarge,
                                color = Color.Black
                            )
                        }
                    }
                }
            }
        }
    }
    
    // Handle settings drawer logic
    // Text field changes are applied immediately via LaunchedEffect in SettingsScreen
    // commitChanges() is called here when drawer closes to trigger session updates
    LaunchedEffect(drawerState.currentValue) {
        if (drawerState.isOpen) {
            settingsViewModel.beginEditing()
        } else if (drawerState.isClosed) {
            settingsViewModel.commitChanges()
        }
    }
}
