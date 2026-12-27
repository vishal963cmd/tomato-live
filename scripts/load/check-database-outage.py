#!/usr/bin/env python3
"""Exercise order/payment/outbox/dispatch behavior around a disposable PostgreSQL outage."""

from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import hmac
import json
import os
import subprocess
import time
import urllib.error
import urllib.request
import uuid
from pathlib import Path


def request(base: str, method: str, path: str, token: str | None = None,
            payload: dict | bytes | None = None, headers: dict | None = None,
            timeout: float = 45) -> tuple[int, object]:
    data = payload if isinstance(payload, bytes) else (
        json.dumps(payload, separators=(",", ":")).encode() if payload is not None else None)
    request_headers = {"Accept": "application/json"}
    if data is not None:
        request_headers["Content-Type"] = "application/json"
    if token:
        request_headers["Authorization"] = f"Bearer {token}"
    if headers:
        request_headers.update(headers)
    req = urllib.request.Request(base.rstrip("/") + path, data=data,
                                 headers=request_headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as response:
            body = response.read()
            return response.status, json.loads(body) if body else None
    except urllib.error.HTTPError as error:
        body = error.read()
        try:
            decoded = json.loads(body) if body else None
        except json.JSONDecodeError:
            decoded = None
        return error.code, decoded


def docker(*args: str, timeout: int = 30) -> str:
    return subprocess.check_output(["docker", *args], text=True, timeout=timeout,
                                   stderr=subprocess.DEVNULL).strip()


def sql(container: str, statement: str) -> str:
    return docker("exec", container, "psql", "-U", "tomato", "-d", "tomato",
                  "-At", "-v", "ON_ERROR_STOP=1", "-c", statement)


def wait_database(container: str) -> None:
    for _ in range(60):
        try:
            docker("exec", container, "pg_isready", "-U", "tomato", "-d", "tomato", timeout=5)
            return
        except subprocess.CalledProcessError:
            time.sleep(1)
    raise RuntimeError("disposable PostgreSQL did not recover within 60 seconds")


def outage_request(container: str, label: str, action) -> dict:
    docker("stop", "--time", "1", container)
    started = time.perf_counter()
    try:
        status, body = action()
    finally:
        docker("start", container)
        wait_database(container)
    elapsed = round((time.perf_counter() - started) * 1000, 2)
    if status != 503:
        safe_detail = (json.dumps({key: body.get(key) for key in ("errorCode", "message") if key in body})
                       if isinstance(body, dict) else "no JSON error detail")
        raise RuntimeError(f"{label} returned HTTP {status}, expected 503 during database outage: {safe_detail}")
    return {"scenario": label, "httpStatus": status, "recoveryMs": elapsed}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-url", required=True)
    parser.add_argument("--fixtures", default="target/load-outage-fixtures.json")
    parser.add_argument("--database-container", required=True)
    parser.add_argument("--report", default="target/db-outage-report.json")
    args = parser.parse_args()

    fixtures = json.loads(Path(args.fixtures).read_text(encoding="utf-8"))
    customer_password = os.environ["TOMATO_LOAD_CUSTOMER_PASSWORD"]
    restaurant_password = os.environ["TOMATO_LOAD_RESTAURANT_PASSWORD"]
    rider_password = os.environ["TOMATO_LOAD_RIDER_PASSWORD"]
    webhook_secret = os.environ["TOMATO_LOAD_WEBHOOK_SECRET"].encode()

    status, customer = request(args.base_url, "POST", "/api/auth/login",
                               payload={"email": fixtures["customer_email"], "password": customer_password})
    if status != 200:
        raise RuntimeError(f"customer login failed with HTTP {status}")
    status, restaurant = request(args.base_url, "POST", "/api/auth/login",
                                 payload={"email": fixtures["restaurant_email"],
                                          "password": restaurant_password})
    if status != 200:
        raise RuntimeError(f"restaurant login failed with HTTP {status}")
    rider_tokens = []
    for email in fixtures["rider_emails"]:
        status, result = request(args.base_url, "POST", "/api/auth/login",
                                 payload={"email": email, "password": rider_password})
        if status != 200:
            raise RuntimeError(f"rider login failed with HTTP {status}")
        rider_tokens.append(result["accessToken"])
    customer_token = customer["accessToken"]
    restaurant_token = restaurant["accessToken"]

    item_id = fixtures["menu_item_id"]
    restaurant_id = fixtures["restaurant_id"]

    def create_order(key: str):
        return request(args.base_url, "POST", "/api/orders", customer_token,
                       {"restaurantId": restaurant_id,
                        "items": [{"menuItemId": item_id, "quantity": 1}]},
                       {"Idempotency-Key": key})

    report: dict[str, object] = {"startedAtUtc": dt.datetime.now(dt.timezone.utc).isoformat(),
                                "isolatedDisposableDatabase": True, "scenarios": []}
    create_key = f"db-outage-create-{uuid.uuid4()}"
    report["scenarios"].append(outage_request(args.database_container, "order_create", lambda: create_order(create_key)))
    row = sql(args.database_container,
              f"select count(*) || '|' || coalesce(min(order_id::text),'') from idempotency_records where idem_key='{create_key}'")
    count_text, order_id = row.split("|", 1)
    if int(count_text) == 0:
        status, created = create_order(create_key)
        if status not in (200, 201):
            raise RuntimeError(f"idempotent order recovery returned HTTP {status}")
        order_id = created["id"]
    if int(sql(args.database_container,
               f"select count(*) from idempotency_records where idem_key='{create_key}'")) != 1:
        raise RuntimeError("order idempotency record count was not one after recovery")
    report["orderCreateIdempotency"] = "one order record after retry/replay"

    status, order = create_order(f"db-outage-payment-{uuid.uuid4()}")
    if status not in (200, 201):
        raise RuntimeError(f"payment scenario order create failed with HTTP {status}")
    payment_order_id = order["id"]
    event_id = f"db-outage-payment-{uuid.uuid4()}"
    event = {"id": event_id, "type": "payment.succeeded",
             "data": {"order_id": payment_order_id, "amount": order["total"],
                      "currency": "USD", "payment_id": f"gateway-{event_id}"}}
    raw = json.dumps(event, separators=(",", ":")).encode()
    timestamp = str(int(time.time()))
    signature = hmac.new(webhook_secret, timestamp.encode() + b"." + raw, hashlib.sha256).hexdigest()
    signed_headers = {"X-Signature": f"t={timestamp},v1={signature}"}
    webhook = lambda: request(args.base_url, "POST", "/api/payments/webhook", payload=raw,
                              headers=signed_headers)
    report["scenarios"].append(outage_request(args.database_container, "payment_webhook", webhook))
    status, result = webhook()
    if status != 200 or result.get("status") not in ("PROCESSED", "DUPLICATE"):
        raise RuntimeError(f"payment retry returned HTTP {status}")
    status, duplicate = webhook()
    if status != 200 or duplicate.get("status") != "DUPLICATE":
        raise RuntimeError(f"payment replay was not idempotent (HTTP {status})")
    financial = sql(args.database_container, f"""
        select (select status from orders where id='{payment_order_id}') || '|' ||
               (select count(*) from payments where order_id='{payment_order_id}') || '|' ||
               (select count(*) from payment_events e join payments p on p.id=e.payment_id where p.order_id='{payment_order_id}') || '|' ||
               (select count(*) from webhook_events where event_id='{event_id}')
        """)
    if financial != "PLACED|1|1|1":
        raise RuntimeError(f"payment state not atomic/idempotent after recovery: {financial}")
    report["paymentIntegrity"] = financial

    order_id = payment_order_id
    restaurant_path = f"/api/orders/{order_id}/status"
    accept = lambda: request(args.base_url, "POST", restaurant_path, restaurant_token,
                             {"status": "ACCEPTED"})
    report["scenarios"].append(outage_request(args.database_container, "state_transition", accept))
    current = sql(args.database_container, f"select status from orders where id='{order_id}'")
    if current == "PLACED":
        status, _ = accept()
        if status not in (200, 204):
            raise RuntimeError(f"state transition retry returned HTTP {status}")
    current = sql(args.database_container, f"select status from orders where id='{order_id}'")
    if current != "ACCEPTED":
        raise RuntimeError(f"state did not recover to ACCEPTED: {current}")

    ready = lambda: request(args.base_url, "POST", restaurant_path, restaurant_token,
                            {"status": "READY"})
    report["scenarios"].append(outage_request(args.database_container, "outbox_insert", ready))
    state_outbox = sql(args.database_container, f"""
        select (select status from orders where id='{order_id}') || '|' ||
               (select count(*) from outbox_events where aggregate_id='{order_id}')
        """)
    if state_outbox != "ACCEPTED|0":
        raise RuntimeError(f"outage left partial READY/outbox state: {state_outbox}")
    status, _ = ready()
    if status not in (200, 204):
        raise RuntimeError(f"READY/outbox retry returned HTTP {status}")
    report["outboxAfterRetry"] = sql(args.database_container,
                                     f"select (select status from orders where id='{order_id}') || '|' || (select count(*) from outbox_events where aggregate_id='{order_id}')")
    if report["outboxAfterRetry"] != "READY|1":
        raise RuntimeError(f"READY transition did not create exactly one outbox event: {report['outboxAfterRetry']}")

    offer = None
    rider_id = None
    rider_token = None
    deadline = time.monotonic() + 20
    while time.monotonic() < deadline and not offer:
        for candidate_id, token in zip(fixtures["rider_ids"], rider_tokens):
            status, listing = request(args.base_url, "GET", f"/api/riders/{candidate_id}/offers", token)
            if status == 200:
                offer = next((item for item in listing.get("offers", [])
                              if item.get("order_id") == order_id), None)
                if offer:
                    rider_id, rider_token = candidate_id, token
                    break
        if not offer:
            time.sleep(0.2)
    if not offer:
        raise RuntimeError("dispatch offer did not arrive after outbox recovery")
    accept_offer = lambda: request(args.base_url, "POST",
                                   f"/api/riders/{rider_id}/offers/{offer['offer_id']}/accept",
                                   rider_token, {})
    report["scenarios"].append(outage_request(args.database_container, "dispatch_assignment", accept_offer))
    assignments = int(sql(args.database_container,
                          f"select count(*) from rider_assignments where order_id='{order_id}'"))
    if assignments == 0:
        status, _ = accept_offer()
        if status not in (200, 204):
            raise RuntimeError(f"dispatch acceptance retry returned HTTP {status}")
    assignments = int(sql(args.database_container,
                          f"select count(*) from rider_assignments where order_id='{order_id}'"))
    if assignments != 1:
        raise RuntimeError(f"expected one assignment after recovery, found {assignments}")
    report["finalIntegrity"] = {"orderStatus": sql(args.database_container,
                            f"select status from orders where id='{order_id}'"), "assignments": assignments,
                            "outboxEvents": report["outboxAfterRetry"]}

    destination = Path(args.report)
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_text(json.dumps(report, indent=2), encoding="utf-8")
    print(json.dumps(report, indent=2))
    print(f"report={destination}")


if __name__ == "__main__":
    main()
