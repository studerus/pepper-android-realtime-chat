package ch.fhnw.pepper_realtime.ui.compose.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ch.fhnw.pepper_realtime.manager.ApiKeyManager
import ch.fhnw.pepper_realtime.manager.ConversationLanguage
import ch.fhnw.pepper_realtime.manager.SettingsRepository
import ch.fhnw.pepper_realtime.network.RealtimeApiProvider
import ch.fhnw.pepper_realtime.network.GEMINI_38_LIVE_MODEL
import ch.fhnw.pepper_realtime.network.GEMINI_4_LIVE_MODEL
import ch.fhnw.pepper_realtime.network.GEMINI_LIVE_1_MODEL
import ch.fhnw.pepper_realtime.network.XAI_FAST_MODEL
import ch.fhnw.pepper_realtime.network.XAI_VOICE_3_MODEL
import ch.fhnw.pepper_realtime.network.XAI_THINK_FAST_1_MODEL
import ch.fhnw.pepper_realtime.network.XAI_THINK_FAST_2_MODEL
import ch.fhnw.pepper_realtime.tools.ToolRegistry
import ch.fhnw.pepper_realtime.ui.compose.ChatTheme
import ch.fhnw.pepper_realtime.ui.settings.SettingsViewModel

private val OPEN_AI_MODELS = listOf(
    "gpt-realtime-2.1",
    "gpt-realtime-2.1-mini",
    "gpt-realtime-2",
    "gpt-realtime-1.5",
    "gpt-realtime",
    "gpt-realtime-mini",
    "gpt-4o-realtime-preview",
    "gpt-4o-mini-realtime-preview"
)

private val XAI_MODELS = listOf(
    XAI_VOICE_3_MODEL,
    XAI_THINK_FAST_2_MODEL,
    XAI_THINK_FAST_1_MODEL,
    XAI_FAST_MODEL
)

// Google Live API requires models/ prefix for BidiGenerateContent
private val GOOGLE_MODELS = listOf(
    GEMINI_4_LIVE_MODEL,
    GEMINI_LIVE_1_MODEL,
    GEMINI_38_LIVE_MODEL,
    "models/gemini-3.1-flash-live-preview",
    "models/gemini-2.5-flash-native-audio-preview-12-2025",
    "models/gemini-2.0-flash-live-001"
)

private val OPEN_AI_VOICES = linkedMapOf(
    "alloy" to "Neutral, balanced",
    "ash" to "Clear, precise",
    "ballad" to "Melodic, smooth",
    "cedar" to "Natural, clear",
    "coral" to "Warm, friendly",
    "echo" to "Resonant, deep",
    "marin" to "Natural, clear",
    "sage" to "Calm, thoughtful",
    "shimmer" to "Bright, energetic",
    "verse" to "Versatile, expressive"
)

private val XAI_VOICES = linkedMapOf(
    "eve" to "Female",
    "ara" to "Female",
    "rex" to "Male",
    "sal" to "Male",
    "leo" to "Male"
)

private val GOOGLE_VOICES = linkedMapOf(
    "Zephyr" to "Bright",
    "Puck" to "Upbeat",
    "Charon" to "Informative",
    "Kore" to "Firm",
    "Fenrir" to "Excitable",
    "Leda" to "Youthful",
    "Orus" to "Firm",
    "Aoede" to "Breezy",
    "Callirrhoe" to "Easy-going",
    "Autonoe" to "Bright",
    "Enceladus" to "Breathy",
    "Iapetus" to "Clear",
    "Umbriel" to "Easy-going",
    "Algieba" to "Smooth",
    "Despina" to "Smooth",
    "Erinome" to "Clear",
    "Algenib" to "Gravelly",
    "Rasalgethi" to "Informative",
    "Laomedeia" to "Upbeat",
    "Achernar" to "Soft",
    "Alnilam" to "Firm",
    "Schedar" to "Even",
    "Gacrux" to "Mature",
    "Pulcherrima" to "Forward",
    "Achird" to "Friendly",
    "Zubenelgenubi" to "Casual",
    "Vindemiatrix" to "Gentle",
    "Sadachbia" to "Lively",
    "Sadaltager" to "Knowledgeable",
    "Sulafat" to "Warm"
)

private val AUDIO_INPUT_MODES = listOf("Direct Audio", "Azure Speech")
private val TRANSCRIPTION_MODELS = listOf(
    "gpt-transcribe",
    "gpt-4o-transcribe",
    "gpt-4o-mini-transcribe",
    "gpt-4o-transcribe-diarize",
    "whisper-1"
)
private val TURN_DETECTION_TYPES = listOf("Server VAD", "Semantic VAD")
private val EAGERNESS_LEVELS = listOf("Auto (Medium)", "Low (Max 8s)", "Medium (Max 4s)", "High (Max 2s)")
private val NOISE_REDUCTION_TYPES = listOf("Off", "Near Field", "Far Field")
private val GOOGLE_THINKING_LEVELS = listOf("minimal", "low", "medium", "high")
private val OPENAI_REASONING_EFFORT_LEVELS = listOf("minimal", "low", "medium", "high", "xhigh")

/**
 * Main Settings Screen composable that replaces view_settings.xml
 */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    apiKeyManager: ApiKeyManager,
    toolRegistry: ToolRegistry,
    onSettingsChanged: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Collect settings state from ViewModel
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()
    
    // Local state for text fields - changes are applied immediately to ViewModel (batched)
    var systemPrompt by remember(settings.systemPrompt) { mutableStateOf(settings.systemPrompt) }
    var localContext by remember(settings.localContext) { mutableStateOf(settings.localContext) }
    var transcriptionPrompt by remember(settings.transcriptionPrompt) { mutableStateOf(settings.transcriptionPrompt) }
    var idleTimeoutText by remember(settings.idleTimeout) { mutableStateOf(settings.idleTimeout?.toString() ?: "") }
    var enabledTools by remember(settings.enabledTools) { mutableStateOf(settings.enabledTools) }
    
    // Apply text field changes immediately when they change (ViewModel batches them)
    LaunchedEffect(systemPrompt) { viewModel.setSystemPrompt(systemPrompt) }
    LaunchedEffect(localContext) { viewModel.setLocalContext(localContext) }
    LaunchedEffect(transcriptionPrompt) { viewModel.setTranscriptionPrompt(transcriptionPrompt) }
    LaunchedEffect(enabledTools) { viewModel.setEnabledTools(enabledTools) }
    
    // Derived values
    val isRealtimeMode = settings.audioInputMode == SettingsRepository.MODE_REALTIME_API
    val isServerVad = settings.turnDetectionType == "server_vad"
    val isXaiProvider = settings.apiProvider == RealtimeApiProvider.XAI.name
    val isGoogleProvider = settings.apiProvider == RealtimeApiProvider.GOOGLE_GEMINI.name
    val isGemini31 = RealtimeApiProvider.isGemini31Model(settings.model)
    val isGemini38Live = RealtimeApiProvider.isGemini38LiveModel(settings.model)
    val usesBetaLiveApi = RealtimeApiProvider.usesGeminiBetaLiveApi(settings.model)
    
    val models = when {
        isGoogleProvider -> GOOGLE_MODELS
        isXaiProvider -> XAI_MODELS
        else -> OPEN_AI_MODELS
    }
    // Dynamic voice map based on provider
    val voices = when {
        isGoogleProvider -> GOOGLE_VOICES
        isXaiProvider -> XAI_VOICES
        else -> OPEN_AI_VOICES
    }
    val configuredProviders = remember { apiKeyManager.getConfiguredProviders() }
    val languages = remember { SettingsRepository.getAvailableLanguages() }
    val audioInputModes = AUDIO_INPUT_MODES
    val transcriptionModels = TRANSCRIPTION_MODELS
    val turnDetectionTypes = TURN_DETECTION_TYPES
    val eagernessLevels = EAGERNESS_LEVELS
    val noiseReductionTypes = NOISE_REDUCTION_TYPES
    
    // Helper to get provider display name
    fun getProviderDisplayName(providerName: String): String {
        return try {
            RealtimeApiProvider.valueOf(providerName).getDisplayName()
        } catch (e: IllegalArgumentException) {
            providerName
        }
    }
    
    // Helper to get provider enum name from display name
    fun getProviderEnumName(displayName: String): String {
        return configuredProviders.find { it.getDisplayName() == displayName }?.name ?: displayName
    }
    
    // Note: Text field changes are now applied immediately via LaunchedEffect above
    // commitChanges() is called from MainScreen when drawer closes
    
    var showResetDialog by remember { mutableStateOf(false) }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Reset Settings") },
            text = { Text("Reset all settings to their default values? API keys will not be affected. The session will restart.") },
            confirmButton = {
                TextButton(onClick = {
                    showResetDialog = false
                    viewModel.resetToDefaults()
                }) {
                    Text("Reset", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    ChatTheme {
        Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            // Header
            Text(
                text = "⚙️ Settings",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 16.dp)
            )
            
            // Volume - apply immediately (at top for quick access)
            SettingsSlider(
                label = "Volume",
                value = settings.volume.toFloat(),
                onValueChange = { viewModel.setVolume(it.toInt()) },
                valueRange = 0f..100f,
                valueDisplay = "${settings.volume}%"
            )
            
            SettingsDropdown(
                label = "Preferred Conversation Language",
                options = ConversationLanguage.entries.map { it.displayName },
                selectedOption = ConversationLanguage
                    .fromCode(settings.preferredConversationLanguage).displayName,
                onOptionSelected = { name ->
                    ConversationLanguage.entries
                        .find { it.displayName == name }?.let { viewModel.setPreferredConversationLanguage(it.code) }
                }
            )

            // System Prompt
            ExpandableSettingsCard(title = "System Prompt") {
                OutlinedTextField(
                    value = systemPrompt,
                    onValueChange = { systemPrompt = it },
                    placeholder = { Text("e.g., You are a helpful assistant.", color = Color.Gray) },
                    singleLine = false,
                    minLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Local Context (deployment-specific location / lab / default origin)
            ExpandableSettingsCard(title = "Local Context (Location, Lab, …)") {
                OutlinedTextField(
                    value = localContext,
                    onValueChange = { localContext = it },
                    placeholder = {
                        Text(
                            "Optional deployment context, e.g. robot location and default starting point for directions/weather.",
                            color = Color.Gray
                        )
                    },
                    singleLine = false,
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            
            // API Provider - directly before Model selection
            if (configuredProviders.isNotEmpty()) {
                SettingsSegmentedButton(
                    label = "API Provider",
                    options = configuredProviders.map { it.getDisplayName() },
                    selectedOption = getProviderDisplayName(settings.apiProvider),
                    onOptionSelected = { displayName ->
                        viewModel.setApiProvider(getProviderEnumName(displayName))
                    }
                )
            }

            // Model - apply immediately
            SettingsDropdown(
                label = "Model",
                options = models,
                selectedOption = settings.model,
                onOptionSelected = { viewModel.setModel(it) }
            )

            // Thinking depth directly below Model selection (provider- & model-aware)
            if (isGoogleProvider) {
                if (isGemini31 || usesBetaLiveApi) {
                    SettingsDropdown(
                        label = "Thinking Level",
                        options = GOOGLE_THINKING_LEVELS,
                        selectedOption = settings.googleThinkingLevel,
                        onOptionSelected = { viewModel.setGoogleThinkingLevel(it) }
                    )
                } else if (!isGemini38Live) {
                    // Gemini 2.5: thinkingBudget slider
                    SettingsSlider(
                        label = "Thinking Budget",
                        value = settings.googleThinkingBudget.toFloat(),
                        onValueChange = { viewModel.setGoogleThinkingBudget(it.toInt()) },
                        valueRange = 0f..8192f,
                        valueDisplay = if (settings.googleThinkingBudget == 0) "Off" else "${settings.googleThinkingBudget} tokens"
                    )
                }
            } else if (!isXaiProvider && RealtimeApiProvider.isOpenAiReasoningModel(settings.model)) {
                SettingsDropdown(
                    label = "Reasoning Effort",
                    options = OPENAI_REASONING_EFFORT_LEVELS,
                    selectedOption = settings.openAiReasoningEffort,
                    onOptionSelected = { viewModel.setOpenAiReasoningEffort(it) }
                )
            }
            
            // Voice - apply immediately (with descriptions)
            SettingsVoiceDropdown(
                label = "Voice",
                voices = voices,
                selectedVoice = if (isXaiProvider) settings.voice.lowercase() else settings.voice,
                onVoiceSelected = { viewModel.setVoice(it) }
            )
            
            // Speed and Temperature - not supported by Google Live API or x.ai Voice Agent
            if (!isGoogleProvider && !isXaiProvider) {
                SettingsSlider(
                    label = "Speech Speed",
                    value = settings.speedProgress.toFloat(),
                    onValueChange = { viewModel.setSpeedProgress(it.toInt()) },
                    valueRange = 25f..150f,
                    valueDisplay = "%.2fx".format(settings.speedProgress / 100f)
                )
                
                SettingsSlider(
                    label = "Temperature",
                    value = settings.temperatureProgress.toFloat(),
                    onValueChange = { viewModel.setTemperatureProgress(it.toInt()) },
                    valueRange = 0f..100f,
                    valueDisplay = "%.2f".format(0.6f + (settings.temperatureProgress / 100f) * 0.6f)
                )
            }
            
            // Audio Input Mode - apply immediately
            SettingsSegmentedButton(
                label = "Audio Input",
                options = audioInputModes,
                selectedOption = if (isRealtimeMode) audioInputModes[0] else audioInputModes[1],
                onOptionSelected = { 
                    val newMode = if (it == audioInputModes[0]) 
                        SettingsRepository.MODE_REALTIME_API 
                    else 
                        SettingsRepository.MODE_AZURE_SPEECH
                    viewModel.setAudioInputMode(newMode)
                }
            )
            
            // Azure Speech Settings (shown when Azure mode selected)
            if (!isRealtimeMode) {
                SettingsSectionHeader(title = "Azure Speech Settings")
                
                SettingsDropdown(
                    label = "Speech Language",
                    options = languages.map { it.displayName },
                    selectedOption = languages.find { it.code == settings.language }?.displayName ?: "",
                    onOptionSelected = { name ->
                        languages.find { it.displayName == name }?.let { 
                            viewModel.setLanguage(it.code)
                        }
                    }
                )
                
                SettingsSlider(
                    label = "Silence Timeout (ms)",
                    value = settings.silenceTimeout.toFloat(),
                    onValueChange = { viewModel.setSilenceTimeout(it.toInt()) },
                    valueRange = 0f..2000f,
                    valueDisplay = "${settings.silenceTimeout}ms"
                )
                
                val confidencePercent = (settings.confidenceThreshold * 100).toInt()
                SettingsSlider(
                    label = "ASR Confidence Threshold",
                    value = confidencePercent.toFloat(),
                    onValueChange = { viewModel.setConfidenceThreshold(it.toInt() / 100f) },
                    valueRange = 0f..100f,
                    valueDisplay = "$confidencePercent%"
                )
            }
            
            // Realtime API Settings (shown when Realtime mode selected)
            if (isRealtimeMode) {
                if (isGoogleProvider) {
                    // Google Live API Settings
                    SettingsSectionHeader(title = "Google Live API Settings")
                    
                    // VAD Sensitivity settings
                    val sensitivityOptions = listOf("LOW", "HIGH")
                    
                    SettingsSegmentedButton(
                        label = "Start of Speech Sensitivity",
                        options = sensitivityOptions,
                        selectedOption = settings.googleStartSensitivity,
                        onOptionSelected = { viewModel.setGoogleStartSensitivity(it) }
                    )
                    
                    SettingsSegmentedButton(
                        label = "End of Speech Sensitivity",
                        options = sensitivityOptions,
                        selectedOption = settings.googleEndSensitivity,
                        onOptionSelected = { viewModel.setGoogleEndSensitivity(it) }
                    )
                    
                    SettingsSlider(
                        label = "Prefix Padding",
                        value = settings.googlePrefixPaddingMs.toFloat(),
                        onValueChange = { viewModel.setGooglePrefixPaddingMs(it.toInt()) },
                        valueRange = 0f..500f,
                        valueDisplay = "${settings.googlePrefixPaddingMs} ms"
                    )
                    
                    SettingsSlider(
                        label = "Silence Duration",
                        value = settings.googleSilenceDurationMs.toFloat(),
                        onValueChange = { viewModel.setGoogleSilenceDurationMs(it.toInt()) },
                        valueRange = 100f..2000f,
                        valueDisplay = "${settings.googleSilenceDurationMs} ms"
                    )

                    // Proactive Audio - not supported in Gemini 3.1
                    if (usesBetaLiveApi) {
                        SettingsSwitch(
                            label = "Proactive Video",
                            description = "Let Gemini speak about visual changes while the camera is streaming",
                            checked = settings.googleProactiveVideo,
                            onCheckedChange = viewModel::setGoogleProactiveVideo
                        )
                    } else if (!isGemini31) {
                        SettingsSwitch(
                            label = "Proactive Audio",
                            description = "Allow Gemini to decide not to respond when content is not relevant",
                            checked = settings.googleProactiveAudio,
                            onCheckedChange = { viewModel.setGoogleProactiveAudio(it) }
                        )
                    }
                    
                    // Show Thinking - only Gemini 2.5 Live streams text thought summaries
                    if (!isGemini31 && !isGemini38Live && !usesBetaLiveApi) SettingsSwitch(
                        label = "Show Thinking",
                        description = "Display AI thinking traces in chat (requires Thinking Budget > 0)",
                        checked = settings.googleShowThinking,
                        onCheckedChange = { viewModel.setGoogleShowThinking(it) }
                    )
                    
                    SettingsSwitch(
                        label = "Long Sessions",
                        description = "Enable context compression for unlimited session length (default: 15min audio, 2min video)",
                        checked = settings.googleContextCompression,
                        onCheckedChange = { viewModel.setGoogleContextCompression(it) }
                    )
                } else if (isXaiProvider) {
                    // x.ai Voice Agent Settings
                    SettingsSectionHeader(title = "x.ai Voice Agent Settings")

                    SettingsSlider(
                        label = "VAD Activation Threshold",
                        value = settings.vadThreshold.coerceIn(0.1f, 0.9f),
                        onValueChange = { viewModel.setVadThreshold(it) },
                        valueRange = 0.1f..0.9f,
                        valueDisplay = "%.2f".format(settings.vadThreshold.coerceIn(0.1f, 0.9f))
                    )

                    SettingsSlider(
                        label = "Prefix Padding",
                        value = settings.prefixPadding.toFloat(),
                        onValueChange = { viewModel.setPrefixPadding(it.toInt()) },
                        valueRange = 0f..1000f,
                        valueDisplay = "${settings.prefixPadding} ms"
                    )

                    SettingsSlider(
                        label = "Silence Duration",
                        value = settings.silenceDuration.toFloat(),
                        onValueChange = { viewModel.setSilenceDuration(it.toInt()) },
                        valueRange = 200f..2000f,
                        valueDisplay = "${settings.silenceDuration} ms"
                    )
                } else {
                    // OpenAI Realtime API Settings
                    SettingsSectionHeader(title = "Voice API Settings")

                    SettingsDropdown(
                        label = "Transcription Model",
                        options = transcriptionModels,
                        selectedOption = settings.transcriptionModel,
                        onOptionSelected = { viewModel.setTranscriptionModel(it) }
                    )
                    
                    SettingsTextField(
                        label = "Transcription Prompt (Optional)",
                        value = transcriptionPrompt,
                        onValueChange = { transcriptionPrompt = it },
                        hint = "Keywords or guidance text",
                        singleLine = false,
                        minLines = 2
                    )
                    
                    SettingsSegmentedButton(
                        label = "Turn Detection Type",
                        options = turnDetectionTypes,
                        selectedOption = if (isServerVad) turnDetectionTypes[0] else turnDetectionTypes[1],
                        onOptionSelected = { 
                            val newType = if (it == turnDetectionTypes[0]) "server_vad" else "semantic_vad"
                            viewModel.setTurnDetectionType(newType)
                        }
                    )
                    
                    // Server VAD settings
                    if (isServerVad) {
                        SettingsSlider(
                            label = "VAD Activation Threshold",
                            value = settings.vadThreshold,
                            onValueChange = { viewModel.setVadThreshold(it) },
                            valueRange = 0f..1f,
                            valueDisplay = "%.2f".format(settings.vadThreshold)
                        )
                        
                        SettingsSlider(
                            label = "Prefix Padding",
                            value = settings.prefixPadding.toFloat(),
                            onValueChange = { viewModel.setPrefixPadding(it.toInt()) },
                            valueRange = 0f..1000f,
                            valueDisplay = "${settings.prefixPadding} ms"
                        )
                        
                        SettingsSlider(
                            label = "Silence Duration",
                            value = settings.silenceDuration.toFloat(),
                            onValueChange = { viewModel.setSilenceDuration(it.toInt()) },
                            valueRange = 200f..2000f,
                            valueDisplay = "${settings.silenceDuration} ms"
                        )
                        
                        SettingsTextField(
                            label = "Idle Timeout (ms, Optional)",
                            value = idleTimeoutText,
                            onValueChange = { text ->
                                if (text.isEmpty() || text.all { it in '0'..'9' } && text.toIntOrNull() != null) {
                                    idleTimeoutText = text
                                    viewModel.setIdleTimeout(text.toIntOrNull()?.takeIf { it > 0 })
                                }
                            },
                            hint = "Milliseconds - leave empty to disable"
                        )
                    } else {
                        // Semantic VAD settings
                        SettingsDropdown(
                            label = "Eagerness",
                            options = eagernessLevels,
                            selectedOption = when (settings.eagerness) {
                                "low" -> eagernessLevels[1]
                                "medium" -> eagernessLevels[2]
                                "high" -> eagernessLevels[3]
                                else -> eagernessLevels[0]
                            },
                            onOptionSelected = { 
                                val newEagerness = when (it) {
                                    eagernessLevels[1] -> "low"
                                    eagernessLevels[2] -> "medium"
                                    eagernessLevels[3] -> "high"
                                    else -> "auto"
                                }
                                viewModel.setEagerness(newEagerness)
                            }
                        )
                    }
                    
                    SettingsSegmentedButton(
                        label = "Noise Reduction",
                        options = noiseReductionTypes,
                        selectedOption = when (settings.noiseReduction) {
                            "near_field" -> noiseReductionTypes[1]
                            "far_field" -> noiseReductionTypes[2]
                            else -> noiseReductionTypes[0]
                        },
                        onOptionSelected = { 
                            val newReduction = when (it) {
                                noiseReductionTypes[1] -> "near_field"
                                noiseReductionTypes[2] -> "far_field"
                                else -> "off"
                            }
                            viewModel.setNoiseReduction(newReduction)
                        }
                    )
                }
            }
            
            // Function Calls Section
            SettingsSectionHeader(title = "Function Calls")
            
            Text(
                text = "Select which tools the AI can use during conversations",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            
            ToolsSection(
                enabledTools = enabledTools,
                onToolToggled = { toolName, enabled ->
                    enabledTools = if (enabled) {
                        enabledTools + toolName
                    } else {
                        enabledTools - toolName
                    }
                },
                apiKeyManager = apiKeyManager,
                toolRegistry = toolRegistry,
                isGoogleProvider = isGoogleProvider,
                googleSearchEnabled = settings.googleSearchGrounding,
                onGoogleSearchToggled = { viewModel.setGoogleSearchGrounding(it) },
                isXaiProvider = isXaiProvider,
                xaiWebSearchEnabled = settings.xaiWebSearch,
                onXaiWebSearchToggled = { viewModel.setXaiWebSearch(it) },
                xaiXSearchEnabled = settings.xaiXSearch,
                onXaiXSearchToggled = { viewModel.setXaiXSearch(it) }
            )

            Spacer(modifier = Modifier.height(24.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(16.dp))

            OutlinedButton(
                onClick = { showResetDialog = true },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                )
            ) {
                Text("Reset All Settings to Defaults")
            }

            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

@Composable
private fun ToolsSection(
    enabledTools: Set<String>,
    onToolToggled: (String, Boolean) -> Unit,
    apiKeyManager: ApiKeyManager,
    toolRegistry: ToolRegistry,
    isGoogleProvider: Boolean = false,
    googleSearchEnabled: Boolean = true,
    onGoogleSearchToggled: (Boolean) -> Unit = {},
    isXaiProvider: Boolean = false,
    xaiWebSearchEnabled: Boolean = true,
    onXaiWebSearchToggled: (Boolean) -> Unit = {},
    xaiXSearchEnabled: Boolean = true,
    onXaiXSearchToggled: (Boolean) -> Unit = {}
) {
    val toolNames = remember(toolRegistry) { toolRegistry.getAllToolNames() }
    val hasServerSideTools = isGoogleProvider || isXaiProvider
    
    Column {
        // Server-side tools (API-specific)
        if (hasServerSideTools) {
            Text(
                text = "Server-Side Tools",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(vertical = 8.dp)
            )
            
            if (isGoogleProvider) {
                ToolSettingItem(
                    toolName = "Google Search",
                    description = "Ground responses with real-time web search for improved accuracy",
                    isEnabled = googleSearchEnabled,
                    onToggle = onGoogleSearchToggled,
                    apiKeyRequired = null,
                    isApiKeyAvailable = true
                )
            }
            
            if (isXaiProvider) {
                ToolSettingItem(
                    toolName = "Web Search",
                    description = "Search the web for real-time information",
                    isEnabled = xaiWebSearchEnabled,
                    onToggle = onXaiWebSearchToggled,
                    apiKeyRequired = null,
                    isApiKeyAvailable = true
                )
                
                ToolSettingItem(
                    toolName = "X Search",
                    description = "Search X/Twitter posts for latest discussions and news",
                    isEnabled = xaiXSearchEnabled,
                    onToggle = onXaiXSearchToggled,
                    apiKeyRequired = null,
                    isApiKeyAvailable = true
                )
            }
            
            Spacer(modifier = Modifier.height(16.dp))
            
            Text(
                text = "Client-Side Tools",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        }
        
        // Regular client-side tools
        val searchOverrideNotice = when {
            isGoogleProvider && googleSearchEnabled -> "Handled by Google Search"
            isXaiProvider && xaiWebSearchEnabled -> "Handled by Web Search"
            else -> null
        }

        toolNames.forEach { toolName ->
            val tool = remember(toolName) { toolRegistry.getOrCreateTool(toolName) }
            val description = remember(tool) {
                tool?.getDefinition()?.optString("description", "No description available")
                    ?: "Tool not available"
            }
            
            val (apiKeyRequired, isApiKeyAvailable) = remember(toolName) {
                when (toolName) {
                    "analyze_vision" -> "Groq" to apiKeyManager.isVisionAnalysisAvailable()
                    "search_internet" -> "Google" to apiKeyManager.isInternetSearchAvailable()
                    "get_directions" -> "Google Maps" to apiKeyManager.isDirectionsAvailable()
                    "get_weather" -> "OpenWeatherMap" to apiKeyManager.isWeatherAvailable()
                    "play_youtube_video" -> "YouTube" to apiKeyManager.isYouTubeAvailable()
                    else -> null to true
                }
            }
            
            ToolSettingItem(
                toolName = toolName,
                description = description,
                isEnabled = enabledTools.contains(toolName),
                onToggle = { onToolToggled(toolName, it) },
                apiKeyRequired = apiKeyRequired,
                isApiKeyAvailable = isApiKeyAvailable,
                overrideNotice = if (toolName == "search_internet") searchOverrideNotice else null
            )
        }
    }
}
