#!/usr/bin/env python3
"""
Face Recognition Server for Pepper
Provides a REST API for face recognition, registration, and management.
Now includes Head-Based Perception System with tracking and WebSocket streaming.

HTTP Endpoints (port 5000):
- GET /people - Live tracked people with world coordinates
- GET /recognize - One-shot face recognition (legacy)
- GET /faces - List known faces
- GET /settings - Get current perception settings
- POST /faces?name=X - Register new face
- POST /settings - Update perception settings
- DELETE /faces?name=X - Remove face

WebSocket (port 5001):
- Real-time streaming of people updates
- Bidirectional settings synchronization
"""

import os
import sys
import json
import time
import base64
import subprocess
import threading
import struct
import re
import uuid
from contextlib import closing
import http.client
import mmap
import ipaddress
import math
from concurrent.futures import ThreadPoolExecutor
from http.server import HTTPServer, BaseHTTPRequestHandler
from urllib.parse import urlparse, parse_qs

# Add custom packages path
sys.path.insert(0, '/home/nao/python_packages')
os.environ['LD_LIBRARY_PATH'] = '/home/nao/python_packages/libs:' + os.environ.get('LD_LIBRARY_PATH', '')

import cv2
import numpy as np

# Import our modules
from face_enrollment import Enrollment, EnrollmentError, best_sample
from face_database import add_face_samples, remove_face, remove_face_by_index, list_faces, get_all_encodings, get_safe_filename, get_face_image_count, IMAGES_DIR
from recognize_face import capture_image_from_camera, get_face_models, load_ppm_image
from face_tracker import FaceTracker, calculate_head_direction

# WebSocket support (optional - graceful degradation if not available)
try:
    from perception_websocket import (
        start_websocket_server_thread, 
        set_settings_callback,
        set_face_callbacks,
        schedule_broadcast,
        get_settings,
        update_settings,
        get_client_count
    )
    WEBSOCKET_AVAILABLE = True
except ImportError as e:
    print(f"[Warning] WebSocket not available: {e}")
    WEBSOCKET_AVAILABLE = False

# Global models (loaded once)
DETECTOR = None
RECOGNIZER = None

# Global tracker
TRACKER = None
TRACKER_LOCK = threading.Lock()
LAST_SENSOR_DATA = {}
TRACKING_ENABLED = True

# Background tracking
TRACKING_THREAD = None
TRACKING_RUNNING = False
CACHED_PEOPLE = []
LAST_UPDATE_MS = 0

# Cached encodings (avoid reloading database every time)
CACHED_ENCODINGS = None
CACHED_ENCODINGS_TIME = 0
ENCODINGS_CACHE_TTL = 5.0  # Reload every 5 seconds
ENCODINGS_CACHE_LOCK = threading.Lock()

# Async recognition (per-track deduplicated queue so multiple people don't overwrite each other)
RECOGNITION_THREAD = None
RECOGNITION_RUNNING = False
PENDING_RECOGNITION = {}  # track_id -> (image, raw_face)
PENDING_RECOGNITION_MAX = 4
PENDING_RECOGNITION_LOCK = threading.Lock()

# Dynamic settings (can be changed via API/WebSocket)
DETECTION_THRESHOLD = 0.70    # Min confidence for face detection (filters blur/noise)
RECOGNITION_THRESHOLD = 0.42  # Cosine similarity threshold (higher = stricter, SFace ref: 0.363)
RECOGNITION_MARGIN = 0.05     # Min gap between 1st and 2nd enrolled person for moderate matches
DETECTION_RESOLUTION_INDEX = 1  # 0=QQVGA, 1=QVGA (Default), 2=VGA

PORT = 5000
WS_PORT = 5002  # Changed to 5002 to avoid conflicts

# Camera Daemon URL (persistent camera subscriptions)
CAMERA_DAEMON_HOST = '127.0.0.1'
CAMERA_DAEMON_PORT = 5050
CAMERA_DAEMON_URL = f'http://{CAMERA_DAEMON_HOST}:{CAMERA_DAEMON_PORT}'
CAMERA_DAEMON_AVAILABLE = False
HTTP_CONNECTION = None  # Persistent connection

# Fallback to subprocess if daemon not available
SENSOR_SCRIPT = '/home/nao/face_data/get_sensors.py'


def get_persistent_connection():
    """Get or create persistent HTTP connection to Camera Daemon."""
    global HTTP_CONNECTION
    if HTTP_CONNECTION is None:
        HTTP_CONNECTION = http.client.HTTPConnection(CAMERA_DAEMON_HOST, CAMERA_DAEMON_PORT, timeout=1.5)
    return HTTP_CONNECTION


def close_persistent_connection():
    """Close persistent connection on error."""
    global HTTP_CONNECTION
    if HTTP_CONNECTION:
        try:
            HTTP_CONNECTION.close()
        except:
            pass
        HTTP_CONNECTION = None


def get_tracking_interval():
    """Get current tracking interval from settings."""
    if WEBSOCKET_AVAILABLE:
        settings = get_settings()
        return settings.update_interval_ms / 1000.0
    return 0.15  # Default 150ms (faster updates)


def get_recognition_threshold():
    """Get current recognition threshold from settings."""
    global RECOGNITION_THRESHOLD
    if WEBSOCKET_AVAILABLE:
        settings = get_settings()
        return settings.recognition_threshold
    return RECOGNITION_THRESHOLD


def normalize_embedding(encoding):
    """Flatten and L2-normalize an embedding vector for cosine similarity."""
    vec = np.asarray(encoding, dtype=np.float32).reshape(-1)
    norm = float(np.linalg.norm(vec))
    if not math.isfinite(norm) or norm <= 1e-8:
        return None
    return vec / norm


def build_person_centroids(names, unit_encodings):
    """Build normalized mean embedding (centroid) per person."""
    grouped = {}
    for name, enc in zip(names, unit_encodings):
        if enc is not None:
            grouped.setdefault(name, []).append(enc)
    centroids = {}
    for name, vecs in grouped.items():
        mean_vec = np.mean(vecs, axis=0)
        norm = float(np.linalg.norm(mean_vec))
        if math.isfinite(norm) and norm > 1e-8:
            centroids[name] = (mean_vec / norm).astype(np.float32)
    return centroids


def invalidate_encodings_cache():
    """Immediately invalidate cached face encodings after database changes."""
    global CACHED_ENCODINGS, CACHED_ENCODINGS_TIME
    with ENCODINGS_CACHE_LOCK:
        CACHED_ENCODINGS = None
        CACHED_ENCODINGS_TIME = 0


def get_cached_encodings():
    """Get cached normalized encodings and per-person centroids, reloading if needed."""
    global CACHED_ENCODINGS, CACHED_ENCODINGS_TIME
    
    now = time.time()
    with ENCODINGS_CACHE_LOCK:
        if CACHED_ENCODINGS is None or (now - CACHED_ENCODINGS_TIME) > ENCODINGS_CACHE_TTL:
            names, encodings = get_all_encodings()
            valid_names = []
            unit_encodings = []
            for name, enc in zip(names, encodings):
                unit = normalize_embedding(enc)
                if unit is not None:
                    valid_names.append(name)
                    unit_encodings.append(unit)
            centroids = build_person_centroids(valid_names, unit_encodings)
            CACHED_ENCODINGS = (valid_names, unit_encodings, centroids)
            CACHED_ENCODINGS_TIME = now
        return CACHED_ENCODINGS


def match_embedding(encoding, known_names, known_encodings, centroids, threshold, margin=RECOGNITION_MARGIN):
    """
    Match a query embedding against known samples and per-person centroids using cosine similarity.
    Returns (best_name, best_score, all_scores, ambiguous).
    """
    query = normalize_embedding(encoding)
    if query is None or not known_encodings:
        return "Unknown", 0.0, {}, False

    sample_counts = {}
    best_sample_scores = {}
    for known_name, known_enc in zip(known_names, known_encodings):
        if known_enc is None:
            continue
        sim = float(np.dot(known_enc, query))
        sample_counts[known_name] = sample_counts.get(known_name, 0) + 1
        if known_name not in best_sample_scores or sim > best_sample_scores[known_name]:
            best_sample_scores[known_name] = sim

    all_scores = {}
    for name, best_sample_sim in best_sample_scores.items():
        centroid = centroids.get(name) if centroids else None
        if centroid is not None and sample_counts.get(name, 0) >= 2:
            centroid_sim = float(np.dot(centroid, query))
            # Combine best pose match (70%) with person centroid (30%) to balance pose coverage and outlier resistance
            all_scores[name] = 0.7 * best_sample_sim + 0.3 * centroid_sim
        else:
            all_scores[name] = best_sample_sim

    if not all_scores:
        return "Unknown", 0.0, {}, False

    ranked = sorted(all_scores.items(), key=lambda item: item[1], reverse=True)
    top_name, best_score = ranked[0]
    second_score = ranked[1][1] if len(ranked) > 1 else None
    margin_gap = (best_score - second_score) if second_score is not None else None

    ambiguous = False
    best_name = "Unknown"
    if best_score >= threshold:
        # Always require a margin over the runner-up (even at high absolute similarity)
        # so equal or near-equal scores never depend on database ordering.
        if margin_gap is not None and margin_gap < margin:
            ambiguous = True
        else:
            best_name = top_name

    return best_name, best_score, all_scores, ambiguous


def _box_iou(box_a, box_b):
    """Compute IoU between two (x, y, w, h) bounding boxes."""
    ax1, ay1, aw, ah = box_a
    bx1, by1, bw, bh = box_b
    ax2, ay2 = ax1 + aw, ay1 + ah
    bx2, by2 = bx1 + bw, by1 + bh
    ix1, iy1 = max(ax1, bx1), max(ay1, by1)
    ix2, iy2 = min(ax2, bx2), min(ay2, by2)
    iw, ih = max(0.0, ix2 - ix1), max(0.0, iy2 - iy1)
    inter = iw * ih
    if inter <= 0.0:
        return 0.0
    union = (aw * ah) + (bw * bh) - inter
    return inter / union if union > 0.0 else 0.0


def assess_recognition_quality(image, raw_face, min_face_px_vga=40, max_yaw_ratio=0.65, min_blur_var=25.0):
    """
    Fast quality gate before running SFace recognition.
    Filters tiny, clipped, extreme-profile, or severely motion-blurred faces so we don't
    burn the recognition cooldown on unusable frames.
    """
    if image is None or raw_face is None or len(raw_face) < 4:
        return False, "invalid"

    img_h, img_w = image.shape[:2]
    x, y, w, h = int(raw_face[0]), int(raw_face[1]), int(raw_face[2]), int(raw_face[3])
    min_dim = max(24, int(min_face_px_vga * (img_w / 640.0)))
    if w < min_dim or h < min_dim:
        return False, "too_small"

    # Clip to image bounds and verify enough of the face is visible
    x1, y1 = max(0, x), max(0, y)
    x2, y2 = min(img_w, x + w), min(img_h, y + h)
    if (x2 - x1) < int(w * 0.75) or (y2 - y1) < int(h * 0.75):
        return False, "clipped"

    if len(raw_face) >= 14:
        ratio, _ = calculate_head_direction(raw_face)
        if abs(ratio) > max_yaw_ratio:
            return False, "profile"

    crop = image[y1:y2, x1:x2]
    if crop.size == 0:
        return False, "empty"
    gray = cv2.cvtColor(cv2.resize(crop, (64, 64)), cv2.COLOR_BGR2GRAY)
    blur_var = float(cv2.Laplacian(gray, cv2.CV_64F).var())
    if blur_var < min_blur_var:
        return False, "blur"

    return True, "ok"


def refine_face_landmarks(image, raw_face):
    """
    Re-run YuNet on a padded VGA ROI around raw_face so SFace.alignCrop gets pixel-accurate
    5-point landmarks even when live tracking runs at QVGA (320x240).
    """
    if DETECTOR is None or image is None or raw_face is None or len(raw_face) < 14:
        return raw_face
    img_h, img_w = image.shape[:2]
    if img_w <= 320:
        return raw_face

    x, y, w, h = float(raw_face[0]), float(raw_face[1]), float(raw_face[2]), float(raw_face[3])
    pad_x = w * 0.5
    pad_y = h * 0.5
    rx1 = max(0, int(x - pad_x))
    ry1 = max(0, int(y - pad_y))
    rx2 = min(img_w, int(x + w + pad_x))
    ry2 = min(img_h, int(y + h + pad_y))
    if (rx2 - rx1) < 32 or (ry2 - ry1) < 32:
        return raw_face

    roi = image[ry1:ry2, rx1:rx2]
    try:
        roi_faces = detect_faces(roi)
    except Exception:
        return raw_face
    if roi_faces is None or len(roi_faces) == 0:
        return raw_face

    target_cx = x + w * 0.5
    target_cy = y + h * 0.5
    orig_box = (x, y, w, h)
    max_center_dist = 0.35 * max(w, h)
    best_face = None
    best_key = (-1.0, float('-inf'))  # maximize (iou, -center_dist)
    for rf in roi_faces:
        if float(rf[-1]) < max(0.50, DETECTION_THRESHOLD - 0.15):
            continue
        fx, fy = float(rf[0]) + rx1, float(rf[1]) + ry1
        fw, fh = float(rf[2]), float(rf[3])
        if w <= 0 or h <= 0 or fw <= 0 or fh <= 0:
            continue
        # Reject neighboring faces: require matching scale, center proximity, and IoU overlap
        scale_w = fw / w
        scale_h = fh / h
        if not (0.65 <= scale_w <= 1.55 and 0.65 <= scale_h <= 1.55):
            continue
        center_dist = math.hypot((fx + fw * 0.5) - target_cx, (fy + fh * 0.5) - target_cy)
        if center_dist > max_center_dist:
            continue
        iou = _box_iou(orig_box, (fx, fy, fw, fh))
        if iou < 0.40:
            continue
        key = (iou, -center_dist)
        if key > best_key:
            best_key = key
            best_face = rf

    if best_face is None:
        return raw_face

    refined = best_face.copy()
    refined[0] += rx1
    refined[1] += ry1
    for i in range(4, 14, 2):
        refined[i] += rx1
        refined[i + 1] += ry1
    return refined


def recognition_thread_loop():
    """Background thread that handles recognition without blocking tracking."""
    global PENDING_RECOGNITION, RECOGNITION_RUNNING
    
    print("[Recognition] Background recognition thread started")
    
    while RECOGNITION_RUNNING:
        task = None
        
        with PENDING_RECOGNITION_LOCK:
            if PENDING_RECOGNITION:
                track_id = next(iter(PENDING_RECOGNITION))
                image, raw_face = PENDING_RECOGNITION.pop(track_id)
                task = (track_id, image, raw_face)
        
        if task:
            track_id, image, raw_face = task
            try:
                threshold = get_recognition_threshold()
                name, confidence, margin_gap, duration = recognize_single_face_detailed(image, raw_face)
                with TRACKER_LOCK:
                    TRACKER.set_recognition_result(
                        track_id, name, confidence, threshold=threshold, margin_gap=margin_gap
                    )
            except Exception as e:
                print(f"[Recognition] Error: {e}")
        else:
            time.sleep(0.05)  # Small sleep when no work
    
    print("[Recognition] Background recognition thread stopped")


def start_recognition_thread():
    """Start the background recognition thread."""
    global RECOGNITION_THREAD, RECOGNITION_RUNNING
    
    if RECOGNITION_THREAD is not None and RECOGNITION_THREAD.is_alive():
        return
    
    RECOGNITION_RUNNING = True
    RECOGNITION_THREAD = threading.Thread(target=recognition_thread_loop, daemon=True)
    RECOGNITION_THREAD.start()


def stop_recognition_thread():
    """Stop the background recognition thread."""
    global RECOGNITION_RUNNING
    RECOGNITION_RUNNING = False


def queue_recognition(track_id, image, raw_face):
    """Queue a recognition task per track (deduplicated, bounded)."""
    with PENDING_RECOGNITION_LOCK:
        if track_id in PENDING_RECOGNITION:
            # Refresh with newer frame for the same track
            PENDING_RECOGNITION[track_id] = (image.copy(), raw_face.copy())
            return
        if len(PENDING_RECOGNITION) >= PENDING_RECOGNITION_MAX:
            oldest_tid = next(iter(PENDING_RECOGNITION))
            del PENDING_RECOGNITION[oldest_tid]
        PENDING_RECOGNITION[track_id] = (image.copy(), raw_face.copy())

def init_models():
    """Load models into global variables."""
    global DETECTOR, RECOGNIZER, TRACKER
    print("Loading models...")
    DETECTOR, RECOGNIZER = get_face_models()
    
    # Get initial settings
    if WEBSOCKET_AVAILABLE:
        settings = get_settings()
        TRACKER = FaceTracker(
            max_angle_distance=settings.max_angle_distance,
            track_timeout_ms=settings.track_timeout_ms,
            recognition_cooldown_ms=settings.recognition_cooldown_ms,
            gaze_threshold=settings.gaze_center_tolerance,
            confirm_count=settings.confirm_count,
            lost_buffer_ms=settings.lost_buffer_ms,
            world_match_threshold_m=settings.world_match_threshold_m
        )
    else:
        TRACKER = FaceTracker(
            max_angle_distance=15.0,
            track_timeout_ms=3000,
            recognition_cooldown_ms=2000,
            gaze_threshold=0.20,
            confirm_count=2,
            lost_buffer_ms=2500,
            world_match_threshold_m=0.7
        )
    print("Models loaded.")
    
    # Check if Camera Daemon is available
    check_camera_daemon()


def set_camera_resolution(resolution):
    """Set camera resolution on the daemon. 0=QQVGA, 1=QVGA, 2=VGA."""
    if not CAMERA_DAEMON_AVAILABLE:
        return False
    try:
        import urllib.request
        req = urllib.request.urlopen(f"{CAMERA_DAEMON_URL}/set_resolution?res={resolution}", timeout=2.0)
        return req.status == 200
    except Exception as e:
        print(f"[Camera] Failed to set resolution: {e}")
        return False


def apply_settings(settings):
    """Apply new settings to the tracker and recognition."""
    global TRACKER, DETECTION_THRESHOLD, RECOGNITION_THRESHOLD, DETECTION_RESOLUTION_INDEX
    
    with TRACKER_LOCK:
        if TRACKER:
            TRACKER.max_angle_distance = settings.max_angle_distance
            TRACKER.track_timeout_ms = settings.track_timeout_ms
            TRACKER.recognition_cooldown_ms = settings.recognition_cooldown_ms
            TRACKER.gaze_threshold = settings.gaze_center_tolerance
            TRACKER.confirm_count = settings.confirm_count
            TRACKER.lost_buffer_ms = settings.lost_buffer_ms
            TRACKER.world_match_threshold_m = settings.world_match_threshold_m
    
    DETECTION_THRESHOLD = settings.detection_threshold
    RECOGNITION_THRESHOLD = settings.recognition_threshold
    
    # Update detection resolution (Virtual resolution)
    if hasattr(settings, 'camera_resolution'):
        # Map: 0=QQVGA, 1=QVGA, 2=VGA
        DETECTION_RESOLUTION_INDEX = settings.camera_resolution
    
    print(f"[Settings] Applied: detect_conf={settings.detection_threshold}, "
          f"recog_thresh={settings.recognition_threshold}, confirm={settings.confirm_count}")


def check_camera_daemon():
    """Check if camera daemon is available."""
    global CAMERA_DAEMON_AVAILABLE
    try:
        import urllib.request
        req = urllib.request.urlopen(f"{CAMERA_DAEMON_URL}/status", timeout=1.0)
        CAMERA_DAEMON_AVAILABLE = req.status == 200
        if CAMERA_DAEMON_AVAILABLE:
            print("[Camera] Camera Daemon available - using optimized capture")
        return CAMERA_DAEMON_AVAILABLE
    except Exception:
        CAMERA_DAEMON_AVAILABLE = False
        print("[Camera] Camera Daemon not available - using fallback subprocess")
        return False


def raw_to_image(raw_data, width, height):
    """
    Convert raw BGR data from NAOqi to OpenCV image.
    NAOqi ColorSpace 13 = BGR (3 bytes per pixel).
    """
    # BGR has 3 bytes per pixel
    expected_size = width * height * 3
    if len(raw_data) != expected_size:
        print(f"[Camera] Size mismatch: got {len(raw_data)}, expected {expected_size}")
        return None
    
    # Convert bytes to numpy array
    img = np.frombuffer(raw_data, dtype=np.uint8)
    img = img.reshape((height, width, 3))
    
    # Already BGR, no conversion needed!
    return img


# Shared Memory Settings
SHM_PATH = "/dev/shm/pepper_shm"
SHM_SIZE = 4 * 1024 * 1024
SHM_READER = None
NO_NEW_FRAME = object()
FRAME_STALL_SECONDS = 2.0

class SharedMemoryReader:
    def __init__(self):
        self.f = None
        self.m = None
        self.last_seq = -1
        self.last_progress = None
        self.setup()
        
    def setup(self):
        try:
            if not os.path.exists(SHM_PATH):
                return False
            self.f = open(SHM_PATH, "r+b")
            self.m = mmap.mmap(self.f.fileno(), SHM_SIZE, mmap.MAP_SHARED, mmap.PROT_READ)
            print(f"[SHM] Reader initialized")
            return True
        except Exception as e:
            print(f"[SHM] Init failed: {e}")
            return False
            
    def read(self):
        if not self.m:
            if not self.setup():
                return None
                
        try:
            # Read Header
            self.m.seek(0)
            header_bytes = self.m.read(64)
            if len(header_bytes) < 64:
                return None
                
            # Unpack: Magic(4), Seq(4), Ts(8), RGB_W(4), RGB_H(4), RGB_L(4), Head_L(4)
            # Use 'd' for double (8 bytes) which matches Py2 float
            # Correct format: <4sIdIIII (7 items total)
            magic, seq_id, timestamp, rgb_w, rgb_h, rgb_len, head_len = struct.unpack(
                "<4sIdIIII", header_bytes[:32]
            )
            
            if magic != b"PSHM" or not 0 <= time.time() - timestamp <= FRAME_STALL_SECONDS:
                return None
                
            if seq_id == self.last_seq:
                if time.monotonic() - self.last_progress < FRAME_STALL_SECONDS:
                    return NO_NEW_FRAME
                return None  # Frozen producer: allow recovery via HTTP/subprocess.
            
            # Read Data
            self.m.seek(64)
            head_bytes = self.m.read(head_len)
            rgb_bytes = self.m.read(rgb_len)
            
            head = json.loads(head_bytes.decode('utf-8')) if head_len > 0 else {}
            
            image = raw_to_image(rgb_bytes, rgb_w, rgb_h) if rgb_len > 0 else None
            if image is None:
                return None
            self.last_seq = seq_id
            self.last_progress = time.monotonic()
            return {
                'head_yaw': float(head.get('head_yaw', 0.0) or 0.0),
                'head_pitch': float(head.get('head_pitch', 0.0) or 0.0),
                'rgb_image': image,
                'published_at': timestamp,
                'depth_data': None,
                'depth_width': 0,
                'depth_height': 0,
                'head': head
            }
            
        except Exception as e:
            print(f"[SHM] Read error: {e}")
            # Try re-init next time
            try:
                self.m.close()
                self.f.close()
            except:
                pass
            self.m = None
            return None

def get_shm_reader():
    global SHM_READER
    if SHM_READER is None:
        SHM_READER = SharedMemoryReader()
    return SHM_READER


def get_synchronized_frame(*, for_tracking=False):
    """
    Get synchronized frame. 
    Tries Shared Memory first (Zero-Copy), falls back to HTTP.
    """
    # 1. Try Shared Memory
    reader = get_shm_reader()
    frame = reader.read()
    
    if frame is NO_NEW_FRAME:
        return NO_NEW_FRAME if for_tracking else None
        
    if frame is not None and isinstance(frame, dict):
        return frame
        
    # 2. Fallback to HTTP (if SHM failed or not available)
    return get_synchronized_frame_http()


def get_synchronized_frame_http(connection=None):
    """
    Legacy HTTP fetcher.
    """
    try:
        conn = connection or get_persistent_connection()
        
        # Send request
        conn.request("GET", "/frame_bin")
        response = conn.getresponse()
        
        if response.status != 200:
            # Consume body to clear state (though we likely close anyway)
            response.read()
            raise RuntimeError(f"HTTP {response.status}")

        blob = response.read()

        # Current daemon sends head + RGB; older PFR1 daemons also include depth.
        if blob[:4] == b"PFR2":
            fmt = "<4sIHHI"
            _, head_len, rgb_w, rgb_h, rgb_len = struct.unpack_from(fmt, blob)
            depth_w = depth_h = depth_len = 0
        elif blob[:4] == b"PFR1":
            fmt = "<4sIHHIHHI"
            _, head_len, rgb_w, rgb_h, rgb_len, depth_w, depth_h, depth_len = struct.unpack_from(fmt, blob)
        else:
            raise ValueError("Invalid frame magic")
        offset = struct.calcsize(fmt)
        if len(blob) != offset + head_len + rgb_len + depth_len:
            raise ValueError("Invalid frame length")
        head_bytes = blob[offset:offset + head_len]
        offset += head_len
        rgb_bytes = blob[offset:offset + rgb_len]
        offset += rgb_len
        depth_bytes = blob[offset:] if depth_len else None

        head = json.loads(head_bytes.decode("utf-8")) if head_bytes else {}

        result = {
            'head': head,
            'head_yaw': float(head.get('head_yaw', 0.0) or 0.0),
            'head_pitch': float(head.get('head_pitch', 0.0) or 0.0),
            'rgb_image': raw_to_image(rgb_bytes, rgb_w, rgb_h) if rgb_len > 0 else None,
            'depth_data': depth_bytes if depth_len > 0 else None,
            'depth_width': depth_w,
            'depth_height': depth_h,
        }

        return result
        
    except (http.client.HTTPException, ConnectionError, OSError) as e:
        # Connection error - force reconnect next time
        print(f"[Camera] Connection error: {e}")
        if connection is None:
            close_persistent_connection()
        return None
    except Exception as e:
        print(f"[Camera] Frame error: {e}")
        return None


def get_sensor_data(include_depth=False):
    """
    Get sensor data (head angles, optionally depth).
    Uses Camera Daemon if available, falls back to subprocess.
    """
    # If daemon available, use synchronized frame instead
    if CAMERA_DAEMON_AVAILABLE:
        frame = get_synchronized_frame()
        if frame:
            result = {
                'head_yaw': frame['head_yaw'],
                'head_pitch': frame['head_pitch']
            }
            if include_depth and frame['depth_data']:
                result['depth'] = {
                    'width': frame['depth_width'],
                    'height': frame['depth_height'],
                    'data': base64.b64encode(frame['depth_data']).decode('utf-8')
                }
            return result
    
    # Fallback to subprocess
    try:
        cmd = ['python2', SENSOR_SCRIPT]
        if include_depth:
            cmd.append('--depth')
        
        env = os.environ.copy()
        env['PYTHONPATH'] = '/opt/aldebaran/lib/python2.7/site-packages'
        
        result = subprocess.run(
            cmd,
            capture_output=True,
            text=True,
            timeout=2.0,
            env=env
        )
        
        if result.returncode != 0:
            print(f"[Sensors] Error: {result.stderr}")
            return None
        
        return json.loads(result.stdout)
        
    except Exception as e:
        print(f"[Sensors] Exception: {e}")
        return None


MODEL_LOCK = threading.Lock()


def detect_faces(image):
    with MODEL_LOCK:
        DETECTOR.setInputSize((image.shape[1], image.shape[0]))
        _, faces = DETECTOR.detect(image)
        return faces


def encode_face(image, face):
    with MODEL_LOCK:
        return RECOGNIZER.feature(RECOGNIZER.alignCrop(image, face)).copy()


def detect_faces_only(image, scale_x=1.0, scale_y=1.0):
    """
    Run face detection without recognition.
    Accepts an already resized image and scaling factors to map coordinates back.
    Returns list of face data including raw detector output for later recognition.
    Filters out low-confidence detections (blur, noise) based on DETECTION_THRESHOLD.
    """
    faces = detect_faces(image)
    
    if faces is None:
        return []
    
    results = []
    for face in faces:
        # face is [x, y, w, h, x_re, y_re, x_le, y_le, ..., conf]
        # Last value (index 14) is confidence score
        conf = float(face[-1])
        
        # Filter low-confidence detections (blur, motion, noise)
        if conf < DETECTION_THRESHOLD:
            continue
        
        # Scale coordinates back to original image if resized
        if scale_x != 1.0 or scale_y != 1.0:
            # Scale bbox (0-3)
            face[0] *= scale_x
            face[1] *= scale_y
            face[2] *= scale_x
            face[3] *= scale_y
            
            # Scale landmarks (4-13)
            for i in range(4, 14, 2):
                face[i] *= scale_x
                face[i+1] *= scale_y
        
        results.append({
            'location': {
                'left': int(face[0]),
                'top': int(face[1]),
                'right': int(face[0] + face[2]),
                'bottom': int(face[1] + face[3])
            },
            'raw_face': face,  # Keep full detector output with landmarks (now scaled)
            'confidence': conf  # Include confidence for debugging/logging
        })
    
    return results


def recognize_single_face_detailed(image, raw_face):
    """
    Recognize a single face given the raw detector output (with landmarks).
    Refines landmarks on the full-resolution VGA ROI before SFace alignment and uses
    cosine similarity (FR_COSINE equivalent) with per-person centroids and margin check.
    Returns (name, confidence, margin_gap, duration_ms).
    """
    t_start = time.time()
    
    # Use cached normalized encodings and centroids
    known_names, known_encodings, centroids = get_cached_encodings()
    
    if len(known_encodings) == 0:
        return "Unknown", 0.0, None, 0
    
    if raw_face is None:
        print("[Recognition] Error: raw_face is None")
        return "Unknown", 0.0, None, 0
    
    try:
        refined_face = refine_face_landmarks(image, raw_face)
        encoding = encode_face(image, refined_face)
        
        threshold = get_recognition_threshold()
        best_name, best_score, all_scores, ambiguous = match_embedding(
            encoding, known_names, known_encodings, centroids, threshold
        )
        ranked_scores = sorted(all_scores.values(), reverse=True)
        margin_gap = (ranked_scores[0] - ranked_scores[1]) if len(ranked_scores) > 1 else None
        
        duration = (time.time() - t_start) * 1000
        
        scores_str = ", ".join([f"{n}={s:.3f}" for n, s in sorted(all_scores.items(), key=lambda x: x[1], reverse=True)])
        amb_note = " [AMBIGUOUS]" if ambiguous else ""
        print(f"[Recognition] {duration:.0f}ms | Similarities: {scores_str} | Best: {best_name} (sim={best_score:.3f}, thr={threshold:.2f}){amb_note}")
        
        confidence = max(0.0, min(1.0, float(best_score))) if best_score > 0.0 else 0.0
        return best_name, confidence, margin_gap, duration
        
    except Exception as e:
        print(f"[Recognition] Error: {e}")
        return "Unknown", 0.0, None, 0


def recognize_single_face(image, raw_face):
    """Backward-compatible wrapper returning (name, confidence, duration_ms)."""
    name, confidence, _, duration = recognize_single_face_detailed(image, raw_face)
    return name, confidence, duration


class TrackingTiming:
    def __init__(self, debug=False, clock=time.monotonic):
        self.debug = debug
        self.clock = clock
        self.start = clock()
        self.frames = 0
        self.total_ms = 0

    def record(self, total, frame, resize, detect, track, recog):
        if self.debug:
            print(f"[Timing] frame={frame:.0f}ms, resize={resize:.0f}ms, detect={detect:.0f}ms, "
                  f"track={track:.0f}ms, recog={recog:.0f}ms, total={total}ms")
        self.frames += 1
        self.total_ms += total
        now = self.clock()
        elapsed = now - self.start
        if elapsed >= 60:
            print(f"[Timing] frames={self.frames}, fps={self.frames / elapsed:.1f}, "
                  f"mean={self.total_ms / self.frames:.1f}ms")
            self.start = now
            self.frames = self.total_ms = 0


TRACKING_TIMING = TrackingTiming(debug=os.environ.get('PEPPER_TRACKING_DEBUG') == '1')


def update_tracking_once():
    """
    Single tracking update cycle:
    1. Get synchronized frame (RGB + Depth + Head Angles) from Camera Daemon
       OR fallback to parallel subprocess calls
    2. Detect faces
    3. Update tracker
    4. Run recognition for tracks that need it
    
    Returns (people_list, update_time_ms).
    """
    global LAST_SENSOR_DATA
    
    start_time = time.time()
    
    with TRACKER_LOCK:
        image = None
        head_yaw = 0.0
        head_pitch = 0.0
        depth_data = None
        depth_width = 0
        depth_height = 0
        
        t_frame = 0
        pose_observed = False
        
        # Try Camera Daemon first (synchronized, fast)
        if CAMERA_DAEMON_AVAILABLE:
            t0 = time.time()
            frame = get_synchronized_frame(for_tracking=True)
            if frame is NO_NEW_FRAME:
                return None, 0  # No observation: don't update tracks or broadcast old data.
            t_frame = (time.time() - t0) * 1000
            if frame and frame.get('rgb_image') is not None:
                image = frame['rgb_image']
                head_yaw = frame.get('head_yaw', 0.0)
                head_pitch = frame.get('head_pitch', 0.0)
                depth_data = frame.get('depth_data')
                depth_width = frame.get('depth_width', 0)
                depth_height = frame.get('depth_height', 0)
                
                # Update sensor data cache
                LAST_SENSOR_DATA = {
                    'head_yaw': head_yaw,
                    'head_pitch': head_pitch
                }
                
                # Extract camera offsets
                head = frame.get('head') or {}
                camera_offsets = head.get('camera_offsets')
                published = frame.get('published_at')
                pose_observed = (head.get('head_yaw') is not None and published is not None
                                 and 0 <= time.time() - published <= 0.75)
        
        # Fallback to subprocess if daemon not available or failed
        if image is None:
            camera_offsets = None
            # Get sensor data AND capture image IN PARALLEL
            with ThreadPoolExecutor(max_workers=2) as executor:
                sensor_future = executor.submit(get_sensor_data, True)  # include_depth=True
                image_future = executor.submit(capture_image_from_camera)
                
                sensor_data = sensor_future.result()
                img_path = image_future.result()
            
            # Process sensor data
            if sensor_data and 'error' not in sensor_data:
                LAST_SENSOR_DATA = sensor_data
            
            head_yaw = LAST_SENSOR_DATA.get('head_yaw', 0.0)
            head_pitch = LAST_SENSOR_DATA.get('head_pitch', 0.0)
            
            # Get depth data if available
            if 'depth' in LAST_SENSOR_DATA:
                depth_info = LAST_SENSOR_DATA['depth']
                depth_width = depth_info.get('width', 0)
                depth_height = depth_info.get('height', 0)
                depth_b64 = depth_info.get('data', '')
                if depth_b64:
                    depth_data = base64.b64decode(depth_b64)
            
            # Load image from file
            if not img_path:
                return TRACKER.to_dict(), 0
            
            try:
                image = load_ppm_image(img_path)
            except Exception as e:
                print(f"[Tracking] Image load error: {e}")
                return TRACKER.to_dict(), 0
        
        height, width = image.shape[:2]
        
        # 3. Detect faces (with Resize timing)
        t_before_resize = time.time()
        
        # Prepare image for detection (resize if needed)
        detect_image = image
        scale_x = 1.0
        scale_y = 1.0
        
        target_width = width
        if DETECTION_RESOLUTION_INDEX == 0:  # QQVGA
            target_width = 160
        elif DETECTION_RESOLUTION_INDEX == 1:  # QVGA
            target_width = 320
            
        if target_width < width:
            scale = target_width / float(width)
            target_height = int(height * scale)
            detect_image = cv2.resize(image, (target_width, target_height))
            scale_x = width / float(target_width)
            scale_y = height / float(target_height)
            
        t_resize = (time.time() - t_before_resize) * 1000
        
        t1 = time.time()
        faces = detect_faces_only(detect_image, scale_x, scale_y)
        t_detect = (time.time() - t1) * 1000
        
        # 4. Update tracker
        t2 = time.time()
        TRACKER.update(
            faces=faces,
            image_width=width,
            image_height=height,
            head_yaw=head_yaw,
            head_pitch=head_pitch,
            depth_data=depth_data,
            depth_width=depth_width,
            depth_height=depth_height,
            camera_offsets=camera_offsets,
            pose_observed=pose_observed
        )
        t_track = (time.time() - t2) * 1000
        
        # 5. Queue recognition for tracks that need it (NON-BLOCKING with quality gate)
        t3 = time.time()
        tracks_needing_recognition = TRACKER.get_tracks_needing_recognition(get_recognition_threshold())
        
        for track_id in tracks_needing_recognition:
            raw_face = TRACKER.get_track_raw_face(track_id)
            if raw_face is None:
                continue
            ok, reason = assess_recognition_quality(image, raw_face)
            if not ok:
                # Don't burn the full cooldown on a blurry/tiny/profile frame
                TRACKER.mark_recognition_deferred(track_id)
                continue
            # Queue ONE high-quality track per cycle for async recognition
            queue_recognition(track_id, image, raw_face)
            TRACKER.mark_recognition_pending(track_id)
            break
        t_recog = (time.time() - t3) * 1000
        
        update_time = int((time.time() - start_time) * 1000)
        
        TRACKING_TIMING.record(update_time, t_frame, t_resize, t_detect, t_track, t_recog)
        
        return TRACKER.to_dict(), update_time


def background_tracking_loop():
    """
    Background thread that continuously updates tracking.
    Broadcasts updates to WebSocket clients if available.
    """
    global CACHED_PEOPLE, LAST_UPDATE_MS, TRACKING_RUNNING
    
    print("[Tracking] Background thread started")
    last_broadcast = None
    
    while TRACKING_RUNNING:
        min_delay = 0.0
        try:
            people, update_ms = update_tracking_once()
            if people is None:
                min_delay = 0.05  # Avoid spinning even in max-speed mode.
            else:
                CACHED_PEOPLE = people
                LAST_UPDATE_MS = update_ms
                if FOLLOW_ACTIVE:
                    push_follow_hints(people)
            
            # Broadcast to WebSocket clients if data changed
            if people is not None and WEBSOCKET_AVAILABLE and get_client_count() > 0:
                current_state = json.dumps(people)
                if current_state != last_broadcast:
                    schedule_broadcast({
                        'people': people,
                        'head_angles': {
                            'yaw': LAST_SENSOR_DATA.get('head_yaw', 0.0),
                            'pitch': LAST_SENSOR_DATA.get('head_pitch', 0.0)
                        },
                        'timing': {
                            'update_ms': update_ms
                        }
                    })
                    last_broadcast = current_state
                    
        except Exception as e:
            print(f"[Tracking] Error in background loop: {e}")
        
        # Dynamic update interval from settings
        interval = max(min_delay, get_tracking_interval())
        
        # Wait before next update (but check if we should stop)
        deadline = time.monotonic() + interval
        while TRACKING_RUNNING:
            remaining = deadline - time.monotonic()
            if remaining <= 0:
                break
            time.sleep(min(0.1, remaining))
    
    print("[Tracking] Background thread stopped")


def start_background_tracking():
    """Start the background tracking and recognition threads."""
    global TRACKING_THREAD, TRACKING_RUNNING
    
    if TRACKING_THREAD is not None and TRACKING_THREAD.is_alive():
        return  # Already running
    
    TRACKING_RUNNING = True
    TRACKING_THREAD = threading.Thread(target=background_tracking_loop, daemon=True)
    TRACKING_THREAD.start()
    
    # Also start async recognition thread
    start_recognition_thread()


def stop_background_tracking():
    """Stop the background tracking thread."""
    global TRACKING_RUNNING
    TRACKING_RUNNING = False


def recognize_process(image):
    """Process image for recognition using pre-loaded models."""
    faces = detect_faces(image)
    
    if faces is None:
        return []
        
    results = []
    known_names, known_encodings, centroids = get_cached_encodings()
    threshold = get_recognition_threshold()
    
    for face_idx, face in enumerate(faces):
        if float(face[-1]) < DETECTION_THRESHOLD:
            continue
        encoding = encode_face(image, face)
        
        name = "Unknown"
        confidence = 0.0
        
        if len(known_encodings) > 0:
            best_name, best_score, all_scores, ambiguous = match_embedding(
                encoding, known_names, known_encodings, centroids, threshold
            )
            scores_str = ", ".join([f"{n}={s:.3f}" for n, s in sorted(all_scores.items(), key=lambda x: x[1], reverse=True)])
            amb_note = " [AMBIGUOUS]" if ambiguous else ""
            print(f"[Face {face_idx}] Similarities: {scores_str} | Best: {best_name} (sim={best_score:.3f}) | Threshold: >={threshold:.2f}{amb_note}")
            
            name = best_name
            confidence = max(0.0, min(1.0, float(best_score))) if best_score > 0.0 else 0.0
            
        results.append({
            'name': name,
            'confidence': float(confidence),
            'location': {
                'left': int(face[0]),
                'top': int(face[1]),
                'right': int(face[0] + face[2]),
                'bottom': int(face[1] + face[3])
            }
        })
        
    return results


def pause_awareness():
    """Pause head movements via camera daemon."""
    try:
        import urllib.request
        req = urllib.request.urlopen(f"{CAMERA_DAEMON_URL}/pause_awareness", timeout=2.0)
        return req.status == 200
    except Exception as e:
        print(f"[Register] Failed to pause awareness: {e}")
        return False


def resume_awareness():
    """Resume head movements via camera daemon."""
    try:
        import urllib.request
        req = urllib.request.urlopen(f"{CAMERA_DAEMON_URL}/resume_awareness", timeout=2.0)
        return req.status == 200
    except Exception as e:
        print(f"[Register] Failed to resume awareness: {e}")
        return False


FOLLOW_ACTIVE = False


def push_follow_hints(people):
    """Push fresh face-tracker (x, y) positions to camera_daemon as secondary follow fallback."""
    pts = []
    for p in (people or []):
        try:
            dist = float(p.get('distance', 0.0))
            yaw_deg = float(p.get('world_yaw', 0.0))
            age_ms = int(p.get('time_since_seen_ms', 9999))
            if age_ms <= 800 and 0.15 < dist < 6.0 and math.isfinite(yaw_deg):
                yaw_rad = math.radians(yaw_deg)
                x = dist * math.cos(yaw_rad)
                y = dist * math.sin(yaw_rad)
                pts.append(f"{x:.3f},{y:.3f}")
        except Exception:
            pass
    proxy_camera_daemon_json(f"/follow_hint?pts={';'.join(pts)}", timeout=0.2)


def proxy_camera_daemon_json(path_and_query, timeout=1.5):
    """Forward a lightweight JSON request to the local NAOqi camera daemon."""
    try:
        with closing(http.client.HTTPConnection(CAMERA_DAEMON_HOST, CAMERA_DAEMON_PORT, timeout=timeout)) as conn:
            conn.request("GET", path_and_query)
            resp = conn.getresponse()
            raw = resp.read().decode("utf-8", "replace")
            try:
                data = json.loads(raw) if raw else {}
            except Exception:
                data = {"error": raw or "Invalid daemon response"}
            return resp.status, data
    except Exception as e:
        return 503, {"error": f"Camera daemon unreachable: {e}"}


def capture_enrollment_sample(pose):
    def detect_for_enrollment(image):
        # Run YuNet at full VGA resolution during one-off enrollment for sharp 5-point landmarks.
        return detect_faces_only(image)

    # A separate connection avoids consuming the tracking reader's frames.
    with closing(http.client.HTTPConnection(CAMERA_DAEMON_HOST, CAMERA_DAEMON_PORT, timeout=1.5)) as conn:
        return best_sample(pose, lambda: get_synchronized_frame_http(conn), detect_for_enrollment, encode_face)


def save_enrolled_samples(name, samples):
    add_face_samples(name, samples)
    invalidate_encodings_cache()


ENROLLMENT = Enrollment(pause_awareness, resume_awareness, capture_enrollment_sample, save_enrolled_samples)


def ws_register_face(name):
    token = uuid.uuid4().hex
    try:
        ENROLLMENT.begin(token, name, single=True)
        ENROLLMENT.take(token, "any")
        ENROLLMENT.commit(token)
        return True, None
    except Exception as exc:
        return False, str(exc)
    finally:
        ENROLLMENT.cancel(token)


def ws_delete_face(name):
    """WebSocket callback: Delete a face from database."""
    try:
        count = remove_face(name)
        if count > 0:
            invalidate_encodings_cache()
            return True, None
        else:
            return False, "Face not found"
    except Exception as e:
        return False, str(e)


def ws_list_faces():
    """WebSocket callback: List all known faces."""
    try:
        faces = list_faces()
        return [{"name": name, "count": count} for name, count in faces.items()]
    except Exception:
        return []


def enrollment_request(action, params):
    token = params.get("id", [""])[0]
    if not re.fullmatch(r"[a-f0-9]{32}", token):
        raise EnrollmentError("invalid")
    if action == "start":
        name = params.get("name", [""])[0].strip()
        if not name or len(name) > 100 or not get_safe_filename(name):
            raise EnrollmentError("name")
        ENROLLMENT.begin(token, name, single=params.get("mode") == ["single"])
    elif action == "capture":
        preview = ENROLLMENT.take(token, params.get("pose", [""])[0])
        ok, data = cv2.imencode(".jpg", preview)
        if not ok:
            raise EnrollmentError("camera")
        return {"preview": base64.b64encode(data).decode("ascii")}
    elif action == "save":
        ENROLLMENT.commit(token)
    elif action == "cancel":
        ENROLLMENT.cancel(token)
    else:
        raise EnrollmentError("invalid")
    return {"ok": True}


def tablet_camera_allowed(local, peer):
    return local == "198.18.0.1" and ipaddress.ip_address(peer) in ipaddress.ip_network("198.18.0.0/24")


def head_age_ms(selected, origin):
    if not all(isinstance(t, (int, float)) and math.isfinite(t) for t in (selected, origin)):
        return None
    elapsed = selected - origin
    # A sensor on a different time base (or a head clock adjustment) is not a latency.
    return round(elapsed * 1000) if 0 <= elapsed <= 60 else None


def live_camera_jpeg():
    # Separate loopback connection: never consume the tracking reader's sequence/connection.
    with closing(http.client.HTTPConnection(CAMERA_DAEMON_HOST, CAMERA_DAEMON_PORT, timeout=0.35)) as conn:
        frame = get_synchronized_frame_http(conn)
    if not frame or frame.get("rgb_image") is None:
        return None
    head = frame["head"]
    stamp = head.get("image_timestamp")
    # Older daemons supply only the sensor timestamp. Fail closed if not on the head's wall clock.
    published = head.get("daemon_frame_at", stamp)
    if not isinstance(stamp, (float, int)) or not math.isfinite(stamp) or stamp <= 0:
        return None
    wall_now = time.time()
    mono_now = time.monotonic()
    if not isinstance(published, (float, int)) or not 0 <= wall_now - published <= 0.5:
        return None
    image = frame["rgb_image"]
    height, width = image.shape[:2]
    scale = min(1.0, 512.0 / max(width, height))
    if scale < 1:
        image = cv2.resize(image, (max(1, round(width * scale)), max(1, round(height * scale))),
                           interpolation=cv2.INTER_AREA)
    ok, jpeg = cv2.imencode(".jpg", image, [cv2.IMWRITE_JPEG_QUALITY, 70])
    if not ok:
        return None
    selected = head.get("frame_selected_at")
    age = head_age_ms(selected, stamp)
    if (age is None and isinstance(selected, (int, float)) and
            published <= selected <= wall_now and wall_now - selected <= 0.5):
        # Pepper also supplies V4L2 timestamps relative to boot. Translate the
        # daemon's selection instant onto the head's monotonic clock, not the tablet's.
        age = head_age_ms(mono_now - (wall_now - selected), stamp)
    return (int(stamp * 1000000), jpeg.tobytes(), age,
            head_age_ms(selected, head.get("daemon_frame_at")))


class FaceHandler(BaseHTTPRequestHandler):

    def log_request(self, code="-", size="-"):
        if getattr(self, "path", None) != "/camera/live.jpg":
            super().log_request(code, size)
    
    def _send_json(self, data, code=200):
        self.send_response(code)
        self.send_header('Content-type', 'application/json')
        self.end_headers()
        self.wfile.write(json.dumps(data).encode('utf-8'))
        
    def _send_image(self, path):
        if not os.path.exists(path):
            self.send_error(404, "Image not found")
            return
            
        with open(path, 'rb') as f:
            content = f.read()
            
        self.send_response(200)
        self.send_header('Content-type', 'image/jpeg')
        self.end_headers()
        self.wfile.write(content)

    def do_GET(self):
        parsed = urlparse(self.path)
        params = parse_qs(parsed.query)
        
        if parsed.path == '/camera/live.jpg':
            if not tablet_camera_allowed(self.connection.getsockname()[0], self.client_address[0]):
                self.send_error(403)
                return
            snapshot = live_camera_jpeg()
            if snapshot is None:
                self.send_response(503)
                self.end_headers()
                return
            stamp, jpeg, frame_age, cache_age = snapshot
            self.send_response(200)
            self.send_header("Content-Type", "image/jpeg")
            # BaseHTTPRequestHandler closes this HTTP/1.0 connection after the JPEG.
            self.send_header("Connection", "close")
            self.send_header("Content-Length", str(len(jpeg)))
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Frame-Id", str(stamp))
            if frame_age is not None:
                self.send_header("X-Frame-Age-Ms", str(frame_age))
            if cache_age is not None:
                self.send_header("X-Cache-Age-Ms", str(cache_age))
            self.end_headers()
            self.wfile.write(jpeg)

        elif parsed.path == '/people':
            # Return cached data from background tracking (instant response)
            self._send_json({
                'people': CACHED_PEOPLE,
                'head_angles': {
                    'yaw': LAST_SENSOR_DATA.get('head_yaw', 0.0),
                    'pitch': LAST_SENSOR_DATA.get('head_pitch', 0.0)
                },
                'timing': {
                    'update_ms': LAST_UPDATE_MS
                },
                'timestamp': int(time.time() * 1000)
            })
        
        elif parsed.path == '/settings':
            # Return current perception settings
            if WEBSOCKET_AVAILABLE:
                settings = get_settings()
                self._send_json({
                    'settings': settings.to_dict(),
                    'websocket_port': WS_PORT,
                    'websocket_clients': get_client_count()
                })
            else:
                self._send_json({
                    'settings': {
                        'recognition_threshold': RECOGNITION_THRESHOLD,
                        'update_interval_ms': 100
                    },
                    'websocket_available': False
                })
            
        elif parsed.path == '/recognize':
            # 1. Capture Image
            start_time = time.time()
            img_path = capture_image_from_camera()
            capture_time = time.time() - start_time
            
            if not img_path:
                self._send_json({'error': 'Camera capture failed'}, 500)
                return
                
            # 2. Recognize
            try:
                image = load_ppm_image(img_path)
                results = recognize_process(image)
                total_time = time.time() - start_time
                
                self._send_json({
                    'faces': results,
                    'timing': {
                        'capture': capture_time,
                        'total': total_time
                    }
                })
            except Exception as e:
                self._send_json({'error': str(e)}, 500)
                
        elif parsed.path == '/faces':
            faces = list_faces()
            # Convert to list of objects with multiple image URLs
            face_list = []
            for name, count in faces.items():
                # Get count of images for this person
                img_count = get_face_image_count(name)
                # Build list of image URLs
                image_urls = [f"/faces/image?name={name}&index={i}" for i in range(img_count)]
                face_list.append({
                    'name': name,
                    'count': count,
                    'image_count': img_count,
                    'image_urls': image_urls,
                    'image_url': image_urls[0] if image_urls else None  # Backward compat
                })
            self._send_json({'faces': face_list})
            
        elif parsed.path == '/faces/image':
            name = params.get('name', [None])[0]
            if not name:
                self._send_json({'error': 'Missing name parameter'}, 400)
                return
            
            # Get index (default to 0 for backward compatibility)
            index = int(params.get('index', ['0'])[0])
            safe_name = get_safe_filename(name)
            img_path = os.path.join(IMAGES_DIR, f"{safe_name}_{index}.jpg")
            self._send_image(img_path)

        elif parsed.path == '/motion/status':
            status_code, data = proxy_camera_daemon_json('/motion_status')
            self._send_json(data, status_code)

        elif parsed.path == '/motion/stop':
            status_code, data = proxy_camera_daemon_json('/stop_move')
            self._send_json(data, status_code)

        elif parsed.path == '/follow/status':
            global FOLLOW_ACTIVE
            refresh = params.get('refresh', ['1'])[0]
            status_code, data = proxy_camera_daemon_json(f"/follow_status?refresh={refresh}")
            if status_code == 200 and isinstance(data, dict) and not data.get('active', False):
                FOLLOW_ACTIVE = False
            self._send_json(data, status_code)

        elif parsed.path == '/follow/stop':
            FOLLOW_ACTIVE = False
            status_code, data = proxy_camera_daemon_json('/follow_stop')
            self._send_json(data, status_code)
            
        else:
            self.send_error(404)

    def do_POST(self):
        parsed = urlparse(self.path)
        params = parse_qs(parsed.query)
        
        if parsed.path == '/faces':
            name = params.get('name', [None])[0]
            if not name:
                self._send_json({'error': 'Missing name parameter'}, 400)
                return
                
            success, message = ws_register_face(name)
            self._send_json({'status': 'registered', 'name': name} if success else {'error': message},
                            200 if success else 400)

        elif parsed.path.startswith('/enrollment/'):
            try:
                result = enrollment_request(parsed.path.split('/')[-1], params)
            except EnrollmentError as exc:
                self._send_json({'error': str(exc)}, 409)
            except Exception as exc:
                print("[Enrollment] Request failed: {}".format(type(exc).__name__))
                self._send_json({'error': 'server'}, 500)
            else:
                self._send_json(result)
        
        elif parsed.path == '/motion/velocity':
            try:
                content_length = int(self.headers.get('Content-Length', 0))
                payload = json.loads(self.rfile.read(content_length).decode('utf-8')) if content_length > 0 else {}
                vx = float(payload.get('vx', params.get('vx', ['0'])[0]))
                vy = float(payload.get('vy', params.get('vy', ['0'])[0]))
                vtheta = float(payload.get('vtheta', params.get('vtheta', ['0'])[0]))
                ttl_ms = int(float(payload.get('ttl_ms', params.get('ttl_ms', ['600'])[0])))
            except Exception:
                self._send_json({'error': 'Invalid velocity parameters'}, 400)
                return
            query = f"/move_velocity?vx={vx:.4f}&vy={vy:.4f}&vtheta={vtheta:.4f}&ttl_ms={ttl_ms}"
            status_code, data = proxy_camera_daemon_json(query)
            self._send_json(data, status_code)

        elif parsed.path == '/motion/stop':
            status_code, data = proxy_camera_daemon_json('/stop_move')
            self._send_json(data, status_code)

        elif parsed.path == '/follow/start':
            global FOLLOW_ACTIVE
            try:
                content_length = int(self.headers.get('Content-Length', 0))
                payload = json.loads(self.rfile.read(content_length).decode('utf-8')) if content_length > 0 else {}
                dist = float(payload.get('distance', params.get('distance', ['1.0'])[0]))
                speed = float(payload.get('speed', params.get('speed', ['0.50'])[0]))
                hb = float(payload.get('heartbeat_s', params.get('heartbeat_s', ['4.0'])[0]))
            except Exception:
                self._send_json({'error': 'Invalid follow parameters'}, 400)
                return
            query = f"/follow_start?distance={dist:.3f}&speed={speed:.3f}&heartbeat_s={hb:.2f}"
            status_code, data = proxy_camera_daemon_json(query, timeout=2.0)
            if status_code == 200 and isinstance(data, dict) and data.get('active', False):
                FOLLOW_ACTIVE = True
                if CACHED_PEOPLE:
                    push_follow_hints(CACHED_PEOPLE)
            self._send_json(data, status_code)

        elif parsed.path == '/follow/stop':
            FOLLOW_ACTIVE = False
            status_code, data = proxy_camera_daemon_json('/follow_stop', timeout=2.0)
            self._send_json(data, status_code)

        elif parsed.path == '/settings':
            # Update perception settings via HTTP
            try:
                content_length = int(self.headers.get('Content-Length', 0))
                body = self.rfile.read(content_length).decode('utf-8')
                new_settings = json.loads(body)
                
                if WEBSOCKET_AVAILABLE:
                    settings = update_settings(new_settings)
                    apply_settings(settings)
                    self._send_json({
                        'status': 'updated',
                        'settings': settings.to_dict()
                    })
                else:
                    # Limited settings without WebSocket
                    if 'recognition_threshold' in new_settings:
                        global RECOGNITION_THRESHOLD
                        RECOGNITION_THRESHOLD = new_settings['recognition_threshold']
                    self._send_json({
                        'status': 'updated',
                        'settings': {'recognition_threshold': RECOGNITION_THRESHOLD}
                    })
            except json.JSONDecodeError:
                self._send_json({'error': 'Invalid JSON'}, 400)
            except Exception as e:
                self._send_json({'error': str(e)}, 500)
                
        else:
            self.send_error(404)

    def do_DELETE(self):
        parsed = urlparse(self.path)
        params = parse_qs(parsed.query)
        
        if parsed.path == '/faces':
            name = params.get('name', [None])[0]
            if not name:
                self._send_json({'error': 'Missing name parameter'}, 400)
                return
                
            count = remove_face(name)
            invalidate_encodings_cache()
            self._send_json({'status': 'deleted', 'name': name, 'removed_count': count})
            
        elif parsed.path == '/faces/image':
            # Delete individual image by index
            name = params.get('name', [None])[0]
            index_str = params.get('index', [None])[0]
            
            if not name or index_str is None:
                self._send_json({'error': 'Missing name or index parameter'}, 400)
                return
            
            index = int(index_str)
            success = remove_face_by_index(name, index)
            
            if success:
                invalidate_encodings_cache()
                self._send_json({'status': 'deleted', 'name': name, 'index': index})
            else:
                self._send_json({'error': 'Image not found or invalid index'}, 404)
        else:
            self.send_error(404)


class ReusableHTTPServer(HTTPServer):
    """HTTP Server with SO_REUSEADDR to avoid 'Address already in use' errors."""
    allow_reuse_address = True


if __name__ == '__main__':
    try:
        init_models()
        
        # Start WebSocket server if available
        if WEBSOCKET_AVAILABLE:
            print(f"Starting WebSocket server on port {WS_PORT}...")
            set_settings_callback(apply_settings)
            set_face_callbacks(ws_register_face, ws_delete_face, ws_list_faces)
            start_websocket_server_thread(port=WS_PORT)
        
        # Start background tracking
        interval = get_tracking_interval()
        print(f"Starting background tracking (interval={interval}s)...")
        start_background_tracking()
        
        # Start HTTP server (with SO_REUSEADDR)
        server = ReusableHTTPServer(('0.0.0.0', PORT), FaceHandler)
        print(f"Face Recognition Server running on port {PORT}")
        if WEBSOCKET_AVAILABLE:
            print(f"WebSocket streaming available on port {WS_PORT}")
        server.serve_forever()
    except KeyboardInterrupt:
        print("Stopping server...")
        stop_background_tracking()
        server.socket.close()


