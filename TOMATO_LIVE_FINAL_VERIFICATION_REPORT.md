# Tomato Live — final integration verification

## Business regression follow-up

**HOLD.** The isolated business suite now passed 10 tests with zero failures, errors or skips. The additional PostgreSQL test verifies restaurant profile updates with coordinates supplied and omitted. The current source packaged successfully in a fresh copy with tests run separately.

The existing checklist remains 7 PASS, 1 FAIL and 8 BLOCKED. No new login root cause or authenticated load result was established. Full regression and release acceptance remain outstanding.

## Current V13 verification

**HOLD.** The business fixes and current test evidence are listed in the [implementation audit](docs/TOMATO_LIVE_COMPLETE_IMPLEMENTATION_AUDIT.md). The checklist records 7/16 PASS, 1 FAIL and 8 BLOCKED. Login 503 remains unresolved and no authenticated load result is available.

The current isolated business suite passed 9 tests, selected business unit tests passed 42, and the dispatch plan test passed once. The fresh V13 package started for the dispatch restart test and recovered one offer. This package was built with tests run separately. Full regression and security verification remain outstanding.

## Load environment recovery

Docker Desktop reported Linux engine 29.6.2 with 12 CPUs and 8,162,914,304 bytes of memory. Existing service containers were healthy. `docker compose config --quiet` exited 1 because the process lacked `DATABASE_PASSWORD`. The process also lacked `RABBITMQ_PASSWORD`. The isolated runner supplies disposable service credentials independently of Compose.

The updated `-WorkflowOnly` runner checked PostgreSQL readiness, Redis PONG and RabbitMQ readiness. All passed. Application health, docs and OpenAPI returned 200. A resource preflight was saved before setup. The runner then recorded registration 201 and login 503 and exited 1. The failure occurred before actors and orders were created. Its underlying application cause remains unconfirmed.

The preflight is recorded in [load-recovery-evidence.json](docs/load-recovery-evidence.json). It includes one idle sample of container CPU and memory, database connections and locks, Redis memory, RabbitMQ queues, and JVM process statistics. The Actuator JVM metric request returned an HTTP error. These observations do not measure performance under load.

Run `& .\\scripts\\test-isolated-database.ps1 -WorkflowOnly -ApplicationJar 'target/tomato-live-dispatch-fix.jar'` to repeat the isolated attempt. The runner writes `target/load-preflight.json` and, on setup failure, `target/workflow-failure.json`. No existing data or volumes were changed.

Both requested load scenarios remain unstarted. Throughput, p50, p95, p99, loaded error rates and loaded resource utilization are unavailable. Release remains **HOLD**.

## Latest execution

**HOLD.** The isolated workflow runner again returned registration 201 and login 503 using the packaged dispatch fix. It exited 1 before starting either load scenario. The cause remains unconfirmed. Authentication debugging and security regression were not performed.

The current `-BusinessOnly` run passed 8 tests with zero failures, errors or skips. The current `-DispatchShutdownOnly` run exited 0, observed a blocked dispatch transaction and recovered exactly one offer after restart. Docs and OpenAPI returned 200.

No load throughput, latency percentiles, dispatch latency under load, database pool utilization, Redis memory, RabbitMQ depth or JVM resource measurements were collected for the requested scenarios. The existing runner stopped during setup. No production capacity claim is supported.

The next step is to resolve the login failure through an authorized application owner, then run the authenticated workflow and both load scenarios. Existing dispatch changes remain in place.

## Dispatch fixes and release decision

**HOLD.** Login last returned HTTP 503 after registration returned 201. Its root cause remains unconfirmed. No authentication or security changes were made in this pass. Authenticated HTTP workflows and both load scenarios remain unverified.

Two dispatch defects were reproduced in PostgreSQL and fixed.

1. Expiry set `accepted_at` on an unaccepted offer. Accepting its replacement then raised `DuplicateKeyException` on `one_active_assignment_per_order`. Expired offers now retain their expiry and remain unaccepted.
2. A READY order with no eligible rider on its first dispatch attempt had no offer for the expiry scheduler to revisit. The existing scheduler now revisits unassigned orders with expired offers or a published READY event at least 30 seconds old. Order locking and active-offer checks still apply.

The updated test covers replacement acceptance, rejection of the expired offer, and a rider returning after an initial no-rider attempt. Existing rows were left untouched. Rows incorrectly marked accepted by an older application version may require a separate, reviewed reconciliation before deployment.

### Files changed

| File | Reason |
|---|---|
| `src/main/java/com/tomato/live/dispatch/service/DispatchService.java` | Preserve expired offers and retry published orders that initially had no rider. |
| `src/test/java/com/tomato/live/integration/DispatchConcurrencyPostgresIntegrationTest.java` | Reproduce and verify both dispatch defects. |
| `TOMATO_LIVE_FINAL_VERIFICATION_REPORT.md`, `PROJECT_STATUS.md`, `DEVELOPMENT_LOG.md` | Record execution results and remaining limitations. |

### Current execution evidence

- `& .\\scripts\\test-isolated-database.ps1 -BusinessOnly` initially produced one error in eight tests from the duplicate assignment constraint. The next run exposed one failure in eight tests for the returning rider. After both fixes, the same command passed all 8 tests with zero failures, errors or skips.
- The selected business unit suite recorded 39 passed, zero failures, errors or skips. This was a selected suite.
- A fresh source copy packaged successfully with `mvn -o "-Dmaven.repo.local=<project>/.m2/repository" -DskipTests package`. Tests were run separately as described above.
- `& .\\scripts\\test-isolated-database.ps1 -DispatchShutdownOnly -ApplicationJar 'target/tomato-live-dispatch-fix.jar'` exited 0. Docs and OpenAPI returned 200. The test observed a blocked dispatch transaction, SIGTERM, restart and exactly one recovered offer. Graceful shutdown was logged.
- Login root cause and successful token issuance remain unverified. No new authenticated HTTP or load results are available. The earlier registration and health results below are historical.

### Capacity and scope

Neither 300 orders in 120 seconds nor 200 orders with 100 moving riders completed. Throughput, latency percentiles, error rates and resource utilization under that workload are unavailable. The 50,000 orders/day target remains unverified.

The eight scoped areas considered here are authentication, orders, riders, dispatch, payments, tracking, support and evaluation. Seven business areas have selected passing unit or integration evidence in this pass. This is **7/8 (87.5%) test evidence coverage by area**, not an implementation completion percentage. A defensible implementation completion percentage requires acceptance criteria and end-to-end evidence for each area.

The manual admin outbox retry and refund APIs were removed in the prior scope cleanup and are outside the original assignment. Automatic outbox recovery remains. No new API was added.

### Deployment

Use the local secret source and process environment described in [README.md](README.md). Run `mvn "-Dmaven.repo.local=.m2/repository" clean package` in an available build directory, then start the packaged JAR with the configured database, Redis and RabbitMQ services. Set `PORT` to the intended listening port. Verify `/actuator/health`, `/docs` and `/v3/api-docs` before using the service. Keep existing data volumes intact.

**Verdict: HOLD.** Isolated business integration and startup checks passed. The authenticated workflow stopped at login (HTTP 503); the requested load scenarios did not execute. No capacity claim is supported.

## Infrastructure and startup

- Docker engine reported 29.6.2 / Linux. Existing PostgreSQL, Redis and RabbitMQ containers reported healthy. Compose inspection failed because its required `RABBITMQ_PASSWORD` interpolation was unavailable; existing containers and volumes were not changed.
- The isolated runner created separate temporary PostGIS, Redis, RabbitMQ and application containers. Spring Boot reached `/actuator/health` HTTP 200 / UP. `/docs` and `/v3/api-docs` each returned HTTP 200.
- Flyway applied V1–V12 in the isolated PostgreSQL tests. PostgreSQL 16.4 was observed. Redis and RabbitMQ were included in the application health run; no separate Redis workload measurement completed.
- Application configuration accepts the supplied webhook secret through `PAYMENT_WEBHOOK_SECRET`. Evaluation is controlled by `EVAL_ENABLED`, default false; the isolated workflow runner enables it. No live evaluation response was reached.

## Execution evidence

| Command | Result |
|---|---|
| `& .\\scripts\\test-isolated-database.ps1 -BusinessOnly` | Exit 0; 8 passed, 0 failed, 0 errors, 0 skipped. Migration, idempotency, dispatch concurrency, ETA, payment, outbox and broker integration classes. |
| `mvn -o "-Dmaven.repo.local=<project>/.m2/repository" -DskipTests package` in a fresh temporary source copy | Exit 0; 55 source files compiled and executable JAR packaged. Tests were not run by this command. A previous package attempt in the reused output directory failed at JAR rename; the fresh directory succeeded. |
| `& .\\scripts\\test-isolated-database.ps1 -StartupOnly -ApplicationJar <current-jar>` | Exit 0; health 200 / UP. |
| `& .\\scripts\\test-isolated-database.ps1 -DispatchShutdownOnly -ApplicationJar <current-jar>` | Exit 0; docs and OpenAPI 200, blocked dispatch transaction observed, SIGTERM and restart followed by exactly one offer. Graceful completion logged; exit 143 on shutdown. |
| `mvn -o "-Dmaven.repo.local=.m2/repository" -Psafe-output "-Dtest=OrderStatusTest,OrderPricingTest,OrderRequestFingerprintTest,OrderServiceIdempotencyTest,DispatchWorkerTest,OutboxPublisherTest,RiderAvailabilityTest,EtaServiceTest,SupportServiceTest,OpenAiDelayClassifierTest,EvaluationActorServiceTest" test` | Exit 0; 39 passed, 0 failed, 0 errors, 0 skipped. Selected tests, not full regression. |
| `& .\\scripts\\test-isolated-database.ps1 -WorkflowOnly -ApplicationJar <current-jar>` with `TOMATO_WORKFLOW_SMOKE=1` | Exit 1; registration 201, login 503. Reproduced on three isolated attempts; later requests and load were not reached. Root cause not established. |

## API contract results

| Endpoint | Live result in this pass |
|---|---|
| `POST /api/auth/register` | 201; synthetic customer created. |
| `POST /api/auth/login` | 503; blocks authenticated workflow. |
| `POST /api/orders`, `POST /api/orders/{id}/status`, `GET /api/orders/{id}` | Not reached over HTTP. Order state, pricing and idempotency have selected unit/database evidence. |
| `POST /api/riders/{id}/location`, `GET /api/riders/{id}/offers`, `POST /api/riders/{id}/offers/{offerId}/accept` | Not reached over HTTP. Database dispatch concurrency and broker tests passed. |
| `GET /api/orders/{id}/track` | Not reached over HTTP. ETA unit and PostgreSQL tests passed; no live SSE claim. |
| `POST /api/payments/webhook` | Not reached over HTTP. PostgreSQL payment processing test passed. |
| `POST /api/eval/actors` | Not reached; isolated runner enables the flag. Evaluation service unit tests passed. |
| `POST /api/support/ask` | Not reached over HTTP. Support and classifier unit tests passed. |

Role restrictions, ownership, signature and replay HTTP checks were not verified in this pass. No security approval is claimed.

## Dispatch and payment

- `DispatchConcurrencyPostgresIntegrationTest` passed: duplicate offers, concurrent capacity and expiry advancement in its test scenario.
- `DispatchBrokerIntegrationTest` passed: retry/dead-letter and unacknowledged delivery recovery.
- `OutboxReliabilityPostgresIntegrationTest` passed: confirmation and failure scenarios.
- `DeliveryEtaPostgresIntegrationTest` passed with persisted coordinates and missing/stale inputs.
- `PaymentWebhookPostgresIntegrationTest` passed for atomic payment and duplicate processing. The live HTTP contract remains unverified.
- The separate restart test covered recovery during offer creation, not every dispatch acceptance or payment shutdown boundary.

## Load

The new `scripts/load/verify-workflow.py` runner is wired to disposable services and synthetic actors. It is designed for 300 workflows over 120 seconds and 200 workflows with 100 moving riders, recording latency, resource samples and persisted assignment counts. Both scenarios are **not run**: setup stopped at login 503. Throughput, percentiles, failures under load and resource utilization are unavailable. The 50,000 orders/day target is not verified.

## M1–M7 / G1–G2

The available assignment text lists mandatory capabilities but does not define the individual M1–M7 or G1–G2 labels. Do not infer a formal label mapping from the following evidence. Each of M1, M2, M3, M4, M5, M6 and M7 remains **mapping/acceptance pending**; G1 and G2 remain **mapping/acceptance pending**.

| Mandatory capability | Evidence |
|---|---|
| Authentication and roles | Registration 201; login 503; remaining live checks pending. |
| Orders and state transitions | Selected unit and PostgreSQL idempotency tests passed; live workflow pending. |
| Rider location/offline and capacity | Availability unit and dispatch PostgreSQL tests passed; live ping load pending. |
| Asynchronous dispatch and recovery | Broker, concurrency and isolated restart tests passed. |
| Tracking and ETA | ETA unit and PostgreSQL tests passed; live SSE pending. |
| Payment webhook | PostgreSQL processing test passed; HTTP verification pending. |
| Grounded support and API documentation | Support unit tests passed; docs 200; live support pending. |

Bonus batching and surge behavior were not evaluated. No bonus claim is made.

## Remaining work

1. Establish the cause of the observed login 503 in the isolated application before rerunning the authenticated workflow.
2. Complete live role/ownership and webhook acceptance checks, SSE updates and evaluation contract verification.
3. Run the 300/120-second and 200/moving-rider scenarios after setup succeeds; inspect resource and persisted-state results. Run representative sustained traffic before claiming 50,000 orders/day.
4. Confirm the official M/G label mapping and close all acceptance criteria with evidence.

Existing containers, database volumes and credentials were preserved. Only the isolated runner's own disposable resources were stopped.
