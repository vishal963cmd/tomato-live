import importlib.util
import unittest
from pathlib import Path


spec = importlib.util.spec_from_file_location(
    "workflow", Path(__file__).resolve().parents[1] / "load" / "verify-workflow.py"
)
workflow = importlib.util.module_from_spec(spec)
spec.loader.exec_module(workflow)


class WorkflowScenariosTest(unittest.TestCase):
    def test_required_order_counts_and_duration(self):
        self.assertEqual((300, 120), workflow.SCENARIOS["A"][:2])
        self.assertEqual((200, 0), workflow.SCENARIOS["B"][:2])

    def test_scenarios_have_distinct_report_names(self):
        self.assertNotEqual(workflow.SCENARIOS["A"][2], workflow.SCENARIOS["B"][2])


if __name__ == "__main__":
    unittest.main()
