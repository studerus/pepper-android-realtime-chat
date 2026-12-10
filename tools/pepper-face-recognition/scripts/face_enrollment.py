"""Local-only guided enrollment. Draft features and previews never touch disk."""
import math
import threading
import time

import cv2
import numpy as np
from face_tracker import calculate_head_direction


class EnrollmentError(Exception):
    pass


def best_sample(pose, read, detect, encode, timeout=8):
    deadline = time.monotonic() + timeout
    last_stamp = previous = best = None
    stable = 0
    reason = "camera"
    last_diag = ""
    while time.monotonic() < deadline:
        time.sleep(0.08)
        frame = read()
        head = (frame or {}).get("head") or {}
        stamp = head.get("image_timestamp")
        image = (frame or {}).get("rgb_image")
        if image is None or stamp is None or not all(math.isfinite(head.get(k, float("nan")))
                for k in ("head_yaw", "head_pitch")):
            previous = best = None
            stable, reason = 0, "camera"
            continue
        if stamp == last_stamp:
            continue
        # Prime the reader: never accept the cached frame from before the instruction.
        first = last_stamp is None
        last_stamp = stamp
        if first:
            continue
        faces = detect(image)
        try:
            if not faces:
                raise EnrollmentError("no_face")
            if len(faces) != 1:
                raise EnrollmentError("multiple_faces")
            face = faces[0]["raw_face"]
            x, y, w, h = map(int, face[:4])
            height, width = image.shape[:2]
            if min(w, h) < 65:
                last_diag = f"size={w}x{h}"
                raise EnrollmentError("too_far")
            if x < 0 or y < 0 or x+w > width or y+h > height:
                last_diag = f"box=({x},{y},{w},{h}) img={width}x{height}"
                raise EnrollmentError("center")
            ratio, _ = calculate_head_direction(face)
            if ((pose == "front" and abs(ratio) > .30) or
                    (pose == "left" and not (.10 <= ratio <= 1.0)) or
                    (pose == "right" and not (-1.0 <= ratio <= -.10))):
                last_diag = f"ratio={ratio:.2f}"
                raise EnrollmentError("pose")
            crop = image[y:y+h, x:x+w]
            gray = cv2.cvtColor(cv2.resize(crop, (96, 96)), cv2.COLOR_BGR2GRAY)
            score = cv2.Laplacian(gray, cv2.CV_64F).var()
            if score < 20:
                last_diag = f"ratio={ratio:.2f} blur={score:.1f}<20"
                raise EnrollmentError("blur")
            center = np.array([x+w/2, y+h/2])
            angles = np.array([head["head_yaw"], head["head_pitch"]])
            current = center, angles, w
            old, previous = previous, current
            if (old is None or np.linalg.norm(center-old[0]) > .35*w or
                    np.max(np.abs(angles-old[1])) > 5.0 or abs(w-old[2]) > .25*w):
                if old is not None:
                    dc = float(np.linalg.norm(center-old[0]))
                    da = float(np.max(np.abs(angles-old[1])))
                    last_diag = f"ratio={ratio:.2f} d_center={dc:.1f}px/{.35*w:.1f} d_ang={da:.2f} dw={abs(w-old[2])}"
                else:
                    last_diag = f"ratio={ratio:.2f} waiting_next_frame"
                # Keep this sharp valid frame as the first of the 2-frame burst.
                stable, best, reason = 0, (score, image, face.copy()), "hold_still"
                continue
            if best is None or score > best[0]:
                best = score, image, face.copy()
            stable += 1
            if stable >= 1:
                _, selected, target = best
                print(f"[Enrollment] pose={pose} accepted: ratio={ratio:.2f} blur={best[0]:.1f} size={w}x{h}")
                x, y, w, h = map(int, target[:4])
                pad = int(max(w, h)*.25)
                crop = selected[max(0,y-pad):y+h+pad, max(0,x-pad):x+w+pad]
                scale = 128 / max(crop.shape[:2])
                return encode(selected, target), cv2.resize(crop, None, fx=scale, fy=scale)
        except EnrollmentError as exc:
            reason = str(exc)
            stable, best, previous = 0, None, None
    print(f"[Enrollment] pose={pose} failed: reason={reason} ({last_diag})")
    raise EnrollmentError(reason)


class Enrollment:
    def __init__(self, pause, resume, capture, save, ttl=120):
        self.pause, self.resume, self.capture, self.save = pause, resume, capture, save
        self.ttl = ttl
        self.lock = threading.RLock()
        self.token = self.timer = None
        self.held = False
        self.samples = {}

    def _release(self):
        if self.held:
            if not self.resume():
                raise EnrollmentError("head")
            self.held = False

    def _renew(self):
        if self.timer:
            self.timer.cancel()
        timer = threading.Timer(self.ttl, lambda: self._expire(timer))
        timer.daemon = True
        self.timer = timer
        timer.start()

    def _expire(self, timer):
        with self.lock:
            if self.timer is timer:
                try:
                    self.cancel(self.token)
                except EnrollmentError:
                    self._renew()

    def begin(self, token, name, single=False):
        with self.lock:
            if self.token:
                raise EnrollmentError("busy")
            self.token, self.name = token, name
            self.poses = ("any",) if single else ("front", "left", "right")
            self._renew()

    def take(self, token, pose):
        with self.lock:
            if not self.token or token != self.token or pose not in self.poses:
                raise EnrollmentError("expired")
            self._renew()
            try:
                # Renew the daemon's shorter movement lease on each shot.
                self.held = True
                if not self.pause():
                    raise EnrollmentError("head")
                sample = self.capture(pose)
                self.samples[pose] = sample
                if len(self.samples) == len(self.poses):
                    self._release()
                return sample[1]
            except Exception:
                self._release()
                raise

    def commit(self, token):
        with self.lock:
            if not self.token or token != self.token or set(self.samples) != set(self.poses):
                raise EnrollmentError("expired")
            self._release()
            self.save(self.name, [self.samples[p] for p in self.poses])
            self.cancel(token)

    def cancel(self, token):
        with self.lock:
            if token != self.token or not self.token:
                return
            self.samples.clear()
            self._release()
            self.timer.cancel()
            self.timer = self.token = None
