# Pepper Realtime AI Assistant

[![Android CI](https://github.com/studerus/pepper-android-realtime-chat/actions/workflows/android-ci.yml/badge.svg)](https://github.com/studerus/pepper-android-realtime-chat/actions/workflows/android-ci.yml)

A multimodal AI system for the Pepper robot powered by advanced speech-to-speech AI models (OpenAI Realtime API, Google Gemini Live, x.ai Grok). It enables natural interactions through voice, touch, vision, and movement, with advanced function calling for robot control (navigation, gestures, animations), information tools (search, weather), and interactive tablet activities (quizzes, memory games, tic-tac-toe, drawing game).

<p align="center">
  <a href="https://www.youtube.com/watch?v=qgT8SUdD-wQ">
    <img src="https://img.youtube.com/vi/qgT8SUdD-wQ/maxresdefault.jpg" alt="Pepper Realtime AI Assistant Demo Video" width="70%">
  </a>
  <br>
  <em>▶️ Watch the demo video – Pepper robot engaging in natural conversation with advanced AI capabilities</em>
</p>

> **📄 Published at HRI 2026** — This framework was presented at the 21st ACM/IEEE International Conference on Human-Robot Interaction (HRI '26) in Edinburgh, Scotland. Read the paper: [https://doi.org/10.1145/3757279.3788808](https://doi.org/10.1145/3757279.3788808)

## 📑 Table of Contents

- [Screenshots](#-screenshots)
- [Features](#-features)
- [Technology Stack](#️-technology-stack)
- [Quick Start](#-quick-start)
  - [Requirements](#requirements)
  - [Clone and Configure](#1-clone-and-configure)
  - [Configure API Keys](#2-configure-api-keys)
  - [Build Your Flavor](#3-build-your-flavor)
  - [Open in Android Studio](#4-open-in-android-studio)
  - [Connect to Pepper and Deploy](#5-connect-to-pepper-and-deploy)
  - [Install Standalone Version](#6-install-standalone-version-on-android-device)
  - [Setup Face Recognition (Optional)](#7-setup-face-recognition-optional)
- [API Key Setup](#-api-key-setup)
- [Security & Privacy](#-security--privacy)
- [Usage](#-usage)
  - [Basic Operation](#basic-operation)
  - [Available Voice Commands](#available-voice-commands)
  - [Settings Access](#settings-access)
  - [Available Settings](#available-settings)
  - [Customizing the System Prompt](#customizing-the-system-prompt)
- [Core Features & System Capabilities](#core-features)
  - [Voice Input & Language System](#voice-input)
  - [Interruption Handling System](#interruption-handling)
  - [Advanced Chat Interface](#advanced-chat)
  - [Human Perception Dashboard](#human-perception)
  - [Event-Based Rule System](#event-rules)
  - [Touch Interaction](#touch-interaction)
  - [Navigation Workflow](#navigation-workflow)
  - [Map Visualization](#map-visualization)
  - [Intelligent Obstacle Analysis](#obstacle-analysis)
- [Interactive Entertainment](#interactive-entertainment)
  - [Quiz Game](#quiz-game)
  - [Tic Tac Toe Game](#tic-tac-toe)
  - [Memory Game](#memory-game)
  - [Drawing Game](#drawing-game)
  - [Melody Player](#melody-player)
- [Architecture](#-architecture)
- [Development](#-development)
- [Troubleshooting](#-troubleshooting)
  - [Pepper Tablet Performance Optimization](#pepper-tablet-performance-optimization)
- [Contributing](#-contributing)
- [Citation](#-citation)
- [License](#-license)
- [Acknowledgments](#-acknowledgments)

## 📸 Screenshots

<table>
  <tr>
    <td width="33%" valign="top">
      <img src="screenshots/chat-function-cards.png" alt="Chat with Function Cards" width="100%">
      <strong>Interactive Function Cards</strong><br>
      Expandable tool execution details with arguments and results
    </td>
    <td width="33%" valign="top">
      <img src="screenshots/settings-panel.png" alt="Settings Panel" width="100%">
      <strong>Settings Panel</strong><br>
      Configure API providers, system prompt, language settings, audio modes, and feature toggles
    </td>
    <td width="33%" valign="top">
      <img src="screenshots/event-card.png" alt="Event Card in Chat" width="100%">
      <strong>Event Card in Chat</strong><br>
      Expandable cards showing triggered events with details and AI response
    </td>
  </tr>
  <tr>
    <td width="33%" valign="top">
      <img src="screenshots/perception-dashboard.png" alt="Human Perception Dashboard" width="100%">
      <strong>Perception Dashboard - Live</strong><br>
      Real-time human detection with tracking duration and gaze status
    </td>
    <td width="33%" valign="top">
      <img src="screenshots/perception-radar.png" alt="Perception Radar View" width="100%">
      <strong>Perception Dashboard - Radar</strong><br>
      Radar view showing tracked people with distance and gaze direction
    </td>
    <td width="33%" valign="top">
      <img src="screenshots/event-rules.png" alt="Event Rules Editor" width="100%">
      <strong>Event Rules Editor</strong><br>
      Create rules with conditions to trigger AI responses on perception events
    </td>
  </tr>
  <tr>
    <td width="33%" valign="top">
      <img src="screenshots/vision-analysis.png" alt="Vision Analysis - Ceiling Detection" width="100%">
      <strong>Vision Analysis - Step 1</strong><br>
      Robot aligns its head and captures an image using analyze_vision with look_at
    </td>
    <td width="33%" valign="top">
      <img src="screenshots/vision-analysis2.png" alt="Vision Analysis - Detailed Description" width="100%">
      <strong>Vision Analysis - Step 2</strong><br>
      AI analyzes captured image and provides detailed description
    </td>
    <td width="33%" valign="top">
      <img src="screenshots/navigation-map-overlay.png" alt="Navigation Map" width="100%">
      <strong>Navigation Map Overlay</strong><br>
      Real-time map preview with saved locations
    </td>
  </tr>
  <tr>
    <td width="33%" valign="top">
      <img src="screenshots/tic-tac-toe-dialog.png" alt="Tic-Tac-Toe Game" width="100%">
      <strong>Tic-Tac-Toe Game</strong><br>
      Interactive Tic-Tac-Toe with touchscreen moves and voice commentary
    </td>
    <td width="33%" valign="top">
      <img src="screenshots/quiz.png" alt="Quiz Game" width="100%">
      <strong>Quiz Game</strong><br>
      Interactive quiz with multiple choice answers created on the fly by the AI
    </td>
    <td width="33%" valign="top">
      <img src="screenshots/memory-game.png" alt="Memory Game" width="100%">
      <strong>Memory Game</strong><br>
      Interactive memory card game on tablet with three difficulty levels
    </td>
  </tr>
  <tr>
    <td width="33%" valign="top">
      <img src="screenshots/drawing-canvas.png" alt="Drawing Canvas" width="100%">
      <strong>Drawing Canvas</strong><br>
      Freehand drawing with colors and stroke sizes. AI can guess what you drew.
    </td>
    <td width="33%" valign="top">
      <img src="screenshots/play-melody.png" alt="Melody Player" width="100%">
      <strong>Melody Player</strong><br>
      Animated music visualization with progress indicator
    </td>
    <td width="33%" valign="top">
      <img src="screenshots/youtube.png" alt="YouTube Player" width="100%">
      <strong>YouTube Player</strong><br>
      Search and play YouTube videos via voice commands
    </td>
  </tr>
</table>

## ✨ Features

- **Real-time Voice Chat** - Natural conversations powered by speech-to-speech (S2S) AI models:
  - **OpenAI** - gpt-realtime-2.1, gpt-realtime-2.1-mini, gpt-realtime-2 (GPT-5-class reasoning models with configurable effort levels), gpt-realtime-1.5, gpt-realtime, gpt-realtime-mini, gpt-4o-realtime-preview, gpt-4o-mini-realtime-preview
  - **Azure OpenAI** - Same models with network-level isolation and customer-managed encryption for enterprise compliance
  - **x.ai** - grok-voice-3.0 (default for new configurations), grok-voice-think-fast-2.0, grok-voice-think-fast-1.0, grok-voice-fast-1.0 via the Voice Agent API with native web/X search
  - **Google** - gemini-live-1, gemini-4-live (default for new configurations), gemini-3.8-live, gemini-3.1-flash-live-preview, gemini-2.5-flash-native-audio-preview-12-2025, gemini-2.0-flash-live-001 via the Gemini Live API with native audio and 30 voices
- **Audio Input Modes** - Two optimized modes for voice capture:
  - **Direct Audio** - Low-latency streaming with native voice activity detection
  - **Azure Speech STT** - Speech is first transcribed to text via Azure Speech Services; performs better for regional dialects (e.g., Swiss German) and provides confidence scores that inform the AI when transcription quality may be uncertain
- **Synchronized Gestures** - Automatic body language during speech output for natural communication
- **Dual Build Flavors** - Two app variants for different use cases:
  - **Pepper Flavor** - Full robot integration with QiSDK for Pepper hardware
  - **Standalone Flavor** - Runs on any Android device for testing and development without robot hardware
- **Expressive Animations** - Rich library of robot animations triggered by voice commands (wave, bow, applause, kisses, laugh, etc.)
- **Modern Tablet UI** - Clean Jetpack Compose chat interface with interactive function cards, real-time overlays, and adaptive toolbar
- **Gaze Control** - Precise 3D head/eye positioning with duration control and automatic return
- **Vision Analysis** - Camera-based image understanding and analysis with intelligent obstacle detection
- **Live Video Streaming** - Continuous video stream (1 FPS) to Gemini Live API for real-time visual context (Google provider only)
- **Touch Interaction** - Responds to touches on head, hands, and bumpers with contextual AI reactions
- **Navigation & Mapping** - Complete room mapping and autonomous navigation system
- **Human Approach & Following** - Intelligent human detection, approaching, and continuous following
- **Human Perception Dashboard** - Real-time display of detected people with gaze direction, distance, and recognized names
- **Local Face Recognition** - On-device face identification running on Pepper's head (no cloud API needed)
- **Event-Based Rule System** - Define custom rules to automatically send context updates to AI based on perception events (person recognized, appeared, etc.)
- **Internet Search** - Real-time web search via native provider search (Google Search / x.ai Web Search) or Gemini Search Grounding (`GOOGLE_API_KEY`) for OpenAI/Azure
- **Directions & Public Transit** - Route planning, travel times, and public transport schedules via Google Maps Routes API (`GOOGLE_MAPS_API_KEY`) with a lightweight tablet overlay
- **Weather Information** - Current weather and forecasts via OpenWeatherMap API
- **Interactive Quizzes** - Dynamic quiz generation and interaction
- **Tic Tac Toe Game** - Play against the AI on the tablet with a visual board
- **Memory Game** - Card-matching game with multiple difficulty levels
- **Drawing Game** - Draw on the tablet and let the AI guess what you drew
- **Melody Player** - Play synthesized melodies like Happy Birthday

## 🛠️ Technology Stack

### Modern Development Without the Plugin
This project uses modern Android Studio versions **without** the deprecated Pepper SDK plugin. The plugin is no longer maintained and incompatible with recent Android Studio versions. Instead, we configure the project manually following the approach documented here: **[Pepper with Android Studio in 2024](https://github.com/unitedroboticsgroup-france/MyPepperApplication)**. This enables the use of the latest Android Studio versions, modern AndroidX libraries, **Kotlin** as the primary language, and the latest Gradle and build tools with improved IDE performance.

### 100% Kotlin Codebase
The entire application is written in **Kotlin**, leveraging modern language features:
- **Null Safety** - Compile-time null checks prevent NullPointerExceptions
- **Coroutines** - Structured concurrency for asynchronous operations
- **Data Classes** - Concise model definitions with automatic equals/hashCode/toString
- **Extension Functions** - Clean API extensions without inheritance
- **Hilt Dependency Injection** - Type-safe DI with KSP annotation processing
- **Jetpack Compose** - Modern declarative UI for the chat interface with LazyColumn, Material 3, and Coil image loading

**Note on API 23 (Android 6.0) Compatibility:**
Pepper v1.8 runs Android 6.0 (API Level 23). This limits some third-party libraries to older versions, as many newer releases require Android 8.0+ (API 26+) for features like `java.util.Base64` and `MethodHandle`. Despite this constraint, the project uses the latest compatible versions of all dependencies and modern development tools (Gradle 8.13, Kotlin 2.0.21, Android Studio latest).

## 🚀 Quick Start

This project supports **two build flavors** to accommodate different use cases:

- **🤖 Pepper Flavor** - Full application with all robot features (navigation, gestures, sensors, robot camera)
- **📱 Standalone Flavor** - Runs on any Android device for testing conversational AI without robot hardware

Both flavors share the same core conversational AI system but differ in hardware integration. The standalone version uses stub implementations for robot-specific features and your device's camera instead of Pepper's camera.

### Requirements

#### For Pepper Robot (Full Functionality)
- **Target Robot**: Pepper v1.8 running NAOqi OS 2.9.5
- **Required IDE**: Android Studio (latest stable version recommended)
- **Build Configuration**:
  - Gradle: `8.13`
  - Android Gradle Plugin: `8.13.0`
  - Kotlin: `2.0.21`
  - CompileSdk / TargetSdk: `35`
  - MinSdk: `23` (Android 6.0)
- **API Keys**: For full functionality, API keys for various services are required (see "Configure API Keys" section below)

#### For Standalone Mode (Testing on any Android Device)
- **Target Device**: Any Android device running Android 6.0+ (API 23+)
- **IDE**: Android Studio (latest stable version recommended)
- **Build Configuration**: Same as above
- **Purpose**: Test conversational AI, tool system, and generic features without robot hardware
- **Limitations**: Robot-specific features (navigation, gestures, camera, sensors) are simulated with log output

### Setup Steps

1. [Clone and Configure](#1-clone-and-configure)
2. [Configure API Keys](#2-configure-api-keys)
3. [Build Your Flavor](#3-build-your-flavor)
4. [Open in Android Studio](#4-open-in-android-studio)
5. [Connect to Pepper and Deploy](#5-connect-to-pepper-and-deploy) (Pepper) / [Install Standalone Version](#6-install-standalone-version-on-android-device) (Standalone)

### 1. Clone and Configure

**Option A: From ZIP file (Code Submission)**
1. Extract the ZIP file to your desired location
2. Open a terminal in the extracted project directory

**Option B: From Git (when publicly available)**
```bash
git clone https://github.com/studerus/pepper-android-realtime-chat.git
cd pepper-android-realtime-chat
```

**Create configuration file:**
- Copy `local.properties.example` to `local.properties` in the project root directory
- **Important:** If you create `local.properties` manually, you must add your Android SDK path at the top:
  ```properties
  sdk.dir=C\:\\Users\\YOUR_USERNAME\\AppData\\Local\\Android\\Sdk
  ```
  (Android Studio adds this automatically when you sync the project)

### 2. Configure API Keys

Edit `local.properties` and add your API keys. See the **[API Key Setup](#-api-key-setup)** section below for detailed instructions on obtaining these keys.

```properties
# REALTIME API PROVIDERS (Choose one or configure multiple)
OPENAI_API_KEY=your_openai_api_key_here
AZURE_OPENAI_KEY=your_azure_openai_key_here
AZURE_OPENAI_ENDPOINT=your-resource.openai.azure.com
XAI_API_KEY=your_xai_api_key_here
GOOGLE_API_KEY=your_google_api_key_here

# OPTIONAL: Additional features
AZURE_SPEECH_KEY=your_azure_speech_key_here
AZURE_SPEECH_REGION=your_azure_region
GROQ_API_KEY=your_groq_key_here
GOOGLE_MAPS_API_KEY=your_google_maps_key_here
OPENWEATHER_API_KEY=your_weather_key
YOUTUBE_API_KEY=your_youtube_api_key
```

`AZURE_OPENAI_ENDPOINT` accepts the resource hostname or its `https://` or `wss://` base URL, with or without a trailing slash. Do not include a deployment path or query string. Set `AZURE_SPEECH_REGION` to the region of your Speech resource, for example `eastus` or `westeurope`.

### 3. Build Your Flavor

**🤖 Pepper Flavor (Default)**
```bash
./gradlew assemblePepperRelease
```

Use **Release** for normal use and performance testing on Pepper's older tablet. This is the non-debuggable variant used on the robot; `minifyEnabled` is currently `false`, so it is not an R8-shrunk/optimized build. The command produces an **unsigned** APK that must be signed before installation (see Step 4 below). On Windows PowerShell, use `.\gradlew.bat` instead of `./gradlew`.

**📱 Standalone Flavor**
```bash
./gradlew assembleStandaloneDebug
```

**In Android Studio:**
- Select build flavor from: `Build` → `Select Build Variant`
- Choose `pepperRelease` for normal Pepper use (requires APK signing)
- Choose `pepperDebug` only for development/debugging on Pepper
- Choose `standaloneDebug` for testing on any device

### 4. Open in Android Studio

1. Open Android Studio (latest stable version)
2. Select **"Open"** and choose the project directory
3. Wait for Gradle sync to complete
4. The project is now ready to build and deploy

### 5. Connect to Pepper and Deploy

#### Step 1: Prepare Pepper
1. Enable **Developer Mode** on Pepper's tablet (Settings → About → Tap "Build number" 7 times)
2. Enable **USB debugging** in Developer Options
3. Ensure Pepper's tablet is connected to the **same WiFi network** as your computer

#### Step 2: Find Pepper's IP Address
1. On Pepper's tablet, swipe down to view **Notifications**
2. Look for the notification showing the IP address (e.g., `192.168.1.100`)
3. Note this IP address under "For Run/Debug Config"

#### Step 3: Connect via ADB
1. Open the **Terminal** in Android Studio (bottom toolbar)
2. Connect to Pepper (replace with Pepper's actual IP):
```bash
   adb connect 192.168.1.100
   ```
3. On Pepper's tablet, an **"Allow USB debugging?"** popup will appear - **Accept** it (may be hidden behind notifications)
4. **Verify connection:**
   ```bash
   adb devices
   # Should show: 192.168.1.100:5555    device
   ```

**⚠️ Connection Troubleshooting:**
- **"Unable to connect"**: Check firewall settings (allow port 5555) or try enabling ADB over TCP:
  ```bash
  # If you have USB access first:
  adb tcpip 5555
  adb connect 192.168.1.100
  ```
- **Device not listed**: Ensure same WiFi network, check IP address, restart ADB server (`adb kill-server && adb start-server`)
- **"Unauthorized"**: Accept the USB debugging popup on Pepper's tablet

#### Step 4: Install the Release APK (Recommended)

The following PowerShell commands reproduce the local release installation used on Pepper. Run them from the project root after connecting with ADB. They use Android SDK Build Tools `35.0.1`; adjust the SDK path/version if yours differs.

```powershell
# Build the non-debuggable Pepper release APK
.\gradlew.bat assemblePepperRelease

# Sign with the existing local debug certificate to update a debug-signed install
$apksigner = "$env:LOCALAPPDATA\Android\Sdk\build-tools\35.0.1\apksigner.bat"
& $apksigner sign --ks "$env:USERPROFILE\.android\debug.keystore" --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android --out app/build/outputs/apk/pepper/release/app-pepper-release-local.apk app/build/outputs/apk/pepper/release/app-pepper-release-unsigned.apk
& $apksigner verify app/build/outputs/apk/pepper/release/app-pepper-release-local.apk

# Install only after the build, signing and verification succeed
adb install -r app/build/outputs/apk/pepper/release/app-pepper-release-local.apk
```

Signing with a debug certificate does **not** turn the release build into a debug build. This certificate is for local testing only, not public distribution. The existing `debug.keystore` must be present and must match the certificate used for the installed app. For distribution, use your own protected release keystore or Android Studio's **Build > Generate Signed Bundle / APK** with the `pepperRelease` variant.

`adb install -r` keeps app data and settings when the package and signing certificate match. If Android reports `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, use the original signing key rather than uninstalling the app and losing its data. With multiple devices connected, add `-s <PEPPER_IP>:5555` after `adb`. Each rebuild may remove the locally signed APK; sign the new unsigned output again before installing.

**Optional Windows build workaround:** If Gradle fails with `Unable to establish loopback connection` due to Java Unix-domain sockets, set `$env:JAVA_TOOL_OPTIONS = '-Djdk.net.unixdomain.tmpdir=C:/nonexistent-codex-socket-dir'` in the build terminal and retry. Use a path that does not exist; this enables the TCP fallback used for our local build. This is not needed for normal builds.

#### Alternative: Deploy a Debug Build from Android Studio
For development only; select `pepperDebug` first. Use the signed release instructions above for normal use and performance comparisons.

1. In Android Studio's toolbar, verify that **"ARTNCORE LPT_200AR"** appears in the device dropdown
2. Click the green **Run button** (▶️) in the toolbar
3. Android Studio will build and install the app on Pepper
4. The app will start automatically on Pepper's tablet

**Note:** The ADB connection persists between sessions. You only need to reconnect if Pepper reboots or changes IP address.

**Alternative: Manual Debug APK Installation (Development Only)**
```bash
# Build the Pepper debug APK
./gradlew assemblePepperDebug

# Install via ADB (APK path: app/build/outputs/apk/pepper/debug/app-pepper-debug.apk)
adb install -r app/build/outputs/apk/pepper/debug/app-pepper-debug.apk
```

### 6. Install Standalone Version on Android Device

The standalone version allows testing the conversational AI system on any Android phone or tablet without requiring Pepper hardware.

#### Option 1: Via ADB (Recommended)
```bash
# Build the standalone APK
./gradlew assembleStandaloneDebug

# Connect your Android device via USB (USB debugging enabled in Developer Options)
adb devices
# Should show your device ID followed by "device"

# Install the APK (APK path: app/build/outputs/apk/standalone/debug/app-standalone-debug.apk)
adb install -r app/build/outputs/apk/standalone/debug/app-standalone-debug.apk
```

**⚠️ Connection Troubleshooting:**
- **Device not detected**: Install device drivers (manufacturer-specific), enable USB debugging
- **"Unauthorized"**: Accept USB debugging prompt on device, check "Always allow from this computer"
- **USB issues**: Try different USB cable/port, or use Option 2 below

#### Option 2: Manual Transfer (No USB/ADB required)
```bash
# Build the standalone APK
./gradlew assembleStandaloneDebug

# APK location: app/build/outputs/apk/standalone/debug/app-standalone-debug.apk
```

Transfer the APK to your Android device:
- Via cloud storage (Google Drive, OneDrive, etc.)
- Via email attachment  
- Via file transfer (USB in file mode)

On your Android device:
- Enable **"Install from Unknown Sources"** in Settings → Security
- Open the APK file in your file manager
- Tap **"Install"**

#### What Works in Standalone Mode
- ✅ Full conversational AI (Realtime API or Azure Speech)
- ✅ Vision analysis (uses device front camera for automatic photo capture)
- ✅ Internet search, weather, quizzes, games
- ✅ All generic tools and function calling
- ⏸️ Robot movements/gestures (simulated and logged)
- ⏸️ Navigation and mapping (simulated)
- ⏸️ Human Perception: No tracking or face recognition (requires Pepper's head server)

**Note:** The app requires camera permission for vision analysis. Grant camera access when prompted.

### 7. Setup Face Recognition (Optional)

For **local face recognition** on Pepper (identify people by name without cloud APIs), you need to deploy additional software to Pepper's head computer.

> **Note:** This is optional! The app works fully without face recognition - people will simply appear as "Unknown" in the perception dashboard.

#### Prerequisites
- Docker installed on your PC
- SSH access to Pepper (default password: `nao`)

#### Quick Setup (Windows PowerShell)

```powershell
cd tools/pepper-face-recognition
.\build.ps1
.\deploy.ps1 -PepperIP "<PEPPER_IP>"
```

The legacy shell scripts target the older dlib setup; do not use them to deploy the current OpenCV server.

#### Configure SSH Password

Add to your `local.properties`:
```properties
PEPPER_SSH_PASSWORD=nao
```

This allows the Android app to automatically start the face recognition server via SSH.

📖 **Full documentation:** See [`tools/pepper-face-recognition/README.md`](tools/pepper-face-recognition/README.md) for detailed instructions, troubleshooting, and API documentation.

## 🔑 API Key Setup

### Required APIs (Core Functionality)

**Choose one of the following speech-to-speech AI providers:**

#### Option 1: OpenAI Direct (Recommended - Easiest Setup)
1. Go to [platform.openai.com](https://platform.openai.com/)
2. Create an API key
3. That's it! The app supports all Realtime API models:
   - `gpt-realtime-2.1` (Latest GPT-5-class reasoning model with built-in vision ✅, improved speech recognition, configurable reasoning effort: `minimal`, `low`, `medium`, `high`, `xhigh`)
   - `gpt-realtime-2.1-mini` (Faster, lower-cost reasoning model with built-in vision ✅, configurable reasoning effort)
   - `gpt-realtime-2` (GPT-5-class reasoning model with built-in vision ✅, configurable reasoning effort: `minimal`, `low`, `medium`, `high`, `xhigh`)
   - `gpt-realtime-1.5` (GA model with built-in vision ✅, default for OpenAI Direct)
   - `gpt-realtime` (GA model with built-in vision ✅)
   - `gpt-realtime-mini` (Affordable GA model with built-in vision ✅)
   - `gpt-4o-realtime-preview` (Older model - requires Groq for vision)
   - `gpt-4o-mini-realtime-preview` (Older mini model - requires Groq for vision)

#### Option 2: Azure OpenAI (Enterprise Option with Privacy Benefits)
1. Go to [Azure Portal](https://portal.azure.com/)
2. Create an Azure OpenAI resource
3. Deploy one or more of the supported models:
   - `gpt-realtime-2.1` (Latest GPT-5-class reasoning model with built-in vision, improved speech recognition, configurable reasoning effort)
   - `gpt-realtime-2.1-mini` (Faster, lower-cost reasoning model with built-in vision, configurable reasoning effort)
   - `gpt-realtime-2` (GPT-5-class reasoning model with built-in vision, configurable reasoning effort)
   - `gpt-realtime-1.5` (GA model with built-in vision)
   - `gpt-realtime` (GA model with built-in vision)
   - `gpt-realtime-mini` (Affordable GA model with built-in vision)
   - `gpt-4o-realtime-preview` (Older model - requires Groq for vision)
   - `gpt-4o-mini-realtime-preview` (Older mini model - requires Groq for vision)
4. Copy your API key and endpoint

**Privacy & Compliance Advantages:**
- **Data Residency**: Data processed and stored within your chosen Azure region (EU/Switzerland available for GDPR compliance)
- **No Training on Your Data**: Microsoft guarantees that customer data is not used for model training
- **Enterprise Controls**: Role-based access control, encryption at rest and in transit, comprehensive audit logging
- **Compliance**: Supports GDPR, HIPAA, and other regulatory frameworks

#### Option 3: x.ai Grok Voice Agent API (Alternative with Native Search)
1. Go to [x.ai](https://x.ai/)
2. Create an API key
3. Uses x.ai Voice Agent models (speech-to-speech, OpenAI Realtime API compatible)
4. Add the key to `local.properties`:
   ```properties
   XAI_API_KEY=your_xai_api_key_here
   ```

**Unique Features:**
- **Model Selection**: Defaults to `grok-voice-3.0` for new configurations; existing saved selections are preserved. `grok-voice-think-fast-2.0`, `grok-voice-think-fast-1.0`, and `grok-voice-fast-1.0` remain selectable for compatibility with existing configurations. Availability of these legacy IDs depends on x.ai.
- **Grok Voice 3**: Uses the version-pinned `grok-voice-3.0` ID rather than the automatically changing `grok-voice-latest` alias. The WebSocket endpoint, session parameters and events are unchanged; see the [official Speech to Speech documentation](https://docs.x.ai/developers/model-capabilities/audio/speech-to-speech). Reasoning uses the API default; no new reasoning control is added in the app.
- **Explicit Realtime Model URL**: Uses `wss://api.x.ai/v1/realtime?model=<selected-model>`
- **Native Web Search**: Built-in web search (on by default; automatically takes precedence over client-side `search_internet`)
- **Native X Search**: Search posts on X/Twitter in real-time (configurable in settings)
- **5 Distinct Voices**: `eve`, `ara`, `rex`, `sal`, `leo`
- **100+ Languages**: Multilingual support out of the box
- **Note**: Vision analysis requires `GROQ_API_KEY` (Grok Voice Agent API doesn't support images)

#### Option 4: Google Gemini Live API (Native Audio Model)
1. Go to [Google AI Studio](https://aistudio.google.com/)
2. Create an API key
3. Uses the Gemini Live API with native audio capabilities

Select `models/gemini-live-1` under **Google Gemini → Model** to use [Gemini Live 1](https://aistudio.google.com/docs/models/gemini-live-1) with the existing `BidiGenerateContent` WebSocket. This is the turn-based model with barge-in, not Gemini Live Duplex 1. New Google configurations still default to `gemini-4-live`; saved selections and older models remain available.

**Unique Features:**
- **Native Audio Model**: End-to-end speech model (audio in, audio out) without separate STT/TTS
- **Automatic Voice Activity Detection**: Configurable start/end sensitivity, prefix padding, and silence duration
- **Incremental Context Updates**: Gemini Live 1, Gemini 4 Live and 3.8 Live receive silent updates via `clientContent` with `turnComplete=false`. In Memory, card reveals and mismatches update context without requesting speech; matching pairs and game completion request a response. Gemini 3.1 still skips silent text updates because its realtime text input always triggers a response.
- **Vision Tool Responses**: On Gemini Live 1, Gemini 4 Live, 3.8 Live and 3.1 Live, `analyze_vision` returns the captured image directly in `toolResponse.functionResponses[].parts[].inlineData`, alongside the matching tool call ID. No duplicate image frames or extra acknowledgment turn are needed. Older Gemini models retain the separate image-message path. See the [Live API tool response reference](https://ai.google.dev/api/live#bidigeneratecontenttoolresponse).
- **Thinking Settings**: Gemini Live 1 and Gemini 4 Live offer minimal (default), low, medium and high. Minimal prioritizes response latency. At higher levels the model can speak progress updates while tools run. Gemini 3.1 also offers a thinking level; Gemini 3.8 Live has no configurable level. Older models use a thinking budget. See [Thinking in the Live API](https://aistudio.google.com/docs/live-api/thinking).
- **Show Thinking**: The app offers this switch for Gemini 2.5 Live with a positive thinking budget. Gemini Live 1 does not return thought summaries.
- **Google Search Grounding**: Real-time web search for improved accuracy and reduced hallucinations (on by default; automatically takes precedence over client-side `search_internet`)
- **Proactive Audio**: Allows Gemini to proactively decide not to respond when content is not relevant (always enabled on Gemini Live 1 and Gemini 4 Live; not supported by Gemini 3.1)
- **Proactive Video** (Gemini Live 1 and Gemini 4 Live, on by default): The camera stays off until you tap the camera button in the chat. While the 1 FPS stream is on, a small speech bubble on the button means Gemini can comment on relevant visual changes without waiting for a question. Turn off Proactive Video in settings to stream without unsolicited comments; your choice is saved. Proactive responses can increase token usage.
- **Viewing while streaming** (Gemini Live 1 and Gemini 4 Live): Questions about the current view use the video directly, whether or not proactive comments are enabled. The app removes `analyze_vision` from the live session while streaming and restores the configured tools when you stop. On Pepper, an enabled `look_at_position` can aim the head on request and return the next stream frame captured after alignment. On a phone, aim the camera manually.
- **Live Video Streaming**: Continuous 1 FPS video stream to Gemini for real-time visual context during conversations. **Recommended for vision tasks** - the video stream provides more reliable visual understanding than static image analysis, as Gemini Live is optimized for continuous video input.
- **Voice Selection**: The app offers 30 preset voices, including Puck, Charon, Kore, Fenrir and Aoede. It does not list the full Gemini Live 1 and Gemini 4 Live voice catalog.
- **Note**: Gemini Live 1 and Gemini 4 Live use the `v1beta` WebSocket API; older models retain `v1alpha`. See Google's [Live API capabilities](https://ai.google.dev/gemini-api/docs/live-api/capabilities) for incremental updates and model differences. With Gemini Live 1 on low, medium or high, enabling the first custom tool after starting without any requires a [new setup](https://aistudio.google.com/docs/live-api/session-management#context-updates).

On Pepper, the stream targets one frame per second. With the updated head scripts installed, the
tablet requests the latest top-camera JPEG from the perception server over the internal tablet
link. The camera daemon stays on loopback; the server encodes images on demand without saving
them. Old or unavailable servers, stale frames and invalid images fall back to QiSDK, with a
new server attempt after 30 seconds. Directed looks always use a fresh QiSDK capture after
alignment. The standalone phone camera is unchanged.

For hardware verification, enable the stream and check `adb logcat -s VideoTiming:D` for
`source=head`. A directed look should show `source=qisdk` and `route=gaze`, followed by
head frames again. With the head service stopped, the stream should continue with QiSDK.
On `source=head` lines, `head_frame_age_ms` measures sensor capture to frame selection on
the head; `head_cache_age_ms` measures only the time from cache publication to selection.
The latter is part of the former, not an additional delay. Both exclude JPEG encoding and
transfer. Both wall-clock and boot-relative sensor timestamps are supported using the head's
own clocks. `fetch_ms` is the separate tablet-side request duration. Missing or implausible
timestamps (including an unrecognized sensor clock or a delta over 60 seconds) appear as `na`.

To measure [Proactive Video](https://aistudio.google.com/docs/live-api/capabilities#proactive-video), run
`python tools/gemini_proactive_video_ab.py --output video-usage.json` from the repository root
(Python 3.11+, Pillow, websockets 14+, and a configured Google API key). This makes live,
potentially billable requests: two paired five-minute blocks with identical synthetic JPEGs
at 1 FPS, minimal thinking, no microphone and no robot tools. Each block ends with the same
short spoken-response request so that even a silent control session can report usage.
The JSON records usage reports and separates spontaneous audio from that final request.

### Optional APIs (Extended Features)

#### Azure Speech Services (Optional - for Dialects)
- **Default**: App uses the AI model's native audio input (no separate key needed)
- **Alternative**: Azure Speech for better dialect recognition
- **Setup**: 
1. Go to [Azure Portal](https://portal.azure.com/)
2. Create a Speech Services resource
3. Copy your API key and region
  4. In app: Settings → Audio Input → "Azure Speech (Best for Dialects)"

#### Groq API (Vision Analysis - Optional)  
- **Free Tier**: 14,400 requests/day
- **Get Key**: [console.groq.com](https://console.groq.com/)
- **Enables**: Alternative vision analysis provider (`gpt-realtime-2.1`, `gpt-realtime-2.1-mini`, `gpt-realtime-2`, `gpt-realtime-1.5`, `gpt-realtime`, and `gpt-realtime-mini` have built-in vision, only required for vision analysis with gpt-4o-realtime-preview and gpt-4o-mini-realtime-preview)

#### Internet Search (`search_internet` tool)
- **Backend**: Gemini (`gemini-3.5-flash-lite`) with Google Search grounding
- **Key**: Uses `GOOGLE_API_KEY` from [Google AI Studio](https://aistudio.google.com/) (no separate search API key needed)
- **Precedence**: Automatically skipped when native Google Search (Gemini) or Web Search (x.ai) is enabled in settings

#### Google Maps Routes API (Directions & Public Transit)
- **Free Tier**: 10,000 free requests/month in the Essentials tier (the app omits traffic-aware routing to stay in Essentials)
- **Get Key**: [console.cloud.google.com](https://console.cloud.google.com/) → Enable **Routes API** → Create API key (restrict to Routes API and optionally set a monthly quota cap)
- **Add to `local.properties`**: `GOOGLE_MAPS_API_KEY=your_key`
- **Enables**: Public transit schedules, driving, walking, and bicycling routes with an interactive tablet overlay

#### OpenWeatherMap API (Weather)
- **Free Tier**: 1,000 calls/day
- **Get Key**: [openweathermap.org/api](https://openweathermap.org/api)
- **Enables**: Weather information and forecasts

#### YouTube Data API (Video Playback)
- **Free Tier**: 10,000 requests/day
- **Get Key**: [console.cloud.google.com](https://console.cloud.google.com/)
- **Enables**: Video search and playback in popup window

## 🔒 Security & Privacy

### API Key Security
**⚠️ Development vs. Production:**
- Current implementation stores API keys in `BuildConfig` (compiled into APK) - convenient for development but **not secure for production**
- Keys are accessible via APK decompilation
- **For production:** Use runtime entry with `EncryptedSharedPreferences` or proxy API calls through your backend server

### Data Privacy
This app sends data to third-party services when features are used:
- **OpenAI/Azure (Realtime API), x.ai (Grok), or Google (Gemini Live)**: Audio, messages, images, tool results
- **Azure Speech** (optional): Audio for transcription
- **Groq/Google/OpenWeather/YouTube** (optional): Search queries, images, location data

**Local Face Recognition:**
- Face recognition runs **locally on Pepper's head** - no cloud API needed
- Face data stored only on the robot, never sent to external services
- **GDPR/CCPA compliant** by design - biometric data stays on-device

**To disable optional features:** Leave corresponding API keys empty in `local.properties` (or remove if already entered), or use Settings → Audio Input to switch modes.

**Camera & Biometric Consent:**
- Pepper (robot camera) / Standalone (front camera) used for vision analysis
- Local face recognition processes biometric data on-device only
- **To disable vision:** Leave `GROQ_API_KEY` empty (or remove/revoke camera permission)

**Local Storage:** Chat history and maps stored locally; clear via "New Chat" button or Android Settings → Clear Data.

## 🎯 Usage

### Basic Operation
1. **Launch** the app on your Pepper robot
2. **Wait** for "Ready" status
3. **Speak** naturally to start conversation
4. **Tap** the **Status Capsule** at the bottom to interrupt robot speech (only active during speaking)
5. **Tap** the **Microphone Button** next to the capsule to toggle mute (works in any state)
6. **Tap** dashboard icon (👁️) in the top toolbar to toggle Human Perception Dashboard overlay
6. **Touch** robot's head, hands, or bumpers for physical interaction
7. **Tap** navigation icon (📍) in top toolbar to show/hide the map preview with saved locations
8. **Tap** function call cards in chat to view detailed arguments and results
9. **Tap** vision analysis photos in chat to view them in full-screen overlay

### Available Voice Commands

#### Basic Interaction
- **"What do you see?"** - Triggers vision analysis (uses gpt-realtime or Groq API)
- **"What time is it?"** or **"What's the date?"** - Gets current date and time information
- **"What's the weather like?"** - Gets weather information (requires OpenWeather API)
- **"Search for [topic]"** - Performs internet search (uses native provider search or `GOOGLE_API_KEY`)
- **"How do I get from X to Y?"** / **"When is the next train to Z?"** - Calculates public transit, driving, walking, or bicycling routes (requires `GOOGLE_MAPS_API_KEY` with Routes API)
- **"Play [song/video]"** - Searches and plays YouTube videos (requires YouTube API)
- **"Tell me a joke"** - Random joke from local database
- **"Show me [animation]"** - Plays Pepper animations (hello/wave, bow, applause, kisses, laugh, happy, etc.)
- **"Start a Tic Tac Toe game"** - Opens the game dialog for voice-controlled gameplay

#### Movement Commands
- **"Move [distance] [direction]"** - Basic movement in any direction (0.1-4.0m)
  - *"Move 2 meters forward"* - Simple forward movement
  - *"Move 1 meter forward and 2 meters right"* - Combined diagonal movement
  - *"Move 0.5 meters backward and 1 meter left"* - Combined movement in any direction
- **"Turn [direction] [degrees]"** - Rotate in place (left/right, 15-180 degrees)
- **"Approach him/her"** - Intelligently approach a detected person for interaction
- **"Come to me"** - Alternative command to approach the user
- **"Follow me"** - Continuously follow the nearest person at a specified distance
  - *"Follow me at 1 meter distance"* - Follows the user maintaining 1m distance
  - *"Please follow me"* - Uses default 1m distance
  - Pepper tracks and follows the person until stopped or the person is lost
- **"Stop following"** - Stop the active follow action
  - *"Stop following me"* - Alternative command to stop following

#### Gaze Control
- **"Look at [target]"** - Directs Pepper's gaze towards a specific 3D position relative to robot base
  - *"Look at the ground in front of you"* - AI calculates coordinates (1.0, 0.0, 0.0)
  - *"Look up at the ceiling"* - AI calculates coordinates (0.0, 0.0, 2.5)
  - *"Look two meters to your left and one meter up"* - AI calculates coordinates (0.0, 2.0, 1.0)
  - *"Look at the ground one meter ahead for 5 seconds"* - Duration control with auto-return
- **Perfect for Vision Analysis** - *"What do you see one meter in front of you on the ground?"*
  - AI automatically: 1) Looks at position 2) Captures image 3) Analyzes vision 4) Returns gaze

#### Navigation & Mapping
- **"Create a map"** - Start mapping the current environment
- **"Move forward 2 meters"** - Guide Pepper during mapping
- **"Save this location as [name]"** - Save current position with a name
- **"Finish the map"** - Complete and save the environment map
- **"Go to [location]"** - Navigate to any saved location
- **"Navigate to [location]"** - Alternative navigation command

### Settings Access
- **Tap the wrench icon** (🔧) in the top-right toolbar or **swipe from left edge** to access settings drawer

### Available Settings
- **API Provider** - Choose between OpenAI Direct, Azure OpenAI, x.ai Grok, or Google Gemini
- **Model Selection** - Select from available models (varies by provider)
- **Voice Selection** - Choose from available voices (varies by provider)
- **Audio Input Mode** - Switch between Direct audio streaming and Azure Speech Services STT
- **System Prompt** - Customize the AI's personality and behavior instructions
- **Recognition Language** - Set speech recognition language (German, English, French, Italian variants)
- **Temperature** - Adjust AI creativity/randomness (0-100%)
- **Volume Control** - Set audio output volume
- **Silence Timeout** - Configure required silence duration for speech recognition completion
- **Tool Management** - Enable/disable specific function tools (vision, weather, search, games, etc.)
- **ASR Confidence Threshold** - Set minimum confidence level for speech recognition acceptance

#### API Provider Selection
You can switch between different AI providers in the settings:

- **OpenAI Direct** (Realtime API): Supports all eight models (`gpt-realtime-2.1`, `gpt-realtime-2.1-mini`, `gpt-realtime-2`, `gpt-realtime-1.5`, `gpt-realtime`, `gpt-realtime-mini`, `gpt-4o-realtime-preview`, `gpt-4o-mini-realtime-preview`) directly from OpenAI with 10 voices. The reasoning models (`gpt-realtime-2.1`, `gpt-realtime-2.1-mini`, `gpt-realtime-2`) additionally expose a **Reasoning Effort** setting (`minimal`/`low`/`medium`/`high`/`xhigh`) to trade off latency vs. reasoning depth.
- **Azure OpenAI** (Realtime API): Supports all eight models with your Azure deployment, network-level isolation, and customer-managed encryption for enterprise compliance
- **x.ai Grok** (Grok Voice Agent API): `grok-voice-3.0` by default for new configurations, with `grok-voice-think-fast-2.0`, `grok-voice-think-fast-1.0` and `grok-voice-fast-1.0` also selectable; native web/X search capabilities, configurable server VAD, and 5 voices exposed in the app (`eve`, `ara`, `rex`, `sal`, `leo`)
- **Google Gemini** (Live API): Native audio model with end-to-end speech, configurable VAD, thinking budget, and 30 voices

**Note**: Changing the API provider automatically updates available models and voices. Model/voice changes restart the session automatically.

### System Prompt
The default system prompt is optimized following OpenAI's [Realtime API Prompting Guide](https://cookbook.openai.com/examples/realtime_prompting_guide). It includes:

- **Structured sections** - Role, Personality, Tools, Instructions for better model understanding
- **Sample phrases** - Consistent greetings, acknowledgments, and closings
- **Variety rules** - Prevents repetitive responses ("I see" | "Got it" | "Understood")
- **Tool integration** - Natural tool usage without explicit announcements
- **Physical embodiment** - First-person perspective as the robot

**To customize:**
1. Edit the system prompt in `app/src/main/assets/default_system_prompt.txt`
2. Or modify it dynamically in **Settings → System Prompt** within the app
3. For deployment-specific context (e.g., robot location, lab name, or default starting point for directions/weather) without modifying tracked repo files, create a gitignored `local_prompt.txt` in the project root (embedded as default at build time) and/or edit **Settings → Local Context** directly on the device
4. Follow the [Realtime Prompting Guide](https://cookbook.openai.com/examples/realtime_prompting_guide) for best practices

**Key tips from the guide:**
- Use bullets over paragraphs for clarity
- Guide with specific examples
- Capitalize important rules for emphasis
- Add conversation flow states for complex interactions

<a id="core-features"></a>
## ⚙️ Core Features & System Capabilities

<a id="voice-input"></a>
## 🎙️ Voice Input & Language System

The app provides comprehensive voice input and multilingual capabilities with two speech recognition modes and intelligent language handling.

### Audio Input Modes

The app supports **two speech recognition modes**, configurable in **Settings → Audio Input**:

#### 1. Direct Audio (Default) ✨
- **Simple Setup** - No separate speech API key needed
- **Lower Latency** - Integrated audio processing with conversation flow
- **Server VAD** - Automatic speech detection handled by the model
- **Async Transcripts** - User speech transcripts appear after responses start
- **Direct Audio Processing** - Model processes audio directly for responses
- **Note**: The displayed transcript may not exactly match what the model understood, as transcription is generated asynchronously
- **Best For** - English and major languages, quick setup

#### 2. Azure Speech Services (Recommended for Swiss German and other regional dialects)
- **Superior Quality** - Significantly better for regional dialects and low-resource languages
- **Continuous Recognition** - Transcription while speaking, with interim results in chat history
- **Confidence Scores** - Real-time feedback on transcription quality
- **Full Transparency** - Exact transcribed text sent to model (what you see = what the model receives)
- **Configurable Silence Timeout** - End-of-speech detection (default: 500ms, adjustable in settings)
- **Requires** - `AZURE_SPEECH_KEY` in `local.properties`

#### Audio Recovery and Playback

Failed microphone reads stop and release the affected recorder, clear its running state, and report an audio error. A subsequent microphone start can retry. Azure Speech start failures also clear readiness and running state, including a failed first-launch retry; callbacks from a discarded recognizer are ignored. Stopping or restarting the chat cancels capture starts still waiting on the dispatcher.

At the end of an audio response, playback flushes the remaining PCM samples. Short nonempty responses can start below the normal 60 ms buffering threshold. Partial device writes are completed, and failed or stalled writes end playback instead of keeping it busy indefinitely. An explicit interruption still discards pending audio.

#### Switching Audio Modes

1. Open app **Settings** (tap wrench icon 🔧 in toolbar or swipe from right edge)
2. Select **Audio Input** dropdown
3. Choose preferred mode:
   - **"Direct Audio"** - Default, no extra keys
   - **"Azure Speech"** - Requires Azure Speech key
4. Close settings - change takes effect immediately

### ASR Confidence System

**Note**: Only available in **Azure Speech mode**.

- **Confidence Scoring** - Each transcription gets a score (0-100%)
- **Smart Tagging** - Low-confidence speech tagged with "[Low confidence: XX%]"
- **AI Clarification** - AI can ask "Did you say X?" when uncertain
- **Adjustable Threshold** - Configurable in settings (default: 70%)

### Multilingual Support

#### AI Response Languages
- **Preferred Conversation Language** - A separate dropdown in Settings controls the model's conversation language. **English is the default**, including existing installations without a saved preference.
- **Available preferences** - No preference, English, Deutsch, Schweizerdeutsch, Français, Italiano, Español, Português, Nederlands, Polski, Türkçe, العربية, हिन्दी, 中文 (Mandarin), 日本語, 한국어. The list sets a preference, not a limit on languages the user may speak.
- **Selected language** - Pepper is instructed to keep the selected language, including clarification questions, even when the user speaks another language. Only an explicit request changes the conversation language; Pepper then keeps the requested language for the conversation. This does not overwrite the saved preference for future sessions.
- **No preference** - Pepper follows the user's clearly understood speech or explicit language request automatically. Unclear speech should trigger clarification in the current language, not a switch.
- **Short language rules** - Both modes use a concise appended instruction. Transcripts, tool results, and the model's own previous replies must not be used to infer a language change. No fixed output-language API restriction is imposed, so explicit requests can still be honored.
- **Provider-independent prompt** - The app appends these rules to the outgoing system instructions for OpenAI, Azure OpenAI, x.ai, and Google Gemini without modifying the editable/saved system prompt. Changing the preference restarts the session when Settings closes; the app itself does not need to restart.
- **Model-dependent behavior** - Language coverage, dialect quality (including Swiss German), and adherence to these prompt instructions vary by model; this is not a hard language lock.

#### Speech Recognition Languages

Recognition settings are separate from **Preferred Conversation Language**:

**Direct Audio Mode:**
- OpenAI/Azure OpenAI have a separate **Transcription Language (ISO-639-1)** setting for displayed input transcripts, not the model's response language.
- The model receives audio directly; the Azure **Speech Language** dropdown does not apply to this mode.
- For **Gemini Live 1, Gemini 4 Live and 3.8 Live**, the conversation preference also supplies an input transcription `languageCodes` hint (Swiss German uses `de-CH`). **No preference** leaves automatic detection unchanged; older Gemini models receive no hint. This documented [ASR hint](https://aistudio.google.com/api-reference/live#AudioTranscriptionConfig) can assist transcription but does not enforce response language or prove that the model understood the audio correctly. Output transcription remains unhinted, so an unintended output-language switch is not deliberately masked. No output `languageCode` restriction is sent, and the separate Azure STT/OpenAI transcription settings remain unchanged.

**Azure Speech Mode:**
- **Speech Language**, shown under Azure Speech Settings, controls only Azure STT and directly affects what text is sent to the model.
- Must match the spoken language for accurate recognition

**Recognition language examples** (availability depends on the recognition service):

- **German variants**: de-DE (Germany), de-AT (Austria), de-CH (Switzerland)
- **English variants**: en-US, en-GB, en-AU, en-CA
- **French variants**: fr-FR (France), fr-CA (Canada), fr-CH (Switzerland)
- **Italian variants**: it-IT (Italy), it-CH (Switzerland)
- **Spanish variants**: es-ES (Spain), es-AR (Argentina), es-MX (Mexico)
- **Portuguese variants**: pt-BR (Brazil), pt-PT (Portugal)
- **Chinese variants**: zh-CN (Mandarin Simplified), zh-HK (Cantonese Traditional), zh-TW (Taiwanese Mandarin)
- **Asian languages**: ja-JP (Japanese), ko-KR (Korean)
- **European languages**: nl-NL (Dutch), nb-NO (Norwegian), sv-SE (Swedish), da-DK (Danish)
- **Other languages**: ru-RU (Russian), ar-AE/ar-SA (Arabic)

#### Language Configuration
- **Settings Control** - Configure Azure STT with **Speech Language**, OpenAI transcription with **Transcription Language**, and model replies with **Preferred Conversation Language**.
- **Applying changes** - Changes are applied when Settings closes. Conversation preference changes start a new session; Azure STT language changes reconfigure the recognizer.
- **No App Restart** - These changes do not require restarting the application.

#### Important Language Considerations

**Direct Audio Mode:**
- ✅ Model understands speech via automatic language detection (no configuration required)
- ⚙️ OpenAI's separate Transcription Language setting can improve displayed transcript quality.
- 💡 Recommendation: Configure correct language for better transcripts, but not strictly necessary

**Azure Speech Mode:**
- ⚠️ Language setting is **critical** - must match spoken language
- Users must speak in the configured recognition language for accurate transcription
- If user speaks in different language than configured, recognition will fail or be very poor
- 💡 Recommendation: Always change language setting before switching spoken languages

**AI Response Language:**
- The conversation preference guides model replies independently of the STT/transcription configuration. Actual language and dialect support depends on the model.

#### Usage Examples
```bash
# Direct Audio: No preference, user clearly speaks German
User (German): "Was siehst du links von dir?"
AI (German): "Ich schaue kurz nach links."

# Azure Speech mode: change Speech Language to German for accurate recognition
User: (Changes settings to de-DE, then speaks German)
"Erzähl mir einen Witz"
AI: "Gerne! Hier ist ein Witz für dich..."
```

<a id="interruption-handling"></a>
## 🎛️ Interruption Handling System

Due to Pepper's hardware limitations (no echo cancellation), the app uses an intelligent microphone management system to prevent the robot from hearing itself while ensuring users can still interrupt ongoing responses.

### Microphone Management
- **Closed During Speech** - Microphone automatically closes when Pepper is speaking or processing
- **Open During Listening** - Microphone only active when waiting for user input
- **Hardware Constraint** - Necessary because Pepper's older hardware lacks echo cancellation

### Separated Controls: Status Capsule + Microphone Button

The UI provides two separate controls for better user experience:

#### Status Capsule (Interrupt Only)
- Shows current robot state (Listening, Thinking, "Tap to interrupt" during Speaking)
- **Tap during Speaking** - Immediately stops speech
- **No action in other states** - Capsule is purely informational when not speaking

#### Microphone Button (Mute/Unmute)
- Always visible next to status capsule
- **Three visual states** communicate clearly:
  - **Blue filled** = Microphone active (listening to you)
  - **Gray outlined** = Microphone paused (will activate when robot finishes speaking)
  - **Red with slash** = Microphone muted (stays off until you unmute)
- **Persistent intent** - Muting during robot speech keeps mic off after robot finishes
- **Pre-mute feature** - Tap mute while robot is speaking to prevent auto-reactivation

#### Video Button (Google Gemini Only)
- **Only visible** when using Google Gemini Live API provider
- **Toggles live video streaming** at 1 FPS to provide visual context during conversations
- **Three visual states**:
  - **Green pulsing** = Video streaming active (camera capturing and sending frames)
  - **Amber outlined** = Video paused (will resume when robot finishes speaking)
  - **Gray** = Video streaming off
- **Camera Preview** - Small preview window appears in the top-right corner when streaming
- **Token Usage** - Video streaming consumes additional tokens; disabled by default

### Automatic Response Interruption
Certain events automatically interrupt ongoing responses to provide immediate feedback:
- **Touch Events** - Physical touch triggers new contextual response
- **Navigation Updates** - Status messages like "[MAP LOADED]" or "[NAVIGATION ERROR]"
- **Game Events** - Memory game matches, quiz answers, TicTacToe moves
- **Early Activity Exit** - Close Quiz, Memory, TicTacToe, the drawing canvas or YouTube using the close control or Android Back. Closing an unfinished game or the drawing canvas sends context to the model and requests a spoken follow-up. Completed games and answered quizzes retain their normal completion flow. Closing YouTube restores the microphone and requests a follow-up; it is not reported as an automatically detected video end.
- **Visible Close Controls** - Quiz and Memory have an X button in the upper-right corner below the app bar. Exit events explicitly identify the user as the person who closed the activity, and duplicate close notifications are suppressed.
- **Event Rules** - Rules configured with "Interrupt & Respond" action type

### Technical Features
- **Instant Stop** - Responses halt immediately when interrupted
- **Queue Management** - Audio buffers cleared to prevent delayed playback
- **State Coordination** - Turn management ensures proper microphone timing
- **Seamless Recovery** - Smooth transition back to listening mode

<a id="advanced-chat"></a>
## 💬 Advanced Chat Interface

The chat interface is built with **Jetpack Compose**, providing a modern declarative UI with smooth animations and efficient list rendering via `LazyColumn`.

### Function Call Cards
- **Expandable Cards** - Each function call appears as a collapsible card with status icon (✅/⏳)
- **Tool Icons** - Unique emoji for each tool (🌐 search, 🌤️ weather, 👁️ vision, etc.)
- **Tap to Expand** - Shows arguments and results in readable format

### Event Rule Cards
- **Rule Trigger Display** - When an event rule fires, a card appears in chat showing which rule was triggered
- **Expandable Details** - Click to see the full context message sent to AI
- **Rule Reference** - Shows rule name and event type for easy identification

### Vision Photos
- **Thumbnail View** - Compact preview images in chat flow preserve the original aspect ratio and show the full image without cropping
- **Tap to Expand** - Full-screen overlay with high resolution
- **Auto Cleanup** - Photos managed automatically per session

<a id="human-perception"></a>
## 👁️ Human Perception Dashboard

### Overview
The Human Perception Dashboard provides real-time visualization of all detected people around Pepper using a custom Head-Based Perception System running on Pepper's head computer. This system provides stable person tracking, face recognition, and gaze detection via WebSocket streaming.

**Why a Custom System?**
- The QiSDK's built-in PeoplePerception offered age, gender, and emotion detection, but these were highly unreliable in practice
- The `ALFaceDetection` module for face identification is no longer available on newer Android-based Pepper robots
- Our custom solution focuses on reliable person tracking and face recognition without the unreliable metadata

On Pepper, `approach_human(human_id=...)` uses the dashboard's Track #, not a QiSDK
object ID. The app only starts a targeted approach if a recent observed position
matches exactly one QiSDK human and no other track could be the same person.
Deploy the updated head tracking scripts as well as the APK for this feature.
Without an ID, the tool continues to use QiSDK's recommended person.

### How to Access
- **Tap the dashboard symbol** in the status bar to toggle the dashboard overlay
- **Dashboard appears** in the top-right corner as a floating overlay
- **Four tabs**: Live (people list), Radar (visual map), Faces (management), Settings (parameters)
- **Tap close button** (×) or dashboard symbol again to hide

### Dashboard Tabs

#### Live Tab
Real-time list of all detected people showing:
- **Track ID** - Stable identifier that persists across frames
- **Name** - Recognized name from face database (or "Unknown")
- **Distance** - Estimated optically from face size
- **Position** - World coordinates (yaw, pitch angles)
- **Gaze** - Whether person is looking at the robot (with duration)
- **Duration** - How long this person has been tracked

#### Radar Tab
Visual representation of people around the robot:
- **Top-down view** - Shows relative positions
- **Distance circles** - 1m, 2m, 3m range indicators
- **Person markers** - Color-coded by recognition status
- **Gaze indicators** - Shows who's looking at the robot

#### Faces Tab
Manage the face recognition database:
- **View registered faces** - Thumbnails with names
- **Register a face** - Tap **+**, enter a name and select **Start registration**. Pepper gives fixed English instructions for three views: straight ahead, slightly to your left, then slightly to your right. Only the participant turns between shots. The assistant's conversation language is unchanged.
- **Review before saving** - Pepper checks for a single, sufficiently large face, head stability, pose and sharpness across fresh camera frames. Retake individual views or select **Save**. Cancelled or expired drafts are discarded. **Add angle** uses the same checks for one extra view.
- **Deployment** - Update both the Android app and the [head-server scripts](tools/pepper-face-recognition/README.md), including the camera daemon and `face_enrollment.py`, and restart the head services before using guided registration.
- **Delete faces** - Remove from database
- **Real-time sync** - Changes reflected immediately

#### Settings Tab
Configure perception parameters in real-time. A "Reset to Defaults" button restores all values.

**Detection:**
- **Detection Confidence** (0.5-0.99) - Min confidence for face detection (filters blur/noise)

**Recognition:**
- **Recognition Threshold** (0.25-0.75) - Min cosine similarity (higher = stricter, SFace ref: 0.36)
- **Recognition Cooldown** (1-10s) - Time between recognition attempts

**Tracker:**
- **Max Angle Distance** (5-30°) - Tracking tolerance for movement
- **Track Timeout** (1-10s) - Time before removing lost tracks
- **Confirm Count** (1-10) - Detections needed before track is confirmed
- **Lost Buffer** (0.5-10s) - How long lost tracks stay for recovery
- **World Match Distance** (0.3-2.0m) - Max 3D distance for track matching

**Gaze & Performance:**
- **Gaze Center Tolerance** (0.05-0.5) - How off-center is still "looking at robot"
- **Cycle Delay** (0-1000ms, default 100ms) - Pause between tracking cycles
- **Camera Resolution** - Detection resolution (QQVGA/QVGA/VGA) - affects range and speed

### Head-Based Perception Architecture

```
Pepper Head (Python)              Pepper Tablet (Android)
┌─────────────────────┐          ┌──────────────────────────┐
│ camera_daemon.py    │          │ PerceptionWebSocketClient│
│ (Python 2.7)        │          │ (OkHttp WebSocket)       │
│ • VGA camera (SHM)  │          └───────────┬──────────────┘
│ • 5050 (internal)   │                      │
└─────────┬───────────┘                      │
          │                                  │
┌─────────▼───────────┐          ┌───────────▼──────────────┐
│ face_recognition_   │          │ PerceptionService.kt     │
│    server.py        │          │ • Flow collection        │
│ (Python 3.7)        │──────────│ • Event detection        │
│ • Detection (YuNet) │ WebSocket│ • UI updates             │
│ • Recognition(SFace)│ :5002    │                          │
│ • Tracking          │          └──────────────────────────┘
│ • Gaze detection    │
│ • 5000 (HTTP legacy)│
└─────────────────────┘
```

### Features
- **Stable Tracking** - Track IDs persist across frames using angle-based matching
- **Real-time Updates** - WebSocket streaming at 3-5 Hz
- **Local Face Recognition** - Runs entirely on Pepper's head (no cloud API)
- **Gaze Detection** - Determines if person is looking at robot based on face position
- **Configurable Parameters** - All settings adjustable in real-time via the dashboard
- **Event System Integration** - Events trigger custom rules (see Event Rules section)

### Use Cases
- **Personalized Greetings** - Recognize returning visitors by name
- **Social Interaction** - Understand who's interested in engaging
- **Approach Decisions** - See which person to approach first
- **Group Dynamics** - Monitor multiple people simultaneously
- **Research** - Study human-robot interaction patterns

### Technical Details
- **Head-Based Processing** - Detection and recognition run on Pepper's head (Intel Atom)
- **WebSocket Streaming** - Real-time bidirectional communication
- **Persistent Camera** - Camera daemon keeps streams open for minimal latency
- **Async Recognition** - Face recognition runs in separate thread to avoid blocking
- **Cached Encodings** - Face database cached in memory for fast matching
- **QiSDK Navigation** - QiSDK HumanAwareness is still used for approach/follow behaviors

📖 **Full technical documentation:** See [`tools/pepper-face-recognition/README.md`](tools/pepper-face-recognition/README.md)

<a id="event-rules"></a>
## ⚡ Event-Based Rule System

Event rules send context updates to the model in response to perception events or a pause in the conversation.

### How to Access
- **Tap the lightning bolt icon** (⚡) in the top toolbar to open the Event Rules overlay
- **Create, edit, and delete rules** through the visual rule builder
- **View triggered events** in the chat history as expandable cards

### How It Works
Rules are evaluated continuously based on perception events and trigger context updates when conditions match. Each rule consists of:

| Component | Description |
|-----------|-------------|
| **Event Type** | The trigger event (e.g., person recognized, person appeared) |
| **Conditions** | Optional AND-linked filters to refine when the rule applies |
| **Action Type** | How the context update is sent (interrupt, append, or silent) |
| **Message Template** | The text sent to the AI, with dynamic placeholders |
| **Cooldown** | Minimum time between triggers (prevents spam) |

### Available Events

| Event | Description |
|-------|-------------|
| `PERSON_RECOGNIZED` | A known person was identified by face recognition |
| `PERSON_APPEARED` | A new person entered the robot's field of view |
| `PERSON_DISAPPEARED` | A person left the robot's field of view. Name and distance come from their last observation; `peopleCount` counts those still present. |
| `PERSON_LOOKING` | A person started looking at the robot |
| `PERSON_STOPPED_LOOKING` | A person stopped looking at the robot |
| `PERSON_APPROACHED_CLOSE` | A person came within 1.5 meters |
| `PERSON_APPROACHED_INTERACTION` | A person came within 3 meters (interaction distance) |
| `CONVERSATION_IDLE` | No user input for the rule's wait time while Pepper is listening with an open microphone |

A `PERSON_LOOKING` rule without a duration condition is evaluated when eye contact starts.
Add `gazeDuration > 3000` to trigger on the first observation after three seconds of
continuous looking instead. It does not repeat while the person keeps looking; a new
look can trigger it again, subject to the rule's cooldown.

After 90 seconds, the enabled **Check in after a conversation pause** rule tells the model
how long there has been no user input and requests a response. The model chooses what
to say based on the conversation. The rule repeats after each further quiet interval.
Muting, disconnecting, assistant speech, or opening a game, drawing board or YouTube
player resets the countdown. Edit **Wait** or the message in Event Rules, or disable
the reminder. It does not require face recognition or automatically end the session.

### Condition Fields
Filter rules with additional conditions on these fields:

| Field | Description | Example Value |
|-------|-------------|---------------|
| `personName` | Name from face recognition | "Max" |
| `distance` | Distance in meters | "2.0" |
| `isLooking` | Is person looking at robot | "true" |
| `gazeDuration` | Time looking at robot (ms) | "3000" |
| `trackAge` | Time since person detected (ms) | "10000" |
| `peopleCount` | Number of detected people | "3" |
| `robotState` | Current robot state | "LISTENING" |

### Action Types

| Action | Behavior |
|--------|----------|
| **Interrupt and Respond** | Stops current speech, sends context update, triggers new AI response |
| **Append and Respond** | Adds context without interruption, triggers AI response |
| **Silent Context Update** | Adds information to context without triggering a response |

**Append and Respond** preserves speech already being played. For OpenAI-compatible connections, context is sent immediately and a new response is requested as soon as server-side generation is free (`response.done`), without waiting for the previous audio to finish playing. For Google, response-triggering text is held until the current turn completes. Pending requests are cancelled when their chat ends or their originating action is cancelled.

### Template Placeholders
Templates support dynamic placeholders that are automatically replaced with real-time data:

```
{personName}    - Name from face recognition (or "Unknown")
{trackId}       - Current head-perception track ID (also shown as Track # in the dashboard)
{distance}      - Distance in meters (e.g., "2.3m")
{isLooking}     - Whether person is looking at robot (true/false)
{gazeDuration}  - How long looking at robot (e.g., "5s")
{trackAge}      - How long person has been tracked (e.g., "30s")
{peopleCount}   - Number of people detected
{robotState}    - Robot state (LISTENING, SPEAKING, THINKING, IDLE)
{timestamp}     - Current time (HH:mm:ss)
{idleSeconds}   - Elapsed quiet listening time in whole seconds (conversation idle only)
```

### Example Rule
```json
{
  "name": "Greet known visitors",
  "eventType": "PERSON_RECOGNIZED",
  "conditions": [
    { "field": "distance", "operator": "LESS_THAN", "value": "2.5" }
  ],
  "actionType": "INTERRUPT_AND_RESPOND",
  "template": "A person you know named {personName} has appeared at {distance} distance.",
  "cooldownMs": 5000
}
```

### Features
- **Visual Rule Builder** - Intuitive UI for creating and editing rules
- **Enable/Disable Toggle** - Quickly activate or deactivate individual rules
- **Import/Export** - Save and share rule configurations as JSON
- **Auto-Save** - Rules are automatically persisted to device storage
- **Live Feedback** - See triggered events as expandable cards in the chat interface
- **Cooldown Protection** - Prevents the same rule from firing too frequently

Rule imports are validated as a complete, nonempty JSON array before replacing any existing rules. Invalid entries, duplicate IDs, unknown fields and invalid condition values reject the entire import with a rule/field-specific error. Existing rules stay active until saving succeeds. Empty imports cannot clear the rule list; rules can still be deleted explicitly in the editor. Merge mode preserves existing IDs and counts only newly added rules.

### Chat Integration
When rules are triggered, they appear in the chat history as expandable event cards showing:
- Rule name and event type
- Action type (interrupt/append/silent)
- The exact message sent to the AI model

<a id="touch-interaction"></a>
## 👋 Touch Interaction

Pepper responds to physical touch on various sensors. When touched, the AI receives context and can respond naturally in conversation.

### Available Touch Sensors
- **🧠 Head Touch** - Touch the top of Pepper's head
- **🤲 Hand Touch** - Touch either left or right hand  
- **⚡ Bumper Sensors** - Front left, front right, and back bumper sensors

### Features
- **Contextual AI Integration** - Touch events like "[User touched your head]" are sent to AI for natural responses
- **Debounce Protection** - 500ms delay prevents multiple rapid touches
- **Smart Pausing** - Automatically pauses during navigation/localization

<a id="navigation-workflow"></a>
## 🗺️ Navigation Workflow

### Complete Setup Process

#### 1. Create Environment Map
```bash
User: "Create a map of this room"
Robot: "I am preparing a new map draft. Your previous map and locations remain saved. Wait until I am ready, then guide me through the room."
```

Creating a new map keeps the previous map and its locations intact. Locations saved during mapping belong to the new draft, even when they reuse an existing name. Finishing the map saves the map and its matching locations together; old locations are not copied into the new coordinate system. Cancelling the chat or failing before this save discards the draft and keeps the previous set available.

Base movement requires a confirmed closed charging flap. Missing sensor data or a failed safety check blocks movement. Motion tools reject malformed, non-finite and out-of-range parameters. Relative moves allow -4 to +4 metres per axis; GoTo maximum speed, including turns, is 0.1 to 0.55 m/s. Head-only gaze remains available while charging.

Chat actions belong to the session that started them. New Chat, disconnect, backgrounding and robot focus loss cancel pending tool work and its registered robot actions, timers, requests and activities. A provider cancellation stops the affected call. Late results from an old session are discarded, and each result updates its own function-call card. Movement timeouts belong to one action and cannot cancel a later movement.

Chat startup waits for the server to accept the initial configuration (`session.updated` for OpenAI/Azure/x.ai, `setupComplete` for Gemini). Audio and chat messages are not sent before confirmation. Connection and setup have a combined 20-second timeout. Rejected setup, network failure or timeout clears the pending attempt and its audio/chat state so New Chat can be tried again. Concurrent connection requests share one attempt; deliberate disconnects cancel it silently, and old callbacks cannot complete a replacement connection.

#### 2. Guide Pepper Through the Room
```bash
User: "Move forward 2 meters"
User: "Turn right 90 degrees"  
User: "Move forward 1 meter"
# Continue exploring all areas you want mapped
```

#### 3. Save Important Locations
```bash
User: "Save this location as entry"
Robot: "Saved location 'entry' relative to the current map"

User: "Save this location as kitchen" 
Robot: "Saved location 'kitchen' relative to the current map"
```

Saving requires confirmed localization in an existing map or an active mapping session with status `LOCALIZED`. If the map position cannot be read or is invalid, saving returns an error and preserves any existing location; it does not substitute the map origin.

During mapping, saved locations remain in the draft until finalization succeeds. Saving locations and starting new guidance movements are blocked during finalization. Navigation to saved locations becomes available after mapping has ended.

#### 4. Finish Mapping
```bash
User: "Finish the map"
Robot: "The new map and its locations have been saved together. I will now orient myself."
Robot: "I am localized and ready for navigation."
```

**⚠️ Important**: Pepper should be at the **same position** where mapping was started when finishing the map. This ensures accurate localization.

Finishing without an active map returns an error without pausing services. Preparation has a 30-second deadline, and finalization plus orientation has a 90-second deadline. Failure or cancellation releases the mapping service mode. If orientation fails after saving, the new map and its locations remain saved and navigation can retry localization later.

Storage uses separate navigation sets and an atomic manifest switch. Existing legacy files remain readable; the last committed set and one previous set are retained, along with the legacy files. Abandoned drafts are removed when a later mapping starts. Individual location updates also use temporary files and atomic replacement to preserve an existing destination on write failure.

#### 5. Navigate to Saved Locations
```bash
User: "Go to the entry"
Robot: "Navigating to entry... I have arrived at the entry."

User: "Navigate to kitchen"
Robot: "Navigating to kitchen..."
```

### Smart Location Recognition
The AI automatically knows all available locations and can suggest corrections:

```bash
User: "Go to dorm"
Robot: "I have these locations: Door, Kitchen, Entry. Did you mean 'Door'?"

User: "Yes, door" 
Robot: "Navigating to door..."
```

### Key Features
- **🎯 High-Precision Locations**: Saved during mapping for maximum accuracy
- **🧠 Intelligent Suggestions**: AI suggests similar location names
- **📍 Persistent Storage**: Locations survive app restarts within the same map
- **⚡ Dynamic Updates**: AI knows new locations immediately
- **🛡️ Error Prevention**: No "location not found" errors
- **🛡️ Protected Remapping**: The active map and locations change together only after a successful save

### Localization Best Practices
**⚠️ Critical for Successful Localization:**
- When **finishing a map**: Pepper should be at the same position where mapping started
- When **loading a saved map** (after app restart): Place Pepper at the same starting position as when the map was created
- If Pepper is not at the starting position during localization, orientation may fail or take significantly longer
- The starting position serves as the reference point for the entire coordinate system

### Map Visualization

Tap the **navigation icon** (📍) in the toolbar to toggle a floating map preview (320x240dp) showing:
- **Environment Map** - Room layout from Pepper's sensors
- **Saved Locations** - Cyan markers with labels
- **Navigation Status** - "No map available", "Localizing...", "Navigating...", or live view when localized

<a id="obstacle-analysis"></a>
## 🔍 Intelligent Obstacle Analysis

When Pepper's movement is blocked, the AI automatically analyzes what's in the way:

```bash
User: "Move forward 2 meters"
Robot: "Something is blocking my path. Let me see what it is..."
# AI uses analyze_vision with look_at to align the head and capture the image
Robot: "I can see a chair blocking my path. Could you remove it?"
```

**Key Features:**
- **🎯 Automatic Activation** - Triggers when movement fails due to obstacles
- **📍 Smart Analysis** - Looks forward and captures obstacle image automatically  
- **🔄 No Manual Commands** - User doesn't need to ask "what do you see?"

### Directional Vision

On Pepper, `analyze_vision` accepts an optional `look_at` object with numeric `x`, `y`, `z` coordinates in meters relative to the robot base. Positive Y is Pepper's left, negative Y is Pepper's right; Z is height above ground. For example:

```json
{"prompt": "Describe what is on your left.", "look_at": {"x": 0, "y": 1, "z": 1.2}}
```

This performs head-only alignment and capture as one operation. After the SDK confirms that LookAt has started, the app samples the target bearing every 100 ms. As soon as a sample places the target within 8 degrees of the gaze axis, capture starts without an additional settling delay. LookAt keeps tracking the target throughout capture; this fast path does not assume that the camera's response latency delays the actual exposure. Image sharpness during the end of a turn should be verified on the robot.

For off-center targets inside a conservative viewing region (+/-22 degrees horizontally and +/-16 degrees vertically), capture requires at least three samples and 250 ms of stable bearing (within 0.6 degrees of a fixed window anchor), after observed movement or a 1.5-second startup grace period. This is an estimate based on gaze direction, not a calibrated projection of the camera image.

Outside that region, the upper camera can still take a **partial view**: the target must be in front of the gaze axis, its angular offset must have decreased by at least 5 degrees and by at least one third of its initial value, and the bearing must be stable for 800 ms after at least 1.5 seconds of observation. The tool result includes the remaining offset and tells the model not to assume the requested point is visible. Insufficient progress, missing pose data, or interruption does not produce a fallback photo. Gaze is held through capture; the alignment and camera deadlines remain 10 and 5 seconds respectively. Omitting `look_at` still captures the current view without moving.

To check floor coverage on hardware, ask Pepper to inspect the floor one meter ahead (`look_at={"x":1,"y":0,"z":0}`) while stationary. Compare the chat photo with the final `DirectedVisionCapture` decision and horizontal/vertical offsets in `adb logcat -s DirectedVisionCapture:I`. A `CAPTURE_PARTIAL` entry means the upper camera photographed the best observed direction, not that the floor point was visible. No navigation or lower-camera setup is needed for this check.

Use `look_at_position` only for independent gaze actions, not as a prerequisite to `analyze_vision`. Standalone devices do not advertise `look_at` and reject it if supplied. Existing customized system prompts should be updated to use this single-call flow; installing an update does not overwrite them. The `DirectedVisionCapture` log tag records movement start, target angles and readiness decisions, capture start, and image receipt. See the manufacturer's [gaze-frame definition](https://qisdk.softbankrobotics.com/sdk/doc/javadoc/qisdk/com.aldebaran.qi.sdk.object.actuation/-actuation/gaze-frame.html) and [head joint limits](https://doc.aldebaran.com/2-5/family/pepper_technical/joints_pep.html).

<a id="interactive-entertainment"></a>
## 🎮 Interactive Entertainment

The app offers multiple interactive games and activities that can be started through voice commands or direct interaction.

<a id="quiz-game"></a>
### 🎯 Quiz Game
- **Voice-Activated** - Start with "Let's play a quiz" or "Start a quiz game"
- **Dynamic Questions** - AI generates quiz questions on various topics
- **Multiple Choice** - Interactive answer selection with visual feedback
- **Score Tracking** - Real-time score display and progress tracking
- **Educational & Fun** - Combines learning with entertainment

<a id="tic-tac-toe"></a>
### 🎮 Tic Tac Toe Game

Play against the AI with voice command ("Let's play Tic Tac Toe") - the game dialog opens automatically.

#### Gameplay
- **Touch Interaction** - Tap board positions to make your moves (you are X)
- **AI Opponent** - AI responds with a function call to place its O and comments naturally
- **Auto-Close** - Game closes 5 seconds after win/draw

<a id="memory-game"></a>
### 🧠 Memory Game

#### How to Play
The Memory Game provides a classic card-matching experience with customizable difficulty levels.

#### Starting a Game
```bash
User: "Let's play a memory game"
Robot: "Starting memory game! Find matching pairs by flipping two cards."
# Memory game dialog opens with card grid
```

#### Gameplay
- **Card Grid**: Face-down cards arranged in a grid pattern
- **Match Pairs**: Flip two cards at a time to find matching symbols
- **Visual Feedback**: Cards show colorful emojis when flipped
- **Progress Tracking**: Live counter shows moves and matched pairs

#### Difficulty Levels
1. **Easy**: 4 pairs (8 cards) - Perfect for beginners
2. **Medium**: 8 pairs (16 cards) - Balanced challenge
3. **Hard**: 12 pairs (24 cards) - Memory expert level

#### Game Flow
1. **Choose difficulty** when starting (defaults to medium)
2. **Tap cards** to flip them and reveal symbols
3. **Find matching pairs** - matched cards stay face-up
4. **Complete the game** when all pairs are found
5. **View stats** showing total moves and completion time

#### Memory Game Features
- **🎨 Rich Symbols**: Over 80 different emojis (animals, food, objects, etc.)
- **⏱️ Timer**: Live timer tracks your completion time
- **📊 Statistics**: Move counter and pairs remaining
- **🔄 Randomization**: Different symbol combinations each game
- **📱 Touch Interface**: Responsive card flipping animations

<a id="drawing-game"></a>
### 🎨 Drawing Game

Draw on the tablet and let the AI guess what you drew.

```bash
User: "Let's play a drawing game"
# Canvas opens - draw with your finger
# After an 800 ms pause, the latest drawing is sent silently to the AI
User: "What did I draw?"
Robot: "That looks like a cat!"
```

#### Features
- **Touch Canvas**: Freehand drawing with smooth strokes
- **Drawing updates**: Sends changed drawings after 800 ms without movement, with intermediate snapshots about every 2 seconds during continuous drawing, including unfinished strokes.
- **Parallel Chat**: Talk while drawing - ask anytime
- **Topic Support**: AI can suggest what to draw

<a id="melody-player"></a>
### 🎵 Melody Player

Play simple melodies using synthesized sine waves - perfect for singing Happy Birthday!

```bash
User: "Sing Happy Birthday for me"
# Animated overlay appears with progress bar
# Robot plays the melody using generated tones
Robot: "Happy Birthday! 🎂"
```

#### Features
- **Synthesized Audio**: Pure sine wave tones (no MP3 files needed)
- **Visual Overlay**: Animated audio bars and progress indicator
- **Cancellable**: User can stop anytime via Stop button
- **Auto-Mute**: Microphone muted during playback to avoid interference
- **Pre-configured**: Happy Birthday melody included in tool description

## 🏗️ Architecture

### Key Features
- **Lazy Validation** - API keys only checked when features are used
- **Graceful Degradation** - Missing keys don't break core functionality
- **Dynamic Registration** - Only available tools are registered with AI
- **Clean Separation** - Core and optional features are independent

### System Architecture

```
┌─────────────────────────────────────────────────────────────────────┐
│                          ChatActivity                               │
│                     (UI View Layer)                                 │
└──────────────┬──────────────────────────────────────┬───────────────┘
               │                                      │
               ▼                                      ▼
┌──────────────────────────────┐      ┌───────────────────────────────┐
│        ChatViewModel         │      │    ChatLifecycleController    │
│      (State & Logic)         │      │    (Lifecycle & Services)     │
└──────────────┬───────────────┘      └───────────────┬───────────────┘
               │                                      │
               │                                      │
       ┌───────▼────────┐                     ┌───────▼────────┐
       │ RealtimeSession│                     │  RobotLifecycle│
       │    Manager     │                     │     Bridge     │
       │  (WebSocket)   │                     │   (Flavor)     │
       └───────┬────────┘                     └───────┬────────┘
               │                                      │
               │                                      │
       ┌───────▼────────┐                     ┌───────▼────────┐
       │  RealtimeEvent │                     │ RobotController│
       │    Handler     │◄────────────────────┤   (Flavor)     │
       └───────┬────────┘                     └───────┬────────┘
               │                                      │
               │                                      │
       ┌───────▼────────────────────────────────┐     │
       │         ToolRegistry                   │     │
       │  (Dynamic Tool Registration)           │     │
       └───────┬────────────────────────────────┘     │
               │                                      │
               │                                      │
       ┌───────▼────────────────────────────────┐     │
       │         ToolContext                    │     │
       │  (Execution Environment)               │◄────┘
       └───────┬────────────────────────────────┘
               │
               │
       ┌───────▼────────────────────────────────┐
       │            Tool Layer                  │
       ├────────────────────────────────────────┤
       │  Vision  │  Movement  │  Navigation    │
       │  Gesture │  Perception│  Internet      │
       │  Weather │  Face Rec  │  Games  ...    │
       └────────────────────────────────────────┘
               │
               │
       ┌───────▼────────────────────────────────┐
       │      Hardware/Service Adapters         │
       ├────────────────────────────────────────┤
       │  Pepper: QiSDK, Robot Camera,          │
       │          Head-Based Perception (WS)    │
       │  Standalone: Device Camera, Stubs      │
       └────────────────────────────────────────┘
```

**Flavor-Based Abstraction:**
- **Pepper Flavor**: Uses QiSDK, robot sensors, navigation
- **Standalone Flavor**: Uses device camera, simulates robot features

### Voice Request Data Flow

```
1. User Speaks
   │
   ▼
┌─────────────────────────────────────────────────────────────┐
│             Audio Input Mode Selection                      │
├─────────────────────────────┬───────────────────────────────┤
│   Mode A: Direct Audio      │   Mode B: Azure Speech STT    │
│   (Default - Simple)        │   (Better for Dialects)       │
└──────────┬──────────────────┴────────────┬──────────────────┘
           │                               │
           │ Audio Stream                  │ Audio Stream
           ▼                               ▼
    ┌─────────────┐                 ┌──────────────┐
    │  Realtime   │                 │ Azure Speech │
    │   API WS    │                 │   Service    │
    │  (Server    │                 │    (STT)     │
    │    VAD)     │                 └──────┬───────┘
    └─────┬───────┘                        │
          │                                │ Transcript
          │ Audio + Transcript             │
          │                                │
          └────────────┬───────────────────┘
                       │
                       ▼
              ┌────────────────┐
              │  Realtime API  │
              │   WebSocket    │
              │ (OpenAI gpt-4o │
              │  or x.ai Grok) │
              └────────┬───────┘
                       │
                       │ Response Events
                       │
              ┌────────▼─────────────────────────────┐
              │    RealtimeEvent Handler             │
              │  (Process response events)           │
              └────┬────────────────────┬────────────┘
                   │                    │
                   │                    │
      ┌────────────▼─────────┐   ┌──────▼──────────────┐
      │ response.audio.delta │   │ response.function_  │
      │   (Direct Answer)    │   │  call_arguments.    │
      │                      │   │      delta          │
      │ No tool needed -     │   │                     │
      │ AI responds directly │   │  (Tool Call)        │
      └────────┬─────────────┘   └──────┬──────────────┘
               │                        │
               │                        ▼
               │               ┌─────────────────┐
               │               │  ToolRegistry   │
               │               │   & Context     │
               │               └────────┬────────┘
               │                        │
               │                        │ Execute Tool
               │                        ▼
               │          ┌─────────────────────────────┐
               │          │     Tool Execution          │
               │          ├─────────────────────────────┤
               │          │ • Vision: Capture + Analyze │
               │          │ • Movement: Move/Turn       │
               │          │ • Gesture: Play Animation   │
               │          │ • Search: Query Internet    │
               │          │ • Navigation: Go to location│
               │          └────────┬────────────────────┘
               │                   │
               │                   │ Result
               │                   ▼
               │          ┌─────────────────┐
               │          │ conversation.   │
               │          │   item.create   │
               │          │ (Tool Output)   │
               │          └────────┬────────┘
               │                   │
               │                   ▼
               │          ┌─────────────────┐
               │          │  Realtime API   │
               │          │   Processes     │
               │          │   Tool Result   │
               │          └────────┬────────┘
               │                   │
               └───────────────────┘
                       │
                       │ response.audio.delta
                       ▼
         ┌─────────────────┐
         │  Audio Player   │
         │  (TTS Output)   │
         └────────┬────────┘
                  │
                  ▼
         ┌─────────────────┐
         │  Synchronized   │
         │    Gestures     │
         │  (If available) │
         └─────────────────┘
                  │
                  ▼
              User Hears
```

**Key Flow Characteristics:**
- **Model Flexibility**: Supports OpenAI Realtime models, Google Gemini Live models, and x.ai `grok-voice-3.0` / `grok-voice-think-fast-2.0` / `grok-voice-think-fast-1.0` / `grok-voice-fast-1.0`
- **Dual Audio Input**: Realtime API (simple) or Azure Speech (dialect quality)
- **Server-side VAD**: Realtime API handles turn detection automatically
- **Conditional Tool Calls**: AI decides when tools are needed (not every response uses tools)
- **Direct Responses**: Simple queries get immediate audio responses without tool execution
- **Streaming Function Calls**: Tool call deltas assembled in real-time when needed
- **Synchronous Execution**: Tools run immediately, results sent back
- **Audio Streaming**: TTS audio played as it arrives (low latency)
- **Gesture Coordination**: Animations triggered alongside speech

## 🛠️ Development

### SDK Architecture & Extensibility

This application makes extensive use of **Pepper Android SDK (QiSDK)** high-level functions for robot control, navigation, perception, and interaction. The QiSDK provides a modern, Java-based API that integrates seamlessly with Android development.

#### SDK Limitations & Extension Possibilities

**QiSDK Limitations:**
- Limited to high-level abstractions (navigation, gestures, perception)
- No direct access to low-level robot functions available in the older NAOqi SDK
- Some advanced robot capabilities (e.g., low-level motor control, direct sensor access) are not exposed

**Extension via Head Server:**
- The app maintains a **WebSocket connection** to the robot's head for the perception system
- This bidirectional communication channel could be extended to access additional **low-level NAOqi functions**:
  - Access sensors not exposed in QiSDK
  - Implement low-level motor control
  - Integrate custom NAOqi modules
  - Debug and monitor system-level robot state

**Development Approach:**
- **Primary**: Use QiSDK high-level functions for standard features (recommended for stability)
- **Advanced**: Extend the head server with custom NAOqi integrations when QiSDK is insufficient

### Gesture Synchronization During Speech

**Challenge:**
When using external TTS audio (Realtime API or Azure Speech), Pepper's built-in gesture generation system does not activate automatically. The robot's native TTS system typically generates synchronized gestures, but this integration is lost when streaming audio from external sources.

**Solution:**
The app implements a **gesture animation loop** that runs during speech output:
- **Random Explanatory Gestures**: A selection of appropriate "explaining" gestures (body talk animations) are played in a continuous loop
- **Duration-Based**: Gestures run for the entire duration of the audio playback
- **Natural Movement**: Creates the impression of natural communication through continuous body language
- **Non-Repetitive**: Random selection prevents robotic, repetitive patterns

**Implementation:**
- Gestures start when audio playback begins
- Loop continues until speech output completes
- Animation selection from Pepper's built-in gesture library
- Synchronized with turn management to prevent overlap

This approach provides natural-looking robot behavior even when using external audio sources, maintaining the illusion of integrated speech and movement.

### Building from Source
```bash
# Debug build
./gradlew assembleDebug

# Release build (unsigned; sign before installing, see Pepper deployment above)
./gradlew assembleRelease

# Run tests
./gradlew test
```

### Project Structure
```
app/src/
├── main/java/ch/fhnw/pepper_realtime/    # Shared Kotlin code for all flavors
│   ├── controller/                      # Application logic controllers
│   │   ├── AudioInputController.kt      # Audio input & STT management
│   │   ├── AudioVolumeController.kt     # System volume control
│   │   ├── VideoInputController.kt      # Video streaming interface
│   │   ├── ChatInterruptController.kt   # Interruption logic
│   │   ├── ChatLifecycleController.kt   # App lifecycle orchestration
│   │   ├── ChatRealtimeHandler.kt       # WebSocket event bridging
│   │   ├── ChatRobotLifecycleHandler.kt # Robot lifecycle events
│   │   ├── ChatSessionController.kt     # Session management
│   │   ├── ChatSpeechListener.kt        # Speech recognition callbacks
│   │   ├── ChatTurnListener.kt          # Turn state management
│   │   └── RobotFocusManager.kt         # Robot lifecycle focus management
│   ├── di/                              # Dependency Injection (Hilt)
│   │   ├── AppModule.kt                 # App-level bindings
│   │   ├── ControllerModule.kt          # Controller bindings
│   │   └── CoroutineModule.kt           # Coroutine dispatcher bindings
│   ├── manager/                         # Application managers
│   │   ├── ApiKeyManager.kt             # API key management
│   │   ├── AudioPlayer.kt               # Audio playback engine
│   │   ├── DashboardManager.kt          # Dashboard state management
│   │   ├── DrawingGameManager.kt        # Drawing game state & logic
│   │   ├── EventRulesManager.kt         # Event rules & persistence
│   │   ├── FaceManager.kt               # Face recognition & settings
│   │   ├── MelodyManager.kt             # Melody playback coordination
│   │   ├── MemoryGameManager.kt         # Memory game state & logic
│   │   ├── NavigationManager.kt         # Navigation overlay state
│   │   ├── PermissionManager.kt         # Android permission handling
│   │   ├── QuizGameManager.kt           # Quiz game state & logic
│   │   ├── RealtimeAudioInputManager.kt # Audio input for Realtime API
│   │   ├── SessionImageManager.kt       # Temporary image cleanup
│   │   ├── SettingsRepository.kt        # Settings data repository
│   │   ├── SpeechRecognizerManager.kt   # Azure Speech integration
│   │   ├── TicTacToeGameManager.kt      # TicTacToe game state & logic
│   │   ├── TurnManager.kt               # Conversation turn state machine
│   │   └── YouTubePlayerManager.kt      # YouTube playback management
│   ├── network/                         # Network & API communication
│   │   ├── HttpClientManager.kt         # Shared HTTP client with suspend functions
│   │   ├── RealtimeApiProvider.kt       # API provider definitions
│   │   ├── RealtimeEventHandler.kt      # WebSocket event parsing
│   │   ├── RealtimeEvents.kt            # WebSocket event data classes
│   │   ├── RealtimeSessionManager.kt    # WebSocket connection handling
│   │   └── SshConnectionHelper.kt       # SSH utilities
│   ├── service/                         # Background services (shared)
│   │   ├── LocalFaceRecognitionService.kt # Local face recognition (Pepper head)
│   │   └── YouTubeSearchService.kt      # YouTube Data API client
│   ├── robot/                           # Robot abstraction interfaces
│   │   ├── RobotController.kt           # Interface for robot control
│   │   └── RobotLifecycleBridge.kt      # Interface for lifecycle events
│   ├── data/                            # Data models and providers
│   │   ├── BasicEmotion.kt              # Emotion definitions
│   │   ├── LocationProvider.kt          # Map location management
│   │   ├── PerceptionData.kt            # Human perception data classes
│   │   └── SavedLocation.kt             # Location data class
│   ├── ui/                              # UI Components and Helpers
│   │   ├── ChatActivity.kt              # Main UI entry point
│   │   ├── ChatMessage.kt               # Message data class
│   │   ├── ChatViewModel.kt             # MVVM ViewModel (UI state management)
│   │   ├── UiState.kt                   # UI state data classes
│   │   ├── YouTubePlayerDialog.kt       # YouTube player UI
│   │   └── compose/                     # Jetpack Compose UI
│   │       ├── MainScreen.kt            # Main app scaffold & navigation
│   │       ├── ChatScreen.kt            # Main chat LazyColumn
│   │       ├── ChatTheme.kt             # App theme & colors
│   │       ├── MessageBubble.kt         # User/Robot message bubbles
│   │       ├── FunctionCallCard.kt      # Expandable function call cards
│   │       ├── ChatImage.kt             # Image messages with Coil
│   │       ├── NavigationOverlay.kt     # Map & navigation overlay
│   │       ├── dashboard/               # Perception dashboard (modular)
│   │       │   ├── DashboardOverlay.kt          # Main dashboard container
│   │       │   ├── DashboardComponents.kt       # Shared colors, dialogs, sliders
│   │       │   ├── LiveViewContent.kt           # Tab 1: Live human detection
│   │       │   ├── RadarViewContent.kt          # Tab 2: Radar canvas view
│   │       │   ├── KnownFacesContent.kt         # Tab 3: Face management
│   │       │   └── PerceptionSettingsContent.kt # Tab 4: Settings
│   │       ├── games/                   # Game UI components
│   │       │   ├── DrawingCanvasDialog.kt # Drawing canvas UI
│   │       │   ├── TicTacToeDialog.kt   # TicTacToe game UI
│   │       │   ├── QuizDialog.kt        # Quiz question UI
│   │       │   └── MemoryGameDialog.kt  # Memory game UI
│   │       └── settings/                # Settings UI
│   │           ├── SettingsScreen.kt    # Main settings screen
│   │           └── SettingsComponents.kt # Reusable settings components
│   └── tools/                           # Tool implementations (shared logic)
│       ├── Tool.kt                      # Tool interface
│       ├── ToolContext.kt               # Shared tool context
│       ├── ToolContextFactory.kt        # Tool context creation
│       ├── ToolRegistry.kt              # Tool registration system
│       ├── games/                       # Game tools
│       │   ├── DrawingGameTool.kt       # Start drawing game tool
│       │   ├── MemoryCard.kt            # Memory card data class
│       │   ├── MemoryGameTool.kt        # Start memory game tool
│       │   ├── QuizTool.kt              # Present quiz question tool
│       │   ├── TicTacToeGame.kt         # TicTacToe game logic
│       │   ├── TicTacToeStartTool.kt    # Start TicTacToe tool
│       │   └── TicTacToeMoveTool.kt     # Make TicTacToe move tool
│       └── [other categories]/...       # Other tools (entertainment, information, etc.)
│
├── pepper/java/ch/fhnw/pepper_realtime/    # Pepper-specific implementations
│   ├── controller/
│   │   ├── GestureController.kt         # Real Pepper animations
│   │   ├── MovementController.kt        # Real robot movement
│   │   └── VideoInputControllerImpl.kt  # Pepper camera video streaming
│   ├── manager/
│   │   ├── NavigationServiceManager.kt  # Real navigation system
│   │   ├── LocalizationCoordinator.kt   # Real localization logic
│   │   └── TouchSensorManager.kt        # Real touch sensor handling
│   ├── service/
│   │   ├── PerceptionService.kt         # Real human detection (QiSDK)
│   │   └── VisionService.kt             # Pepper head camera
│   ├── robot/
│   │   ├── RobotControllerImpl.kt       # Real QiContext implementation
│   │   ├── RobotLifecycleBridgeImpl.kt  # QiSDK lifecycle integration
│   │   └── RobotSafetyGuard.kt          # Movement safety checks
│   ├── data/
│   │   └── NavigationMapCache.kt        # Real map data caching
│   └── ui/
│       └── MapPreviewView.kt            # Real map visualization view
│
└── standalone/java/ch/fhnw/pepper_realtime/   # Standalone stub implementations
    ├── controller/
    │   ├── GestureController.kt         # Stub (log only)
    │   ├── MovementController.kt        # Stub (log only)
    │   └── VideoInputControllerImpl.kt  # Android Camera2 video streaming
    ├── manager/
    │   ├── NavigationServiceManager.kt  # Stub (simulated navigation)
    │   ├── LocalizationCoordinator.kt   # Stub (simulated localization)
    │   └── TouchSensorManager.kt        # Stub (log only)
    ├── service/
    │   ├── PerceptionService.kt         # Stub (simulated detection)
    │   └── VisionService.kt             # Android Camera2 API implementation
    ├── robot/
    │   ├── RobotControllerImpl.kt       # Stub implementation
    │   ├── RobotLifecycleBridgeImpl.kt  # Simulated lifecycle
    │   └── RobotSafetyGuard.kt          # Stub implementation
    ├── data/
    │   └── NavigationMapCache.kt        # Stub (no map data)
    └── ui/
        └── MapPreviewView.kt            # Stub (empty view)
```

### Key Configuration Files
- `local.properties.example` - API key template
- `app/build.gradle` - Build configuration and key injection
- `app/src/main/assets/jokes.json` - Joke database

## 🔧 Troubleshooting

### Common Issues

#### Gemini 4 or 3.1 Live disconnects during a long conversation
Muting stops microphone capture and idle reminders; it does not disable touch or perception rules. If Gemini repeatedly closes a quiet connection for inactivity without issuing a new checkpoint, the app can reconnect with the last accepted handle while the resumed connection has received no new client input. Chat events arriving during that handshake wait for setup. No synthetic audio is sent to keep the connection open.

Context window compression (enabled by default) and WebSocket lifetime are independent. For Gemini Live 1, Gemini 4 Live and 3.1 Live the app requests session resumption and keeps the latest usable server checkpoint in memory. On a server rotation or transient transport loss it makes one attempt to resume the same conversation, without replaying audio or tool calls. Audio and context since the last checkpoint may be lost. Without a usable checkpoint, with an outstanding tool call, or if Google refuses the resume, the app reports the disconnect instead of silently starting an empty conversation. Starting a new chat or deliberately disconnecting discards the checkpoint. See [Google's Live session management guide](https://aistudio.google.com/docs/live-api/session-management).

#### Pepper tablet date resets after power-off
- Some Pepper tablets reset to 2010 after being powered off. Incorrect dates can also break TLS connections to AI services.
- Keep Android's **Automatic date & time** enabled and configure a reachable NTP server. On the FHNW legacy WLAN, use `adb shell settings put global ntp_server ntp.fhnw.ch`; external NTP servers are blocked. Restart the tablet after changing its time server.
- On **Pepper with Android 6 (API 23)**, each new voice connection first checks locally for dates before **2024-01-01 UTC**. A plausible date proceeds immediately without an NTP request or recovery wait. For a reset date, the connection waits for Android's time service instead of opening a socket with invalid certificate dates. With automatic time enabled, recovery checks every 5 seconds, requests at most 8 polls spaced at least 30 seconds apart when a network is connected, and stops after at most 10 minutes per connection attempt.
- The status shows **Waiting for network**, **Synchronizing clock**, then **Connecting**. Concurrent connection callers share the same attempt; the 20-second connection setup timeout starts only after clock recovery. Recovery failure leaves the socket unopened and reports a clock error. Leaving the app, disconnecting, or starting a newer session cancels the pending recovery; returning or retrying creates a new attempt. There is no separate automatic session restart racing the initial connection.
- This is a best-effort workaround for Pepper's Android 6 firmware, not a general time-sync service: it does not run while the app is closed, detect small clock errors, guarantee server reachability, change the NTP server, set the clock directly, or require root/additional permissions. Standalone devices and other Android versions are unaffected. The poll broadcast is an internal firmware interface, not a stable public Android API.
- Diagnostics: `adb logcat -v time -s SystemTimeRecovery:V NetworkTimeUpdateService:V NtpTrustedTime:V "*:S"`. A sent poll is not proof of successful synchronization; check the subsequent clock and system logs.

#### "Not connected to server"
- Check your OpenAI, Azure OpenAI, x.ai, or Google API key and endpoint
- Verify internet connectivity
- For Azure: Ensure the deployment name matches your Azure setup
- For x.ai: Ensure `XAI_API_KEY` is set and select `grok-voice-3.0`. If a legacy model selection is rejected by the API, switch to `grok-voice-3.0` in settings.

#### "Vision analysis not available"
- Vision works automatically with `gpt-realtime-2.1`, `gpt-realtime-2.1-mini`, `gpt-realtime-2`, `gpt-realtime-1.5`, `gpt-realtime`, and `gpt-realtime-mini` models (built-in)
- For other models (preview models, x.ai Grok): Add `GROQ_API_KEY` to `local.properties` for Groq-based vision
- Check camera permissions and robot focus

#### "Feature requires API key"
- Each feature shows helpful setup instructions
- Add the corresponding API key to `local.properties`
- Rebuild and reinstall the app

#### Navigation Issues

**"No map available for navigation"**
- Create an environment map first using "Create a map"
- Guide Pepper through the room completely
- Finish the mapping process with "Finish the map"

**"Location not found"** 
- The AI now suggests available locations automatically
- Check spelling and pronunciation of location names
- Use the suggested location names from the AI

**"Mapping timeout"**
- Ensure room has good lighting and visual features
- Avoid rooms with mostly blank walls or mirrors
- Try mapping smaller sections of large rooms
- Check for obstacles blocking Pepper's movement

**"High precision vs standard locations"**
- Locations saved during active mapping are most accurate
- Locations saved after mapping are less precise but still functional
- For best results, save important locations during the mapping process

**"My saved locations disappeared"**
- Starting a new map preserves the current locations; only a successful map save activates the draft's destinations
- This prevents navigation errors caused by incompatible coordinate systems
- Each map creates its own coordinate system, making old locations invalid
- Simply re-save your important locations after creating the new map

### Pepper Tablet Performance Optimization

The Pepper 1.8a tablet (`LPT_200AR`) runs Android 6.0 (API 23) on a MediaTek MT8127 (quad-core Cortex-A7 @ 1.3 GHz) with only **~1 GB of RAM (971 MB usable)**. If the tablet feels sluggish or animations stutter, the most common cause is **RAM exhaustion and ZRAM swap thrashing** rather than CPU load:

- When a Google account is signed in and Google Play Store is active, Google apps and Google Play Services silently auto-update to modern builds designed for 8–16 GB RAM devices. On a 1 GB tablet, those background processes (`googlequicksearchbox`, `vending`, `gms`, `gm`, calendar sync, YouTube, Maps, Gboard) can consume **350+ MB PSS plus 150+ MB in ZRAM swap**, leaving almost no free memory for Android or this app.

#### 1. Deploy the Minified Pepper Release Build
Always install the `pepperRelease` APK (see [Connect to Pepper and Deploy](#5-connect-to-pepper-and-deploy)) rather than a debug build for everyday use. Release builds enable R8 code/resource shrinking and restrict native libraries to `armeabi-v7a`, cutting the APK size from ~136 MB down to ~32 MB and reducing DEX memory usage.

#### 2. Remove Unused Google & Logger Bloat via ADB (No Root Required)
On non-root Android 6.0, `pm disable-user` is blocked for the ADB shell user, but `pm uninstall <pkg>` safely reverts updated system apps to their lightweight factory versions and `pm uninstall -k --user 0 <pkg>` removes unused apps for user 0.

```bash
# Connect to the Pepper tablet via ADB (replace with your tablet's IP)
adb connect <PEPPER_TABLET_IP>:5555

# Revert keyboard and Chrome updates to lightweight factory versions (keeps both apps)
adb shell pm uninstall com.google.android.inputmethod.latin
adb shell pm uninstall com.android.chrome

# Remove unused Google & MediaTek background bloat for user 0
for pkg in \
  com.google.android.googlequicksearchbox \
  com.android.vending \
  com.google.android.gm \
  com.google.android.youtube \
  com.google.android.apps.maps \
  com.google.android.videos \
  com.google.android.syncadapters.calendar \
  com.google.android.syncadapters.contacts \
  com.android.calendar \
  com.google.android.feedback \
  com.google.android.partnersetup \
  com.google.android.configupdater \
  com.google.android.marvin.talkback \
  com.mediatek.mtklogger; do
  adb shell pm uninstall "$pkg" 2>/dev/null
  adb shell pm uninstall -k --user 0 "$pkg"
done
```

> **Do NOT remove:**
> - `com.google.android.webview` — required by the in-app YouTube player (`YouTubePlayerDialog`).
> - `com.google.android.inputmethod.latin` — only revert its update above; keep the factory keyboard installed.
> - Pepper / SoftBank system packages: `com.aldebaran.robotservice`, `com.anc.usbcontrolservice`, `jp.softbank.uimanager`, `jp.softbank.tabletbrowser`, `com.softbankrobotics.adeclient`.

#### 3. Revert Google Play Services (`com.google.android.gms`) to Factory Version
Modern Google Play Services updates alone can consume **~160+ MB PSS**. This app does not depend on Google Play Services. To revert it to the lightweight 2016 factory APK (~35 MB PSS):

1. On the tablet, open **Settings → Security → Device administrators** and uncheck the Google Play Services entries (otherwise ADB returns `DELETE_FAILED_DEVICE_POLICY_MANAGER`).
2. Run:
   ```bash
   adb shell pm uninstall com.google.android.gms
   ```
   *(Because Play Store was removed in step 2, Google Play Services will not auto-update again.)*
3. Reboot the tablet once to clear remaining ZRAM swap.

#### 4. Disable Android System Animations
```bash
adb shell settings put global window_animation_scale 0.0
adb shell settings put global transition_animation_scale 0.0
adb shell settings put global animator_duration_scale 0.0
```

#### 5. Verify RAM Usage & Improve Debugging Logs (Optional)
```bash
# Check top memory consumers and free RAM / ZRAM swap
adb shell "dumpsys meminfo | head -n 25; dumpsys meminfo | tail -n 10"

# Optional: enlarge Android 6's tiny 256 KB logcat ring buffer (wraps in <60s) to 2 MB
adb shell logcat -G 2M
```

### Logging
The app provides detailed logs for debugging:
```bash
# View all logs
adb logcat | grep -E "(ChatActivity|ApiKeyManager|ToolExecutor)"

# View navigation logs specifically
adb logcat | grep -E "(MovementController|ToolExecutor.*navigate|ToolRegistry.*location)"

# View mapping logs
adb logcat | grep -E "(LocalizeAndMap|mapping|create_environment_map)"

# View audio timing diagnostics without conversation content
adb logcat -v time -s AudioTiming:I "*:S"
```

`AudioTiming` records capture throughput, outgoing queue size, first Gemini audio receipt, and local playback stages. These measurements do not change audio buffering or routing. The interval since the last input transcript is not a speech-end latency measurement; Android playback-head progress also does not measure the actual onset of sound from Pepper's head speakers.

## 🤝 Contributing

1. **Fork** the repository
2. **Create** a feature branch
3. **Add** your improvements
4. **Test** thoroughly
5. **Submit** a pull request

### Development Guidelines
- Follow existing Kotlin code style and conventions
- Use Kotlin idioms (null safety, extension functions, data classes)
- Add proper error handling with Result types or sealed classes
- Update documentation
- Test with missing API keys

### Maintenance Plan
This project is actively maintained. Issues are monitored, and pull requests for bug fixes and feature enhancements are welcome and will be reviewed.

## 📝 Citation

If you use this framework in your research, please cite our paper:

> Erich Studerus, Vivienne Jia Zhong, and Stephan Vonschallen. 2026. A Framework for Low-Latency, LLM-Driven Multimodal Interaction on the Pepper Robot. In *Proceedings of the 21st ACM/IEEE International Conference on Human-Robot Interaction (HRI '26)*, March 16–19, 2026, Edinburgh, Scotland, UK. ACM. [https://doi.org/10.1145/3757279.3788808](https://doi.org/10.1145/3757279.3788808)

```bibtex
@inproceedings{studerus2026pepper,
  author    = {Studerus, Erich and Zhong, Vivienne Jia and Vonschallen, Stephan},
  title     = {A Framework for Low-Latency, LLM-Driven Multimodal Interaction on the Pepper Robot},
  booktitle = {Proceedings of the 21st ACM/IEEE International Conference on Human-Robot Interaction},
  series    = {HRI '26},
  year      = {2026},
  location  = {Edinburgh, Scotland, UK},
  publisher = {ACM},
  doi       = {10.1145/3757279.3788808},
  url       = {https://doi.org/10.1145/3757279.3788808}
}
```

## 📄 License

This project is licensed under the MIT License - see the [LICENSE](LICENSE) file for details.

## 🙏 Acknowledgments

- **OpenAI** - Realtime API
- **x.ai** - Grok Voice Agent API (`grok-voice-3.0`, `grok-voice-think-fast-2.0`, `grok-voice-think-fast-1.0`, `grok-voice-fast-1.0`)
- **SoftBank Robotics** - Pepper robot platform
- **Microsoft** - Azure Speech and OpenAI services
- **Groq** - Alternative vision analysis provider
- **OpenWeatherMap** - Weather data

---

**Happy coding with Pepper! 🤖✨**
