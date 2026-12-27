# Controlled performance test

## Resource sampler

Run `& .\scripts\test-isolated-database.ps1 -ObserveOnly` to verify the sampler on a disposable idle stack. The runner writes `target/resource-sample.json`. The standalone `scripts/load/sample-resources.py` accepts the exact disposable container names and application URL.

Three idle samples succeeded for container stats, PostgreSQL activity and locks, Redis INFO, RabbitMQ queue depth and JVM process statistics. The actuator JVM metric group was unavailable in this run. JVM process sampling used `jstat -gc` and process thread count. The sample does not measure GC pause percentiles, query latency, redelivery rate or performance under load.

## PostgreSQL connection and lock sample

The expanded `-CapacityDbOnly` benchmark sampled PostgreSQL activity every 200 ms. With 50,000 synthetic orders, 1,000 reads and eight workers, it measured 218.27 reads/second, p50 35.36 ms, p95 50.38 ms and p99 59.13 ms. There were zero errors. Across 23 samples, peak connections were 7 and peak waiting locks were 0. Connection setup and sampling overhead are included. This is not an order-completion benchmark.

## Isolated database history benchmark

`& .\scripts\test-isolated-database.ps1 -CapacityDbOnly` creates a disposable PostgreSQL dataset with 50,000 orders and 1,000 customers. It measures 1,000 concurrent history reads with eight workers. The report is written to `target/capacity-db-report.json`. The test is opt-in and skips without the disposable runner's flag.

The 2026-12-24 run completed in 4.328 seconds at 231.05 reads/second. p50 was 31.59 ms, p95 52.79 ms and p99 71.34 ms, with zero errors. These timings include a new JDBC connection per read. The workload does not measure order creation, dispatch, payment, SSE, CPU or broker utilization and does not establish 50,000 orders/day capacity.

## Scope and safety

Use `scripts/simulate-load.py` only against a disposable application and dedicated PostgreSQL, Redis, and RabbitMQ containers. The current verified profile used a no-volume isolated stack on the project's Docker network; it did not use the host application's database or broker. Keep one-run credentials in process-scoped environment variables. Do not run the fixture script against the normal application or a production-like database.

Each workflow logs in a synthetic customer, creates and reads an order, lists orders, sends a valid signed payment webhook and its duplicate, advances restaurant state, updates a rider location, polls and accepts a dispatch offer, completes pickup and delivery, checks final state, and opens an authenticated SSE connection. Workers run workflows concurrently. The script records HTTP counts and route latency percentiles, workflow failures, dispatch READY-to-offer delay, Hikari gauges, and a short SSE burst. It also samples Docker CPU/memory and Redis/RabbitMQ state. Reports contain synthetic identifiers but no passwords, bearer tokens, or signing secrets.

## Reproducing the isolated profile

Create disposable containers with unique names and no named volumes. Use the exact same PostgreSQL credentials for the DB container and the app, but supply credentials through the current shell environment; never commit them or save them in fixture/report files. Start separate Redis and RabbitMQ containers, then start the application image on a free host port, attached to the isolated containers' network, with `SPRING_PROFILES_ACTIVE=prod` and connection properties targeting those containers. Wait for health and Flyway completion before fixtures. `scripts/load/setup-fixtures.ps1` accepts `-DatabaseContainer` so it promotes only synthetic registered users in that disposable database and creates menu fixtures through the API.

Example fixture/profile commands after the disposable stack is healthy:

```powershell
$env:TOMATO_LOAD_WEBHOOK_SECRET = $env:PAYMENT_WEBHOOK_SECRET
```

For the JSON report's infrastructure sampling, also set these to the exact disposable names used in that run:

```powershell
$env:TOMATO_LOAD_APP_CONTAINER = '<disposable app container>'
$env:TOMATO_LOAD_DB_CONTAINER = '<disposable database container>'
$env:TOMATO_LOAD_REDIS_CONTAINER = '<disposable Redis container>'
$env:TOMATO_LOAD_RABBIT_CONTAINER = '<disposable RabbitMQ container>'
```

Then prepare fixtures and run a profile:

```powershell
.\scripts\load\setup-fixtures.ps1 -BaseUrl http://localhost:8086 -DatabaseContainer tomato-load-db-isolated -Riders 8
python scripts/simulate-load.py --base-url http://localhost:8086 --workers 2 --iterations 3 --report target/load-isolated.json
python scripts/simulate-load.py --base-url http://localhost:8086 --workers 4 --iterations 30 --workflow-interval-seconds 2 --report target/load-sustained-4x30-paced.json
python scripts/simulate-load.py --base-url http://localhost:8086 --workers 4 --iterations 150 --workflow-interval-seconds 2 --report target/load-long-4x150.json
python scripts/simulate-load.py --base-url http://localhost:8086 --workers 5 --iterations 50 --report target/load-burst-5x50.json
```

For Docker, Redis, and RabbitMQ observations, set `TOMATO_LOAD_APP_CONTAINER`, `TOMATO_LOAD_DB_CONTAINER`, `TOMATO_LOAD_REDIS_CONTAINER`, and `TOMATO_LOAD_RABBIT_CONTAINER` to the exact disposable container names in the same process environment. The interval paces workflow starts (it does not pace individual requests). Always verify the JSON report contains container/resource observations; empty objects mean the variables were omitted or Docker CLI access failed.

The test report remains under ignored `target/`. Use the teardown script or remove only the specifically named disposable containers after collecting it. Never use broad prune/down commands. Keep fixture passwords and signing secrets process-scoped.

## Recorded low-volume result

The isolated run recorded in `target/load-isolated.json` used 2 workers and 6 workflows. It completed 132 HTTP requests in 3.681 seconds: 35.86 requests/second, 1.63 completed orders/second, zero request errors, zero workflow failures, and 6 of 6 orders delivered with unique rider assignments. READY-to-offer delay was p50 664.38 ms and p95/p99 842.72 ms (six observations). Six simultaneous SSE connections opened successfully.

This was a short functional load sample, not a capacity benchmark. Docker CPU/memory collection had only one sample: app CPU 209.32% and memory 391.2 MiB; PostgreSQL 12.21% and 87.55 MiB; RabbitMQ 1.27% and 100.7 MiB; Redis 1.27% and 4.047 MiB. These are single-sample observations, not sustained resource measurements. Redis PING was observed; its measured latency includes Docker CLI overhead and is not a Redis server latency metric. RabbitMQ queues had zero ready and unacknowledged messages after the run, with one dispatch consumer. Hikari ended at active 0, idle 10, pending 0.

The prior burst profile completed 30 workflows in 6.206 seconds but sampled `tomato.sse.active=16` after client disconnect. This exposed that unchanged terminal orders sent keepalives without completing the stream. A controller fix now explicitly cleans and completes terminal streams, with a regression test. That burst's SSE cleanup figure is pre-fix and must not be treated as current behavior. Earlier runs against a shared RabbitMQ broker were discarded because other consumers attached to different databases could receive messages.

## Recorded paced sustained sample

On 2026-12-22, a fresh no-volume PostgreSQL/PostGIS, Redis, RabbitMQ, and Tomato image stack ran `python scripts/simulate-load.py --base-url http://localhost:8086 --fixtures target/load-sustained-fixtures.json --workers 4 --iterations 30 --workflow-interval-seconds 2 --report target/load-sustained-4x30-paced.json`. All exact test containers and the isolated network were removed after the run. The profile lasted 58.66 seconds and completed 30/30 delivered orders with 30 unique order IDs and idempotency keys: 608 requests, 10.36 requests/s, 0.51 orders/s, 0 request errors, and 0 workflow failures. These figures characterize this synthetic local Docker profile only.

Selected per-route latency (milliseconds; each endpoint's own sample population): order creation p95/p99 56.51/87.25 (n=30); payment webhook 34.59/36.42 (n=60, includes duplicate delivery); rider acceptance 38.56/45.40 (n=30); offer polling 33.69/49.55 (n=210); SSE connection 36.04/48.26 (n=30). Dispatch READY-to-offer p50/p95/p99 was 497.34/603.79/846.58 ms (n=30). Eight concurrent SSE connections opened; after the 12-second settle period the active gauge was zero. Hikari ended active 0, idle 10, pending 0; the script does not retain peak Hikari utilization.

Docker resource monitor collected 19 samples: peak CPU app 59.79%, PostgreSQL 2.83%, RabbitMQ 1.35%, Redis 0.80%; last observed memory app 416.2 MiB, PostgreSQL 91.16 MiB, RabbitMQ 101.9 MiB, Redis 4.281 MiB. Final queue observation had one dispatch consumer and 0 ready/0 unacknowledged messages across main, retry, and dead queues. Redis PING returned PONG and command counter increased from 18 to 143. The reported 631.03 ms before and 165.96 ms after PING duration includes Docker CLI/container-exec overhead, not Redis server latency. The generated raw JSON was written to ignored `target/load-sustained-4x30-paced.json`; a later Maven `clean` removed it, so retained measurements are summarized in [load evidence](evidence/load-sustained-2026-12-22.md).

## Limitations

The paced profile is about one minute at 4 workers and 0.51 completed orders/s, not a long-duration or high-concurrency capacity test. It does not establish production throughput, resource ceilings, resilience under saturation/overload, or database-outage correctness. No separate prolonged burst, overload-recovery, or multi-hour profile has been run. Increase profile duration and concurrency only on disposable infrastructure. The harness does not query persisted payment/assignment counts directly; it verifies completed workflow responses, unique generated order IDs/idempotency keys, and dispatch/accept success. Do not infer production capacity from these samples.

Further recorded profiles include a 298.685-second 4-worker run with 150 workflows and a 5-worker/50-workflow burst. Both completed without reported workflow errors; details, route latency percentiles, resource samples, queue counts, and the associated PostgreSQL outage exercise are in [the dated evidence record](evidence/load-sustained-2026-12-22.md). The burst's three Docker stats samples and the sustained profile's 93 samples are brief local observations, not a saturation curve. No overload-recovery test or multi-hour run has been executed.

The isolated PostgreSQL outage harness is also available: `python scripts/load/check-database-outage.py --base-url http://localhost:8086 --fixtures target/load-outage-fixtures.json --database-container <exact-disposable-db-container> --report target/db-outage-report.json`. It stops only the named disposable database. Never point it at the ordinary Compose database.

## 50,000 orders/day sustained-load test plan (unexecuted)

- **Target rates**: `50,000 orders/day` = `0.58 orders/s` daily average; meal-peak `3x-5x` bursts require `1.74-2.90 orders/s` sustained over 1-4 hours alongside `100+` riders pinging every `5s` (`20+ location writes/s`) and active SSE subscribers.
- **Reproducible command** (against a disposable `prod`-profile Compose stack with `EVAL_ENABLED=false` and `RETENTION_ENABLED=true`):
  ```powershell
  python scripts/simulate-load.py --base-url http://localhost:8086 --fixtures target/load-sustained-fixtures.json --workers 8 --iterations 7200 --workflow-interval-seconds 0.5 --report target/load-50k-peak-1h.json
  ```
- **Pass criteria**: `0%` 5xx errors, `0` workflow failures, `0` duplicate assignments or rider capacity violations, `tomato.dispatch.dead = 0`, bounded HikariCP pending connections (`0`), stable JVM heap/GC, and `outbox_events` / `rider_locations` retention keeping table growth flat. Do not claim 50,000 orders/day capacity until this sustained run completes.
