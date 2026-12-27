import importlib.util
import unittest
from pathlib import Path


spec = importlib.util.spec_from_file_location(
    "verify_workflow", Path(__file__).resolve().parents[1] / "load" / "verify-workflow.py"
)
workflow = importlib.util.module_from_spec(spec)
spec.loader.exec_module(workflow)


def interval(start, end, rider="r1", capacity=1):
    return {"rider_id": rider, "capacity": capacity, "started": start, "ended": end}


class CapacityIntervalsTest(unittest.TestCase):
    def test_overlapping_completed_orders_are_detected(self):
        self.assertEqual(1, workflow.capacity_violations([interval(1, 4), interval(2, 3)]))

    def test_adjacent_assignments_do_not_overlap(self):
        self.assertEqual(0, workflow.capacity_violations([interval(1, 2), interval(2, 3)]))

    def test_open_assignment_counts_until_end_of_run(self):
        self.assertEqual(1, workflow.capacity_violations([interval(1, None), interval(5, 6)]))

    def test_riders_are_counted_separately(self):
        self.assertEqual(0, workflow.capacity_violations([interval(1, 4), interval(2, 3, "r2")]))

    def test_invalid_intervals_are_rejected(self):
        with self.assertRaises(ValueError):
            workflow.capacity_violations([interval(4, 1)])


if __name__ == "__main__":
    unittest.main()
