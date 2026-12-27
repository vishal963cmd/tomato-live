# Release acceptance

Release decision **HOLD**.

## Current original-assignment scope cleanup — 2026-12-24

The active application no longer includes refund APIs/workers, manual admin outbox retry, destination-verification adapter code, menu delete/availability routes, or the scheduled backup service in Compose. Historical V7–V10 refund schema migrations and V1 support/audit tables remain unchanged to avoid breaking Flyway history or deleting stored data. V12 adds optional paired/range-checked order delivery coordinates; ETA now uses order input and labels its basis. Docker access was denied during this pass, so no live API, PostgreSQL, Redis, RabbitMQ, or startup verification was run. The full Maven test and clean-package command results are recorded in `DEVELOPMENT_LOG.md` and the scope cleanup report.

## Dispatch shutdown recovery

`& .\scripts\test-isolated-database.ps1 -DispatchShutdownOnly` passed twice. The runner held an order row lock in disposable PostgreSQL, observed the dispatch consumer waiting, sent SIGTERM to the disposable application, and restarted it. Exactly one offer existed after recovery and the additional observation period. This covers offer creation, not rider acceptance or payment processing during shutdown.

## Resource sampling

The isolated `-ObserveOnly` run recorded three idle samples. PostgreSQL showed 11 connections and zero waiting locks in each sample. The JVM had 60 threads and cumulative GC time of 0.41 seconds. Container, Redis and RabbitMQ observations were captured. Actuator JVM metrics were unavailable. No end-to-end load was run, so the 50,000-orders/day target remains unverified.

The expanded database history sample measured 218.27 reads/second, p95 50.38 ms and p99 59.13 ms. Across 23 PostgreSQL samples, peak connections were 7 and waiting locks 0. One test passed. End-to-end throughput, JVM, Redis and RabbitMQ load metrics remain unverified.

## Database capacity sample

The isolated history benchmark passed with 50,000 synthetic orders and 1,000 reads across eight workers. It measured 231.05 reads/second, p50 31.59 ms, p95 52.79 ms and p99 71.34 ms, with zero errors. This is a database-only sample. End-to-end capacity and resource utilization remain unverified.

The refund PostgreSQL test passed an overlapping lease scenario. A replacement worker submitted the same key after lease expiry, the mock provider deduplicated it, and the stale worker did not add a second settlement event. Real provider deduplication remains unverified.

## In-flight outbox shutdown

`& .\scripts\test-isolated-database.ps1 -InFlightOnly` passed. The runner paused only its disposable broker, inserted a synthetic outbox event, observed the row locked, stopped the application, resumed the broker and restarted the application. The event reached PUBLISHED. The final shutdown logged graceful completion and exited 143.

This covers one in-flight outbox scenario. Concurrent order creation, payment webhooks, dispatch offers and refund leases during SIGTERM remain unverified. The 50,000-orders/day target has no representative load-test evidence.

## Graceful shutdown

`& .\scripts\test-isolated-database.ps1 -ShutdownOnly` started a disposable application container with isolated PostgreSQL, Redis and RabbitMQ. After health reached UP, Docker sent SIGTERM. The container exited with code 143 and logged graceful shutdown completion. This verifies idle shutdown, not in-flight requests or outbox drain under load.

Capacity for 50,000 orders per day remains unverified. No representative load test was run in this pass.

The isolated refund integration test also passed a two-worker lease check using a mock gateway. The second worker did not submit while the first held the lease. This does not establish provider-side deduplication.

The expanded `RefundSettlementPostgresIntegrationTest` passed with a mock provider. It covers timeout retry with the same idempotency key, unavailable status, terminal failure, lease recovery and dead-job requeue. One test passed with zero failures, errors or skips.

External dependencies are listed in [external integration requirements](external-integration-requirements.md). The current method matrix is an inventory with class-level test references, and individual review remains incomplete. Authenticated workflows, security-focused verification and a full Maven regression remain outstanding.

## Evidence summary

| Criterion | Evidence | Status |
| --- | --- | --- |
| PostgreSQL migrations and business concurrency | `test-isolated-database.ps1` passed 5 tests with V11, including migration, order idempotency, dispatch and outbox | TESTED |
| RabbitMQ delivery | `-BrokerOnly` passed 1 test in an earlier disposable broker run | TESTED |
| Delivery ingestion and ETA | 10 unit tests, 1 PostgreSQL integration test | TESTED |
| Refund job recovery | 1 PostgreSQL mock-provider integration test, including interrupted leases and requeue | TESTED |
| Application startup | `-StartupOnly` returned HTTP 200 and UP on actuator health | RUNTIME VERIFIED |
| Redis and authenticated API workflows | Redis participated in startup health. Dedicated current integration and authenticated workflow results are unavailable | UNVERIFIED |
| Full regression | Selected clean package passed 37 tests. Full suite was not run | UNVERIFIED |
| Security review | Independent review and security-focused testing are outstanding | BLOCKED |
| Real provider integration | Destination verifier, payment callback protocol and refund sandbox are unavailable | BLOCKED |

## Isolated startup check

`& .\scripts\test-isolated-database.ps1 -StartupOnly` started the packaged application with disposable PostgreSQL/PostGIS, Redis and RabbitMQ. The actuator health endpoint returned HTTP 200 with status UP on port 37943. The script stopped only its own process and containers. This check does not establish authenticated API behavior or graceful shutdown.

The destination adapter fixture passed PostgreSQL tests for verified, rejected, unavailable, expired and repeated results. The selected business clean package passed 37 tests. Real provider verification and full regression remain outstanding.

| Requirement | Status | Evidence or remaining dependency |
| --- | --- | --- |
| Refund result persistence | VERIFIED | Isolated PostgreSQL integration test passed for duplicate results, terminal transitions and reference matching. |
| Refund job processing | TESTED | Mock provider with PostgreSQL exercised retry, polling, expired lease recovery, exhaustion and explicit requeue. Real provider behavior remains unverified. |
| Refund worker | IMPLEMENTED | Disabled by default. A provider bean and explicit configuration are required. |
| Provider callbacks | BLOCKED | Provider protocol, signing keys, event identifiers and sandbox are unavailable. No callback endpoint is enabled. |
| Delivery ETA | TESTED | V11 stores coordinates, verification source and time per order. The ETA uses them after pickup with a fresh rider location. An isolated test passed. Internal ingestion is tested. A real verification adapter remains BLOCKED. |
| Security review | BLOCKED | No new security-focused review or tests were performed in this pass. |
| Full regression | BLOCKED | Only the affected refund integration test was run in this pass. |

## Delivery data

The trusted integration must supply `order_id`, latitude, longitude, verification source and verification time in `verified_delivery_destinations`. No existing API verifies or writes these records. Future verification times and stale rider positions do not produce delivery estimates. Estimates use straight-line distance, configured speed and a buffer. They do not account for traffic or road routes.

## Refund recovery

The worker preserves the lease when interrupted. The extended PostgreSQL test verified interruption, lease expiry and subsequent recovery with a mock gateway. The interrupted invocation retained its original idempotency key.

`RefundJobWorker.requeueDead` returns a dead job to the pending queue only while the refund is still requested. It preserves the original idempotency key. Operators must reconcile uncertain provider outcomes before requeueing. Expired leases can be claimed by another worker. A provider must deduplicate repeated submissions.

## Verification limits

The [method matrix](engineering-method-matrix.md) inventories compiled signatures. It does not establish individual method coverage or complete source review.
