import sys
import unittest
from pathlib import Path
from unittest.mock import patch

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
import face_recognition_server as server
from face_tracker import FaceTracker, calculate_signature


def unit_vec(*values):
    arr = np.array(values, dtype=np.float32)
    return arr / np.linalg.norm(arr)


class RecognitionMatchingTest(unittest.TestCase):
    def test_cosine_similarity_matching_with_centroids_and_margin(self):
        alice_front = unit_vec(1.0, 0.0, 0.0, 0.0)
        alice_left = unit_vec(0.9, 0.435, 0.0, 0.0)
        bob_front = unit_vec(0.0, 1.0, 0.0, 0.0)

        names = ["Alice", "Alice", "Bob"]
        encs = [alice_front, alice_left, bob_front]
        centroids = server.build_person_centroids(names, encs)

        # Clear match for Alice above threshold 0.42
        query_alice = unit_vec(0.95, 0.31, 0.0, 0.0)
        name, score, scores, ambiguous = server.match_embedding(
            query_alice, names, encs, centroids, threshold=0.42
        )
        self.assertEqual("Alice", name)
        self.assertFalse(ambiguous)
        self.assertGreater(score, 0.90)
        self.assertIn("Bob", scores)

        # Below threshold returns Unknown
        query_stranger = unit_vec(0.0, 0.0, 1.0, 0.0)
        name, score, _, ambiguous = server.match_embedding(
            query_stranger, names, encs, centroids, threshold=0.42
        )
        self.assertEqual("Unknown", name)
        self.assertFalse(ambiguous)

        # Ambiguous moderate match (close to both Alice and Bob within margin 0.05)
        query_ambig = unit_vec(0.46, 0.44, 0.77, 0.0)
        name, score, _, ambiguous = server.match_embedding(
            query_ambig, ["Alice", "Bob"], [alice_front, bob_front],
            {"Alice": alice_front, "Bob": bob_front}, threshold=0.42, margin=0.05
        )
        self.assertEqual("Unknown", name)
        self.assertTrue(ambiguous)

    def test_quality_gate_filters_small_blurry_and_extreme_profile_faces(self):
        sharp = np.random.RandomState(7).randint(0, 255, (480, 640, 3)).astype(np.uint8)
        blurry = np.full((480, 640, 3), 128, dtype=np.uint8)

        # Good frontal VGA face (100x100)
        good_face = np.array([200, 140, 100, 100, 230, 175, 270, 175, 250, 200, 235, 220, 265, 220, 0.95])
        ok, reason = server.assess_recognition_quality(sharp, good_face)
        self.assertTrue(ok)
        self.assertEqual("ok", reason)

        # Too small on VGA (< 40 px)
        tiny_face = np.array([200, 140, 25, 25, 207, 150, 217, 150, 212, 155, 208, 160, 216, 160, 0.90])
        ok, reason = server.assess_recognition_quality(sharp, tiny_face)
        self.assertFalse(ok)
        self.assertEqual("too_small", reason)

        # Extreme profile (nose far outside eye center -> ratio > 0.65)
        profile_face = np.array([200, 140, 100, 100, 230, 175, 270, 175, 275, 200, 235, 220, 265, 220, 0.95])
        ok, reason = server.assess_recognition_quality(sharp, profile_face)
        self.assertFalse(ok)
        self.assertEqual("profile", reason)

        # Motion blur
        ok, reason = server.assess_recognition_quality(blurry, good_face)
        self.assertFalse(ok)
        self.assertEqual("blur", reason)

    def test_vga_landmark_refinement_shifts_roi_coordinates_back(self):
        image = np.zeros((480, 640, 3), dtype=np.uint8)
        coarse_face = np.array([200, 140, 100, 100, 225, 170, 275, 170, 250, 195, 235, 215, 265, 215, 0.9], dtype=np.float32)
        # ROI starts at rx1 = 200 - 50 = 150, ry1 = 140 - 50 = 90
        roi_detected = np.array([[52, 48, 98, 102, 81, 84, 121, 84, 101, 108, 86, 126, 116, 126, 0.97]], dtype=np.float32)

        with patch.object(server, "DETECTOR", object()), \
                patch.object(server, "detect_faces", return_value=roi_detected):
            refined = server.refine_face_landmarks(image, coarse_face)

        self.assertAlmostEqual(202.0, float(refined[0]))
        self.assertAlmostEqual(138.0, float(refined[1]))
        self.assertAlmostEqual(231.0, float(refined[4]))  # right eye x: 150 + 81
        self.assertAlmostEqual(174.0, float(refined[5]))  # right eye y: 90 + 84

    def test_ws_list_faces_handles_dict_from_database(self):
        with patch.object(server, "list_faces", return_value={"Alice": 3, "Bob": 1}):
            result = server.ws_list_faces()
        self.assertEqual([{"name": "Alice", "count": 3}, {"name": "Bob", "count": 1}], result)


class TrackerVotingAndStabilityTest(unittest.TestCase):
    def _create_confirmed_track(self, tracker, left=140, right=180):
        faces = [{'location': {'left': left, 'right': right, 'top': 80, 'bottom': 120}}]
        tracker.update(faces, 320, 240, 0, 0)
        tracker.update(faces, 320, 240, 0, 0)
        return max(tracker.tracks.keys())

    def test_moderate_match_requires_two_votes_while_strong_match_fast_accepts(self):
        tracker = FaceTracker(confirm_count=2)
        tid = self._create_confirmed_track(tracker)

        # Moderate match (0.46 with threshold 0.42 -> needs 2 votes)
        tracker.set_recognition_result(tid, "Alice", 0.46, threshold=0.42)
        self.assertEqual("Unknown", tracker.tracks[tid].name)

        # Second agreeing moderate match confirms Alice
        tracker.set_recognition_result(tid, "Alice", 0.48, threshold=0.42)
        self.assertEqual("Alice", tracker.tracks[tid].name)

        # Strong match (>= 0.42 + 0.12 = 0.54) confirms immediately on another track
        tid2 = self._create_confirmed_track(tracker, left=240, right=280)
        tracker.set_recognition_result(tid2, "Bob", 0.62, threshold=0.42)
        self.assertEqual("Bob", tracker.tracks[tid2].name)

    def test_name_conflict_preserves_higher_confidence_owner(self):
        tracker = FaceTracker(confirm_count=2)
        both_faces = [
            {'location': {'left': 40, 'right': 80, 'top': 80, 'bottom': 120}},
            {'location': {'left': 240, 'right': 280, 'top': 80, 'bottom': 120}},
        ]
        tracker.update(both_faces, 320, 240, 0, 0)
        tracker.update(both_faces, 320, 240, 0, 0)
        tid1, tid2 = sorted(tracker.tracks.keys())
        self.assertNotEqual(tid1, tid2)

        # tid1 strongly confirmed as Alice (0.72)
        tracker.set_recognition_result(tid1, "Alice", 0.72, threshold=0.42)
        self.assertEqual("Alice", tracker.tracks[tid1].name)

        # Weaker match on tid2 (0.58) must NOT steal Alice from tid1
        tracker.set_recognition_result(tid2, "Alice", 0.58, threshold=0.42)
        self.assertEqual("Alice", tracker.tracks[tid1].name)
        self.assertEqual("Unknown", tracker.tracks[tid2].name)

        # Clearly stronger match on tid2 (0.85 > 0.72 + 0.05) transfers Alice
        tracker.set_recognition_result(tid2, "Alice", 0.85, threshold=0.42)
        self.assertEqual("Unknown", tracker.tracks[tid1].name)
        self.assertEqual("Alice", tracker.tracks[tid2].name)

    def test_face_signature_distinguishes_mouth_to_eye_ratio(self):
        face_narrow_mouth = np.array([0, 0, 100, 100, 30, 30, 70, 30, 50, 55, 42, 75, 58, 75, 0.99])
        face_wide_mouth = np.array([0, 0, 100, 100, 30, 30, 70, 30, 50, 55, 32, 75, 68, 75, 0.99])
        sig1 = calculate_signature(face_narrow_mouth)
        sig2 = calculate_signature(face_wide_mouth)
        self.assertIsNotNone(sig1)
        self.assertIsNotNone(sig2)
        self.assertNotAlmostEqual(sig1.r_mouth_eye, sig2.r_mouth_eye)
        self.assertGreater(sig1.distance_to(sig2), 0.3)
