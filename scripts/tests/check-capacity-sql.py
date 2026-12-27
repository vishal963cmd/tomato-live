"""Check the load report query using temporary tables in a disposable PostgreSQL container."""
import argparse
import importlib.util
import json
import subprocess
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--container", required=True)
    args = parser.parse_args()
    if not args.container.startswith("tomato-test-pg-"):
        parser.error("A disposable tomato-test-pg container is required")

    root = Path(__file__).resolve().parents[2]
    query = (root / "scripts/load/capacity-intervals.sql").read_text(encoding="utf-8")
    fixture = """begin;
        create temporary table riders(id text primary key, capacity integer);
        create temporary table rider_assignments(order_id text, rider_id text, assigned_at timestamptz);
        create temporary table order_status_history(order_id text, status text, changed_at timestamptz);
        insert into riders values ('r1', 1), ('r2', 2);
        insert into rider_assignments values
            ('o1', 'r1', '2026-01-01 00:00:00+00'),
            ('o2', 'r1', '2026-01-01 00:00:10+00'),
            ('o3', 'r2', '2026-01-01 00:00:20+00');
        insert into order_status_history values
            ('o1', 'DELIVERED', '2026-01-01 00:00:30+00'),
            ('o2', 'CANCELLED', '2026-01-01 00:00:40+00'),
            ('o3', 'READY', '2026-01-01 00:00:25+00');
        """
    result = subprocess.run(
        ["docker", "exec", "-i", args.container, "psql", "-U", "tomato_test", "-d", "tomato_test",
         "-v", "ON_ERROR_STOP=1", "-qAt"], input=fixture + query + ";\nrollback;\n",
        text=True, capture_output=True, check=True, timeout=30,
    )
    intervals = json.loads(result.stdout.strip())
    if len(intervals) != 3 or sum(row["ended"] is None for row in intervals) != 1:
        raise AssertionError("Unexpected PostgreSQL interval results")
    spec = importlib.util.spec_from_file_location("workflow", root / "scripts/load/verify-workflow.py")
    workflow = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(workflow)
    if workflow.capacity_violations(intervals) != 1:
        raise AssertionError("Expected one overlapping rider")
    print("PostgreSQL capacity query passed with 3 intervals and 1 overlapping rider.")


if __name__ == "__main__":
    main()
