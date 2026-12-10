import itertools
import sys
import unittest
from pathlib import Path
from unittest.mock import Mock, patch

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
from face_enrollment import Enrollment, EnrollmentError, best_sample


class QualityTest(unittest.TestCase):
    def capture(self, pose="front", count=1, yaw=0, blur=False, moving=False, duplicate=False):
        noise = np.random.RandomState(42).randint(0, 255, (180, 240, 3)).astype("uint8")
        if blur:
            noise.fill(64)
        seq = itertools.count()
        face = np.array([35, 20, 105, 110, 60, 45, 100, 45, 80+yaw, 75, 0, 0, 0, 0, .99])
        def read():
            i = next(seq)
            return {"rgb_image": noise, "head": {"head_yaw": i*7 if moving else 0, "head_pitch": 0,
                    "image_timestamp": 1 if duplicate else i}}
        with patch("face_enrollment.time") as clock:
            clock.monotonic.side_effect = itertools.count()
            return best_sample(pose, read, lambda _: [{"raw_face": face}]*count, lambda *_: "feature", timeout=12)

    def test_accepts_three_distinct_poses(self):
        for pose, yaw in [("front", 0), ("left", 6), ("left", 14), ("left", 20), ("right", -6), ("right", -20)]:
            feature, preview = self.capture(pose, yaw=yaw)
            self.assertEqual(feature, "feature")
            self.assertEqual(max(preview.shape[:2]), 128)

    def test_rejects_bad_bursts(self):
        for options, error in [({"blur": True}, "blur"), ({"moving": True}, "hold_still"),
                               ({"count": 2}, "multiple_faces"), ({"count": 0}, "no_face"),
                               ({"pose": "left", "yaw": -6}, "pose"), ({"pose": "left", "yaw": 0}, "pose"),
                               ({"pose": "front", "yaw": 12}, "pose"),
                               ({"duplicate": True}, "camera")]:
            with self.subTest(options=options), self.assertRaisesRegex(EnrollmentError, error):
                self.capture(**options)


class DraftTest(unittest.TestCase):
    def setUp(self):
        self.resume, self.save = Mock(return_value=True), Mock()
        self.capture = Mock(side_effect=lambda pose: (pose, "preview"))
        self.session = Enrollment(lambda: True, self.resume, self.capture, self.save)
        self.session.begin("id", "Name")
        self.addCleanup(self.session.cancel, "id")

    def test_only_complete_confirmed_set_is_saved_and_retake_replaces(self):
        self.session.take("id", "front")
        with self.assertRaises(EnrollmentError):
            self.session.commit("id")
        for pose in ("left", "right"):
            self.session.take("id", pose)
        self.resume.assert_called_once()
        self.capture.side_effect = None
        self.capture.return_value = ("new left", "preview")
        self.session.take("id", "left")
        self.save.assert_not_called()
        self.session.commit("id")
        self.save.assert_called_once_with("Name", [(p, "preview") for p in ("front", "new left", "right")])
        with self.assertRaises(EnrollmentError):
            self.session.commit("id")

    def test_failure_cancellation_and_expiry_release_without_saving(self):
        self.capture.side_effect = EnrollmentError("blur")
        with self.assertRaisesRegex(EnrollmentError, "blur"):
            self.session.take("id", "front")
        self.resume.assert_called_once()
        self.capture.side_effect = lambda p: (p, "jpeg")
        self.session.take("id", "front")
        self.session.cancel("wrong")
        self.session._expire(self.session.timer)
        self.assertIsNone(self.session.token)
        self.assertFalse(self.session.samples)
        self.assertEqual(2, self.resume.call_count)
        self.save.assert_not_called()
