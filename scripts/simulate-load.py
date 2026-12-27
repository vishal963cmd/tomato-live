#!/usr/bin/env python3
"""Controlled, dependency-free Tomato API load profile for isolated test infrastructure."""

from __future__ import annotations

import argparse
import concurrent.futures
import datetime as dt
import hashlib
import hmac
import json
import os
import statistics
import subprocess
import threading
import time
import urllib.error
import urllib.request
import uuid
from collections import defaultdict
from pathlib import Path


class LoadRun:
    def __init__(self, base: str, fixtures: dict, webhook_secret: str):
        self.base = base.rstrip("/")
        self.fixtures = fixtures
        self.webhook_secret = webhook_secret.encode()
        self.lock = threading.Lock()
        self.samples: dict[str, list[float]] = defaultdict(list)
        self.errors: list[dict] = []
        self.workflow_errors: list[dict] = []
        self.orders: list[dict] = []
        self.dispatch_ms: list[float] = []
        self.location_last: dict[str, float] = {}

    def request(self, label: str, method: str, path: str, token: str | None = None,
                body: bytes | None = None, headers: dict | None = None,
                expected: tuple[int, ...] = tuple(range(200, 300)), timeout: float = 10):
        all_headers = {"Accept": "application/json"}
        if body is not None:
            all_headers["Content-Type"] = "application/json"
        if token:
            all_headers["Authorization"] = f"Bearer {token}"
        if headers:
            all_headers.update(headers)
        req = urllib.request.Request(self.base + path, data=body, headers=all_headers, method=method)
        started = time.perf_counter()
        status = 0
        raw = b""
        try:
            with urllib.request.urlopen(req, timeout=timeout) as response:
                status = response.status
                raw = response.read()
            if status not in expected:
                raise RuntimeError(f"unexpected HTTP {status}")
        except urllib.error.HTTPError as exc:
            status = exc.code
            raw = exc.read()
            if status not in expected:
                with self.lock:
                    self.errors.append({"endpoint": label, "status": status,
                                        "message": raw.decode("utf-8", "replace")[:250]})
                raise RuntimeError(f"{label}: HTTP {status}") from None
        except Exception as exc:
            if not isinstance(exc, RuntimeError):
                status = 0
            with self.lock:
                self.errors.append({"endpoint": label, "status": status,
                                    "message": str(exc)[:250]})
            raise
        elapsed = (time.perf_counter() - started) * 1000
        with self.lock:
            self.samples[label].append(elapsed)
        if not raw:
            return status, None
        try:
            return status, json.loads(raw)
        except json.JSONDecodeError:
            return status, raw

    def login(self, email: str, password: str, label: str):
        data = json.dumps({"email": email, "password": password}, separators=(",", ":")).encode()
        _, response = self.request(label, "POST", "/api/auth/login", body=data)
        return response["accessToken"]

    def create_order(self, customer_token: str, body: bytes, key: str, check_replay: bool):
        headers = {"Idempotency-Key": key}
        _, order = self.request("order.create", "POST", "/api/orders", customer_token, body, headers)
        if check_replay:
            _, replay = self.request("order.create.replay", "POST", "/api/orders", customer_token, body, headers)
            if any(replay.get(field) != order.get(field) for field in ("id", "status", "total")):
                raise RuntimeError("order replay returned a different order")
        return order

    def one_order(self, n: int, customer_token: str, restaurant_token: str,
                  rider_tokens: list[str], rider_ids: list[str], offer_lookup=None,
                  check_duplicate: bool = True, check_order_replay: bool = False):
        rider_ix = n % len(rider_ids)
        rider_id, rider_token = rider_ids[rider_ix], rider_tokens[rider_ix]

        now = time.monotonic()
        with self.lock:
            ping_due = now - self.location_last.get(rider_id, 0) >= 2.05
            if ping_due:
                self.location_last[rider_id] = now
        if ping_due:
            ping = json.dumps({"lat": 37.0, "lng": -122.0, "heading": 90,
                               "speed": 3, "timestamp": dt.datetime.now(dt.timezone.utc).isoformat()},
                              separators=(",", ":")).encode()
            self.request("rider.location", "POST", f"/api/riders/{rider_id}/location",
                         rider_token, ping)

        key = f"load-{uuid.uuid4()}"
        create = json.dumps({"restaurantId": self.fixtures["restaurant_id"],
                             "items": [{"menuItemId": self.fixtures["menu_item_id"], "quantity": 1}],
                             **({"delivery": {"lat": 37.002, "lng": -122.002}} if offer_lookup else {})},
                            separators=(",", ":")).encode()
        order = self.create_order(customer_token, create, key, check_order_replay)
        oid = order["id"]
        self.request("order.get", "GET", f"/api/orders/{oid}", customer_token)
        self.request("order.list", "GET", "/api/orders", customer_token)

        event_id = f"load-{uuid.uuid4()}"
        payload = json.dumps({"id": event_id, "type": "payment.succeeded",
                              "data": {"order_id": oid, "amount": order["total"],
                                       "currency": "USD", "payment_id": f"gateway-{event_id}"}},
                             separators=(",", ":")).encode()
        ts = str(int(time.time()))
        signature = hmac.new(self.webhook_secret, ts.encode() + b"." + payload,
                             hashlib.sha256).hexdigest()
        self.request("payment.webhook", "POST", "/api/payments/webhook", body=payload,
                     headers={"X-Signature": f"t={ts},v1={signature}"})
        if check_duplicate:
            _, duplicate = self.request("payment.webhook", "POST", "/api/payments/webhook", body=payload,
                                        headers={"X-Signature": f"t={ts},v1={signature}"})
            if duplicate.get("status") != "DUPLICATE":
                raise RuntimeError("duplicate payment webhook was not reported DUPLICATE")

        status_body = json.dumps({"status": "ACCEPTED"}).encode()
        self.request("restaurant.accept", "POST", f"/api/orders/{oid}/status", restaurant_token, status_body)
        ready_body = json.dumps({"status": "READY"}).encode()
        ready_at = time.perf_counter()
        self.request("restaurant.ready", "POST", f"/api/orders/{oid}/status", restaurant_token, ready_body)

        offer = None
        assigned_rider_id = None
        assigned_rider_token = None
        deadline = time.perf_counter() + 15
        while time.perf_counter() < deadline:
            candidates = list(zip(rider_ids, rider_tokens))
            if offer_lookup:
                candidate_id = offer_lookup(oid)
                candidates = [(candidate_id, rider_tokens[rider_ids.index(candidate_id)])] if candidate_id in rider_ids else []
            for candidate_id, candidate_token in candidates:
                _, listing = self.request("rider.offers", "GET", f"/api/riders/{candidate_id}/offers", candidate_token)
                offer = next((item for item in listing.get("offers", []) if item.get("order_id") == oid), None)
                if offer:
                    assigned_rider_id, assigned_rider_token = candidate_id, candidate_token
                    break
            if offer:
                break
            time.sleep(0.2)
        if not offer:
            raise RuntimeError("dispatch offer was not visible within 15 seconds")
        with self.lock:
            self.dispatch_ms.append((time.perf_counter() - ready_at) * 1000)
        self.request("rider.accept", "POST",
                     f"/api/riders/{assigned_rider_id}/offers/{offer['offer_id']}/accept", assigned_rider_token,
                     b"{}")
        for status in ("PICKED_UP", "DELIVERED"):
            transition = json.dumps({"status": status}).encode()
            self.request("order." + status.lower(), "POST", f"/api/orders/{oid}/status",
                         assigned_rider_token, transition)

        self.request("order.final", "GET", f"/api/orders/{oid}", customer_token)
        # Read a real owner-authenticated snapshot and close immediately. This samples stream
        # establishment without retaining test connections between iterations.
        req = urllib.request.Request(self.base + f"/api/orders/{oid}/track",
                                     headers={"Authorization": f"Bearer {customer_token}",
                                              "Accept": "text/event-stream"})
        started = time.perf_counter()
        with urllib.request.urlopen(req, timeout=8) as response:
            if response.status != 200:
                raise RuntimeError(f"SSE: HTTP {response.status}")
            first = response.readline(2048)
            if not first:
                raise RuntimeError("SSE closed before any snapshot bytes")
        with self.lock:
            self.samples["sse.connect"].append((time.perf_counter() - started) * 1000)
            self.orders.append({"id": oid, "status": "DELIVERED", "idempotencyKey": key})
        return oid


def pct(values: list[float], p: float):
    if not values:
        return None
    ordered = sorted(values)
    return round(ordered[max(0, int((len(ordered) - 1) * p + 0.999999))], 2)


def docker_observations(names: list[str]):
    if not names:
        return {}
    try:
        out = subprocess.check_output(["docker", "stats", "--no-stream", "--format",
                                       "{{.Name}}|{{.CPUPerc}}|{{.MemUsage}}"],
                                      text=True, timeout=8, stderr=subprocess.DEVNULL)
        wanted = set(names)
        return {parts[0]: {"cpu": parts[1], "memory": parts[2]}
                for line in out.splitlines() if len(parts := line.split("|")) == 3
                and parts[0] in wanted}
    except Exception as exc:
        return {"unavailable": str(exc)}


def infrastructure_observations(redis_container: str | None, rabbit_container: str | None):
    result: dict[str, object] = {}
    if redis_container:
        try:
            started = time.perf_counter()
            info = subprocess.check_output(["docker", "exec", redis_container,
                                            "redis-cli", "INFO", "stats"],
                                           text=True, timeout=5, stderr=subprocess.DEVNULL)
            latency_ms = (time.perf_counter() - started) * 1000
            fields = {}
            for line in info.splitlines():
                if line.startswith(("total_commands_processed:", "instantaneous_ops_per_sec:")):
                    key, value = line.split(":", 1)
                    fields[key] = int(value)
            pong = subprocess.check_output(["docker", "exec", redis_container,
                                             "redis-cli", "PING"], text=True,
                                            timeout=5, stderr=subprocess.DEVNULL).strip()
            result["redis"] = {"stats": fields, "dockerExecPingLatencyMs": round(latency_ms, 2),
                               "ping": pong}
        except Exception as exc:
            result["redis"] = {"unavailable": str(exc)}
    if rabbit_container:
        try:
            output = subprocess.check_output(["docker", "exec", rabbit_container,
                                               "rabbitmqctl", "list_queues", "name",
                                               "messages_ready", "messages_unacknowledged",
                                               "consumers"], text=True, timeout=8,
                                          stderr=subprocess.DEVNULL)
            rows = []
            for line in output.splitlines()[1:]:
                parts = line.split("\t")
                if len(parts) == 4:
                    try:
                        rows.append({"name": parts[0], "ready": int(parts[1]),
                                     "unacknowledged": int(parts[2]), "consumers": int(parts[3])})
                    except ValueError:
                        continue
            result["rabbitmqQueues"] = rows
        except Exception as exc:
            result["rabbitmqQueues"] = {"unavailable": str(exc)}
    return result


def concurrent_sse(run: LoadRun, orders: list[dict], customer_token: str):
    if not orders:
        return {"connections": 0, "openSucceeded": 0, "holdSeconds": 0}
    barrier = threading.Barrier(len(orders))

    def hold(order: dict):
        req = urllib.request.Request(run.base + f"/api/orders/{order['id']}/track",
                                     headers={"Authorization": f"Bearer {customer_token}",
                                              "Accept": "text/event-stream"})
        with urllib.request.urlopen(req, timeout=8) as response:
            if response.status != 200:
                raise RuntimeError(f"SSE burst HTTP {response.status}")
            while True:
                line = response.readline(2048)
                if not line:
                    raise RuntimeError("SSE closed before snapshot")
                if line.startswith(b"data:"):
                    break
            barrier.wait(timeout=8)
            time.sleep(1.5)
            return response.status

    started = time.perf_counter()
    with concurrent.futures.ThreadPoolExecutor(max_workers=len(orders)) as pool:
        futures = [pool.submit(hold, order) for order in orders]
        succeeded = sum(f.result(timeout=12) == 200 for f in futures)
    return {"connections": len(orders), "openSucceeded": succeeded,
            "holdSeconds": round(time.perf_counter() - started, 2)}


class DockerMonitor:
    def __init__(self, names: list[str]):
        self.names = names
        self.stop_event = threading.Event()
        self.count = 0
        self.max_cpu: dict[str, float] = defaultdict(float)
        self.max_memory: dict[str, str] = {}
        self.thread = threading.Thread(target=self._run, daemon=True)

    def start(self):
        self.thread.start()

    def close(self):
        self.stop_event.set()
        self.thread.join(timeout=4)

    def _run(self):
        wanted = set(self.names)
        while not self.stop_event.wait(1):
            try:
                output = subprocess.check_output(["docker", "stats", "--no-stream", "--format",
                                                  "{{.Name}}|{{.CPUPerc}}|{{.MemUsage}}"],
                                                 text=True, timeout=8, stderr=subprocess.DEVNULL)
                self.count += 1
                for line in output.splitlines():
                    parts = line.split("|")
                    if len(parts) != 3 or parts[0] not in wanted:
                        continue
                    try:
                        self.max_cpu[parts[0]] = max(self.max_cpu[parts[0]], float(parts[1].strip().rstrip("%")))
                    except ValueError:
                        pass
                    self.max_memory[parts[0]] = parts[2].split("/", 1)[0].strip()
            except Exception:
                return

    def result(self):
        return {"sampleCount": self.count,
                "peakCpuPercent": dict(self.max_cpu),
                "lastObservedMemoryUsage": self.max_memory}


def metric(base: str, token: str, name: str):
    req = urllib.request.Request(base.rstrip("/") + "/actuator/metrics/" + name,
                                 headers={"Authorization": f"Bearer {token}"})
    try:
        with urllib.request.urlopen(req, timeout=3) as response:
            data = json.load(response)
        return {item["statistic"].lower(): item["value"] for item in data.get("measurements", [])}
    except Exception:
        return None


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-url", default=os.getenv("TOMATO_LOAD_BASE_URL", "http://localhost:8081"))
    parser.add_argument("--fixtures", default=os.getenv("TOMATO_LOAD_FIXTURES", "target/load-fixtures.json"))
    parser.add_argument("--workers", type=int, default=2)
    parser.add_argument("--iterations", type=int, default=10)
    parser.add_argument("--workflow-interval-seconds", type=float, default=0.0,
                        help="minimum spacing between workflow starts for controlled sustained traffic")
    parser.add_argument("--report", default="target/load-report.json")
    args = parser.parse_args()
    if not 0 <= args.workflow_interval_seconds <= 3600:
        parser.error("workflow interval must be 0..3600 seconds")
    if not (1 <= args.workers <= 100 and 1 <= args.iterations <= 10000):
        parser.error("workers must be 1..100 and iterations 1..10000")
    fixtures = json.loads(Path(args.fixtures).read_text(encoding="utf-8"))
    customer_password = os.environ["TOMATO_LOAD_CUSTOMER_PASSWORD"]
    restaurant_password = os.environ["TOMATO_LOAD_RESTAURANT_PASSWORD"]
    admin_password = os.environ["TOMATO_LOAD_ADMIN_PASSWORD"]
    rider_password = os.environ["TOMATO_LOAD_RIDER_PASSWORD"]
    webhook_secret = os.environ["TOMATO_LOAD_WEBHOOK_SECRET"]
    if len(fixtures["rider_ids"]) < args.workers:
        parser.error("fixture rider count must be at least --workers")

    run = LoadRun(args.base_url, fixtures, webhook_secret)
    run.request("health", "GET", "/actuator/health")
    restaurant_token = run.login(fixtures["restaurant_email"], restaurant_password, "setup.restaurant.login")
    rider_tokens = [run.login(email, rider_password, "setup.rider.login") for email in fixtures["rider_emails"]]
    admin_token = run.login(fixtures["admin_email"], admin_password, "setup.admin.login")
    customer_token = run.login(fixtures["customer_email"], customer_password, "setup.customer.login")
    containers = [os.getenv(key) for key in ("TOMATO_LOAD_APP_CONTAINER", "TOMATO_LOAD_DB_CONTAINER",
                                             "TOMATO_LOAD_REDIS_CONTAINER", "TOMATO_LOAD_RABBIT_CONTAINER")
                  if os.getenv(key)]
    redis_container = os.getenv("TOMATO_LOAD_REDIS_CONTAINER")
    rabbit_container = os.getenv("TOMATO_LOAD_RABBIT_CONTAINER")
    infra_before = infrastructure_observations(redis_container, rabbit_container)
    docker_monitor = DockerMonitor(containers)
    docker_monitor.start()
    started = time.perf_counter()
    failures = 0
    start_lock = threading.Lock()
    next_start = [started]

    def scheduled_order(index: int):
        with start_lock:
            now = time.perf_counter()
            scheduled = max(now, next_start[0])
            next_start[0] = scheduled + args.workflow_interval_seconds
        delay = scheduled - time.perf_counter()
        if delay > 0:
            time.sleep(delay)
        return run.one_order(index, customer_token, restaurant_token, rider_tokens, fixtures["rider_ids"])

    with concurrent.futures.ThreadPoolExecutor(max_workers=args.workers) as pool:
        futures = [pool.submit(scheduled_order, i) for i in range(args.iterations)]
        for future in concurrent.futures.as_completed(futures):
            try:
                future.result()
            except Exception:
                failures += 1
                exc = future.exception()
                with run.lock:
                    run.workflow_errors.append({"message": str(exc)[:250] if exc else "unknown workflow failure"})
    duration = time.perf_counter() - started
    docker_monitor.close()
    sse_burst = concurrent_sse(run, run.orders[:min(8, len(run.orders))], customer_token)
    if sse_burst["connections"]:
        # The controller detects some disconnected clients on its next periodic write.
        time.sleep(12)
    h_active = metric(args.base_url, admin_token, "hikaricp.connections.active")
    h_idle = metric(args.base_url, admin_token, "hikaricp.connections.idle")
    h_pending = metric(args.base_url, admin_token, "hikaricp.connections.pending")
    sse_active_after = metric(args.base_url, admin_token, "tomato.sse.active")
    infra_after = infrastructure_observations(redis_container, rabbit_container)
    report = {
        "environment": "isolated test infrastructure; not a production capacity claim",
        "startedAtUtc": dt.datetime.now(dt.timezone.utc).isoformat(),
        "workers": args.workers,
        "iterations": args.iterations,
        "workflowIntervalSeconds": args.workflow_interval_seconds,
        "successfulOrders": len(run.orders),
        "failedWorkflows": failures,
        "requestCount": sum(len(values) for values in run.samples.values()),
        "durationSeconds": round(duration, 3),
        "throughputRequestsPerSecond": round(sum(len(v) for v in run.samples.values()) / duration, 2) if duration else 0,
        "ordersPerSecond": round(len(run.orders) / duration, 2) if duration else 0,
        "errors": len(run.errors),
        "errorPercent": round(len(run.errors) * 100 / max(1, sum(len(v) for v in run.samples.values()) + len(run.errors)), 3),
        "workflowFailurePercent": round(failures * 100 / args.iterations, 3),
        "latencyMsByEndpoint": {name: {"count": len(values), "mean": round(statistics.fmean(values), 2),
                                        "p50": pct(values, .50), "p95": pct(values, .95), "p99": pct(values, .99)}
                                for name, values in sorted(run.samples.items())},
        "dispatchReadyToOfferMs": {"count": len(run.dispatch_ms), "p50": pct(run.dispatch_ms, .50),
                                   "p95": pct(run.dispatch_ms, .95), "p99": pct(run.dispatch_ms, .99)},
        "hikari": {"active": h_active, "idle": h_idle, "pending": h_pending},
        "sseBurst": sse_burst,
        "sseActiveGaugeAfterDisconnect": sse_active_after,
        "redisRabbitBefore": infra_before,
        "redisRabbitAfter": infra_after,
        "dockerStatsAfterRun": docker_observations(containers),
        "dockerStatsDuringRun": docker_monitor.result(),
        "orders": run.orders,
        "errorsDetail": run.errors,
        "workflowErrors": run.workflow_errors,
    }
    destination = Path(args.report)
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_text(json.dumps(report, indent=2), encoding="utf-8")
    print(json.dumps({k: v for k, v in report.items() if k not in ("orders", "errorsDetail")}, indent=2))
    print(f"report={destination}")
    raise SystemExit(1 if failures else 0)


if __name__ == "__main__":
    main()
