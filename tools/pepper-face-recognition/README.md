# Pepper Head-Based Perception System

This directory contains the complete perception system running on Pepper's head computer (Intel Atom E3845). It provides real-time face detection, recognition, tracking, and gaze detection via WebSocket streaming.

## System Architecture

The system must run on **Python 3.7+** for OpenCV support, but Pepper's OS is **Python 2.7**.
Additionally, while the CPU is 64-bit, the **Userspace is 32-bit (i386)**.

**Solution:** We cross-compile a standalone Python 3.7 environment with OpenCV/YuNet/SFace in a 32-bit Docker container and deploy it to the robot.

## Overview

- **Detection**: YuNet CNN for robust face detection
- **Recognition**: SFace for 128-dimensional feature extraction  
- **Tracking**: Stable track IDs across frames using Kalman filtering
- **Gaze Detection**: Determines if a person is looking at the robot
- **Streaming**: Real-time WebSocket updates (~3-5 Hz)
- **Storage**: Face embeddings stored in `/home/nao/face_data/faces.pkl`

## Architecture

```
┌────────────────────────────────────────────────────────────────────────────┐
│                              PEPPER HEAD (Python)                          │
├────────────────────────────────────────────────────────────────────────────┤
│                                                                            │
│  ┌──────────────────────┐     ┌─────────────────────────────────────────┐  │
│  │   camera_daemon.py   │     │       face_recognition_server.py        │  │
│  │   (Python 2.7)       │     │       (Python 3.7 / i386)               │  │
│  │                      │     │                                         │  │
│  │ • Persistent camera  │     │ • Face detection (YuNet)                │  │
│  │   subscription       │     │ • Face recognition (SFace)              │  │
│  │ • RGB + Head sync    │     │ • Face tracking (FaceTracker)           │  │
│  │ • Shared Memory      │     │ • Gaze detection                        │  │
│  │   Writer (/dev/shm)  │====▶│ • Shared Memory Reader                  │  │
│  └──────────────────────┘     │                                         │  │
│                               │ HTTP Server @5000 (Legacy/Fallback)     │  │
│                               └────────────────┬────────────────────────┘  │
│                                                │                           │
│                               ┌────────────────▼────────────────────────┐  │
│                               │      perception_websocket.py            │  │
│                               │      (WebSocket Server @5002)           │  │
│                               │                                         │  │
│                               │ • Real-time people streaming            │  │
│                               │ • Settings sync                         │  │
│                               │ • Face registration commands            │  │
│                               │ • Bidirectional communication           │  │
│                               └────────────────┬────────────────────────┘  │
└────────────────────────────────────────────────┼───────────────────────────┘
                                                 │
                                    WebSocket (ws://198.18.0.1:5002)
                                                 │
┌────────────────────────────────────────────────┼────────────────────────────┐
│                            PEPPER TABLET (Android)                          │
├────────────────────────────────────────────────┼────────────────────────────┤
│                               ┌────────────────▼────────────────────────┐   │
│                               │    PerceptionWebSocketClient.kt         │   │
│                               │                                         │   │
│                               │ • WebSocket connection (OkHttp)         │   │
│                               │ • Auto-reconnect                        │   │
│                               │ • Kotlin Flows for reactive updates     │   │
│                               └────────────────┬────────────────────────┘   │
│                                                │                            │
│                               ┌────────────────▼────────────────────────┐   │
│                               │       PerceptionService.kt              │   │
│                               │                                         │   │
│                               │ • Flow collection                       │   │
│                               │ • Event detection                       │   │
│                               │ • UI updates                            │   │
│                               └────────────────┬────────────────────────┘   │
│                                                │                            │
│                               ┌────────────────▼────────────────────────┐   │
│                               │        UI (Dashboard, Event Rules)      │   │
│                               └─────────────────────────────────────────┘   │
└─────────────────────────────────────────────────────────────────────────────┘
```

## Installation

### Prerequisites
- Docker (Desktop or Engine) - [Install Docker Desktop](https://www.docker.com/products/docker-desktop/)
- SSH access to Pepper (default: `nao` / `nao`)
- Pepper on same network as your PC

### Build & Deploy (Windows PowerShell, One-Time)

```powershell
cd tools/pepper-face-recognition
.\build.ps1
.\deploy.ps1 -PepperIP "<PEPPER_IP>"
```

The legacy shell scripts target the older dlib setup, not the current OpenCV server.
To run the head-server unit tests without Pepper, use the Python dependencies from
[the CI workflow](../../.github/workflows/android-ci.yml) and run
`python -m unittest discover -s tools/pepper-face-recognition/tests -v` from the repository root.

### Configure Android App

Set in `local.properties`:
```properties
PEPPER_SSH_PASSWORD=nao
```

The Android app **automatically starts** the perception server via SSH when needed. No manual intervention required.

## Performance

### Hybrid Resolution Architecture

To achieve both **fast tracking** and **high-quality recognition**, the system uses a hybrid approach:

1.  **Camera**: Always captures at **VGA (640x480)** resolution.
2.  **Detection**: The frame is downscaled to **QVGA (320x240)** for fast YuNet inference (~120ms).
3.  **Coordinate Scaling**: Detected bounding boxes are scaled back up to VGA coordinates.
4.  **Recognition**: SFace extracts features from the original **VGA crop** (high quality).

This provides the speed of QVGA with the accuracy of VGA.

### By Resolution Setting

The "Camera Resolution" setting now controls the **Detection Resolution** (downscale target):

| Setting | Detect Res | Detection Time | Recognition Quality | Range (approx.) | Use Case |
|---------|------------|----------------|---------------------|-----------------|----------|
| 0 (Low) | QQVGA (160×120) | ~80ms | **High (VGA crop)** | < 1.0m | Ultra-fast tracking, very close |
| **1 (Med)** | **QVGA (320×240)** | **~120ms** | **High (VGA crop)** | **~2.0m** | **Default / Recommended** |
| 2 (High)| VGA (640×480) | ~600ms+ | High (VGA crop) | > 2.0m | Long range (slow updates) |

**Note:** Face registration is instant (no resolution switch delay) and always uses the full VGA frame. Head movements are paused during registration to prevent blur.

### Component Breakdown (Hybrid QVGA Mode)

| Stage | Time | Notes |
|-------|------|-------|
| Frame Capture | < 1ms | **Shared Memory (mmap)** from camera_daemon |
| Face Detection | ~120-220ms | YuNet CNN (i386) - Main bottleneck |
| Face Tracking | ~2-5ms | Angle-based matching (Kalman) |
| Face Recognition | ~1000-1300ms | SFace (Async/Threaded) - **Does not block tracking** |

### Why Detection Scales with Resolution, but Recognition Doesn't

**Detection (YuNet):**
- Must scan the **entire image** to find faces
- Optimization: We run this on a **downscaled copy** (e.g., QVGA) to save massive CPU time (~500ms).

**Recognition (SFace):**
- Works only on the **cropped face region**
- Always scaled to **112×112 pixels** (fixed network input)
- We extract this crop from the **original VGA frame**, ensuring maximum detail (sharp eyes/features) regardless of detection resolution.

### Resolution Impact on Registration Quality

Since the camera always runs at VGA, registration quality is consistently excellent.

| Registration | Face in Image | After Scaling | Quality |
|--------------|---------------|---------------|---------|
| Old QQVGA System | ~15×15 px | 112×112 (pixelated) | ❌ Poor |
| **New Hybrid System** | **~150×150 px** | **112×112 (downscale)** | ✅ **Excellent** |

**Recommendation:** Register faces when the person is **close to the robot** (1-2m).

## Optimizations Implemented

- **Shared Memory (Zero-Copy)**: `camera_daemon.py` writes frames to `/dev/shm`, `face_recognition_server.py` reads them instantly. Eliminates HTTP/TCP overhead (~80ms -> <1ms).
- **Persistent Camera Subscription**: No subscribe/unsubscribe overhead per frame
- **BGR Colorspace**: Direct from NAOqi, no conversion needed
- **Async Recognition**: Non-blocking, runs in separate thread
- **Cached Encodings**: Face database cached with 5s TTL
- **WebSocket Streaming**: Push-based, not polling

## Tracking Robustness

- **World-Position Matching (70cm)**: Faces are matched to existing tracks based on 3D world position
- **Confirmation System**: New tracks require 2 consecutive detections (configurable)
- **Lost Track Buffer (2.5s)**: Tracks are buffered for recovery during head movements
- **Fair Recognition Queue**: Unknown faces are recognized in oldest-first order

## Why OpenCV instead of dlib?

Pepper's head runs on an Intel Atom E3845 CPU, which lacks modern instruction sets like SSE4 and AVX. 
- **dlib**: Requires these instructions or complex cross-compilation, leading to "Illegal instruction" crashes.
- **OpenCV (YuNet + SFace)**: Runs efficiently on older hardware using CNNs optimized for edge devices.

## Server Components

### camera_daemon.py (Python 2.7)

Persistent camera subscription daemon running on port 5050:
- Subscribes once to RGB and Depth cameras
- Provides synchronized frames via binary HTTP endpoint
- Eliminates subscribe/unsubscribe latency per frame

### face_recognition_server.py (Python 3.7)

Main perception server:
- HTTP API on port 5000 (legacy/fallback)
- WebSocket streaming via perception_websocket.py
- Face detection, recognition, and tracking
- Gaze detection based on face position and head angles

### perception_websocket.py (Python 3.7)

WebSocket server on port 5002 for real-time streaming:
- Bidirectional communication
- People updates pushed to clients
- Settings synchronization
- Face management commands

## WebSocket API

### Connection

```
ws://198.18.0.1:5002
```

### Message Types (Client → Server)

| Type | Data | Description |
|------|------|-------------|
| `get_settings` | - | Request current settings |
| `set_settings` | `{max_angle_distance, recognition_threshold, ...}` | Update settings |
| `register_face` | `{name: "..."}` | Register new face from camera |
| `delete_face` | `{name: "..."}` | Delete a face |
| `list_faces` | - | Request face list |
| `ping` | - | Keep-alive |

### Message Types (Server → Client)

| Type | Data | Description |
|------|------|-------------|
| `people` | `{people: [...], timestamp}` | Tracked people update |
| `settings` | `{max_angle_distance, ...}` | Current settings |
| `faces` | `[{name, count}, ...]` | List of known faces |
| `face_registered` | `{success, name, error?}` | Registration result |
| `face_deleted` | `{success, name, error?}` | Deletion result |
| `pong` | - | Keep-alive response |

### People Update Format

```json
{
  "type": "people",
  "data": {
    "people": [
      {
        "track_id": 42,
        "name": "John",
        "looking_at_robot": true,
        "head_direction": 0.0,
        "world_yaw": -5.2,
        "world_pitch": 3.1,
        "distance": 1.5,
        "last_seen_ms": 1702831200000,
        "time_since_seen_ms": 50,
        "track_age_ms": 15000,
        "gaze_duration_ms": 3500
      }
    ]
  },
  "timestamp": 1702831200100
}
```

| Field | Type | Description |
|-------|------|-------------|
| `track_id` | int | Stable ID for this tracked person |
| `name` | string | Recognized name or "Unknown" |
| `looking_at_robot` | bool | Is person looking at the robot? |
| `head_direction` | float | Head yaw ratio (-1=right, 0=center, +1=left) |
| `world_yaw` | float | Horizontal angle from robot (degrees) |
| `world_pitch` | float | Vertical angle from robot (degrees) |
| `distance` | float | Estimated distance in meters |
| `last_seen_ms` | long | Timestamp when last seen |
| `time_since_seen_ms` | long | Milliseconds since last seen |
| `track_age_ms` | long | How long this person has been tracked |
| `gaze_duration_ms` | long | How long person is looking at robot (0 if not looking) |

## HTTP API (Legacy/Fallback)

| Method | Endpoint | Description |
|--------|----------|-------------|
| GET | `/recognize` | Capture image and recognize faces |
| GET | `/people` | Get tracked people with positions and gaze |
| GET | `/faces` | List all registered faces with image URLs |
| GET | `/faces/image?name=X&index=N` | Get specific thumbnail image (index optional, default 0) |
| GET | `/settings` | Get current perception settings |
| POST | `/faces?name=X` | Register new face from camera (adds to existing) |
| POST | `/settings` | Update perception settings |
| DELETE | `/faces?name=X` | Delete all images for a face |
| DELETE | `/faces/image?name=X&index=N` | Delete specific image by index |

### Face List Response Format

```json
{
  "faces": [
    {
      "name": "John",
      "count": 3,
      "image_count": 3,
      "image_urls": [
        "/faces/image?name=John&index=0",
        "/faces/image?name=John&index=1",
        "/faces/image?name=John&index=2"
      ]
    }
  ]
}
```

### Multi-Image Registration

Each person can have multiple registered images from different angles. The Android app displays these as a horizontally scrollable thumbnail gallery with individual delete buttons.

## Configurable Settings

All settings can be changed via WebSocket or HTTP and are applied immediately. A "Reset to Defaults" button is available in the Android app.

| Setting | Default | Range | Description |
|---------|---------|-------|-------------|
| `detection_threshold` | 0.70 | 0.5-0.99 | Min confidence for face detection (filters blur/noise) |
| `recognition_threshold` | 0.42 | 0.25-0.75 | Min cosine similarity threshold (higher = stricter, SFace ref: 0.36) |
| `recognition_cooldown_ms` | 1500 | 1000-10000 | Time between recognition attempts per track |
| `max_angle_distance` | 15.0 | 5-30 | Max angle movement to match same person (degrees) |
| `track_timeout_ms` | 3000 | 1000-10000 | Time before removing lost tracks |
| `confirm_count` | 2 | 1-10 | Detections needed before track is confirmed |
| `lost_buffer_ms` | 2500 | 500-10000 | How long lost tracks stay for recovery |
| `world_match_threshold_m` | 0.7 | 0.3-2.0 | Max 3D distance for track matching (meters) |
| `gaze_center_tolerance` | 0.20 | 0.05-0.5 | How off-center is still "looking at robot" |
| `update_interval_ms` | 100 | 0-1000 | Pause between tracking cycles (0 = max speed) |
| `camera_resolution` | 1 | 0-2 | Detection resolution: 0=Close(<1m), 1=Standard(~2m), 2=Long(>2m) |

## Android Integration

### PerceptionWebSocketClient

Handles all communication with the head server:

```kotlin
// Injected via Hilt
val perceptionWebSocketClient: PerceptionWebSocketClient

// Connect (auto-reconnect on disconnect)
perceptionWebSocketClient.connect()

// Collect people updates
perceptionWebSocketClient.peopleUpdates.collect { update ->
    update.people.forEach { person ->
        Log.i("Person", "${person.name} at ${person.distance}m")
    }
}

// Update settings (applied immediately)
perceptionWebSocketClient.updateSettings(newSettings)

// Face management
perceptionWebSocketClient.registerFace("John Doe")
perceptionWebSocketClient.deleteFace("John Doe")
```

### Event Detection

The `PerceptionService` detects these events from the tracking data:

| Event | Trigger |
|-------|---------|
| `PERSON_APPEARED` | New track ID detected |
| `PERSON_DISAPPEARED` | Track ID not seen for timeout |
| `PERSON_RECOGNIZED` | Name assigned to track |
| `PERSON_LOOKING` | Gaze directed at robot |
| `PERSON_STOPPED_LOOKING` | Gaze directed away |
| `PERSON_APPROACHED_CLOSE` | Distance < 1.5m |
| `PERSON_APPROACHED_INTERACTION` | Distance < 3.0m |

### Event Rule Conditions

Events can be filtered with conditions. Available fields:

| Field | Type | Description | Example |
|-------|------|-------------|---------|
| `personname` | string | Recognized name | `personname = John` |
| `distance` | number | Distance in meters | `distance < 2.0` |
| `peoplecount` | number | Number of tracked people | `peoplecount = 1` |
| `islooking` | boolean | Is looking at robot | `islooking = true` |
| `gazeduration` | number | Gaze duration in ms | `gazeduration > 3000` |
| `trackage` | number | Tracking duration in ms | `trackage > 10000` |
| `robotstate` | string | IDLE, LISTENING, THINKING, SPEAKING | `robotstate = LISTENING` |

**Example Rule:**
- Event: `PERSON_LOOKING`
- Condition: `gazeduration > 3000`
- Template: "Hello! You've been looking at me for {gazeDuration}. Can I help you?"

This rule only fires when someone has been looking at the robot for **more than 3 seconds**, avoiding reactions to brief glances.

### Template Placeholders

| Placeholder | Description |
|-------------|-------------|
| `{personName}` | Recognized name or "Unknown" |
| `{distance}` | Distance (e.g., "1.5m") |
| `{isLooking}` | "true" or "false" |
| `{gazeDuration}` | Gaze duration (e.g., "5s") |
| `{trackAge}` | Tracking duration (e.g., "30s") |
| `{peopleCount}` | Number of people |
| `{robotState}` | Current robot state |
| `{timestamp}` | Current time (HH:mm:ss) |

### Dashboard UI

The People & Faces dashboard shows:
- **Live Tab**: Currently detected people with:
  - Name (recognized or "Unknown")
  - Distance (meters)
  - Position (Left/Front/Right with angle)
  - Gaze (👀 Looking with duration, or ← → ↔ Away)
  - Duration (how long tracked: "5s", "1m 30s", "1h 5m")
- **Radar Tab**: Visual representation of people around the robot
- **Faces Tab**: Review registered faces, start guided registration or add one angle. Onboarding instructions are always in English. The tablet displays the same cues even when speech is unavailable.

Guided registration requires the matching tablet app, camera daemon and face server. Update the files from `scripts/` (including `face_enrollment.py`) and restart the two services together. Updating scripts does not require replacing the face database, photos or models.

The tablet starts an in-memory draft, requests one pose at a time, and receives a JPEG preview (not a face encoding). Only confirmation writes the selected samples. A draft expires after two minutes of inactivity. A separate short timeout in the camera daemon releases the head if communication is lost. Legacy HTTP and WebSocket registration still save a single sample immediately, but use the same capture quality checks.

On heads without the optional `ALBasicAwareness` service the daemon reports `sensor_only`: no movement pause is claimed, and enrollment still rejects moving heads, missing sensor readings and blurry frames.
- **Settings Tab**: Real-time configurable perception parameters

## Manual Server Control (Optional)

The Android app starts the server automatically. These commands are only needed for debugging.

```bash
# View logs
ssh nao@<PEPPER_IP> "tail -f /home/nao/face_data/server.log"

# Check if running
ssh nao@<PEPPER_IP> "ps aux | grep python"

# Restart server manually
ssh nao@<PEPPER_IP> "pkill -f face_recognition_server.py; pkill -f camera_daemon.py"
ssh nao@<PEPPER_IP> "cd /home/nao/face_data && nohup bash run_server.sh > server.log 2>&1 &"
```

By default, the server logs at most one tracking timing summary per minute (processed
frames, FPS and mean processing time). Errors are still logged immediately. For a
short diagnostic run, replace `nohup bash run_server.sh` in the restart command with
`PEPPER_TRACKING_DEBUG=1 nohup bash run_server.sh` to log timings for every frame.
Restart normally afterwards to avoid unnecessary writes to Pepper's flash storage.

## Troubleshooting

### "cannot open shared object file"

```bash
export LD_LIBRARY_PATH=/home/nao/python_packages/libs:$LD_LIBRARY_PATH
```

### "ImportError: No module named cv2"

```bash
export PYTHONPATH=/home/nao/python_packages
```

### WebSocket not connecting

1. Check if server is running: `ps aux | grep python3`
2. Check server logs: `tail -f /home/nao/face_data/server.log`
3. Ensure port 5002 is not blocked

### No faces detected

1. Ensure adequate lighting
2. Person should face the robot directly
3. Check camera resolution setting (higher = better quality, slower)

## Hardware Details

- **Pepper's Head CPU:** Intel Atom E3845 (32-bit, i386 Linux)
- **Python Versions:** 2.7 (NAOqi), 3.7 (recognition)
- **OS:** Gentoo-based Linux (NAOqi OS)
- **Models:** YuNet (Detection), SFace (Recognition) - ONNX format
- **Server IP (from Tablet):** 198.18.0.1
- **Ports:** 5000 (HTTP), 5002 (WebSocket), 5050 (Camera Daemon)

