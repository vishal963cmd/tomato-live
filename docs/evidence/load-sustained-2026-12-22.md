# Load evidence — 2026-12-22

Source: simulator's emitted JSON summary from an isolated no-volume Docker stack (four temporary app/PostgreSQL/PostGIS/Redis/RabbitMQ containers). Synthetic account fixture only. Exact named test resources were removed after the run. This summary was retained after Maven `clean` removed ignored `target/` artifacts.

Command:

```powershell
python scripts/simulate-load.py --base-url http://localhost:8086 --fixtures target/load-sustained-fixtures.json --workers 4 --iterations 30 --workflow-interval-seconds 2 --report target/load-sustained-4x30-paced.json
```

The load profile ran 58.66 seconds: 30/30 workflows delivered, 30 unique order IDs and idempotency keys, 608 requests, 10.36 requests/s, 0.51 orders/s, zero request errors, and zero workflow failures. Per-route p95/p99 latency in milliseconds:

| Route | n | p95 | p99 |
|---|---:|---:|---:|
| Order create | 30 | 56.51 | 87.25 |
| Payment webhook (success plus duplicate) | 60 | 34.59 | 36.42 |
| Restaurant accept | 30 | 36.00 | 36.52 |
| Restaurant ready | 30 | 31.10 | 39.78 |
| Rider accept | 30 | 38.56 | 45.40 |
| Rider offers | 210 | 33.69 | 49.55 |
| SSE connect | 30 | 36.04 | 48.26 |

Dispatch READY-to-offer latency: n=30, p50 497.34 ms, p95 603.79 ms, p99 846.58 ms. Eight concurrent SSE connections opened; active SSE gauge was 0 after the 12-second settle period. Final Hikari gauges: active 0, idle 10, pending 0.

Docker stats sampled 19 times. Peak CPU: app 59.79%, PostgreSQL 2.83%, RabbitMQ 1.35%, Redis 0.80%. Last sample memory: app 416.2 MiB, PostgreSQL 91.16 MiB, RabbitMQ 101.9 MiB, Redis 4.281 MiB. Final RabbitMQ main/retry/dead queue depth and unacknowledged counts were all 0; main queue had one consumer. Redis PING returned PONG; command counter grew 18 to 143. Docker exec PING timing (631.03 ms before, 165.96 ms after) includes host CLI/container-exec overhead and is not server latency.

Limit: one-minute synthetic profile on the local Docker Desktop host; not a capacity or overload-recovery benchmark, and does not establish production performance.

## Five-minute sustained profile

The longer profile used 4 workers, 150 workflows, and 2-second workflow-start spacing, with 4 synthetic riders and the same isolated no-volume stack. The simulator reported 298.685 seconds, 3,039 requests, 10.17 requests/second, 0.50 orders/second, 150/150 delivered, zero errors, and zero workflow failures. A separate integrity check found 150 unique order IDs and 150 unique idempotency keys. Eight concurrent SSE connections opened and the active-stream gauge returned to 0 after the settle period.

Selected route latency (ms, n; p50 / p95 / p99): order create (150; 20.62 / 38.81 / 53.73); payment webhook including duplicate (300; 14.09 / 33.04 / 47.02); rider location (150; 25.10 / 48.15 / 83.34); rider accept (150; 18.62 / 39.98 / 48.61); SSE connect (150; 12.71 / 31.63 / 34.63). Dispatch READY-to-offer n=150: 327.93 / 595.82 / 757.09 ms. Hikari final active/idle/pending was 0/10/0; peak pool utilization is not captured by the current harness.

Docker monitor sampled 93 times. Peak CPU: app 50.28%, PostgreSQL 7.30%, RabbitMQ 2.42%, Redis 1.54%. Last sampled memory: app 418.4 MiB, PostgreSQL 94.62 MiB, RabbitMQ 102.8 MiB, Redis 6.41 MiB. RabbitMQ main/retry/dead queues ended at zero ready and unacknowledged messages; main consumer count was one. Redis command count grew 18 to 635 and PING returned PONG. Docker exec PING timing was 224.75 ms before and 230.33 ms after; this includes CLI overhead and is not a server latency measurement. Raw simulator output remains in `target/load-long-4x150.json`.

## Five-worker burst

A separate burst used 5 workers and 50 workflows without start spacing: 8.198 seconds, 1,107 requests, 135.04 requests/second, 6.10 delivered orders/second, 50/50 delivered, zero errors, 50 unique order IDs and idempotency keys. Dispatch READY-to-offer n=50 p50/p95/p99 was 392.81/798.24/802.94 ms. Eight concurrent SSE connections opened and the gauge returned to 0. Docker stats only sampled three times: peak CPU app 314.84%, PostgreSQL 27.84%, RabbitMQ 2.26%, Redis 1.07%; app memory last sample 410.2 MiB. All Rabbit queues ended empty. This short burst did not saturate the application or establish overload behavior. Raw output: `target/load-burst-5x50.json`.

## PostgreSQL outage verification

`scripts/load/check-database-outage.py` was run against a separate disposable app/PostgreSQL/PostGIS/Redis/RabbitMQ stack. For order creation, payment webhook, restaurant state transition, outbox insertion, and rider assignment, the relevant API request while PostgreSQL was stopped returned HTTP 503. The first order-create request waited 30.65 seconds for connection failure; the other scenarios returned after 0.62–0.77 seconds. On recovery the idempotent order key resolved to exactly one order; payment replay produced final integrity `PLACED|1 payment|1 payment event|1 webhook event`; failed state/outbox transition left `ACCEPTED|0 outbox events`, and retry produced `READY|1 outbox event`; rider retry produced exactly one assignment. Full machine-readable output: `target/db-outage-report.json`.

The outage run found a filter defect: `JwtAuthenticationFilter` caught database errors from its user lookup as invalid JWT and returned 401. It now returns generic 503 `DEPENDENCY_UNAVAILABLE` for `DataAccessException` and `CannotCreateTransactionException`, while invalid tokens remain 401. Focused filter tests passed 2/2. The outage harness passed after the fix. These tests use isolated resources and do not establish production capacity, long-term outage behavior, or failure of PostgreSQL during a transaction's exact commit boundary.

The final filter regression expanded to 3 tests (DataAccessException -> 503, CannotCreateTransactionException -> 503, invalid JWT -> 401); together with the 7 SSE controller tests the focused run passed 10/10. The subsequent full clean package in a temporary source copy passed 45 tests with one Testcontainers skip. Machine-readable outage summary is `target/db-outage-report.json`.
