import http.server
import math
import sys
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
# camera_daemon targets Python 2.7 (BaseHTTPServer); shim it for Python 3 unit tests.
sys.modules.setdefault("BaseHTTPServer", http.server)

import camera_daemon as daemon
import face_recognition_server as server


class FollowControllerMathTest(unittest.TestCase):
    def test_deadzone_stops_cleanly(self):
        vx, vt = daemon.compute_follow_velocity_py(1.10, 0.02, 1.0, 0.50)
        self.assertEqual(vx, 0.0)
        self.assertEqual(vt, 0.0)

    def test_straight_pursuit_reaches_max_speed(self):
        vx, vt = daemon.compute_follow_velocity_py(2.0, 0.0, 1.0, 0.50)
        self.assertAlmostEqual(vx, 0.50, places=4)
        self.assertEqual(vt, 0.0)

    def test_sharp_sideways_spins_in_place_without_forward_drift(self):
        vx, vt = daemon.compute_follow_velocity_py(0.3, -1.5, 1.0, 0.50)
        self.assertEqual(vx, 0.0)
        self.assertLess(vt, -0.65)

    def test_smooth_velocity_ramps_and_stops_immediately(self):
        vx, vt = daemon.smooth_velocity_py(0.0, 0.0, 0.50, 0.70)
        self.assertAlmostEqual(vx, daemon.FOLLOW_DVX_UP, places=6)
        self.assertAlmostEqual(vt, daemon.FOLLOW_DVTHETA, places=6)
        vx0, vt0 = daemon.smooth_velocity_py(0.50, 0.70, 0.0, 0.0)
        self.assertEqual((vx0, vt0), (0.0, 0.0))

    def test_search_direction_follows_exit_side(self):
        self.assertEqual(daemon.compute_search_direction_py(0.35, 0.0), 1.0)
        self.assertEqual(daemon.compute_search_direction_py(-0.35, 0.0), -1.0)
        self.assertEqual(daemon.compute_search_direction_py(0.0, -0.10), -1.0)
        self.assertEqual(daemon.compute_search_direction_py(0.0, 0.0), 0.0)

    def test_world_continuity_prefers_tracked_person_over_passerby(self):
        ctrl = daemon.HeadFollowController()
        # Robot at origin facing +X (rtheta=0). Tracked person was near (2.2, 0.1).
        # Passerby is closer to robot at (1.0, -1.2), tracked person moved slightly to (2.4, 0.2).
        chosen = ctrl._select_candidate([(1.0, -1.2), (2.4, 0.2)], 0.0, 0.0, 0.0, (2.2, 0.1))
        self.assertIsNotNone(chosen)
        self.assertAlmostEqual(chosen[0], 2.4, places=4)
        self.assertAlmostEqual(chosen[1], 0.2, places=4)

    def test_push_follow_hints_formats_fresh_tracks_only(self):
        people = [
            {"distance": 2.0, "world_yaw": 0.0, "time_since_seen_ms": 100},
            {"distance": 1.5, "world_yaw": 30.0, "time_since_seen_ms": 1500},  # stale -> ignored
        ]
        with patch.object(server, "proxy_camera_daemon_json", return_value=(200, {})) as proxy:
            server.push_follow_hints(people)
            proxy.assert_called_once()
            url = proxy.call_args[0][0]
            self.assertIn("2.000,0.000", url)
            self.assertNotIn(";", url)


if __name__ == "__main__":
    unittest.main()
