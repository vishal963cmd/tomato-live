import importlib.util
import unittest
from pathlib import Path
from unittest.mock import patch


spec = importlib.util.spec_from_file_location(
    "tomato_load", Path(__file__).resolve().parents[1] / "simulate-load.py"
)
load = importlib.util.module_from_spec(spec)
spec.loader.exec_module(load)


class OrderReplayTest(unittest.TestCase):
    def setUp(self):
        self.run = load.LoadRun("http://127.0.0.1", {}, "unused")
        self.order = {"id": "order-1", "status": "PENDING_PAYMENT", "total": 4.25}

    def test_replay_uses_identical_body_and_key(self):
        with patch.object(self.run, "request", return_value=(200, self.order)) as request:
            self.assertEqual(self.order, self.run.create_order("unused", b"body", "key", True))
        self.assertEqual(2, request.call_count)
        first, second = request.call_args_list
        self.assertEqual(first.args[1:], second.args[1:])
        self.assertEqual({"Idempotency-Key": "key"}, first.args[-1])

    def test_replay_rejects_different_order(self):
        with patch.object(self.run, "request", side_effect=[
            (200, self.order), (200, {**self.order, "id": "order-2"})
        ]):
            with self.assertRaisesRegex(RuntimeError, "different order"):
                self.run.create_order("unused", b"body", "key", True)

    def test_load_path_can_skip_replay(self):
        with patch.object(self.run, "request", return_value=(200, self.order)) as request:
            self.run.create_order("unused", b"body", "key", False)
        request.assert_called_once()


if __name__ == "__main__":
    unittest.main()
