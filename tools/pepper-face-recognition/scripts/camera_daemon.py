#!/usr/bin/env python2
# -*- coding: utf-8 -*-
"""
Persistent Camera Daemon for Head-Based Perception System.

Keeps both RGB and Depth cameras subscribed permanently.
Provides synchronized frames via HTTP endpoint.

Performance optimizations:
- No subscribe/unsubscribe overhead per frame
- YUV422 native colorspace for RGB (fastest)
- Synchronized RGB + Depth + Head Angles via Threading & Timestamp Matching
- Minimal latency (~15-20ms vs ~200ms)

Usage:
    PYTHONPATH=/opt/aldebaran/lib/python2.7/site-packages python2 camera_daemon.py

HTTP Endpoints (port 5050):
    GET /frame       - Get synchronized RGB + Head Angles
    GET /rgb         - Get RGB frame only
    GET /status      - Get daemon status
    GET /set_resolution?res=N - Set camera resolution (0=QQVGA, 1=QVGA, 2=VGA)
    GET /pause_awareness  - Pause head movements (for face registration)
    GET /resume_awareness - Resume head movements
    GET /shutdown    - Shutdown daemon gracefully
"""

from __future__ import print_function
import sys
import json
import math
import time
import base64
import threading
import mmap
import os
import struct
from collections import deque

sys.path.insert(0, '/opt/aldebaran/lib/python2.7/site-packages')

# HTTP server imports
from BaseHTTPServer import HTTPServer, BaseHTTPRequestHandler

PORT = 5050

# Global state
session = None
video = None
memory = None
awareness = None  # ALBasicAwareness for pausing head movements
motion = None     # ALMotion for smooth velocity following
human_awareness = None  # NAOqi 2.9 HumanAwareness (local ~2ms)
actuation = None        # NAOqi 2.9 Actuation
robot_frame = None      # Actuation.robotFrame()
rgb_subscriber = None
depth_subscriber = None
running = True
lock = threading.Lock()
awareness_paused = False
awareness_lock = threading.RLock()
awareness_timer = None
motion_lock = threading.Lock()
motion_event = threading.Event()
motion_active = False
motion_deadline = 0.0
motion_target = (0.0, 0.0, 0.0)
motion_cmd_seq = 0
motion_stop_requested = False
motion_awake = False
motion_collision_prot = False
motion_status_checked_at = 0.0
motion_watchdog_thread = None

# Hard safety limits for direct velocity control (m/s, rad/s, ms)
MAX_VX_FORWARD = 0.55
MAX_VX_BACKWARD = -0.15
MAX_VY = 0.25
MAX_VTHETA = 0.75
MIN_WATCHDOG_MS = 1200
MAX_TTL_MS = 2000
DEFAULT_TTL_MS = 1200
MOVE_CONFIG = [
    ["MaxVelXY", 0.55],
    ["MaxAccXY", 0.55],
    ["MaxVelTheta", 1.5],
    ["MaxAccTheta", 2.0],
]

# Camera settings
# RGB: Camera 0 (Top), ColorSpace 13 (BGR), FPS 15
# Resolution: 0=QQVGA(160x120), 1=QVGA(320x240), 2=VGA(640x480)
RGB_CAMERA = 0      # Top camera
RGB_RESOLUTION = 2  # Default: VGA (640x480) - Fixed for Hybrid Detection
RGB_COLORSPACE = 13  # kBGRColorSpace (3 bytes/pixel)
RGB_FPS = 15

# Resolution names for logging
RESOLUTION_NAMES = {0: "QQVGA(160x120)", 1: "QVGA(320x240)", 2: "VGA(640x480)"}

# Shared Memory settings
SHM_PATH = "/dev/shm/pepper_shm"
SHM_SIZE = 4 * 1024 * 1024  # 4MB

class SharedMemoryManager(object):
    def __init__(self):
        self.f = None
        self.m = None
        self.seq_id = 0
        self.setup()
        
    def setup(self):
        try:
            # Open file for SHM
            self.f = open(SHM_PATH, "w+b")
            # Resize to SHM_SIZE
            self.f.seek(SHM_SIZE - 1)
            self.f.write(b'\0')
            self.f.flush()
            # Map memory
            self.m = mmap.mmap(self.f.fileno(), SHM_SIZE)
            print("[Daemon] Shared Memory initialized at {}".format(SHM_PATH))
        except Exception as e:
            print("[Daemon] Failed to init SHM: {}".format(e))
            
    def write(self, head, rgb):
        if not self.m:
            return
            
        try:
            # Prepare data
            head_json = json.dumps(head) if head else "{}"
            head_bytes = head_json.encode('utf-8')
            
            rgb_bytes = rgb['data'] if rgb else b""
            rgb_w = rgb['width'] if rgb else 0
            rgb_h = rgb['height'] if rgb else 0
            rgb_len = len(rgb_bytes)
            
            head_len = len(head_bytes)
            
            # Check size
            total_size = 64 + head_len + rgb_len
            if total_size > SHM_SIZE:
                print("[Daemon] SHM Overflow! Needed {} bytes".format(total_size))
                return

            self.seq_id += 1
            timestamp = time.time()
            
            # Write Header (64 bytes fixed)
            # Magic(4), Seq(4), Ts(8), RGB_W(4), RGB_H(4), RGB_L(4), Head_L(4)
            # Format: < (little endian), 4s (4 chars), I (uint), d (double), 4 * I (uint)
            header = struct.pack("<4sIdIIII", 
                b"PSHM", self.seq_id, timestamp,
                rgb_w, rgb_h, rgb_len,
                head_len
            )
            
            # Write everything in one go (seek 0)
            self.m.seek(0)
            self.m.write(header)
            # Padding to 64 bytes
            self.m.seek(64)
            self.m.write(head_bytes)
            self.m.write(rgb_bytes)
            
        except Exception as e:
            print("[Daemon] SHM Write Error: {}".format(e))
            try:
                self.m.close()
                self.f.close()
                self.setup()
            except:
                pass

    def cleanup(self):
        if self.m:
            self.m.close()
        if self.f:
            self.f.close()
        try:
            os.remove(SHM_PATH)
        except:
            pass

shm_manager = SharedMemoryManager()

# Top Camera Z: 0.1631m, Depth Camera Z: 0.1194m -> Delta Z = 0.0437m
# Top Camera X: 0.0868m, Depth Camera X: 0.05138m -> Delta X = 0.03542m
CAM_OFFSETS = {
    "dx": 0.03542,
    "dy": 0.00000,
    "dz": 0.04370
}

# Background Polling
class PollingThread(threading.Thread):
    def __init__(self):
        threading.Thread.__init__(self)
        self.daemon = True
        self.last_frame = None
        
    def run(self):
        print("[Daemon] Polling thread started")
        while running:
            try:
                # Fetch synchronized frame
                frame_data = get_synchronized_frame_internal()
                
                if frame_data:
                    self.last_frame = frame_data
                    
                    # Push to Shared Memory
                    shm_manager.write(
                        frame_data['head'],
                        frame_data['rgb']
                    )
                
                # Sleep a tiny bit to prevent CPU hogging
                time.sleep(0.01)
                
            except Exception as e:
                print("[Daemon] Polling error: {}".format(e))
                time.sleep(1.0)

polling_thread = None

def _refresh_motion_safety(force=False):
    global motion_awake, motion_collision_prot, motion_status_checked_at
    if motion is None:
        motion_awake = False
        motion_collision_prot = False
        return False, False
    now = time.time()
    if not force and (now - motion_status_checked_at) < 2.0:
        return motion_awake, motion_collision_prot
    try:
        awake = bool(motion.robotIsWakeUp())
        prot = bool(motion.getExternalCollisionProtectionEnabled("Move"))
        motion_awake = awake
        motion_collision_prot = prot
        motion_status_checked_at = now
        return awake, prot
    except Exception as e:
        print("[Daemon] Motion safety check error: {}".format(e))
        return motion_awake, motion_collision_prot


def _apply_move_velocity(vx, vy, vtheta):
    try:
        motion.move(vx, vy, vtheta, MOVE_CONFIG)
    except Exception:
        motion.move(vx, vy, vtheta)


class MotionWatchdogThread(threading.Thread):
    """Non-blocking ALMotion worker + dead-man watchdog.

    HTTP handlers update target velocities under motion_lock and return in <1ms,
    avoiding timeouts while ALMotion RPCs execute asynchronously here.
    """
    def __init__(self):
        threading.Thread.__init__(self)
        self.daemon = True

    def run(self):
        global motion_active, motion_deadline, motion_stop_requested
        print("[Daemon] Motion worker/watchdog thread started")
        last_applied_seq = -1
        is_moving_hw = False
        _refresh_motion_safety(force=True)
        while running:
            motion_event.wait(0.05)
            motion_event.clear()
            if motion is None:
                continue
            try:
                now = time.time()
                do_stop = False
                do_move = None
                with motion_lock:
                    expired = motion_active and now > motion_deadline
                    if expired:
                        motion_active = False
                        motion_deadline = 0.0
                        motion_stop_requested = True
                    if motion_stop_requested:
                        motion_stop_requested = False
                        last_applied_seq = motion_cmd_seq
                        do_stop = True
                    elif motion_active and motion_cmd_seq != last_applied_seq:
                        last_applied_seq = motion_cmd_seq
                        do_move = motion_target

                if do_stop:
                    if is_moving_hw:
                        try:
                            motion.stopMove()
                        except Exception as e:
                            print("[Daemon] stopMove error: {}".format(e))
                        is_moving_hw = False
                    continue

                awake, prot = _refresh_motion_safety(force=False)
                if do_move is not None:
                    if not awake or not prot:
                        with motion_lock:
                            motion_active = False
                            motion_deadline = 0.0
                        if is_moving_hw:
                            try:
                                motion.stopMove()
                            except Exception:
                                pass
                            is_moving_hw = False
                        continue
                    vx, vy, vtheta = do_move
                    try:
                        _apply_move_velocity(vx, vy, vtheta)
                        is_moving_hw = True
                    except Exception as e:
                        print("[Daemon] ALMotion.move error: {}".format(e))
            except Exception as e:
                print("[Daemon] Motion worker error: {}".format(e))


def _clamp(val, lo, hi):
    if val < lo:
        return lo
    if val > hi:
        return hi
    return val


def get_motion_status():
    if motion is None:
        return {
            "available": False,
            "awake": False,
            "collision_protection": False,
            "moving": False,
        }
    awake, prot = _refresh_motion_safety(force=True)
    with motion_lock:
        moving = bool(motion_active)
    return {
        "available": True,
        "awake": awake,
        "collision_protection": prot,
        "moving": moving,
    }


def _is_finite(val):
    return not (math.isnan(val) or math.isinf(val))


def set_motion_velocity(vx, vy, vtheta, ttl_ms=DEFAULT_TTL_MS):
    global motion_active, motion_deadline, motion_target, motion_cmd_seq, motion_stop_requested
    if motion is None:
        return False, "ALMotion not available"
    if not (_is_finite(vx) and _is_finite(vy) and _is_finite(vtheta)):
        return False, "Non-finite velocity parameter"
    if not motion_awake:
        return False, "Robot is not awake"
    if not motion_collision_prot:
        return False, "External collision protection is disabled"

    cvx = _clamp(float(vx), MAX_VX_BACKWARD, MAX_VX_FORWARD)
    cvy = _clamp(float(vy), -MAX_VY, MAX_VY)
    cvtheta = _clamp(float(vtheta), -MAX_VTHETA, MAX_VTHETA)
    cttl = int(_clamp(max(int(ttl_ms), MIN_WATCHDOG_MS), MIN_WATCHDOG_MS, MAX_TTL_MS))

    with motion_lock:
        motion_cmd_seq += 1
        if abs(cvx) < 1e-3 and abs(cvy) < 1e-3 and abs(cvtheta) < 1e-3:
            motion_target = (0.0, 0.0, 0.0)
            motion_active = False
            motion_deadline = 0.0
            motion_stop_requested = True
            motion_event.set()
            return True, {"status": "stopped", "vx": 0.0, "vy": 0.0, "vtheta": 0.0}
        motion_target = (cvx, cvy, cvtheta)
        motion_active = True
        motion_stop_requested = False
        motion_deadline = time.time() + (cttl / 1000.0)
        motion_event.set()
    return True, {"status": "moving", "vx": cvx, "vy": cvy, "vtheta": cvtheta, "ttl_ms": cttl}


def stop_motion(blocking=False):
    global motion_active, motion_deadline, motion_target, motion_cmd_seq, motion_stop_requested
    with motion_lock:
        motion_cmd_seq += 1
        motion_target = (0.0, 0.0, 0.0)
        motion_active = False
        motion_deadline = 0.0
        motion_stop_requested = True
        motion_event.set()
    if blocking and motion is not None:
        try:
            motion.stopMove()
        except Exception as e:
            print("[Daemon] stopMove error: {}".format(e))
            return False
    return True


# ==================== HEAD-SIDE 15 Hz FOLLOW CONTROLLER ====================

FOLLOW_TICK_S = 0.065
FOLLOW_DEFAULT_DIST = 1.0
FOLLOW_DEFAULT_SPEED = 0.50
FOLLOW_YAW_DEADZONE = 0.08       # ~4.6 deg
FOLLOW_DIST_DEADZONE = 0.15      # 15 cm
FOLLOW_KP_YAW = 1.15
FOLLOW_KP_DIST = 0.85
FOLLOW_MIN_VTHETA = 0.16
FOLLOW_MAX_VTHETA = 0.70
FOLLOW_MIN_VX = 0.10
FOLLOW_TURN_IN_PLACE_YAW = 0.87  # ~50 deg
FOLLOW_DVX_UP = 0.08
FOLLOW_DVX_DOWN = 0.20
FOLLOW_DVTHETA = 0.22
FOLLOW_SEARCH_DELAY_S = 0.30
FOLLOW_SEARCH_VTHETA = 0.55
FOLLOW_SEARCH_MAX_S = 3.5
FOLLOW_LOST_TIMEOUT_S = 6.0
FOLLOW_DEFAULT_HEARTBEAT_S = 4.0
FOLLOW_REACQUIRE_RADIUS_M = 1.5
FOLLOW_HINT_MAX_AGE_S = 1.0


def compute_follow_velocity_py(human_x, human_y, target_dist, max_speed):
    dist = math.hypot(human_x, human_y)
    if not _is_finite(dist) or dist < 1e-4:
        return 0.0, 0.0
    yaw = math.atan2(human_y, human_x)

    if abs(yaw) <= FOLLOW_YAW_DEADZONE:
        vtheta = 0.0
    else:
        mag = _clamp(abs(yaw) * FOLLOW_KP_YAW, FOLLOW_MIN_VTHETA, FOLLOW_MAX_VTHETA)
        vtheta = mag if yaw > 0.0 else -mag

    dist_err = dist - target_dist
    if abs(yaw) >= FOLLOW_TURN_IN_PLACE_YAW:
        align = 0.0
    else:
        align = max(0.0, math.cos(yaw))

    if dist_err <= FOLLOW_DIST_DEADZONE or align <= 0.0:
        vx = 0.0
    else:
        raw = _clamp(dist_err * FOLLOW_KP_DIST * align, 0.0, max_speed)
        vx = FOLLOW_MIN_VX if (0.0 < raw < FOLLOW_MIN_VX) else raw

    return vx, vtheta


def smooth_velocity_py(prev_vx, prev_vtheta, des_vx, des_vtheta):
    if des_vx == 0.0:
        vx = 0.0
    elif des_vx > prev_vx:
        vx = min(prev_vx + FOLLOW_DVX_UP, des_vx)
    else:
        vx = max(prev_vx - FOLLOW_DVX_DOWN, des_vx)

    if des_vtheta == 0.0:
        vtheta = 0.0
    elif des_vtheta > prev_vtheta:
        vtheta = min(prev_vtheta + FOLLOW_DVTHETA, des_vtheta)
    else:
        vtheta = max(prev_vtheta - FOLLOW_DVTHETA, des_vtheta)
    return vx, vtheta


def compute_search_direction_py(last_yaw, last_yaw_delta):
    if abs(last_yaw) >= 0.10:
        return 1.0 if last_yaw > 0.0 else -1.0
    if abs(last_yaw_delta) >= 0.04:
        return 1.0 if last_yaw_delta > 0.0 else -1.0
    return 0.0


class HeadFollowController(object):
    """High-rate (~15 Hz) local human follower running directly on Pepper's head."""
    def __init__(self):
        self.lock = threading.Lock()
        self.stop_event = threading.Event()
        self.thread = None
        self.active = False
        self.state = "idle"
        self.reason = ""
        self.target_dist = FOLLOW_DEFAULT_DIST
        self.max_speed = FOLLOW_DEFAULT_SPEED
        self.heartbeat_s = FOLLOW_DEFAULT_HEARTBEAT_S
        self.last_heartbeat_at = 0.0
        self.hint_tracks = []
        self.hint_at = 0.0
        self.telemetry = {
            "vx": 0.0,
            "vtheta": 0.0,
            "target_dist": None,
            "target_yaw_deg": None,
            "source": None,
            "hz": 0.0,
            "lost_ms": 0,
        }

    def update_hints(self, tracks):
        with self.lock:
            self.hint_tracks = tracks
            self.hint_at = time.time()

    def start(self, distance=FOLLOW_DEFAULT_DIST, speed=FOLLOW_DEFAULT_SPEED, heartbeat_s=FOLLOW_DEFAULT_HEARTBEAT_S):
        if motion is None or (human_awareness is None and not self.hint_tracks):
            return False, "Motion or perception service not available"
        awake, prot = _refresh_motion_safety(force=True)
        if not awake:
            return False, "Robot is not awake"
        if not prot:
            return False, "External collision protection is disabled"

        self.stop()

        with self.lock:
            self.target_dist = _clamp(float(distance), 0.5, 3.0)
            self.max_speed = _clamp(float(speed), 0.1, MAX_VX_FORWARD)
            self.heartbeat_s = _clamp(float(heartbeat_s), 0.0, 60.0)
            self.last_heartbeat_at = time.time()
            self.active = True
            self.state = "following"
            self.reason = ""
            self.stop_event.clear()
            self.thread = threading.Thread(target=self._run)
            self.thread.daemon = True
            self.thread.start()
        return True, self.status(refresh_heartbeat=False)

    def stop(self, reason="user_stopped"):
        with self.lock:
            t = self.thread
            was_active = self.active
            self.stop_event.set()
            if was_active:
                self.state = "stopped"
                self.reason = reason
            self.active = False
        stop_motion()
        if t is not None and t.is_alive() and t is not threading.current_thread():
            t.join(1.0)
        return True

    def status(self, refresh_heartbeat=True):
        with self.lock:
            if refresh_heartbeat and self.active:
                self.last_heartbeat_at = time.time()
            out = {
                "active": bool(self.active),
                "state": self.state,
                "reason": self.reason,
                "distance": self.target_dist,
                "speed": self.max_speed,
            }
            out.update(self.telemetry)
            return out

    def _robot_to_world(self, rx, ry, rtheta, x, y):
        c = math.cos(rtheta)
        s = math.sin(rtheta)
        return (rx + x * c - y * s, ry + x * s + y * c)

    def _select_candidate(self, candidates, rx, ry, rtheta, last_world_pos):
        if not candidates:
            return None
        if last_world_pos is not None:
            best = None
            best_d = 1e9
            for x, y in candidates:
                wx, wy = self._robot_to_world(rx, ry, rtheta, x, y)
                d = math.hypot(wx - last_world_pos[0], wy - last_world_pos[1])
                if d <= FOLLOW_REACQUIRE_RADIUS_M and d < best_d:
                    best_d = d
                    best = (x, y, wx, wy)
            if best is not None:
                return best
        best = None
        best_d = 1e9
        for x, y in candidates:
            d = math.hypot(x, y)
            if d < best_d:
                best_d = d
                wx, wy = self._robot_to_world(rx, ry, rtheta, x, y)
                best = (x, y, wx, wy)
        return best

    def _observe(self, rx, ry, rtheta, last_world_pos):
        # 1. Local NAOqi HumanAwareness (~2ms)
        if human_awareness is not None and robot_frame is not None:
            try:
                humans = human_awareness.humansAround.value()
                coords = []
                for h in humans:
                    try:
                        hf = h.headFrame.value()
                        tr = hf.computeTransform(robot_frame)
                        tl = tr["transform"]["translation"]
                        x = float(tl["x"])
                        y = float(tl["y"])
                        d = math.hypot(x, y)
                        if _is_finite(d) and 0.15 < d < 6.0:
                            coords.append((x, y))
                    except Exception:
                        pass
                chosen = self._select_candidate(coords, rx, ry, rtheta, last_world_pos)
                if chosen is not None:
                    return chosen[0], chosen[1], chosen[2], chosen[3], "HumanAwareness"
            except Exception as e:
                print("[Follow] HumanAwareness read error: {}".format(e))

        # 2. Fallback: fresh face_tracker hints pushed by face_recognition_server
        with self.lock:
            hint_age = time.time() - self.hint_at
            hints = list(self.hint_tracks) if hint_age <= FOLLOW_HINT_MAX_AGE_S else []
        if hints:
            chosen = self._select_candidate(hints, rx, ry, rtheta, last_world_pos)
            if chosen is not None:
                return chosen[0], chosen[1], chosen[2], chosen[3], "FaceTracker"

        return None

    def _run(self):
        print("[Follow] 15Hz head follow loop started (dist={:.2f}m, speed={:.2f}m/s)".format(
            self.target_dist, self.max_speed
        ))
        last_world_pos = None
        last_seen_yaw = 0.0
        last_yaw_delta = 0.0
        has_seen_yaw = False
        lost_since = 0.0
        last_vx = 0.0
        last_vtheta = 0.0
        is_moving = False
        last_cmd_sent_at = 0.0
        tick_count = 0
        hz_window_start = time.time()
        measured_hz = 0.0

        try:
            while running and not self.stop_event.is_set():
                t_start = time.time()

                # Heartbeat watchdog check
                with self.lock:
                    hb_timeout = self.heartbeat_s
                    hb_age = t_start - self.last_heartbeat_at
                    target_dist = self.target_dist
                    max_speed = self.max_speed
                if hb_timeout > 0.0 and hb_age > hb_timeout:
                    print("[Follow] Heartbeat timeout ({:.1f}s) - stopping".format(hb_age))
                    with self.lock:
                        self.state = "stopped"
                        self.reason = "heartbeat_timeout"
                        self.active = False
                    break

                # Safety check (cached, refreshed every 2s by motion worker)
                if not motion_awake or not motion_collision_prot:
                    print("[Follow] Safety check failed (awake={}, prot={}) - stopping".format(
                        motion_awake, motion_collision_prot
                    ))
                    with self.lock:
                        self.state = "error"
                        self.reason = "safety_blocked"
                        self.active = False
                    break

                # Odometry for world-anchored continuity
                try:
                    pos = motion.getRobotPosition(True)
                    rx, ry, rtheta = float(pos[0]), float(pos[1]), float(pos[2])
                except Exception:
                    rx, ry, rtheta = 0.0, 0.0, 0.0

                obs = self._observe(rx, ry, rtheta, last_world_pos)
                now = time.time()

                if obs is None:
                    if lost_since == 0.0:
                        lost_since = now
                        print("[Follow] Human lost (lastYaw={:.0f} deg, delta={:.0f} deg)".format(
                            math.degrees(last_seen_yaw), math.degrees(last_yaw_delta)
                        ))
                    lost_s = now - lost_since
                    if lost_s >= FOLLOW_LOST_TIMEOUT_S:
                        print("[Follow] Lost human for {:.1f}s - stopping".format(lost_s))
                        with self.lock:
                            self.state = "lost"
                            self.reason = "human_lost"
                            self.active = False
                        break

                    search_dir = compute_search_direction_py(last_seen_yaw, last_yaw_delta) if has_seen_yaw else 0.0
                    if FOLLOW_SEARCH_DELAY_S <= lost_s <= (FOLLOW_SEARCH_DELAY_S + FOLLOW_SEARCH_MAX_S) and search_dir != 0.0:
                        des_vx, des_vtheta = 0.0, search_dir * FOLLOW_SEARCH_VTHETA
                        vx, vtheta = smooth_velocity_py(last_vx, last_vtheta, des_vx, des_vtheta)
                        state_now = "searching"
                    else:
                        vx, vtheta = 0.0, 0.0
                        state_now = "searching"

                    if vx == 0.0 and vtheta == 0.0:
                        if is_moving:
                            stop_motion()
                            is_moving = False
                            last_cmd_sent_at = now
                    else:
                        if (not is_moving) or abs(vx - last_vx) > 0.02 or abs(vtheta - last_vtheta) > 0.03 or (now - last_cmd_sent_at) > 0.35:
                            set_motion_velocity(vx, 0.0, vtheta, ttl_ms=1200)
                            is_moving = True
                            last_cmd_sent_at = now
                    last_vx, last_vtheta = vx, vtheta

                    with self.lock:
                        self.state = state_now
                        self.telemetry["vx"] = round(vx, 3)
                        self.telemetry["vtheta"] = round(vtheta, 3)
                        self.telemetry["target_dist"] = None
                        self.telemetry["target_yaw_deg"] = None
                        self.telemetry["source"] = None
                        self.telemetry["hz"] = round(measured_hz, 1)
                        self.telemetry["lost_ms"] = int(lost_s * 1000)
                else:
                    x, y, wx, wy, source = obs
                    if lost_since != 0.0:
                        print("[Follow] Reacquired via {} (d={:.2f}m, yaw={:.0f} deg)".format(
                            source, math.hypot(x, y), math.degrees(math.atan2(y, x))
                        ))
                    lost_since = 0.0
                    last_world_pos = (wx, wy)
                    yaw = math.atan2(y, x)
                    if has_seen_yaw:
                        last_yaw_delta = math.atan2(math.sin(yaw - last_seen_yaw), math.cos(yaw - last_seen_yaw))
                    last_seen_yaw = yaw
                    has_seen_yaw = True

                    des_vx, des_vtheta = compute_follow_velocity_py(x, y, target_dist, max_speed)
                    vx, vtheta = smooth_velocity_py(last_vx, last_vtheta, des_vx, des_vtheta)

                    if vx == 0.0 and vtheta == 0.0:
                        if is_moving:
                            stop_motion()
                            is_moving = False
                            last_cmd_sent_at = now
                    else:
                        if (not is_moving) or abs(vx - last_vx) > 0.02 or abs(vtheta - last_vtheta) > 0.03 or (now - last_cmd_sent_at) > 0.35:
                            set_motion_velocity(vx, 0.0, vtheta, ttl_ms=1200)
                            is_moving = True
                            last_cmd_sent_at = now
                    last_vx, last_vtheta = vx, vtheta

                    with self.lock:
                        self.state = "following"
                        self.telemetry["vx"] = round(vx, 3)
                        self.telemetry["vtheta"] = round(vtheta, 3)
                        self.telemetry["target_dist"] = round(math.hypot(x, y), 2)
                        self.telemetry["target_yaw_deg"] = round(math.degrees(yaw), 1)
                        self.telemetry["source"] = source
                        self.telemetry["hz"] = round(measured_hz, 1)
                        self.telemetry["lost_ms"] = 0

                tick_count += 1
                if now - hz_window_start >= 1.0:
                    measured_hz = tick_count / (now - hz_window_start)
                    tick_count = 0
                    hz_window_start = now

                elapsed = time.time() - t_start
                sleep_s = FOLLOW_TICK_S - elapsed
                if sleep_s > 0.005:
                    self.stop_event.wait(sleep_s)
        except Exception as e:
            print("[Follow] Loop error: {}".format(e))
            with self.lock:
                self.state = "error"
                self.reason = str(e)
                self.active = False
        finally:
            stop_motion()
            with self.lock:
                self.active = False
                self.telemetry["vx"] = 0.0
                self.telemetry["vtheta"] = 0.0
            print("[Follow] 15Hz head follow loop ended (state={}, reason={})".format(self.state, self.reason))


follow_controller = HeadFollowController()


def init_naoqi():
    """Initialize NAOqi connection and subscribe to cameras."""
    global session, video, memory, awareness, motion, human_awareness, actuation, robot_frame, rgb_subscriber, polling_thread, motion_watchdog_thread
    
    import qi
    session = qi.Session()
    session.connect("tcp://127.0.0.1:9559")
    
    video = session.service("ALVideoDevice")
    memory = session.service("ALMemory")
    
    # Initialize BasicAwareness for pausing head movements during registration
    try:
        awareness = session.service("ALBasicAwareness")
        print("[Daemon] ALBasicAwareness available")
    except Exception as e:
        print("[Daemon] ALBasicAwareness not available: {}".format(e))
        awareness = None

    # Initialize ALMotion for smooth velocity following
    try:
        motion = session.service("ALMotion")
        print("[Daemon] ALMotion available")
    except Exception as e:
        print("[Daemon] ALMotion not available: {}".format(e))
        motion = None

    # Initialize NAOqi 2.9 HumanAwareness + Actuation for local ~2ms human tracking
    try:
        human_awareness = session.service("HumanAwareness")
        actuation = session.service("Actuation")
        robot_frame = actuation.robotFrame()
        print("[Daemon] HumanAwareness + Actuation available")
    except Exception as e:
        print("[Daemon] HumanAwareness/Actuation not available: {}".format(e))
        human_awareness = None
        actuation = None
        robot_frame = None
    
    # Subscribe to RGB camera (persistent)
    rgb_subscriber = video.subscribeCamera(
        "perception_rgb",
        RGB_CAMERA,
        RGB_RESOLUTION,
        RGB_COLORSPACE,
        RGB_FPS
    )
    print("[Daemon] RGB camera subscribed: {}".format(rgb_subscriber))
    
    # Start polling thread
    polling_thread = PollingThread()
    polling_thread.start()

    # Start motion dead-man watchdog thread
    motion_watchdog_thread = MotionWatchdogThread()
    motion_watchdog_thread.start()
    
    return True



def cleanup_naoqi():
    """Unsubscribe from cameras and cleanup."""
    global video, rgb_subscriber

    follow_controller.stop(reason="daemon_shutdown")
    stop_motion(blocking=True)
    if video:
        try:
            if rgb_subscriber:
                video.unsubscribe(rgb_subscriber)
                print("[Daemon] RGB camera unsubscribed")
        except Exception as e:
            print("[Daemon] Cleanup error: {}".format(e))


def set_camera_resolution(new_resolution):
    """
    Deprecated: Camera resolution is now fixed to VGA (2).
    This function now just logs the request but does not change hardware settings.
    Detection resolution is handled in face_recognition_server.py via downscaling.
    """
    if new_resolution not in [0, 1, 2]:
        print("[Daemon] Invalid resolution: {}".format(new_resolution))
        return False
    
    # We ignore the request to change actual camera resolution
    # because we always want VGA for high-quality recognition.
    print("[Daemon] Ignoring resolution change to {} (Fixed to VGA)".format(
        RESOLUTION_NAMES.get(new_resolution, str(new_resolution))
    ))
    return True


def pause_awareness():
    global awareness_timer
    with awareness_lock:
        if awareness is None:
            # Some Pepper heads have no ALBasicAwareness service. Enrollment still
            # requires stable, measured head angles across distinct camera frames.
            return True
        if not _pause_awareness():
            return False
        if awareness_timer:
            awareness_timer.cancel()
        # Release even if the enrollment server or tablet disappears mid-shot.
        def expire():
            with awareness_lock:
                if awareness_timer is timer:
                    resume_awareness()
        timer = threading.Timer(18, expire)
        timer.daemon = True
        awareness_timer = timer
        timer.start()
        return True


def _pause_awareness():
    """Pause ALBasicAwareness to stop head movements during registration."""
    global awareness_paused
    
    try:
        if awareness_paused or not awareness.isEnabled() or awareness.isAwarenessPaused():
            return True  # Never resume a pause owned by another activity.
        awareness.pauseAwareness()
        awareness_paused = True
        print("[Daemon] Awareness paused - head movements stopped")
        return True
    except Exception as e:
        print("[Daemon] Failed to pause awareness: {}".format(e))
        return False


def resume_awareness():
    global awareness_timer
    with awareness_lock:
        if not _resume_awareness():
            return False
        if awareness_timer:
            awareness_timer.cancel()
            awareness_timer = None
        return True


def _resume_awareness():
    """Resume ALBasicAwareness after registration."""
    global awareness_paused
    
    if not awareness_paused:
        return True  # Nothing owned by this daemon, including sensor-only mode.
    
    try:
        awareness.resumeAwareness()
        awareness_paused = False
        print("[Daemon] Awareness resumed - head movements enabled")
        return True
    except Exception as e:
        print("[Daemon] Failed to resume awareness: {}".format(e))
        return False


def get_head_angles():
    """Read current head angles from ALMemory."""
    if not memory:
        return None
    
    try:
        head_yaw_rad = memory.getData("Device/SubDeviceList/HeadYaw/Position/Sensor/Value")
        head_pitch_rad = memory.getData("Device/SubDeviceList/HeadPitch/Position/Sensor/Value")
        
        return {
            "head_yaw": math.degrees(head_yaw_rad),
            "head_pitch": math.degrees(head_pitch_rad),
            "head_yaw_rad": head_yaw_rad,
            "head_pitch_rad": head_pitch_rad,
            "camera_offsets": CAM_OFFSETS
        }
    except Exception as e:
        print("[Daemon] Head angles error: {}".format(e))
        return None


def get_rgb_frame(raw_data=False):
    """Get current RGB frame."""
    if not video or not rgb_subscriber:
        return None
    
    try:
        image = video.getImageRemote(rgb_subscriber)
        if image is None:
            return None
        
        width = image[0]
        height = image[1]
        layers = image[2]
        colorspace = image[3]
        timestamp_s = image[4]
        timestamp_us = image[5]
        data = image[6]
        
        # Return raw data if requested
        if raw_data:
            return {
                "width": width,
                "height": height,
                "layers": layers,
                "colorspace": colorspace,
                "timestamp": timestamp_s + timestamp_us / 1000000.0,
                "data": str(data) if data else ""
            }
        
        # Base64 encode the raw data
        data_b64 = base64.b64encode(str(data)) if data else ""
        
        return {
            "width": width,
            "height": height,
            "layers": layers,
            "colorspace": colorspace,  # 0 = YUV422
            "timestamp": timestamp_s + timestamp_us / 1000000.0,
            "data": data_b64
        }
    except Exception as e:
        print("[Daemon] RGB frame error: {}".format(e))
        return None


def get_depth_frame(raw_data=False):
    """Deprecated: Depth removed for performance."""
    return None


def fetch_frame_threaded(func, result_container, key, raw_data):
    """Helper to run frame fetch in thread."""
    try:
        res = func(raw_data=raw_data)
        result_container[key] = res
    except Exception as e:
        print("[Daemon] Thread error fetching {}: {}".format(key, e))
        result_container[key] = None


def get_synchronized_frame_internal():
    """
    Internal version: Get synchronized RGB + Head Angles.
    """
    with lock:
        start = time.time()
        
        # Fetch RGB
        # No need for threads if we only fetch one image
        rgb = get_rgb_frame(raw_data=True)
        head = get_head_angles()
        if head and rgb:
            head["image_timestamp"] = rgb["timestamp"]
        
        capture_time = (time.time() - start) * 1000  # ms
        
        return {
            "head": head,
            "rgb": rgb,
            "capture_ms": capture_time,
            "timestamp": time.time()
        }


def get_synchronized_frame():
    """
    Public API: Returns the latest cached frame from PollingThread if available.
    """
    if polling_thread and polling_thread.last_frame:
        return polling_thread.last_frame
    
    # Fallback to direct fetch if thread not ready
    return get_synchronized_frame_internal()


class CameraHandler(BaseHTTPRequestHandler):
    """HTTP request handler for camera daemon."""
    
    def log_message(self, format, *args):
        # Suppress default logging
        pass
    
    def send_json(self, data, code=200):
        self.send_response(code)
        self.send_header('Content-Type', 'application/json')
        self.end_headers()
        self.wfile.write(json.dumps(data))
    
    def send_binary(self, data, code=200):
        self.send_response(code)
        self.send_header('Content-Type', 'application/octet-stream')
        self.send_header('Content-Length', str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        global running
        
        if self.path == '/frame_bin':
            # Optimized binary frame endpoint WITH THREADING & SYNC
            import struct
            
            try:
                # Use internal sync logic
                frame = get_synchronized_frame()
                selected_at = time.time()
                
                head = frame.get('head')
                rgb = frame.get('rgb')
                
                # Keep the cached capture time, not the time of this HTTP request.
                metadata = dict(head or {})
                metadata["daemon_frame_at"] = frame.get("timestamp")
                metadata["frame_selected_at"] = selected_at
                if rgb:
                    metadata["image_timestamp"] = rgb.get("timestamp")
                head_json = json.dumps(metadata)
                head_len = len(head_json)
                
                rgb_data = ""
                rgb_w = 0
                rgb_h = 0
                if rgb and rgb.get('data'):
                    rgb_data = rgb['data']
                    rgb_w = rgb['width']
                    rgb_h = rgb['height']
                rgb_len = len(rgb_data)
                
                # Pack header (No depth)
                # Format: <4sIHHII (Magic, HeadL, RGBW, RGBH, RGBL, Reserved=0) - Keep 24 bytes?
                # Original was <4sIHHIHHI (24 bytes).
                # To maintain compatibility with unknown clients, we could send 0s for depth.
                # But this endpoint is only used by our server.
                # Let's match new SHM struct-like format or just keep simple binary.
                
                # We'll use a simpler binary format here matching what the new Server expects via HTTP fallback
                # Magic(4) + HeadL(4) + RGBW(2) + RGBH(2) + RGBL(4) = 16 Bytes
                # NOTE: The server HTTP fallback must match this!
                header = struct.pack("<4sIHHI", "PFR2", head_len, rgb_w, rgb_h, rgb_len)
                
                # Send everything as one binary blob
                self.send_binary(header + head_json + rgb_data)
                
            except Exception as e:
                print("[Daemon] Binary endpoint error: {}".format(e))
                self.send_error(500, str(e))
            
        elif self.path == '/frame':
            # Synchronized RGB + Head Angles
            frame = get_synchronized_frame()
            # frame['rgb']['data'] is raw bytes, we need base64 for JSON
            if frame.get('rgb'):
                frame['rgb']['data'] = base64.b64encode(frame['rgb']['data'])
            self.send_json(frame)
            
        elif self.path == '/rgb':
            # RGB only
            rgb = get_rgb_frame()
            self.send_json({"rgb": rgb, "timestamp": time.time()})
            
        elif self.path == '/depth':
            # Depth removed
            self.send_json({"error": "Depth disabled"}, 404)
            
        elif self.path == '/head':
            # Head angles only
            head = get_head_angles()
            self.send_json({"head": head, "timestamp": time.time()})
            
        elif self.path == '/status':
            self.send_json({
                "status": "running",
                "rgb_subscriber": rgb_subscriber,
                "depth_subscriber": depth_subscriber,
                "rgb_resolution": RGB_RESOLUTION,
                "rgb_resolution_name": RESOLUTION_NAMES.get(RGB_RESOLUTION, "unknown"),
                "rgb_colorspace": "BGR",
                "timestamp": time.time(),
                "offsets": CAM_OFFSETS
            })
            
        elif self.path.startswith('/set_resolution'):
            # Parse resolution from query string: /set_resolution?res=1
            res = 1  # Default
            if '?' in self.path:
                query = self.path.split('?')[1]
                for param in query.split('&'):
                    if param.startswith('res='):
                        try:
                            res = int(param.split('=')[1])
                        except:
                            pass
            
            if set_camera_resolution(res):
                self.send_json({
                    "status": "ok",
                    "resolution": res,
                    "resolution_name": RESOLUTION_NAMES.get(res, "unknown")
                })
            else:
                self.send_json({"error": "Failed to set resolution"}, 500)
            
        elif self.path == '/pause_awareness':
            # Pause head movements for registration
            if pause_awareness():
                self.send_json({"status": "sensor_only" if awareness is None else "paused"})
            else:
                self.send_json({"error": "Failed to pause awareness"}, 500)
        
        elif self.path == '/resume_awareness':
            # Resume head movements after registration
            if resume_awareness():
                self.send_json({"status": "sensor_only" if awareness is None else "resumed"})
            else:
                self.send_json({"error": "Failed to resume awareness"}, 500)

        elif self.path == '/motion_status':
            self.send_json(get_motion_status())

        elif self.path.startswith('/move_velocity'):
            vx = 0.0
            vy = 0.0
            vtheta = 0.0
            ttl_ms = DEFAULT_TTL_MS
            try:
                if '?' in self.path:
                    query = self.path.split('?', 1)[1]
                    for param in query.split('&'):
                        if '=' not in param:
                            continue
                        k, v = param.split('=', 1)
                        if k == 'vx':
                            vx = float(v)
                        elif k == 'vy':
                            vy = float(v)
                        elif k == 'vtheta':
                            vtheta = float(v)
                        elif k == 'ttl_ms':
                            ttl_ms = int(float(v))
            except Exception:
                self.send_json({"error": "Invalid velocity parameter"}, 400)
                return
            ok, res = set_motion_velocity(vx, vy, vtheta, ttl_ms)
            if ok:
                self.send_json(res)
            else:
                self.send_json({"error": res}, 400)

        elif self.path == '/stop_move':
            if stop_motion():
                self.send_json({"status": "stopped"})
            else:
                self.send_json({"error": "Failed to stop motion"}, 500)

        elif self.path.startswith('/follow_start'):
            dist = FOLLOW_DEFAULT_DIST
            speed = FOLLOW_DEFAULT_SPEED
            heartbeat_s = FOLLOW_DEFAULT_HEARTBEAT_S
            try:
                if '?' in self.path:
                    query = self.path.split('?', 1)[1]
                    for param in query.split('&'):
                        if '=' not in param:
                            continue
                        k, v = param.split('=', 1)
                        if k == 'distance':
                            dist = float(v)
                        elif k == 'speed':
                            speed = float(v)
                        elif k == 'heartbeat_s':
                            heartbeat_s = float(v)
            except Exception:
                self.send_json({"error": "Invalid follow parameter"}, 400)
                return
            ok, res = follow_controller.start(distance=dist, speed=speed, heartbeat_s=heartbeat_s)
            if ok:
                self.send_json(res)
            else:
                self.send_json({"error": res}, 400)

        elif self.path == '/follow_stop':
            follow_controller.stop(reason="user_stopped")
            self.send_json(follow_controller.status(refresh_heartbeat=False))

        elif self.path.startswith('/follow_status'):
            refresh = 'refresh=0' not in self.path
            self.send_json(follow_controller.status(refresh_heartbeat=refresh))

        elif self.path.startswith('/follow_hint'):
            tracks = []
            try:
                if '?' in self.path:
                    query = self.path.split('?', 1)[1]
                    for param in query.split('&'):
                        if param.startswith('pts='):
                            raw_pts = param.split('=', 1)[1]
                            if raw_pts:
                                for item in raw_pts.split(';'):
                                    parts = item.split(',')
                                    if len(parts) == 2:
                                        x = float(parts[0])
                                        y = float(parts[1])
                                        if _is_finite(x) and _is_finite(y):
                                            tracks.append((x, y))
            except Exception:
                pass
            follow_controller.update_hints(tracks)
            self.send_json({"status": "ok", "count": len(tracks)})
            
        elif self.path == '/shutdown':
            running = False
            self.send_json({"status": "shutting_down"})
            
        else:
            self.send_json({"error": "Unknown endpoint"}, 404)


def run_server():
    """Run the HTTP server."""
    global running
    
    server = HTTPServer(('127.0.0.1', PORT), CameraHandler)
    server.timeout = 1.0  # Allow checking running flag
    
    print("[Daemon] Camera daemon running on port {}".format(PORT))
    print("[Daemon] Endpoints: /frame_bin, /frame, /status, /set_resolution?res=N, /shutdown")
    
    while running:
        server.handle_request()
    
    print("[Daemon] Server stopped")


def main():
    global running
    
    print("[Daemon] Starting Camera Daemon...")
    
    try:
        if not init_naoqi():
            print("[Daemon] Failed to initialize NAOqi")
            sys.exit(1)
        
        run_server()
        
    except KeyboardInterrupt:
        print("\n[Daemon] Interrupted")
    except Exception as e:
        print("[Daemon] Error: {}".format(e))
    finally:
        shm_manager.cleanup()
        cleanup_naoqi()
        print("[Daemon] Daemon stopped")


if __name__ == "__main__":
    main()
