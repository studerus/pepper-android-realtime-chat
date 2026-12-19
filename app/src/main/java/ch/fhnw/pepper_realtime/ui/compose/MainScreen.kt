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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: ChatViewModel,
    micConnectedFlow: StateFlow<Boolean>,
    micCapturingFlow: StateFlow<Boolean>,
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

    // Only track whether drawing canvas is visible here (to disable drawer swipe gestures)
    val isDrawingVisible by remember(viewModel) {
        viewModel.drawingGameState.map { it.isVisible }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = viewModel.drawingGameState.value.isVisible)

    // Local State for Image Overlay and Exit Dialog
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
        gesturesEnabled = !isDrawingVisible
    ) {
        Scaffold(
            contentWindowInsets = WindowInsets(0.dp),
            topBar = {
                Column {
                    CenterAlignedTopAppBar(
                        windowInsets = WindowInsets(0.dp),
                        title = { Text(stringResource(R.string.main_title)) },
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
                    HorizontalDivider(thickness = 1.dp, color = Color(0xFFE5E7EB))
                }
            },
            floatingActionButton = {
                InterruptFabSlot(
                    viewModel = viewModel,
                    onInterrupt = onInterrupt
                )
            }
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize()) {
                // Main Chat Content (isolated recomposition scope for streaming messages)
                ChatContentSlot(
                    viewModel = viewModel,
                    innerPadding = innerPadding,
                    onImageClick = { url -> overlayImageUrl = url }
                )

                // Status Capsule + Microphone + Video controls (isolated scope)
                BottomControlsSlot(
                    viewModel = viewModel,
                    settingsViewModel = settingsViewModel,
                    micConnectedFlow = micConnectedFlow,
                    micCapturingFlow = micCapturingFlow,
                    onStatusClick = onStatusClick,
                    onMicToggle = onMicToggle,
                    onVideoToggle = onVideoToggle,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 24.dp)
                )

                // Video Preview Overlay (isolated scope so 1 FPS frames don't recompose chat)
                VideoPreviewSlot(
                    viewModel = viewModel,
                    settingsViewModel = settingsViewModel,
                    onVideoToggle = onVideoToggle,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 80.dp, end = 16.dp) // Below TopAppBar
                )

                // Overlays & Game Dialogs (isolated scope)
                OverlaysSlot(
                    viewModel = viewModel,
                    innerPadding = innerPadding,
                    onMicToggle = onMicToggle
                )

                // Full Screen Image Overlay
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
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = stringResource(R.string.content_desc_close),
                                    tint = Color.White
                                )
                            }
                        }
                    }
                }

                // Warmup Indicator (isolated scope)
                WarmupOverlaySlot(viewModel = viewModel)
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

@Composable
private fun InterruptFabSlot(
    viewModel: ChatViewModel,
    onInterrupt: () -> Unit
) {
    val isInterruptVisible by viewModel.isInterruptFabVisible.collectAsStateWithLifecycle()
    if (isInterruptVisible) {
        FloatingActionButton(
            onClick = onInterrupt,
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        ) {
            Icon(
                Icons.Default.Close,
                contentDescription = stringResource(R.string.content_desc_interrupt)
            )
        }
    }
}

@Composable
private fun ChatContentSlot(
    viewModel: ChatViewModel,
    innerPadding: PaddingValues,
    onImageClick: (String) -> Unit
) {
    val messages by viewModel.messageList.collectAsStateWithLifecycle()
    val partialSpeechResult by viewModel.partialSpeechResult.collectAsStateWithLifecycle()

    ChatScreen(
        messages = messages,
        partialSpeechResult = partialSpeechResult,
        onImageClick = onImageClick,
        modifier = Modifier.padding(innerPadding),
        bottomPadding = 90.dp // Extra space for StatusCapsule to prevent overlap
    )
}

@Composable
private fun BottomControlsSlot(
    viewModel: ChatViewModel,
    settingsViewModel: SettingsViewModel,
    micConnectedFlow: StateFlow<Boolean>,
    micCapturingFlow: StateFlow<Boolean>,
    onStatusClick: () -> Unit,
    onMicToggle: () -> Unit,
    onVideoToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val statusText by viewModel.statusText.collectAsStateWithLifecycle()
    val userWantsMicOn by viewModel.userWantsMicOn.collectAsStateWithLifecycle()
    val isVideoStreamActive by viewModel.isVideoStreamActive.collectAsStateWithLifecycle()
    val settingsState by settingsViewModel.settingsState.collectAsStateWithLifecycle()
    val micConnected by micConnectedFlow.collectAsStateWithLifecycle()
    val micCapturing by micCapturingFlow.collectAsStateWithLifecycle()

    val isGoogleProvider = settingsState.apiProvider.contains("GOOGLE", ignoreCase = true)

    val isSpeaking = statusText.contains("Speaking", ignoreCase = true) ||
        statusText.contains("Sprechen", ignoreCase = true) ||
        statusText.contains("Tap to interrupt", ignoreCase = true)
    val isListening = statusText.contains("Listening", ignoreCase = true) ||
        statusText.contains("Zuhören", ignoreCase = true)
    val isThinking = statusText.contains("Thinking", ignoreCase = true) ||
        statusText.contains("Denken", ignoreCase = true)
    val isRobotSpeakingOrThinking = isSpeaking || isThinking

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StatusCapsule(
            statusText = statusText,
            isSpeaking = isSpeaking,
            isListening = isListening,
            onClick = onStatusClick
        )

        if (statusText.isNotEmpty()) {
            MicrophoneButton(
                userWantsMicOn = userWantsMicOn,
                connected = micConnected,
                capturing = micCapturing,
                onClick = onMicToggle
            )
        }

        if (statusText.isNotEmpty() && isGoogleProvider) {
            VideoButton(
                isStreaming = isVideoStreamActive,
                proactiveVideo = settingsState.googleProactiveVideo &&
                    RealtimeApiProvider.usesGeminiBetaLiveApi(settingsState.model),
                isPaused = isRobotSpeakingOrThinking,
                onClick = onVideoToggle
            )
        }
    }
}

@Composable
private fun VideoPreviewSlot(
    viewModel: ChatViewModel,
    settingsViewModel: SettingsViewModel,
    onVideoToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isGoogleProvider by remember(settingsViewModel) {
        settingsViewModel.settingsState
            .map { it.apiProvider.contains("GOOGLE", ignoreCase = true) }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = settingsViewModel.settingsState.value.apiProvider.contains("GOOGLE", ignoreCase = true)
    )

    if (!isGoogleProvider) return

    val isVideoStreamActive by viewModel.isVideoStreamActive.collectAsStateWithLifecycle()
    val videoPreviewFrame by viewModel.videoPreviewFrame.collectAsStateWithLifecycle()

    VideoPreview(
        frame = videoPreviewFrame,
        isVisible = isVideoStreamActive,
        onDismiss = onVideoToggle,
        modifier = modifier
    )
}

@Composable
private fun OverlaysSlot(
    viewModel: ChatViewModel,
    innerPadding: PaddingValues,
    onMicToggle: () -> Unit
) {
    val navigationState by viewModel.navigationState.collectAsStateWithLifecycle()
    val dashboardState by viewModel.dashboardState.collectAsStateWithLifecycle()
    val quizState by viewModel.quizState.collectAsStateWithLifecycle()
    val ticTacToeState by viewModel.ticTacToeState.collectAsStateWithLifecycle()
    val memoryState by viewModel.memoryGameState.collectAsStateWithLifecycle()
    val drawingState by viewModel.drawingGameState.collectAsStateWithLifecycle()
    val melodyPlayerState by viewModel.melodyPlayerState.collectAsStateWithLifecycle()
    val directionsState by viewModel.directionsState.collectAsStateWithLifecycle()
    val faceManagementState by viewModel.faceManagementState.collectAsStateWithLifecycle()
    val eventRulesState by viewModel.eventRulesState.collectAsStateWithLifecycle()
    val perceptionSettingsState by viewModel.perceptionSettingsState.collectAsStateWithLifecycle()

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

    // 4. Games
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

    if (ticTacToeState.isVisible) {
        TicTacToeDialog(
            gameState = viewModel.ticTacToeGameState,
            onUserMove = { pos -> viewModel.onTicTacToeUserMove(pos) },
            onDismiss = { viewModel.dismissTicTacToeGame() }
        )
    }

    if (memoryState.isVisible) {
        MemoryGameDialog(
            modifier = Modifier.padding(innerPadding),
            state = memoryState,
            onCardClick = { id -> viewModel.onMemoryCardClick(id) },
            onDismiss = { viewModel.dismissMemoryGame() }
        )
    }

    if (drawingState.isVisible) {
        DrawingCanvasDialog(
            state = drawingState,
            onDrawingChanged = viewModel::onDrawingChanged,
            onClear = viewModel::clearDrawingCanvas,
            onDismiss = { viewModel.dismissDrawingGame() }
        )
    }

    if (melodyPlayerState.isVisible) {
        MelodyPlayerDialog(
            state = melodyPlayerState,
            onDismiss = { viewModel.dismissMelodyPlayer() }
        )
    }

    if (directionsState.isVisible) {
        DirectionsOverlay(
            modifier = Modifier.padding(innerPadding),
            state = directionsState,
            onSelectRoute = viewModel::selectDirectionsRoute,
            onDismiss = viewModel::dismissDirections
        )
    }
}

@Composable
private fun WarmupOverlaySlot(viewModel: ChatViewModel) {
    val isWarmingUp by viewModel.isWarmingUp.collectAsStateWithLifecycle()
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
