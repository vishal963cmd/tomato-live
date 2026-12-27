#!/usr/bin/env python3
"""Hold authenticated synthetic SSE clients through SIGTERM of the disposable app."""

import concurrent.futures
import json
import os
import threading
import time
import urllib.request
from pathlib import Path

BASE = os.getenv("TOMATO_LOAD_BASE_URL", "http://localhost:8085").rstrip("/")
APP = os.getenv("TOMATO_LOAD_APP_CONTAINER", "tomato-load-app-fixed")
FIXTURES = json.loads(Path(os.getenv("TOMATO_LOAD_FIXTURES", "target/load-fixtures.json"))
                     .read_text(encoding="utf-8"))


def post(path, body, token=None, extra_headers=None):
    headers = {"Content-Type": "application/json", "Accept": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if extra_headers:
        headers.update(extra_headers)
    request = urllib.request.Request(BASE + path, data=json.dumps(body).encode(),
                                     headers=headers, method="POST")
    with urllib.request.urlopen(request, timeout=15) as response:
        return json.load(response)


def login(email, password):
    return post("/api/auth/login", {"email": email, "password": password})["accessToken"]


def read_stream(order_id, token, ready, connected):
    request = urllib.request.Request(BASE + f"/api/orders/{order_id}/track",
                                     headers={"Authorization": f"Bearer {token}",
                                              "Accept": "text/event-stream"})
    try:
        response = urllib.request.urlopen(request, timeout=15)
        while True:
            line = response.readline(2048)
            if not line:
                response.close()
                return "closed-before-signal"
            if line.startswith(b"data:"):
                ready.wait(timeout=10)
                connected.set()
                while response.readline(2048):
                    pass
                response.close()
                return "eof"
    except Exception as exc:
        return type(exc).__name__


def main():
    Path("target/graceful-sse-ready.signal").unlink(missing_ok=True)
    Path("target/graceful-sse-stop.signal").unlink(missing_ok=True)
    customer = login(FIXTURES["customer_email"], os.environ["TOMATO_LOAD_CUSTOMER_PASSWORD"])
    restaurant_id = FIXTURES["restaurant_id"]
    order = post("/api/orders", {"restaurantId": restaurant_id,
                                 "items": [{"menuItemId": FIXTURES["menu_item_id"], "quantity": 1}]},
                 customer, {"Idempotency-Key": f"shutdown-{time.time_ns()}"})
    barrier = threading.Barrier(2)
    connected = threading.Event()
    with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
        streams = [pool.submit(read_stream, order["id"], customer, barrier, connected)
                   for _ in range(2)]
        if not connected.wait(timeout=10):
            raise RuntimeError("Both authenticated SSE clients did not connect")
        ready_file = Path("target/graceful-sse-ready.signal")
        stop_file = Path("target/graceful-sse-stop.signal")
        ready_file.write_text("two streams are open", encoding="utf-8")
        print(f"readyFile={ready_file}", flush=True)
        deadline = time.monotonic() + 120
        while time.monotonic() < deadline and not stop_file.exists():
            time.sleep(0.1)
        if not stop_file.exists():
            barrier.abort()
            raise RuntimeError("External SIGTERM test did not create the stop signal")
        outcomes = [future.result(timeout=8) for future in streams]

    report = {"connections": 2, "closedAtSignal": outcomes.count("eof"),
              "streamOutcomes": outcomes, "sigtermIssuedExternally": True,
              "syntheticOrderId": order["id"]}
    destination = Path("target/graceful-sse-report.json")
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_text(json.dumps(report, indent=2), encoding="utf-8")
    print(json.dumps(report, indent=2))
    print(f"report={destination}")
    raise SystemExit(0 if outcomes.count("eof") == 2 else 1)


if __name__ == "__main__":
    main()
