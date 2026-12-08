import sys
import unittest
from pathlib import Path
from unittest.mock import Mock, patch

import cv2
import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
import face_recognition_server as server


class LiveCameraTest(unittest.TestCase):
    def jpeg(self, head, mono_now=700):
        image = np.full((480, 640, 3), (10, 60, 220), dtype=np.uint8)
        with patch.object(server, "get_synchronized_frame_http",
                          return_value={"head": head, "rgb_image": image}), \
                patch.object(server.time, "time", return_value=1000), \
                patch.object(server.time, "monotonic", return_value=mono_now):
            return server.live_camera_jpeg()

    def test_fresh_daemon_frame_keeps_capture_identity_aspect_ratio_and_color(self):
        stamp, jpeg, frame_age, cache_age = self.jpeg({"image_timestamp": 23.5, "daemon_frame_at": 999.9,
                                                      "frame_selected_at": 999.95})
        self.assertEqual(23500000, stamp)
        self.assertIsNone(frame_age)  # Sensor uses a different clock from the head.
        self.assertEqual(50, cache_age)
        image = cv2.imdecode(np.frombuffer(jpeg, dtype=np.uint8), cv2.IMREAD_COLOR)
        self.assertEqual((384, 512, 3), image.shape)
        self.assertTrue(np.allclose(image[0, 0], (10, 60, 220), atol=4))

    def test_stale_missing_or_future_times_do_not_return_images(self):
        for metadata in ({}, {"image_timestamp": 5}, {"image_timestamp": 1001},
                         {"image_timestamp": 5, "daemon_frame_at": 999.49}):
            with self.subTest(metadata=metadata):
                self.assertIsNone(self.jpeg(metadata))
        self.assertIsNotNone(self.jpeg({"image_timestamp": 999.9}))

    def test_no_frame_available(self):
        with patch.object(server, "get_synchronized_frame_http", return_value=None):
            self.assertIsNone(server.live_camera_jpeg())

    def test_boot_relative_sensor_age_excludes_daemon_to_server_transfer(self):
        head = {"image_timestamp": 699.76, "daemon_frame_at": 999.90, "frame_selected_at": 999.95}
        self.assertEqual((190, 50), self.jpeg(head)[2:])

    def test_age_ends_at_frame_selection_not_at_encoding_or_http_response(self):
        head = {"image_timestamp": 999.80, "daemon_frame_at": 999.83, "frame_selected_at": 999.85}
        self.assertEqual((50, 20), self.jpeg(head)[2:])
        head["image_timestamp"] = 999.86
        self.assertEqual((None, 20), self.jpeg(head)[2:])
        del head["frame_selected_at"]
        self.assertEqual((None, None), self.jpeg(head)[2:])

    def test_campus_interface_or_remote_peer_cannot_trigger_capture(self):
        for local, peer, allowed in [("198.18.0.1", "198.18.0.2", True),
                                     ("10.0.0.1", "198.18.0.2", False),
                                     ("198.18.0.1", "10.0.0.2", False)]:
            handler = Mock(path="/camera/live.jpg", client_address=(peer, 9000))
            handler.connection.getsockname.return_value = (local, 5000)
            with patch.object(server, "live_camera_jpeg", return_value=(42, b"jpeg", None, 0)) as capture:
                server.FaceHandler.do_GET(handler)
            if allowed:
                handler.send_header.assert_any_call("X-Frame-Id", "42")
                handler.send_header.assert_any_call("Connection", "close")
                handler.send_header.assert_any_call("X-Cache-Age-Ms", "0")
                self.assertNotIn("X-Frame-Age-Ms", [args[0][0] for args in handler.send_header.call_args_list])
                handler.wfile.write.assert_called_once_with(b"jpeg")
            else:
                handler.send_error.assert_called_once_with(403)
                capture.assert_not_called()
