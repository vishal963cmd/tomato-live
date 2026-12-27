#!/usr/bin/env python3
"""Run synthetic business workflows against the disposable test runner only."""
import argparse
import concurrent.futures
import datetime
import importlib.util
import json
import os
import random
import subprocess
import threading
import time
import uuid
from pathlib import Path
from offer_directory import OfferDirectory

spec = importlib.util.spec_from_file_location("tomato_load", Path(__file__).resolve().parents[1] / "simulate-load.py")
load = importlib.util.module_from_spec(spec)
spec.loader.exec_module(load)
observed = None
SCENARIOS = {"A": (300, 120, "300-in-120s"), "B": (200, 0, "200-moving")}


class ObservedRun(load.LoadRun):
    def __init__(self, *args):
        super().__init__(*args)
        self.responses = {}

    def request(self, label, *args, **kwargs):
        try:
            result = super().request(label, *args, **kwargs)
            status = result[0]
        except Exception:
            with self.lock:
                status = self.errors[-1]["status"] if self.errors else 0
                self.responses.setdefault(label, {}).setdefault(str(status), 0)
                self.responses[label][str(status)] += 1
            raise
        with self.lock:
            self.responses.setdefault(label, {}).setdefault(str(status), 0)
            self.responses[label][str(status)] += 1
        return result


def capacity_violations(intervals):
    """Count riders whose assignment intervals exceeded capacity at any point."""
    riders = {}
    for interval in intervals:
        rider = interval["rider_id"]
        capacity = interval["capacity"]
        started, ended = interval["started"], interval["ended"]
        if capacity <= 0 or (ended is not None and ended < started):
            raise ValueError("Invalid assignment interval or rider capacity")
        if ended == started:
            continue
        limit, events = riders.setdefault(rider, (capacity, []))
        if limit != capacity:
            raise ValueError("Inconsistent rider capacity")
        events.append((started, 1))
        if ended is not None:
            events.append((ended, -1))
    violations = 0
    for limit, events in riders.values():
        active = 0
        # Release capacity before counting starts at the same timestamp.
        for _, change in sorted(events):
            active += change
            if active > limit:
                violations += 1
                break
    return violations


def main():
    global observed
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("base-url", "database-container", "rabbit-container", "redis-container", "app-container"):
        parser.add_argument("--" + name, required=True)
    parser.add_argument("--scenario", choices=("A", "B", "both"), default="both")
    args = parser.parse_args()
    if not args.base_url.startswith("http://127.0.0.1:"):
        raise ValueError("Only the disposable loopback application is supported")
    for name, prefix in ((args.database_container, "tomato-test-pg-"),
                         (args.rabbit_container, "tomato-test-rabbit-"),
                         (args.redis_container, "tomato-test-redis-"),
                         (args.app_container, "tomato-test-app-")):
        if not name.startswith(prefix):
            raise ValueError("Disposable container names are required")

    def sql(statement):
        return subprocess.check_output(
            ["docker", "exec", args.database_container, "psql", "-U", "tomato_test",
             "-d", "tomato_test", "-v", "ON_ERROR_STOP=1", "-tAc", statement],
            text=True, stderr=subprocess.DEVNULL, timeout=15).strip()

    run = observed = ObservedRun(args.base_url, {}, os.environ["PAYMENT_WEBHOOK_SECRET"])

    def post(label, path, body, token=None):
        return run.request(label, "POST", path, token, json.dumps(body).encode())[1]

    password = str(uuid.uuid4()) + str(uuid.uuid4())
    email = "workflow-" + str(uuid.uuid4()) + "@example.invalid"
    admin = post("auth.register", "/api/auth/register", {"email": email, "password": password, "role": "CUSTOMER"})
    admin_id = str(uuid.UUID(admin["id"]))
    sql(f"update users set role='ADMIN' where id='{admin_id}'")
    token = run.login(email, password, "auth.login")
    actors = post("eval.actors", "/api/eval/actors",
                  {"riders": 100, "restaurants": 1, "customers": 2,
                   "near": {"lat": 37.0, "lng": -122.0}, "rider_capacity": 2}, token)
    riders, restaurant, customers = actors["riders"], actors["restaurants"][0], actors["customers"]
    menu = post("menu.create", f"/api/restaurants/{restaurant['id']}/menu",
                {"name": "Synthetic meal", "price": 4.25, "active": True}, restaurant["token"])
    run.request("menu.list", "GET", f"/api/restaurants/{restaurant['id']}/menu", customers[0]["token"])
    run.fixtures = {"restaurant_id": restaurant["id"], "menu_item_id": menu["id"]}
    rider_ids = [r["id"] for r in riders]
    rider_tokens = [r["token"] for r in riders]
    stop = threading.Event()

    def ping_all():
        import datetime
        now = datetime.datetime.now(datetime.timezone.utc).isoformat()
        def ping(pair):
            i, rider = pair
            mono = time.monotonic()
            with run.lock:
                if mono - run.location_last.get(rider["id"], 0) < 2.05:
                    return
                run.location_last[rider["id"]] = mono
            post("rider.location.moving", f"/api/riders/{rider['id']}/location",
                 {"lat": 37.0 + (i % 10) * 0.0001, "lng": -122.0 + random.uniform(-0.0002, 0.0002),
                  "heading": 90, "speed": 3, "timestamp": now}, rider["token"])
        with concurrent.futures.ThreadPoolExecutor(max_workers=12) as pool:
            list(pool.map(ping, enumerate(riders)))

    def moving():
        while not stop.wait(5):
            try:
                ping_all()
            except Exception as exc:
                with run.lock:
                    run.workflow_errors.append({"stage": "location", "error": type(exc).__name__})
                return

    def fetch_offers(rider):
        return run.request("rider.offers.directory", "GET",
                           f"/api/riders/{rider['id']}/offers", rider["token"])[1]

    offer_directory = OfferDirectory(riders, fetch_offers)

    def offer_lookup(order_id):
        return offer_directory.lookup(str(uuid.UUID(order_id)))

    def order(i):
        try:
            oid = run.one_order(i, customers[i % len(customers)]["token"], restaurant["token"],
                                rider_tokens, rider_ids, offer_lookup=offer_lookup, check_duplicate=False,
                                check_order_replay=(i == 0))
            _, final = run.request("order.final.verify", "GET", f"/api/orders/{oid}", customers[i % len(customers)]["token"])
            if final["status"] != "DELIVERED":
                raise RuntimeError("Final order status is not DELIVERED")
            return oid
        except Exception as exc:
            with run.lock:
                run.workflow_errors.append({"stage": "order", "index": i, "error": str(exc)[:100]})
            return None

    ping_all()
    mover = threading.Thread(target=moving, daemon=True)
    mover.start()
    monitor = load.DockerMonitor([args.database_container, args.rabbit_container, args.redis_container, args.app_container])
    monitor.start()
    results = []
    try:
        scenarios = tuple(SCENARIOS.values()) if args.scenario == "both" else (SCENARIOS[args.scenario],)
        if os.getenv("TOMATO_WORKFLOW_SMOKE") == "1":
            scenarios = ((2, 0, "smoke"),)
        for count, duration, label in scenarios:
            before = time.perf_counter()
            with concurrent.futures.ThreadPoolExecutor(max_workers=12) as pool:
                futures = []
                for i in range(count):
                    if duration:
                        time.sleep(max(0, before + i * duration / count - time.perf_counter()))
                    futures.append(pool.submit(order, i))
                ids = [f.result() for f in futures]
            elapsed = time.perf_counter() - before
            results.append({"scenario": label, "requested": count, "completed": sum(x is not None for x in ids),
                            "elapsedSeconds": round(elapsed, 2),
                            "completedPerSecond": round(sum(x is not None for x in ids) / elapsed, 3)})
    finally:
        stop.set()
        mover.join(timeout=30)
        monitor.close()

    known = run.orders[0]["id"] if run.orders else None
    support = []
    if known:
        for question in (f"Where is my order {known}?", f"Why is my order {known} late?", "Where is my order?"):
            # Select the owner of the first completed order using its persisted customer ID.
            owner = sql(f"select customer_id from orders where id='{uuid.UUID(known)}'")
            owner_token = next(c["token"] for c in customers if c["id"] == owner)
            answer = post("support.ask", "/api/support/ask", {"question": question}, owner_token)
            support.append({"status": answer.get("status"), "delayReason": answer.get("delayReason"),
                            "hasEta": answer.get("eta") is not None})
    counts = sql("select count(*),count(distinct order_id) from rider_assignments")
    intervals = json.loads(sql(Path(__file__).with_name("capacity-intervals.sql").read_text(encoding="utf-8")))
    capacity = capacity_violations(intervals)
    samples = {k: {"count": len(v), "p50Ms": load.pct(v, .5), "p95Ms": load.pct(v, .95),
                   "p99Ms": load.pct(v, .99)} for k, v in run.samples.items()}
    report = {"scenarios": results, "httpStatuses": run.responses, "httpLatency": samples,
              "errors": [{"endpoint": e["endpoint"], "status": e["status"]} for e in run.errors],
              "workflowErrors": run.workflow_errors, "dispatchP95Ms": load.pct(run.dispatch_ms, .95),
              "assignmentCountAndDistinctOrders": counts, "capacityViolations": capacity,
              "support": support, "resources": monitor.result(),
              "brokerAndRedis": load.infrastructure_observations(args.redis_container, args.rabbit_container)}
    suffix = "" if args.scenario == "both" else "-" + args.scenario
    out = Path(f"target/workflow-verification{suffix}.json")
    out.parent.mkdir(exist_ok=True)
    out.write_text(json.dumps(report, indent=2), encoding="utf-8")
    print(json.dumps({"scenarios": results, "httpErrors": len(run.errors), "workflowErrors": len(run.workflow_errors),
                      "assignments": counts, "capacityViolations": capacity, "report": str(out)}))
    if (any(r["completed"] != r["requested"] for r in results) or run.errors or run.workflow_errors
            or capacity or len(set(counts.split("|"))) != 1):
        raise SystemExit(1)


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        failure = {"timeUtc": datetime.datetime.now(datetime.timezone.utc).isoformat(),
                   "failureType": type(exc).__name__,
                   "httpStatuses": observed.responses if observed else {},
                   "scenariosCompleted": False}
        destination = Path("target/workflow-failure.json")
        destination.parent.mkdir(parents=True, exist_ok=True)
        destination.write_text(json.dumps(failure, indent=2), encoding="utf-8")
        print(json.dumps(failure))
        raise
