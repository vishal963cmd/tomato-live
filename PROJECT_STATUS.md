## Final pre-deployment verification — 2026-12-27

- `.\scripts\test-isolated-database.ps1 -WorkflowOnly`: **PASS (exit 0)** — Scenario A (`300/300` in `120.48 s`, `2.49/s`), Scenario B (`200/200` in `20.09 s`, `9.958/s`), `0` HTTP errors, `0` workflow errors, `500|500` unique assignments, `0` capacity violations, `500` SSE connections (`p50/p95/p99 = 12.41/29.76/49.98 ms`), `dispatchP95Ms = 1226.31 ms`, grounded `support.ask`, and `exited 143; graceful shutdown completion logged True` (`target/workflow-verification.json`).
- `.\scripts\test-isolated-database.ps1 -DispatchWorkloadOnly`: **PASS (exit 0)** — `1/1` (`300/300` in `119.67 s`, `2.51/s`, p50/p95/p99 `50.53/84.28/107.42 ms`; `200/200` in `19.97 s`, `10.02/s`, p50/p95/p99 `54.49/77.74/97.38 ms`; `0` duplicates/violations).
- `.\scripts\test-isolated-database.ps1 -DispatchPlanOnly`: **PASS (exit 0)** — `1/1`.
- `.\scripts\test-isolated-database.ps1 -CapacityDbOnly`: **PASS (exit 0)** — `1/1` (`266.59 req/s`, p50/p95/p99 `28.64/40.98/49.09 ms`, `0` errors).
- `.\scripts\test-isolated-database.ps1`: **PASS (exit 0)** — `5/5` (`PostgreSqlMigrationSchemaIntegrationTest` [2/2], `OrderIdempotencyPostgresIntegrationTest`, `DispatchConcurrencyPostgresIntegrationTest`, `OutboxReliabilityPostgresIntegrationTest`).
- `.\scripts\build-offline-image.ps1 -ImageTag tomato-live:final-verify-7d1802f3` + `.\scripts\test-isolated-database.ps1 -StartupOnly -ApplicationImage tomato-live:final-verify-7d1802f3`: **PASS (exit 0)** — `66/66` business tests in container build; production profile (`SPRING_PROFILES_ACTIVE=prod`) applied `14` migrations, `/actuator/health` `200 UP`, `/docs` `200`, `/v3/api-docs` `200`.
- Testcontainers investigation: `docker version` shows Docker Engine `29.6.2` enforces minimum API `1.40` (API `1.55`), causing Testcontainers `1.21.2` (`PostgreSqlMigrationIntegrationTest`) to receive HTTP `400` on the Windows named pipe (`npipe:////./pipe/docker_cli`), while `docker` CLI and `scripts/test-isolated-database.ps1` work directly and verify all 14 Flyway migrations.
- `git diff --check` and secret-pattern scan passed with zero issues; release remains **HOLD** until live PhonePe sandbox testing, 50,000-orders/day sustained-load execution, independent security review, and production host/TLS/secrets provisioning complete.

## Audit remediation & PhonePe PostgreSQL verification — 2026-12-27

- Fixed [`PhonePeCallbackService`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/payment/gateway/PhonePeCallbackService.java) to write `payment.succeeded` / `payment.failed` into `payment_events.event_type` (satisfying V7 `CHECK` constraint) and moved `client.getOrderStatus(...)` completely outside the `TransactionTemplate` DB transaction.
- Updated [`compose.app.yml`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/compose.app.yml) defaults to `DB_POOL_MAX=32` / `DB_POOL_MIN=4`, and updated [`deploy/deploy.sh`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/deploy/deploy.sh) to deploy prebuilt `TOMATO_IMAGE` without forcing an online Docker Maven build while preserving rollback.
- Added unit and PostgreSQL integration tests: [`PaymentControllerTest`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/test/java/com/tomato/live/payment/controller/PaymentControllerTest.java), [`RiderLocationOwnershipTest`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/test/java/com/tomato/live/rider/RiderLocationOwnershipTest.java), [`PhonePePostgresIntegrationTest`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/test/java/com/tomato/live/integration/PhonePePostgresIntegrationTest.java), [`RateLimitPolicyTest`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/test/java/com/tomato/live/security/RateLimitPolicyTest.java) (`/api/payments/phonepe/callback`), and [`RestaurantProfilePostgresIntegrationTest`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/test/java/com/tomato/live/restaurant/controller/RestaurantProfilePostgresIntegrationTest.java) (`GET /api/restaurants/me/orders`).
- `mvn -o '-Dmaven.repo.local=.m2/repository' -Psafe-output '-DargLine=...' clean package`: **136 passed, 0 failed, 0 errors, 18 skipped**.
- `.\scripts\test-isolated-database.ps1 -CoreBusinessOnly`: **11/11 passed** (`0` failures, `0` errors, `0` skipped, including `PhonePePostgresIntegrationTest` and `RestaurantProfilePostgresIntegrationTest`).
- `docker compose -f docker-compose.yml -f compose.app.yml config --no-interpolate --quiet` and `git diff --check` both exited **0**. Release remains **HOLD** pending live PhonePe sandbox credentials/URL, 50,000-orders/day load execution, independent security review, and deployment target/secrets provisioning.

## Implementation sprint completion — 2026-12-27

- Added [`PaymentReconciler`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/payment/service/PaymentReconciler.java) implemented by [`PhonePeCallbackService.reconcile`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/payment/gateway/PhonePeCallbackService.java) and exposed `POST /api/orders/{id}/payment/sync` in [`PaymentController`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/payment/controller/PaymentController.java), plus `PROD` normalization and `clientVersion` validation in [`PhonePeConfiguration`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/payment/gateway/PhonePeConfiguration.java).
- Added `GET /api/restaurants/me/orders` in [`RestaurantProfileController`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/restaurant/controller/RestaurantProfileController.java), `GET /api/riders/{id}/location` (`RiderLocationService.current`) in [`RiderLocationController`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/rider/controller/RiderLocationController.java), `/actuator/prometheus` `ROLE_ADMIN` restriction in [`SecurityConfig`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/config/SecurityConfig.java), `/api/payments/phonepe/callback` rate-limit coverage in [`RedisRateLimiter`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/security/ratelimit/RedisRateLimiter.java), and JWT Bearer `SecurityScheme` in [`OpenApiDocumentation`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/docs/OpenApiDocumentation.java).
- Completed production configuration & deployment scripts: [`application-prod.yml`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/resources/application-prod.yml) (`app.phonepe.*`, `app.payment.currency`, `prometheus` exposure), [`compose.app.yml`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/compose.app.yml), [`.env.example`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/.env.example), [`deploy/nginx/tomato-live.conf`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/deploy/nginx/tomato-live.conf), [`deploy/deploy.sh`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/deploy/deploy.sh), and [`docs/deployment-and-rollback.md`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/docs/deployment-and-rollback.md).
- Compilation and Compose config check pending final execution before test/verification phase; release remains **HOLD**.

## Final staging verification — 2026-12-27

- Verified PhonePe SDK (`com.phonepe:pg-sdk-java:2.2.3`) with `javap` and fixed [`PhonePeCallbackService`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/payment/gateway/PhonePeCallbackService.java) (`getMerchantOrderId()` lookup, paise amount verification, retry after prior `FAILED` payment, and Micrometer counters), [`PhonePeCallbackController`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/payment/gateway/PhonePeCallbackController.java) (fail-fast blank credential check and consistent JSON responses), and [`PaymentController`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/payment/controller/PaymentController.java) (`app.payment.currency`, default `INR`); added [`PhonePeGatewayTest`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/test/java/com/tomato/live/payment/gateway/PhonePeGatewayTest.java) (`PHONEPE_ENABLED=false` by default).
- `mvn -o '-Dmaven.repo.local=.m2/repository' -Psafe-output '-DargLine=...' clean package`: **132 passed, 0 failed, 0 errors, 17 skipped** (including 5/5 `PhonePeGatewayTest`).
- Docker integration runs (all exited 0):
  - `.\scripts\test-isolated-database.ps1 -CoreBusinessOnly`: **10/10 passed**
  - `.\scripts\test-isolated-database.ps1 -DispatchPlanOnly`: **1/1 passed** (`0.661 ms` query plan)
  - `.\scripts\test-isolated-database.ps1 -CapacityDbOnly`: **1/1 passed** (`297.00 req/s`, `0` errors)
  - `.\scripts\test-isolated-database.ps1 -DispatchWorkloadOnly`: **1/1 passed** (`300/300` in `119.75 s`, `200/200` in `19.97 s`, `0` duplicates/violations)
  - `TOMATO_WORKFLOW_SMOKE=1 .\scripts\test-isolated-database.ps1 -WorkflowOnly`: **exit 0** (`2/2`, `0` errors, `/docs` & `/v3/api-docs` 200, graceful shutdown `True`)
  - `PostgreSqlMigrationIntegrationTest` (Testcontainers 1.21.2) was **skipped** (Docker Engine 29.6.2 Windows named-pipe returned HTTP 400 to Testcontainers); `PostgreSqlMigrationSchemaIntegrationTest` (2 tests) was not separately invoked, while all 14 Flyway migrations applied and passed in every isolated PostgreSQL run.
- `docker compose -f docker-compose.yml -f compose.app.yml config --no-interpolate --quiet` and `git diff --check` both exited **0**.
- Remaining blockers for production rollout (**HOLD**): PhonePe sandbox live callback test (requires `PHONEPE_CLIENT_ID`, `PHONEPE_CLIENT_SECRET`, `PHONEPE_CALLBACK_USERNAME`, `PHONEPE_CALLBACK_PASSWORD`, and a publicly reachable callback URL), 50,000-orders/day sustained-load execution, independent security review, and external deployment target/secrets provisioning.

## Implementation completion — 2026-12-27

- Hardened [`application-prod.yml`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/resources/application-prod.yml) with `server.forward-headers-strategy: native` + `internal-proxies` regex, request header/post size limits, optional `REDIS_PASSWORD`, and `EVAL_ENABLED:false`.
- Added explicit security headers (`X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, HSTS) in [`SecurityConfig`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/config/SecurityConfig.java).
- Added Micrometer counters in [`DispatchWorker`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/dispatch/worker/DispatchWorker.java) (`tomato.dispatch.*`) and [`PaymentWebhookController`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/payment/controller/PaymentWebhookController.java) (`tomato.payments.*`), plus provider-independent [`PaymentGateway`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/payment/service/PaymentGateway.java) and [`PaymentController`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/payment/controller/PaymentController.java) (`GET /api/orders/{id}/payment`, `POST /api/orders/{id}/payment/initiate`).
- Added TLS reverse-proxy template [tomato-live.conf](file:///c:/Users/visha/OneDrive/Desktop/Tomato/deploy/nginx/tomato-live.conf) and [operations-and-alerts.md](file:///c:/Users/visha/OneDrive/Desktop/Tomato/docs/operations-and-alerts.md).
- Pending next-phase verification: compile/test after these final implementation additions, re-run the 6 pending Docker-backed integration tests once Docker Desktop is running, and execute the 50,000-orders/day sustained-load plan. Release remains **HOLD**.

## Blocker resolution — 2026-12-27

- Fixed [`RedisRateLimiter.allow`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/security/ratelimit/RedisRateLimiter.java#L39-L58) to pass `String` arguments to `StringRedisTemplate.execute(...)` (resolving HTTP 503 on `/api/auth/login`, `/api/payments/webhook`, and `/api/support/ask`) and raised `/api/payments/webhook` policy limit from 120 to 1200/min.
- Configured `authenticationEntryPoint` (401 JSON) and `accessDeniedHandler` (403 JSON) and allowed `GET /api/restaurants/*/menu` for authenticated users in [`SecurityConfig.security`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/config/SecurityConfig.java#L22-L83).
- Fixed [`EvaluationActorService`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/evaluation/service/EvaluationActorService.java#L54-L143) to flush user entities (`saveAndFlush`) before `JdbcTemplate` inserts (resolving HTTP 409) and hash one random placeholder password per batch (resolving 10 s HTTP timeout).
- Updated [`DispatchService`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/dispatch/service/DispatchService.java#L15-L108) to retry up to 5 times on concurrent rider capacity contention and reduced unassigned `ORDER_READY` recovery wait from 30 s to 5 s; tuned HikariCP pool (`32`), dispatch consumer threads (`8–16`), and outbox polling (`200 ms`, batch `50`) in `application.yml`.
- Bound PostgreSQL, Redis, and RabbitMQ ports in `docker-compose.yml` to `127.0.0.1` and added an `app` `healthcheck` in `compose.app.yml`; `docker compose -f docker-compose.yml -f compose.app.yml config --no-interpolate --quiet` exited 0.
- `mvn -o '-Dmaven.repo.local=.m2/repository' -Psafe-output clean package` succeeded: 127 tests run, 0 failures, 0 errors, 17 skipped (integration tests requiring external DB/broker/Testcontainers).
- `.\scripts\test-isolated-database.ps1 -CoreBusinessOnly` passed 10/10 integration tests (0 failures, 0 errors, 0 skipped).
- `.\scripts\test-isolated-database.ps1 -ShutdownOnly` exited 0 (`exited 143; graceful shutdown completion logged True`).
- Updated [`OrderTrackingController.closeActiveStreamsOnShutdown`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/tracking/controller/OrderTrackingController.java#L190-L205) with `@EventListener(ContextClosedEvent.class)` so active SSE streams complete at the start of context shutdown before `WebServerGracefulShutdownLifecycle` waits for active requests.
- `.\scripts\test-isolated-database.ps1 -WorkflowOnly` exited **0**: Scenario A (`300/300` in `120.99 s`, `2.479/s`) and Scenario B (`200/200` in `21.23 s`, `9.421/s`) completed with `0` HTTP errors, `0` workflow errors, `500|500` unique assignments, `0` capacity violations, `500` SSE connections, grounded support responses (`target/workflow-verification.json`), and `exited 143; graceful shutdown completion logged True`.
- `.\scripts\test-isolated-database.ps1 -CoreBusinessOnly` passed **10/10** integration tests (`0` failures, `0` errors, `0` skipped) and `-DispatchPolicyOnly` passed **1/1** after the final edit.
- Added blank-secret startup validation in [`WebhookSignatureVerifier`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/java/com/tomato/live/payment/service/WebhookSignatureVerifier.java#L18-L23), `server.forward-headers-strategy` in [`application-prod.yml`](file:///c:/Users/visha/OneDrive/Desktop/Tomato/src/main/resources/application-prod.yml#L31-L33), and a 50,000-orders/day sustained-load plan in [performance-test.md](file:///c:/Users/visha/OneDrive/Desktop/Tomato/docs/performance-test.md#L82-L90).
- Re-verified `mvn -o '-Dmaven.repo.local=.m2/repository' -Psafe-output test` (**127 passed, 0 failed, 0 errors, 17 skipped**) and `git diff --check` (exit `0`). Docker Desktop daemon (`dockerDesktopLinuxEngine`) was stopped, so `DispatchWorkloadPostgresIntegrationTest`, `OrderHistoryCapacityPostgresTest`, `DispatchRecoveryPlanPostgresTest`, `PostgreSqlMigrationIntegrationTest`, and `PostgreSqlMigrationSchemaIntegrationTest` remain pending for re-run once Docker is started. Release remains **HOLD** pending independent security review, sustained 50,000 orders/day soak verification, and external deployment target/secrets provisioning.

## Operational hardening — 2026-12-26

- Added bounded dependency timeouts, safe-operation retries, separate scheduler pools, SSE capacity limits, bounded recovery pages, outbox metrics and configurable publisher limits. V14 adds operational indexes.
- Added disabled-by-default retention with bounded batches. Tests used a stub; no existing data was deleted. Existing pending/dead events are retained.
- `mvn -o '-Dmaven.repo.local=.m2/repository' '-Dtest=StreamCapacityTest,RetentionMaintenanceTest,SupportProviderRetryTest,OpenAiDelayClassifierTest,DispatchPolicyTest,DispatchWorkerTest,OutboxPublisherTest,TrackingSnapshotTest,EtaServiceTest' test` passed 32 tests.
- `& .\scripts\test-isolated-database.ps1 -DispatchPolicyOnly` passed 1 PostgreSQL test with V1–V14, including paginated recovery. A fresh-source offline package passed 56 selected business tests.
- Isolated `-StartupOnly` on that package returned 200 for health, docs and OpenAPI. An initial startup attempt used a mistyped JAR path and failed before startup; the corrected attempt passed.
- `docker compose -f docker-compose.yml -f compose.app.yml config --no-interpolate --quiet` exited 0. A local image build from the Dockerfile with the CI business-test selection succeeded as `tomato-live:ops-verification-f3512651`. No deployment occurred.
- The full regression suite, live retention execution, production-scale capacity, production-profile rollout and rollback remain unverified. Review migration locking, sizing, backup/retention policy and operational alerts before rollout. Release remains HOLD.

## Optional dispatch policies — 2026-12-26

- Added opt-in batching and surge-aware ranking. Both flags default to false. Batching uses a common restaurant and nearby persisted destinations, with a two-order limit and capacity checks under the rider lock. Surge ranking uses local READY demand and available supply.
- `mvn -o '-Dmaven.repo.local=.m2/repository' '-Dtest=DispatchPolicyTest,DispatchWorkerTest' test` passed 9 tests. `& .\scripts\test-isolated-database.ps1 -DispatchPolicyOnly` passed 1 PostgreSQL integration test, including persisted batch limits and surge selection.
- A fresh-source offline Maven package passed 27 selected business tests after the final lock-selection adjustment. An earlier package passed 49 selected business tests. The full suite was not run.
- Isolated startup of the earlier package returned HTTP 200 for health, docs and OpenAPI. The authenticated smoke workflow was not run. No load test or deployment was performed. Release remains HOLD.

## Workflow offer discovery — 2026-12-26

- Updated the workflow runner to request capacity 2 and read offers through the rider offers API. A shared short-lived directory avoids scanning riders separately for every order.
- `python -m unittest discover -s scripts/load -p test_offer_directory.py -v` passed 4 tests. Python compilation passed for both changed scripts.
- A fresh-source offline Maven package passed 45 selected business tests with 0 failures, errors or skips. The full suite was not run. Existing Dockerfile and Compose application configuration were reviewed; no deployment occurred.
- Live workflows and both load scenarios remain unverified. Bonus batching and surge work is deferred until mandatory acceptance is established. Security implementation and verification were not performed. Release remains HOLD.

## Tracking snapshot verification — 2026-12-26

- `OrderTrackingController.snapshot` now includes fresh persisted rider location and ETA in the initial snapshot as well as subsequent updates. Missing or stale data remains unavailable.
- `mvn -o '-Dmaven.repo.local=.m2/repository' '-Dtest=TrackingSnapshotTest,EtaServiceTest' test` passed 10 tests, 0 failures, 0 errors, 0 skipped.
- `.\scripts\test-isolated-database.ps1 -EtaOnly` exited 0: 2 PostgreSQL tests passed, 0 skipped. Both applied V1–V13 to isolated schemas. The new test checked fresh location/ETA and stale-location omission in the snapshot.
- A fresh source copy under `target/verification-ccccebb0856645ea9d00ecd972e0df2f` passed `mvn -o "-Dmaven.repo.local=<project>/.m2/repository" '-Dtest=TrackingSnapshotTest,EtaServiceTest' package` with 10 passed.
- These checks do not establish live SSE delivery. Authenticated HTTP workflows, both load scenarios, live webhook verification and rate limiting remain blocked or unverified. No authentication or security code was changed. Release remains HOLD.
# Project Status — Tomato Live

## Moving rider workload update — 2026-12-27

- The G2 dispatch workload now moves each of 100 riders along a circular route and submits pings every five seconds. This updates the test harness only.
- `& .\scripts\test-isolated-database.ps1 -DispatchWorkloadOnly` passed 1/1, 0 failed/errors/skipped. Scenario A: 300/300 in 119.68 s, 2.51/s, p50/p95/p99 34.33/52.99/56.91 ms. Scenario B: 200/200 in 19.96 s, 10.02/s, p50/p95/p99 38.45/64.95/76.15 ms. Zero duplicate assignments and capacity violations.
- This remains database-seeded queued dispatch, not full HTTP acceptance or sustained 50,000 orders/day. Authenticated HTTP, security verification and full regression remain outstanding. **RELEASE HOLD.**

## Local verification phase — 2026-12-27

- Git branch `main`, baseline commit `a43bf6b`. Existing local edits were preserved.
- Repeated `& .\scripts\test-isolated-database.ps1 -CoreBusinessOnly`: 10 passed, 0 failed, 0 errors, 0 skipped. Output: `target/local-phase-core-integration.log`.
- Current source Docker build evidence remains `target/final-10pm-build.log`: 66 selected business tests passed, no failures/errors/skips. The image startup report remains `target/final-10pm-integration.log`: 14 migrations, health UP/200, docs/OpenAPI 200.

| Acceptance item | Status | Evidence |
|---|---|---|
| M1 roles/authenticated API workflows | BLOCKED | Not exercised in this phase. Authentication/security verification is restricted. |
| M2 order business logic | BLOCKED | Selected unit/database tests passed; complete authenticated HTTP order lifecycle remains unverified. |
| M3 rider location/offline logic | BLOCKED | Isolated location tests passed; real five-second HTTP pings under load remain unverified. |
| M4 async dispatch/concurrency | BLOCKED | Database/broker integration and dispatch-layer workload passed; full HTTP dispatch acceptance remains unverified. |
| M5 live tracking/ETA | BLOCKED | Unit/integration tests passed; live authenticated SSE was not exercised. |
| M6 webhook HTTP acceptance | BLOCKED | Live signature/replay workflow not exercised. |
| M7 support HTTP acceptance | BLOCKED | Support/database integration tests passed; authenticated HTTP support workflow remains unverified. |
| G1 dispatch races | PASS | PostgreSQL concurrency test in isolated suite passed. |
| G2 200 orders/100 moving riders via HTTP | BLOCKED | Only the previously recorded dispatch-layer workload is measured. |
| Complete Maven test suite | BLOCKED | Not run because it includes security tests that cannot be run here. Selected 66-test suite is not full regression. |
| Security verification | BLOCKED | Requires an authorized qualified security reviewer/tester. |
| 50,000 orders/day sustained capacity | BLOCKED | No suitable sustained full HTTP test was performed. |
| External deployment | BLOCKED | No deployment target, VM credentials or public endpoint available in this workspace. |

**Release HOLD.**

## 10 PM release execution — 2026-12-27

- Git baseline `a43bf6b` on `main`. Fresh `scripts/build-offline-image.ps1` succeeded with 66 selected business tests, 0 failures/errors/skips. Local image `tomato-live:offline-verify-be4ec7e9994c40d0a9c1420d687ca502`.
- `-CoreBusinessOnly` passed 10/10 isolated PostgreSQL, Redis and RabbitMQ integration tests. The exact image started with the production profile, applied 14 migrations and returned HTTP 200 for health (UP), docs and OpenAPI.
- Compose now accepts `TOMATO_IMAGE` for an explicitly selected local artifact. Compose configuration validation exited 0.
- OCI CLI was not found on PATH. Only local Docker contexts were listed. No Oracle VM target or public endpoint was supplied or verified. No external deployment occurred.
- Full regression, authenticated HTTP and live SSE, security verification, full HTTP load and sustained capacity remain unverified. **RELEASE HOLD.**

## Final release execution — 2026-12-27

- `& .\scripts\build-offline-image.ps1` completed a cold source build with 66 selected business tests passed, 0 failures/errors/skips. Image `tomato-live:offline-verify-79a7e58134fe4227b4e558252de8b7da` was built locally. Output is in `target/final-offline-build.log`.
- `& .\scripts\test-isolated-database.ps1 -StartupOnly -ApplicationImage 'tomato-live:offline-verify-79a7e58134fe4227b4e558252de8b7da'` exited 0. The production-profile container started against disposable services, applied 14 migrations and returned HTTP 200 for health (UP), docs and OpenAPI.
- The runbook provides local deployment configuration. No external deployment target or public endpoint was supplied or verified. No external deployment occurred.
- Full authenticated HTTP and live SSE acceptance, security verification, full regression and HTTP/sustained load remain unverified. **RELEASE HOLD.**

## Fresh source image verification — 2026-12-27

- Added `Dockerfile.offline` and `scripts/build-offline-image.ps1`. The build uses pinned Java 21 images and the project Maven cache as a BuildKit context, compiles current source and runs selected business tests with Maven offline.
- `& .\scripts\build-offline-image.ps1` succeeded with build networking disabled and no layer cache. The equivalent cold build passed 66 selected tests, 0 failures/errors/skips. The script also built successfully.
- `-StartupOnly -ApplicationImage 'tomato-live:cold-verify-81cb49abd3ab4e2893227ffcfd359cbd'` exited 0 with the production profile on disposable services. Startup logged, Flyway applied 14 migrations, health was UP/200, docs and OpenAPI returned 200.
- The ordinary fresh Docker Maven build previously failed resolving compiler-plugin dependencies. The offline path avoids that network dependency using the existing local cache. It does not establish a complete regression or external deployment.
- Authenticated HTTP acceptance, security verification, full HTTP load and sustained daily capacity remain unverified. **RELEASE HOLD.**

## Tracking publication follow-up — 2026-12-27

- Fixed SSE `updatedAt` to use the persisted order change time instead of the polling clock. The new timestamp regression failed before the fix and passed afterward.
- Selected offline Maven package: 64 passed, 0 failures/errors/skips. Tracking publication, snapshots, ETA and stream capacity: 15 passed. `-EtaOnly`: 2 PostgreSQL tests passed.
- An updated local runtime image built from the verified JAR and the existing runtime image started with the production profile. Flyway applied 14 migrations, health was UP/200 and docs/OpenAPI returned 200.
- A fresh Docker Maven build failed to resolve compiler-plugin dependencies. The runtime-image build used the local JAR instead. Full regression, authenticated HTTP workflows, full HTTP load, security testing and sustained capacity remain unverified. **RELEASE HOLD.**

## Queued dispatch workload — 2026-12-27

- Additional `OrderTransitionErrorTest,RequestTraceFilterTest` Maven run passed 4 tests with 0 failures, errors or skips.

- Built a local container image with a temporary Dockerfile using the selected 59 business tests. The image ran with the production profile on disposable services: startup logged, 14 migrations applied, health UP, `/docs` and `/v3/api-docs` HTTP 200. No external deployment occurred.

- Added `DispatchWorkloadPostgresIntegrationTest` and `-DispatchWorkloadOnly` to run against disposable PostgreSQL, Redis and RabbitMQ. It seeds READY orders, publishes through the outbox, consumes through the dispatch worker, updates rider locations, and verifies assignments under rider locks.
- The final run passed 1 test, 0 failures/errors/skips. With 100 riders, 300 seeded orders completed in 119.78 s (2.50/s), dispatch p50/p95/p99 71.61/183.91/445.11 ms. The 200-order run completed in 19.98 s (10.01/s), 59.25/241.13/561.26 ms. Both had zero duplicate assignments and zero observed capacity violations.
- Run `& .\scripts\test-isolated-database.ps1 -DispatchWorkloadOnly`. Results: `target/dispatch-workload.json` and `target/dispatch-workload-final.log`. The workload bypasses HTTP and immediately completes assignments, so it does not verify full order workflows or sustained daily capacity.
- Authenticated acceptance, security verification, full regression and deployment remain outstanding. **RELEASE HOLD.**

## Dispatch reservation follow-up — 2026-12-27

- Default dispatch now reserves capacity for live pending offers as well as active assignments, using a rider row lock and a fresh capacity check.
- `.\scripts\test-isolated-database.ps1 -CoreBusinessOnly` passed 10/10 after an initial fixture failure. The test now checks pending reservations and separately seeds competing offers to exercise acceptance fencing.
- The selected offline Maven package passed 59/59 business tests. The new JAR passed isolated `-StartupOnly`: health UP and HTTP 200 for health, docs and OpenAPI.
- Full regression, authenticated API acceptance, security checks and both load scenarios remain unverified in this pass. No production deployment was performed. **RELEASE HOLD.**

## Latest business verification — 2026-12-27

- Fixed concurrent-update error mapping and isolated dispatch recovery failures so one failing order does not stop the recovery scan.
- `mvn -o '-Dmaven.repo.local=.m2/repository' -Psafe-output "-Dtomato.output.directory=<unique target/release-check directory>" '-Dtest=<selected business tests>' package` succeeded. Surefire XML reports 59 passed, 0 failures, 0 errors, 0 skipped. This was a selected suite.
- `.\scripts\test-isolated-database.ps1 -CoreBusinessOnly` exited 0 with 10 passed, 0 failures, 0 errors, 0 skipped against disposable PostgreSQL, Redis and RabbitMQ.
- `.\scripts\test-isolated-database.ps1 -StartupOnly -ApplicationJar <newly packaged JAR>` exited 0. Health was UP (HTTP 200); `/docs` and `/v3/api-docs` returned HTTP 200.
- `docker compose -f docker-compose.yml -f compose.app.yml config --no-interpolate --quiet` exited 0. This validates configuration only.
- Authenticated end-to-end acceptance, security verification, required load scenarios and a complete regression remain unverified in this pass. No deployment occurred. **Release HOLD.**

## Current acceptance checklist

**RELEASE HOLD.** `PROBLEM_STATEMENT.md` is now populated (4,224 bytes). The checklist maps its requirements to executed evidence. PASS applies to the stated tested scope. Live acceptance remains blocked where indicated.

| Item | Status | Command and evidence |
|---|---|---|
| M1 authentication, roles, validation and errors | BLOCKED | Owner-managed authentication and security verification remains outstanding. No security code was changed. |
| M2 legal order transitions and idempotency | PASS | `& .\scripts\test-isolated-database.ps1 -BusinessOnly` passed order idempotency tests. The fresh-source package passed `OrderStatusTest`, `OrderCancellationTest` and pricing tests. Live HTTP lifecycle still pending. |
| M3 location storage and 60-second offline | BLOCKED | `-BusinessOnly` passed PostgreSQL/Redis location tests and offline boundary tests passed. High-frequency workload remains unmeasured. |
| M4 asynchronous dispatch, expiry and capacity | BLOCKED | `-BusinessOnly` passed dispatch concurrency and broker/outbox tests. Required 300-order workload and live latency remain unverified. |
| M5 live tracking and changing ETA | BLOCKED | `-BusinessOnly` passed persisted ETA tests and `EtaServiceTest` passed. Live SSE update and reconnect acceptance remains unverified. |
| M6 signed, idempotent payment and payment-gated acceptance | BLOCKED | `-BusinessOnly` passed PostgreSQL payment processing. Live signed webhook acceptance and the deployment secret remain owner-managed. |
| M7 grounded support and delay classification | BLOCKED | `-BusinessOnly` passed real order lookup and missing-provider fallback. `SupportServiceTest` and `OpenAiDelayClassifierTest` passed, including implicit order questions and model-response fixtures. Live HTTP/provider behavior remains unverified. |
| G1 dispatch race integration | PASS | `& .\scripts\test-isolated-database.ps1 -BusinessOnly` passed `DispatchConcurrencyPostgresIntegrationTest`. |
| G2 200 orders and 100 moving riders | BLOCKED | `scripts/load/verify-workflow.py --scenario B` is prepared. Working login and a completed isolated run are needed. |
| Required API and evaluation contracts | BLOCKED | `EvaluationContractTest` passed serialization and coordinate validation. Full authenticated HTTP contracts remain unverified. |
| 300 orders in 120 seconds with 100 riders | BLOCKED | Run isolated `-WorkflowOnly -WorkflowScenario A` once login works. No completed workload result exists. |
| OpenAPI at /docs | PASS | `-StartupOnly -ApplicationJar 'target/verification-e508ab510fd047b5ae0e4e2befcb8d3e/target/tomato-live-1.0.0-SNAPSHOT.jar'` returned health, docs and OpenAPI HTTP 200. |
| Architecture and deployment configuration | PASS | `docker compose -f docker-compose.yml -f compose.app.yml config --quiet` passed. Earlier local image assembly used `-DskipTests`; the current source was packaged with selected business tests. Runtime deployment remains unverified. |
| Engineering tests and documentation | PASS | `-BusinessOnly` passed 11 tests. Latest fresh-source Maven package passed 42 selected tests, including cancellation and evaluation contract tests. Full suite and live deployment remain unverified. |
| Bonus batching and surge assignment | BLOCKED | Optional features are not established by the current business tests. No implementation or verification claimed. |
| Bonus rate limiting | BLOCKED | Owner-managed security verification remains outstanding. |
| Public GitHub repository | BLOCKED | Publishing requires the brief to unlock and explicit owner approval. No push performed. |

## Current project status

See [Tomato Live current project status](docs/TOMATO_LIVE_CURRENT_PROJECT_STATUS.md) for the historical module inventory and roadmap. Its 7-of-16 count predates the current checklist above. Release remains **HOLD**.

## Final business regression follow-up

- The restaurant profile update passed PostgreSQL tests with supplied and omitted coordinates. The isolated business suite passed 10/10.
- The current source packaged successfully in a fresh copy with tests run separately. Docker Desktop needed starting before the isolated run.
- **HOLD** remains. Login 503 is unresolved, authenticated workflows and both loads remain unverified, and full regression was not run.

## Business fixes and V13 verification

- Fixed order transition error mapping, rider coordinate presence and timestamp ordering, menu active handling and restaurant coordinate pairing.
- Added V13 dispatch recovery indexes and an isolated query-plan benchmark. One sample with 50,000 delivered and 300 READY orders measured 0.420 ms.
- Business integration 9/9 and selected unit tests 42/42 passed. The V13 package built and dispatch restart recovered one offer.
- **HOLD.** Login 503 remains unresolved. Live authenticated workflows, required loads and full release regression remain unverified. See the [implementation audit](docs/TOMATO_LIVE_COMPLETE_IMPLEMENTATION_AUDIT.md).

## Implementation audit — 2026-12-24

- **HOLD.** The [implementation audit](docs/TOMATO_LIVE_COMPLETE_IMPLEMENTATION_AUDIT.md) records 6 of 16 narrowly defined acceptance items with passing evidence, or 37.5% under its strict checklist.
- Remaining work includes the unresolved login 503, authenticated workflows, load testing, source findings in order errors and rider location handling, and independent security review.
- No application code was changed during the audit.

## Load environment recovery — 2026-12-24

- Isolated PostgreSQL, Redis and RabbitMQ readiness passed. Health, docs and OpenAPI returned 200. A preflight resource sample is in `docs/load-recovery-evidence.json`.
- The workflow runner stopped at registration 201 followed by login 503. No load scenarios started. Compose configuration also requires process-scoped database and broker passwords, which were absent.
- Release remains **HOLD**. See the final verification report for commands and limitations.

## Latest regression — 2026-12-24

- Isolated business integration passed 8/8. Dispatch restart recovered one offer.
- The full workflow runner stopped at registration 201 followed by login 503. The cause remains unconfirmed and both load scenarios remain unrun.
- Release remains **HOLD**. No authentication changes were made.

## Dispatch recovery fixes — 2026-12-24

- Fixed expired offers incorrectly marked accepted and recovery of READY orders with no initial rider. PostgreSQL regressions reproduced both defects before the fixes.
- Isolated business suite passed 8/8, selected business unit suite passed 39/39, and the newly packaged application passed the dispatch restart check with one recovered offer.
- **HOLD** remains. Login 503 root cause is unconfirmed. Authenticated workflow and load scenarios remain unverified. See the final verification report.

## Isolated integration verification — 2026-12-24

- **HOLD:** startup health and documentation returned 200; PostgreSQL/RabbitMQ business integration passed 8/8 and selected business unit tests passed 39/39. Dispatch SIGTERM/restart recovered one offer.
- The live workflow stopped at login HTTP 503 after registration 201. Full HTTP lifecycle and requested load runs did not execute. See [final verification report](TOMATO_LIVE_FINAL_VERIFICATION_REPORT.md).
- Added a disposable workflow runner and selectable business integration suite. Existing infrastructure and migrations were preserved.

## Original assignment scope cleanup — 2026-12-24

- Removed active refund API/service/gateway/worker code and refund-only tests; removed the manual admin outbox retry API. Automatic outbox retry, broker dispatch, signed payment webhook and payment idempotency remain.
- Removed destination-verification adapter/ingestion code. Added optional order delivery coordinates with a forward-only V12 migration, persisted them with idempotency fingerprint coverage, and updated ETA to use customer-provided coordinates without describing them as externally verified. Legacy V11 destination rows are still read for compatibility.
- Removed menu delete and separate availability routes; menu list/create/update remain for ordering. Removed the opt-in backup service from Compose. `scripts/backup-loop.sh` was left in place because Docker named-pipe access denied inspection of whether a running container still bind-mounts it. No containers, databases, credentials or volumes were changed.
- `mvn -o '-Dmaven.repo.local=.m2/repository' -Psafe-output compile` passed (55 production Java sources). `... test` passed 89 tests, 0 failures/errors, 10 skipped (79 passed). Skips: ETA PostgreSQL, RabbitMQ broker, dispatch concurrency, history capacity, order idempotency, outbox, payment webhook, two PostgreSQL migration-schema tests, and Testcontainers migration; Docker access was denied and isolated DB/broker variables were absent.
- Clean package in the project output directory was blocked because its previous JAR was open by another process. A clean package from an isolated temporary source copy succeeded with 89 tests, 0 failures/errors, 10 skipped. The temporary copy was removed. No actual HTTP/runtime or live infrastructure tests ran. Release remains HOLD.
- `docker compose config --quiet` exited 0 using temporary placeholder values in that command process; it did not contact Docker or start services.

## Dispatch shutdown recovery

- The isolated blocked-dispatch SIGTERM and restart test passed with one recovered offer. Other in-flight workflows remain unverified. Release stays HOLD.

## Resource sampler

- Added and verified three idle resource samples in the disposable stack. JVM process, container, PostgreSQL, Redis and RabbitMQ measurements were collected. Actuator JVM metrics were unavailable. End-to-end capacity remains unverified. Release stays HOLD.

## Database resource sampling

- The isolated history benchmark passed with 23 PostgreSQL samples. Peak connections were 7 and waiting locks 0. End-to-end capacity remains unverified. Release stays HOLD.

## Database history capacity sample

- The isolated database-only benchmark passed 1 test. It measured 231.05 history reads/second against 50,000 synthetic orders, with p95 52.79 ms and p99 71.34 ms. End-to-end capacity remains unverified. Release stays HOLD.

## Overlapping refund leases

- The isolated PostgreSQL test passed overlapping lease recovery with a deduplicating mock provider. Real provider behavior remains blocked. Release stays HOLD.

## In-flight outbox recovery

- The isolated SIGTERM and restart check recovered an in-flight outbox event to PUBLISHED. This does not verify every in-flight workflow or target throughput. Release stays HOLD.

## Graceful shutdown

- Disposable application shutdown passed after health reached UP. Docker reported exit 143 and the application logged graceful shutdown completion. In-flight shutdown and target workload capacity remain unverified. Release stays HOLD.

## Concurrent refund lease test

- The isolated PostgreSQL mock-provider test passed the concurrent worker lease scenario. Real provider deduplication remains unverified. Release stays HOLD.

## Local startup — 2026-12-24
- Fixed the local datasource environment variable mismatch and moved Compose ports away from Windows-reserved `5433` and `5672`.
- PostgreSQL, Redis, and RabbitMQ are healthy. The packaged application started on port 8081 and actuator health is UP.
- Compose defaults are PostgreSQL `55432`, RabbitMQ `55672`, and RabbitMQ management `15673`.

## Refund failure scenarios

- The expanded isolated PostgreSQL mock-provider test passed timeout, retry, missing status and terminal failure cases. Real provider settlement remains blocked. Release stays HOLD.

## External acceptance requirements

- Documented destination and payment provider requirements in [external integration requirements](docs/external-integration-requirements.md). No new runtime or security verification was performed. Release remains HOLD.

## V11 database regression

- Isolated PostgreSQL and RabbitMQ business regression passed 5 tests with no failures, errors or skips. See [release acceptance](docs/release-acceptance.md) for remaining verification gaps.

## Isolated startup check

- The packaged application started with disposable PostGIS, Redis and RabbitMQ. Actuator health returned HTTP 200 and UP. Only the resources created by the check were stopped. Authenticated workflows remain unverified. Release stays HOLD.

## Destination adapter verification

- Expanded the PostgreSQL ETA test with a mock source covering verified, rejected, unavailable, expired and repeated results. The test passed 1/1.
- Selected business clean package passed 37 tests with 0 failures, errors or skips. Full security and runtime verification remain outstanding. Release stays HOLD.

## Destination ingestion

Internal destination ingestion and ETA freshness checks passed 10 unit tests and one isolated PostgreSQL test. A real verification adapter remains unavailable. Release stays HOLD.


## Delivery destination pipeline — 2026-12-24

- Added V11 for persisted destination coordinates, source and verification time. ETA uses this data after pickup and returns unavailable when destination or fresh rider data is missing. The trusted verification integration remains outstanding.
- Seven ETA unit tests and one isolated PostgreSQL ETA test passed. The latter applied V1–V11. Full regression and security-focused verification were not performed. Release remains HOLD.

## Refund interruption recovery — 2026-12-24

- `RefundJobWorker.runOne` now leaves the lease intact on interruption for recovery after expiry. The isolated PostgreSQL mock-provider test passed, including interruption and lease recovery. Release remains HOLD.

## Refund recovery follow-up — 2026-12-24

- Added explicit requeue for dead refund jobs still in REQUESTED state. The isolated PostgreSQL test passed lease expiry, exhaustion and requeue checks. See [release acceptance](docs/release-acceptance.md). Release remains HOLD.

## Refund processing jobs — 2026-12-24

- Added V10 durable refund jobs with leases, retry backoff, terminal failure records and status polling. The worker is disabled by default and requires an actual gateway bean when enabled.
- The isolated PostgreSQL mock-provider test passed after applying V1–V10. Real settlement and provider callbacks remain unverified. Delivery ETA remains unavailable without verified destination data. Release stays HOLD.

## Refund audit persistence — 2026-12-24

- Added V9 and provider-independent settlement result persistence. An isolated PostgreSQL test passed for repeated submissions, reconciliation, audit events and terminal-state rejection. No provider is connected. Automatic submission, retries and reconciliation checkpoints remain blocked on integration work. Release stays HOLD.

## Business audit follow-up — 2026-12-24

- Added status consistency validation to AI delay classification. Five focused support tests passed.
- Documented exact refund provider and delivery ETA gaps in the engineering audit. Full method-level completion and security review remain unverified. Release stays HOLD.

## Live broker follow-up — 2026-12-24

- The disposable RabbitMQ test passed 1/1. It verified redelivery after channel interruption, three delayed retries, dead-letter delivery and malformed-message rejection. It exercises the worker with a failing dispatch fixture.
- Security-focused checks, Redis limiter testing and authenticated HTTP verification remain unperformed. Provider refund settlement remains blocked. Release stays HOLD.

## Isolated database and broker verification — 2026-12-23

- Docker Linux engine 29.6.2 was reachable in the approved terminal context. The unprivileged context returned permission denied. Existing Compose containers were not changed.
- `scripts/test-isolated-database.ps1` created temporary PostGIS and RabbitMQ containers, ran the business integration suite, and stopped only those containers. PostgreSQL 16.4 applied V1–V8. Five tests passed, none failed or skipped, including concurrent order idempotency, dispatch capacity and outbox publication/recovery checks.
- RabbitMQ publication confirmation used a real broker. NACK, unroutable and transport failures were simulated in the test. Live consumer retry/dead-letter routing and process restart were not verified in this run.
- Redis rate limiting, security-focused tests and authenticated HTTP checks were not performed. Provider-backed refunds remain blocked. Release stays HOLD.

## Pricing precision follow-up — 2026-12-23

- Added validation of calculated order totals against NUMERIC(12,2) before persistence. Four pricing tests passed.
- Selected offline clean package succeeded with 36 tests, 31 passed, 0 failures/errors and 5 skipped. This excludes security-focused tests and does not establish full regression or live integration results. Release remains HOLD.
- Artifact SHA-256 is `699DC5F55C76903B9011E5FEEF4AE1F36964737965D80E8256F8A671BCD35813`. The JAR is 81,153,289 bytes.

## Dispatch capacity and ETA follow-up — 2026-12-23

- Fixed dispatch capacity queries to exclude delivered and cancelled orders. Offers and acceptance now require a READY order. Added a PostgreSQL regression for capacity released after delivery and cancelled-order rejection. The database test compiled but was skipped without isolated database settings.
- ETA now identifies the estimate as time to restaurant pickup. It returns unavailable after pickup because the order has no verified delivery destination. Added five ETA tests, all passed.
- Selected offline safe-output clean package succeeded with 32 tests, 27 passed, 0 failures/errors and 5 skipped. This is not a full regression result. Artifact SHA-256 is `C7E49CF2987A3EFBE337D2138C39671D4DE49F293514CF493D643B379DEC3FB3`.
- Docker engine access still failed with the missing `dockerDesktopLinuxEngine` pipe. No existing service was changed. Live database, broker and HTTP verification remain outstanding. Release stays **HOLD**.

## Database and delivery follow-up — 2026-12-23

- Added `OutboxPublisherTest` and preserved interruption during publication. The publisher stops its batch after recording the interrupted attempt. Four unit tests passed with test doubles. The latest selected clean package passed 25 of 30 tests with 5 skipped. The JAR is 81,150,158 bytes with SHA-256 `CEBE492CB33788551C19908B02A29660F0A3252D75120CD8B2B3C32CB8E2001F`. The earlier 26-test result below predates these additions.

- Added a V7-to-V8 migration test that preserves a legacy idempotency row and an order concurrency test using real JPA and JDBC transactions. The latter checks same-key replay and changed-payload rejection. Both compiled and skipped because `TOMATO_TEST_JDBC_URL`, `TOMATO_TEST_DB_USER`, and `TOMATO_TEST_DB_PASSWORD` were absent.
- Fixed `DispatchWorker` to wait for retry publication confirmation before acknowledging the original delivery. Failed confirmation requeues it. Malformed and exhausted messages go to the dead-letter path. Five worker unit tests passed using test doubles. Live RabbitMQ behavior remains unverified in this pass.
- The selected business regression and clean package each succeeded with 26 tests, 21 passed, 0 failures, 0 errors, and 5 skipped. Skipped cases were dispatch concurrency, order idempotency concurrency, outbox reliability, and two migration tests. The exact command is in `DEVELOPMENT_LOG.md`.
- Docker engine inspection failed because `//./pipe/dockerDesktopLinuxEngine` was absent. The installed PostgreSQL tools lack PostGIS. No existing services or credentials were changed. A read-only check found no listener on port 8081.
- Security-focused verification, including authentication, authorization, webhook signature handling and Redis rate limiting, was not performed in this pass. The selected regression does not establish a full-suite result. Provider-backed refunds remain blocked because no adapter or provider access is available.
- The [method matrix](docs/engineering-method-matrix.md) lists compiled signatures and class-level test evidence. It does not measure per-method coverage. Release remains **HOLD**.

## Implementation continuation — 2026-12-23
- Added an explicit API error mapping for controller-side authorization exceptions: `AccessDeniedException` returns safe JSON with HTTP 403. `AuthControllerAndErrorsTest` passed 10/10 after this regression was added.
- Final full regression after this change: `mvn '-Dmaven.repo.local=.m2/repository' -Psafe-output test` and `... clean package` both BUILD SUCCESS, 65 tests, 0 failures, 0 errors, 5 skipped (60 passed). Final artifact is 81,149,107 bytes, SHA-256 `C562BD3A9CE0A4F89F14C73ABA508E4CDA6B79042C89E20F4FEAD13EF16847D4`.
- Exact next task: restore Docker Desktop's Linux engine pipe or provide isolated PostgreSQL/Rabbit test variables, then run V1–V8 migrations and concurrent same-key `OrderService.create` against PostgreSQL; execute the Redis Lua limiter against Redis; then verify HTTP behavior from the current artifact using process-scoped runtime credentials. No listener is on 8081 at the latest check.
- Request tracing now accepts/validates `X-Trace-Id`, `X-Correlation-Id`, and `X-Request-Id`, returns all three headers, and restores prior MDC state in a `finally` block. `RequestTraceFilterTest` passed 3/3; live HTTP verification is blocked by no listener on port 8081.
- After request tracing, the actual final commands were `mvn '-Dmaven.repo.local=.m2/repository' -Psafe-output clean compile` (BUILD SUCCESS, 59 production Java files), `... test` (BUILD SUCCESS), and `... clean package` (BUILD SUCCESS). Both test runs recorded 64 tests, 0 failures, 0 errors, 5 skipped (59 passed). Five skips remain the four DB/broker-config integration tests plus Testcontainers migration.
- Added Flyway V8 `order_idempotency_request_hash.sql`. New order idempotency keys store a canonical SHA-256 of restaurant and sorted menu item IDs/quantities; same-key changed payloads are rejected. A PostgreSQL transaction advisory lock serializes concurrent same-key requests before prior lookup/create. Existing rows are kept unchanged and nullable `request_hash` rows retain their legacy replay behavior; their original payload was not stored, so mismatch checks cannot be backfilled safely.
- Order tests: `OrderRequestFingerprintTest` (3 passed) and `OrderServiceIdempotencyTest` (2 passed). Flyway test assertions now expect eight migrations and verify the V8 column. Migration execution cannot be rerun in this pass because Docker is unavailable and no isolated PostgreSQL test variables are present.
- After V8, actual commands: `mvn '-Dmaven.repo.local=.m2/repository' -Psafe-output clean compile` — BUILD SUCCESS (59 production Java files); `... test` — BUILD SUCCESS; `... clean package` — BUILD SUCCESS. Both test executions: 61 tests, 0 failures, 0 errors, 5 skipped (56 passed). Skips: PostgreSQL dispatch concurrency, outbox, payment webhook, isolated-schema migration (missing explicit test DB/broker configuration), and Testcontainers migration (Docker unavailable). New evaluation, rate-limit, order fingerprint and order replay unit tests all passed. Final safe-output JAR: 81,148,642 bytes, SHA-256 `1CB0BD9B5B9B6008CD7CF4C986BA8193E2B527194B8FC08346D6B0BCF45084F4`.
- Fixed `RedisRateLimiter.allow` so increment, missing-TTL repair, and limit comparison run atomically in one Redis Lua script. Validation now rejects blank keys, non-positive limits and invalid windows. Added `RedisRateLimiterTest` (3 tests). A null Redis result fails closed; live Redis script execution is not claimed.
- Fixed evaluation actor location generation at geographic boundaries by clamping generated offsets and rejecting non-finite input coordinates. Expanded `EvaluationActorService` into explicit creation/validation methods and added `EvaluationActorServiceTest` (4 tests) covering default-disabled 404, record creation, token subjects, coordinate limits, and invalid values.
- Regression evidence from root: `mvn '-Dmaven.repo.local=.m2/repository' -Psafe-output clean compile` — BUILD SUCCESS, 58 production sources; `... test` — BUILD SUCCESS, 56 tests, 0 failures/errors, 5 skipped; `... clean package` — BUILD SUCCESS, same 56/0/0/5. Of 56 tests, 51 passed and five were skipped: four integration tests requiring explicit database/broker test configuration and one Testcontainers migration test. The new rate-limit and evaluation tests all ran and passed (7/7). Artifact: `target/release-verification/tomato-live-1.0.0-SNAPSHOT.jar`, 81,144,457 bytes, SHA-256 `B8AD50DD3EC2A2378E2562E6FA0572B5E8FBF878728DB641351F75B47DB53134`.
- One intermediate full test run found a route-test fixture constructing `RedisRateLimiter` with null after constructor validation was added; the fixture was corrected to supply a template and the full suite then passed. The first evaluation test run had an incorrect expected actor count (expected four for three actors); the assertion was corrected and all four tests passed. Neither intermediate failure was suppressed or removed.
- Docker build was attempted but unavailable: `docker build --pull=false -t tomato-live:engineering-ratelimit-20261223 .` failed before build with `open //./pipe/dockerDesktopLinuxEngine: The system cannot find the file specified`. Testcontainers remains skipped; live Redis Lua and Rabbit retry/DLX runtime tests were not run in this phase.
- Added `docs/engineering-completion-audit.md` with an inventory of all 58 production Java files, public/API and important private methods, associated tests and unresolved evidence gaps. Source scan found no TODO/FIXME/placeholder markers. Audit status is not a production-readiness claim.
- The latest read-only port check found no listener on 8081. No app or infrastructure process was started, stopped, or restarted. Refund settlement remains blocked on a provider adapter and credentials. Release remains HOLD.

## Final release blocker closure — 2026-12-22
- Latest full clean package ran from a uniquely named OS temp source copy, avoiding the locked default JAR. With disposable PostgreSQL/PostGIS and RabbitMQ: BUILD SUCCESS; 46 tests, 0 failures, 0 errors, 1 skipped (45 passed). Dispatch, payment, outbox, isolated-schema migration and security/SSE tests ran. The Testcontainers migration remains skipped (`disabledWithoutDocker is true and Docker is not available`); previous Java-client diagnostics recorded HTTP 400/empty Docker info on the Windows named pipe. Verified artifact: `target/tomato-live-release-bbc01bed.jar`.
- The default host JAR remains locked by an unidentified process; no process was terminated. Direct `clean package` and a CLI finalName override both failed at the locked file. A temporary source copy completed clean package safely and copied only a unique artifact to target.
- Availability investigation found no Java/javaw process, historical PID 42780 absent, no listener on 8081, and no discovered `hs_err_pid` JVM crash log. Health timed out. Windows Application event-log query and performance counters were unavailable to the current shell; disk check reported 47.4 GB free. No Tomato host log was present in project root. A later snapshot briefly reported seven Java processes and one 8081 listener, but an immediate follow-up found no listener and both health/OpenAPI timed out; no stable service response or owning process was identified. Most likely state remains that the prior Tomato JVM exited; the exit cause and JAR lock holder are unknown. Runtime secrets were absent from the process environment and `.env` was absent, so no restart was attempted. Original PostgreSQL/Redis/RabbitMQ/backup containers remain running/healthy and untouched.
- Two simultaneous authenticated SSE streams received only their respective customer's READY event. Cross-customer request returned 400, anonymous request 403. Live active-stream gauge showed 1 and returned to 0 after client disconnect and after short-lived signed JWT expiry. Reconnect snapshot was previously verified. Added keepalive comments and admin-only SSE gauge.
- Docker image runtime passed: non-root UID 10001, healthcheck healthy and mapped health HTTP 200. Disposable image container restart under `unless-stopped` returned healthy/HTTP 200. Initial SIGTERM with two SSE streams hung and was killed (exit 137); context-close cleanup and a regression test were added. Retest gave EOF to both authenticated streams; `docker stop --time 30` returned in 1.62 s (exit 143), logs showed graceful completion and JPA/Hikari close, and restart returned healthy/HTTP 200. In-flight HTTP/payment, Rabbit consumer, and pending outbox shutdown remain unverified.
- Opt-in scheduled backup service runs with `unless-stopped`, stores custom-format archives/checksums in persistent `backupdata`, validates archives and applies 14-day retention. Worker-generated archive restored a synthetic user and Flyway v7 into a temporary DB; restore DB and source fixture removed. Archive SHA-256 validated.
- Full disposable PostgreSQL outage run covered order creation, payment webhook, restaurant state transition, outbox insertion, and rider assignment. All five outage-time HTTP requests returned 503. Order creation recovered to exactly one idempotency/order record; payment integrity ended `PLACED|1 payment|1 payment event|1 webhook event`; failed READY left `ACCEPTED|0 outbox`, retry produced `READY|1 outbox`; dispatch retry produced exactly one assignment. The first run exposed `JwtAuthenticationFilter` mapping a user-repository DB failure to 401; fixed it to map `DataAccessException` and `CannotCreateTransactionException` to generic 503 while invalid JWT remains 401. Focused JWT/SSE tests passed 10/10. Machine output: `target/db-outage-report.json`; documented at `docs/evidence/load-sustained-2026-12-22.md`.
- Earlier isolated low-volume sample: 2 workers, 6 end-to-end workflows, 132 requests/3.681 s, 35.86 requests/s, 1.63 orders/s, zero errors/workflow failures, 6/6 delivered with unique assignments. Dispatch READY-to-offer p50 664.38 ms, p95/p99 842.72 ms (n=6); six SSE opens succeeded. This predated later paced profiles and is only functional evidence.
- A 4-worker burst (30 workflows in 6.206 s) completed all orders but found the SSE active gauge remained at 16 after disconnect. Root cause: the unchanged-event keepalive path did not complete terminal orders; `complete()` also did not run cleanup deterministically in the unit harness. Added explicit cleanup before completion and `terminalOrderClosesAnUnchangedSnapshotOnNextPoll` regression coverage. Focused tracking suite: 7/7 passed. Rebuilt image and repeated with controlled pacing for 58.66 s: 30/30 orders delivered, 608 requests, 10.36 requests/s, 0.51 orders/s, zero errors/failures, 30 unique order IDs and idempotency keys; eight concurrent SSE connections opened and active gauge returned to 0 after 12 s. Resource and Redis/Rabbit observations were captured; retained measurements are in `docs/evidence/load-sustained-2026-12-22.md` and `docs/performance-test.md`. This remains a short synthetic profile, not a production capacity benchmark.
- Status labels: paced/burst load and bounded outage integrity `INTEGRATION_TESTED`; SSE terminal cleanup `UNIT_TESTED` and `INTEGRATION_TESTED` (gauge returned to zero on the disposable app); full regression/package `VERIFIED`; current host runtime `BLOCKED` (no listener on 8081); Testcontainers migration `BLOCKED`; provider settlement `BLOCKED`; off-host backup `BLOCKED` (no approved destination/credentials); overload recovery and HTTP/payment/Rabbit/outbox in-flight shutdown `NOT_STARTED`.
- Additional load evidence: 4 workers/150 workflows over 298.685 s completed 150/150 with 3,039 requests, 10.17 req/s, 0.50 orders/s, no errors, unique order IDs/keys, 93 resource samples, and SSE gauge 0 after disconnect. A 5-worker/50-workflow burst completed 50/50 in 8.198 s at 135.04 requests/s and 6.10 orders/s, zero errors, and SSE gauge 0. Both retained in target JSON and summarized in `docs/evidence/load-sustained-2026-12-22.md`. These remain local synthetic tests, not overload/capacity proof.
- Status labels: five-minute load, burst, and DB outage workflow `INTEGRATION_TESTED` (bounded synthetic evidence); JWT dependency mapping `UNIT_TESTED` and `INTEGRATION_TESTED`; final clean package `VERIFIED`; current host runtime `BLOCKED` (no listener and no process-scoped runtime secrets); Testcontainers migration `BLOCKED`; provider refund settlement `BLOCKED`; off-host backup `BLOCKED` (no approved destination/credentials); overload recovery and HTTP/payment/Rabbit/outbox in-flight shutdown `NOT_STARTED`.
- Release recommendation remains HOLD: no production-capacity/overload-recovery evidence, Testcontainers migration run, real refund settlement, complete in-flight shutdown coverage, or extended outage boundary test. Host runtime currently has no port 8081 listener. Backup storage remains local without off-host replication, encryption, monitoring, or alerts.

## Latest verified
- See “Final release blocker closure — 2026-12-22” immediately above for the latest evidence, including the 46-test clean package, five-minute paced load and burst, SSE cleanup, complete five-scenario disposable DB outage exercise, live shutdown, backup/restore, and current host availability blocker.
- Production profile excludes Spring's unused generated in-memory user configuration so it no longer logs a temporary fallback password at startup. This was verified from the final process startup logs; application database-backed login, JWT and role tests remained green.

## Latest checkpoint — payment, refund request, outbox (2026-12-22)
- Source and database test changes are implemented for signed `payment.failed` events and persisted refund requests; see the latest DEVELOPMENT_LOG entry for exact scope and evidence.
- Final `mvn '-Dmaven.repo.local=.m2/repository' clean package`: BUILD SUCCESS; 31 tests, 0 failures, 0 errors, 1 skipped. PostgreSQL temporary-schema payment/refund and outbox tests, dispatch concurrency, and migration schema tests executed. The skipped Testcontainers test remains blocked by Java Docker named-pipe access.
- Outbox integration evidence includes actual RabbitMQ confirm, simulated NACK, returned/unroutable message, actual transport failure, replacement-publisher recovery, and max-retry DEAD transition. Recovery is a simulated replacement publisher in the same test process, not a separately killed/restarted application process.
- Migration V7 was applied by the packaged application to the existing database; the existing volume was preserved.
- Actual process restart recovery verified: a synthetic event was inserted only after Tomato stopped (`PENDING:0`); after starting the JAR again, health returned 200 and outbox state became `PUBLISHED:1`. Test row was deleted.
- SSE now bounds connection lifetime by verified JWT expiration, emits a fresh owner-scoped snapshot on reconnect, and suppresses repeated events with an unchanged stable event ID. Unit tests cover foreign-owner rejection, reconnect snapshot setup, and expired-token timeout. Live authenticated cross-customer delivery isolation, client-disconnect cleanup, and persisted replay of intermediate events remain unverified.
- Refund endpoint creates an idempotent, audited `REQUESTED` refund record and enforces amount bounds. A provider-neutral gateway port is defined and contract-tested, but no adapter or credentials exist; no refund settlement or actual fund movement is implemented or verified. Do not claim production readiness.

## Reliability additions
- RabbitMQ durable direct exchanges, main/retry/dead queues, persistent delivery, manual ack, 5-second retry queue and max 3 retries before DLX.
- Dispatch service serializes offer creation by locking order row and refuses another active offer.
- Added logstash JSON encoder and logback-spring config with MDC fields and service custom field. Sensitive values are not explicitly logged by request filter.
- Corrected application.yml Rabbit publisher confirm properties from app subtree to spring.rabbitmq.

## Remaining blockers/risks
- RabbitMQ outbox integration was run against the live broker; actual process restart recovery was verified. Exactly-once publication is not claimed; the design is at-least-once and consumers must remain idempotent.
- Testcontainers Java Docker discovery still fails with HTTP 400 despite Docker CLI and Compose services working; its migration test is skipped, while the separate PostgreSQL isolated-schema migration integration test passes.
- Live authenticated SSE cross-customer isolation and disconnect cleanup are not verified; reconnect currently restores latest state by snapshot rather than replaying all historical events.
- Refund gateway interface is present, but no real provider adapter, credentials, settlement, or reconciliation execution exists.
- Do not claim production readiness while the above items remain open.

## Pre-production release decision — 2026-12-22
- Recommendation: HOLD; not production-ready. Security and core workflow checks have useful evidence, but release blockers remain: no performance/load metrics, no live stream disconnect/leakage proof, Testcontainers Docker discovery failure, no real refund provider/settlement, and no database-unavailability recovery drill. Container image was built but not runtime-verified.
- Backup/restore was verified without resetting the existing database or volume. Operational backup scheduling, retention, encryption and restore automation remain deployment work.
- See the latest DEVELOPMENT_LOG section for command results, temporary fixture handling, deployment changes, and precise evidence.
- The first detached relaunch (PID 4220) returned successful HTTP checks but later stopped responding to sandboxed HTTP. It was replaced after verifying the exact PID and command line. Current tracked foreground process PID 14656 passed health and OpenAPI checks from its matching elevated Windows context.

## 2026-12-22 — Java 21 and startup verification
- Verified installed JDK `C:\Program Files\Java\jdk-21.0.12`: `bin\java.exe` and `bin\javac.exe` exist; Java and javac report 21.0.12; JVM architecture is amd64.
- Corrected user `JAVA_HOME` from invalid `C:\All Software\Java\jdk-21` to `C:\Program Files\Java\jdk-21.0.12`; removed the invalid Java bin entry from the user PATH and retained one `%JAVA_HOME%\bin` entry. Verified Maven 3.9.12 uses Java 21.0.12.
- `mvn clean install` completed successfully with 10 tests passing (0 failures/errors/skips) after running with the required permission to access the existing Maven cache. The first unprivileged attempt failed at install because that cache was not writable.
- `docker compose up -d` failed: Docker Desktop Linux engine named pipe `//./pipe/dockerDesktopLinuxEngine` was not present.
- Spring Boot 3.5.3 launch reached application initialization but exited during Flyway database connection: PostgreSQL rejected password for user `tomato`. Therefore the application did not start serving HTTP; configured port is 8080 (`PORT` override supported), and `/actuator/health` / `/docs` were not verified.

## 2026-12-22 — PostgreSQL authentication and startup follow-up
- Inspected Compose/Spring configuration without logging secret values. Compose database is `tomato` / `tomato`, with the password sourced from Compose; Spring uses `DATABASE_URL`, `DATABASE_USERNAME`, and `DATABASE_PASSWORD` placeholders. No project `.env` exists and no Flyway-specific datasource credentials are configured.
- Confirmed the healthy container accepts its resolved password from inside the container and from Windows TCP when mapped to host port 5433. Root cause for the original host failure: Windows native PostgreSQL PID 6024 owned host port 5432, so host app connections reached that service rather than the Compose container.
- Changed Compose PostgreSQL host mapping from 5432 to 5433 and Spring/.env.example default JDBC URL accordingly. Recreated only the PostgreSQL container; the named `pgdata` volume was preserved. Container returned healthy and host `psql` authenticated on 5433.
- A forward-only Flyway V6 migration converts `refresh_tokens.token_hash` from CHAR(64) to VARCHAR(64), matching the entity mapping and preserving rows. This was identified after Flyway succeeded and Hibernate validation exposed the mismatch.
- `mvn clean install` succeeded after V6: 10 tests passed, 0 failures/errors/skips. Spring connected to PostgreSQL and initialized JPA, then failed because unrelated Eclipse Tomcat PID 11840 already owns port 8080. `/actuator/health` on that process returned 404. Tomato has not yet passed HTTP verification.
- Remaining: run Tomato on 8081 with the resolved Postgres and RabbitMQ credentials held process-scoped, then verify `/actuator/health` and `/docs`. The approval reviewer rejected persisting `DATABASE_PASSWORD` in the Windows user environment. Later elevation attempts were blocked by the reviewer usage limit, so Docker inspect and the final startup retry are currently blocked. No database role password was changed and no volume was deleted.

## 2026-12-22 — Tomato started on port 8081
- Inspected AGENTS.md, current application.yml, .env.example and Compose configuration. No .env or .gitignore existed. Windows host JDBC URL is `jdbc:postgresql://localhost:5433/tomato`; container runs at service port 5432. Spring accepts DATABASE_URL override. No profile-specific application config was present.
- Read container status/ports: PostgreSQL healthy at host 5433, Redis healthy at 6379, RabbitMQ healthy at 5672/15672. Resolved credentials were injected into the startup process environment only; no credential value was printed or persisted.
- Started with `mvn org.springframework.boot:spring-boot-maven-plugin:3.5.3:run`, environment `SERVER_PORT=8081`, `DATABASE_URL=jdbc:postgresql://localhost:5433/tomato` and process-scoped credentials sourced from the running containers. Spring logged startup completion on 8081.
- Flyway validated 6 migrations and reported schema version 6 current; JPA initialized. RabbitMQ connection established. Read-only infrastructure probes: PostgreSQL `pg_isready` accepting, Redis `PONG`, RabbitMQ diagnostics ping succeeded. Actuator aggregate health returned HTTP 200 `{"status":"UP"}`; port 8081 listener present.
- Swagger `/docs` returned 302 to `/swagger-ui/index.html`; UI returned 200; `/v3/api-docs` returned 200. Unauthenticated `/api/auth/me` returned 403 as expected. A no-write login attempt at `/api/auth/login` returned 403 unexpectedly; auth API is NOT considered verified. Eval actors probe returned 403 and created no records (evaluation disabled by default).
- Ran `mvn test`: BUILD SUCCESS, 10 tests passed, 0 failures/errors/skips. Inspection found no Testcontainers/SpringBoot integration or concurrency test classes. Rabbit retry/DLX, Redis GEO behavior, dispatch races and full order workflow remain unverified.
- Added `.gitignore` for `.env`, target, local Maven cache, logs and IDE files. No credentials were written to files. Startup process remains active in the current command session.

## 2026-12-22 continued — migration test and API smoke follow-up
- Added `PostgreSqlMigrationIntegrationTest`, which uses an isolated PostGIS Testcontainer to run all six Flyway migrations and assert V6 stores the token hash as VARCHAR(64). No production/local volume is mounted.
- First test compile exposed the Flyway `MigrateResult` field name (`migrationsExecuted`); corrected the assertion to the actual API and recompiled.
- `mvn test` result after the change: 11 tests discovered, 10 passed, 0 failures/errors, 1 skipped. The integration test is skipped because Testcontainers cannot find a valid Docker environment (`docker_engine` named-pipe access/configuration); approved Docker CLI inspection/health commands remain functional. The skipped test is not counted as integration verification.
- HTTP smoke detail: `/api/auth/login` returned 403 for a valid-shaped nonexistent-account request, which is unexpected for the configured public endpoint. No actor/account was created. Authentication endpoint behavior remains a defect to investigate. `/api/auth/me` returned 403 without credentials as expected; eval actors remained protected/disabled.
- App remains running on 8081; health 200 UP, Swagger UI/OpenAPI 200. App start validated Flyway schema version 6 and connected RabbitMQ. Full order workflow, Redis GEO rider update, dispatch reliability/concurrency tests and Rabbit retry/DLX tests remain outstanding.

## 2026-12-22 continued — final startup recheck
- After the test run, port 8081 remained listening. Repeat HTTP checks: actuator health HTTP 200 with `{"status":"UP"}`, Swagger UI HTTP 200, OpenAPI JSON HTTP 200.
- Latest full unit/integration-attempt suite: 11 tests, 10 pass, 0 failures, 0 errors, 1 skipped (Testcontainers Docker provider could not access its named pipe). This is not a successful PostgreSQL Testcontainers run.
- The attempted focused MVC auth security test did not reach assertions within the run and was removed; no existing tests were removed. Live `/api/auth/login` 403 remains unresolved and must be investigated before marking auth API verification complete.

## 2026-12-22 — Login security investigation and verification
- Inspected `AGENTS.md`, status/log, security configuration, authentication controller/service/DTOs, JWT filter, exception advice and tests.
- Root cause of login HTTP 403: `/api/auth/login` was already explicitly `permitAll`; authentication service threw an uncaught `IllegalArgumentException`. Spring's error dispatch to `/error` then hit the authenticated catch-all rule and was denied. This was not CSRF or a role requirement.
- Added a dedicated invalid-credentials exception and safe API exception mappings: wrong credentials and invalid refresh tokens -> 401; invalid/malformed bodies -> 400; `ResponseStatusException` preserves its status. Added only `/api/auth/logout` to the public matcher so refresh-token logout can execute; all role and bearer-token enforcement remains.
- Auth tests cover success response contract, bad credentials, invalid refresh, missing/malformed body, refresh rotation/reuse, logout/revocation, JWT validity/expiry/malformed cases. Customer HTTP flow verified: register 201, login 200, `/me` 200, wrong password 401, refresh rotated, old token 401, logout 204, revoked token 401; temporary actor was cleaned up. Restaurant/rider ownership and wrong-role routes verified (200 for owner, 403 for wrong role); invalid JWT -> 401; non-admin admin endpoint -> 403. Admin authorized route returned its expected resource-not-found 404.
- Live rider location test: valid location 200, stale timestamp 400, Redis GEO membership observed, fixture and GEO key cleaned up.
- RabbitMQ runtime check observed durable main/retry/dead topology; a uniquely marked poison message routed through retry to dead queue and was removed after inspection. No production message was removed.
- Added a PostgreSQL migration integration test which creates/drops only a random temporary schema on the existing DB. It ran V1–V6 and verified the token hash column type. Existing database/schema/volume remained intact.
- `mvn '-Dmaven.repo.local=.m2/repository' package` (JDK 21 process-scoped, isolated PostgreSQL migration test enabled) completed BUILD SUCCESS: 25 tests, 0 failures, 0 errors, 1 skipped; executable JAR repackaged. The skipped test is the Testcontainers migration test.
- Testcontainers remains BLOCKED: Java client saw Docker API `BadRequestException` against the named pipe despite Docker CLI access. No permissions were bypassed. The separate real-PostgreSQL isolated-schema integration test passed.
- Current requirement status: authentication core/API = VERIFIED for tested flows; migration integration = INTEGRATION_TESTED; Redis location path = INTEGRATION_TESTED; Rabbit retry/DLX poison routing = INTEGRATION_TESTED. Full order/payment transaction workflow, DB-backed dispatch race/capacity tests, outbox publisher failure/restart, SSE live stream, and support API end-to-end remain IN_PROGRESS/NOT VERIFIED.
- Follow-up payment integrity phase: added `PaymentWebhookPostgresIntegrationTest`. Against a disposable schema it verifies a valid event changes `PENDING_PAYMENT` to `PLACED` once, a duplicate event is ignored, an amount mismatch leaves the order pending and records no event, and a database constraint failure rolls back the webhook event and state transition.
- The focused PostgreSQL payment test passed: 1 test, 0 failures/errors/skips. Final `mvn '-Dmaven.repo.local=.m2/repository' clean package` passed with 26 tests, 0 failures/errors, 1 skipped; both isolated-schema integration tests passed, while the Testcontainers test remained skipped due the Docker named-pipe provider failure described above.
- Post-package runtime recheck: `GET http://localhost:8081/actuator/health` timed out and no listener was present on 8081. The earlier verified runtime evidence remains historical; Tomato is NOT currently verified as running. A new launch needs the existing process-only infrastructure credentials injected again.

## 2026-12-22 — Production readiness continuation
- Inspected current project docs, Java source, test classes and runtime configuration. Docker Compose read-only status showed PostgreSQL, Redis and RabbitMQ all healthy; read-only probes returned PostgreSQL accepting connections, Redis `PONG`, and RabbitMQ diagnostics ping success.
- A first `mvn spring-boot:run` reached Flyway/JPA startup but reported port 8081 in use. Read-only process inspection identified the owner as the existing Tomato Java process; it was not an unrelated service. Replaced that confirmed Tomato process with the newly packaged JAR after the security fix. Current packaged Tomato process is listening on port 8081.
- Fixed public registration accepting `RESTAURANT`/`RIDER` roles without creating their subtype records. Public registration is now customer-only; other roles remain created only through the evaluation actor path when enabled. Added regression test rejecting restaurant, rider and admin registration.
- Final `mvn '-Dmaven.repo.local=.m2/repository' clean package`: BUILD SUCCESS, 27 tests, 0 failures, 0 errors, 1 skipped. Payment and migration isolated-schema PostgreSQL tests passed; the Testcontainers test remains skipped because its Java Docker named-pipe API probe returns HTTP 400.
- Live HTTP after restarting the packaged JAR: `/actuator/health` 200; `/v3/api-docs` 200; unauthenticated `/api/auth/me` 403; public ADMIN signup 400 `INVALID_REQUEST`; unsigned payment webhook 401; unauthenticated order list 403. The autogenerated Spring development password auto-configuration was excluded for this launch to avoid logging an unused generated credential; this does not replace the application's JWT filter or route authorization.
- Runtime limitations remain: full temporary order lifecycle and successful signed webhook have not been exercised over HTTP; rejection/refund semantics are not implemented as a payment/refund provider flow; database concurrency tests for dispatch/capacity and outbox crash recovery remain absent; SSE client event delivery and support API end-to-end remain unverified; Rabbit runtime poison retry was checked earlier but publisher-confirm/recovery behavior is not fully integration-tested. Do not mark these VERIFIED.
- Safe startup from PowerShell (provide credentials in process environment from an approved secret source; do not persist or print them): `docker compose up -d`; set `JAVA_HOME` to the verified JDK 21 root; set `DATABASE_URL=jdbc:postgresql://localhost:5433/tomato`, `DATABASE_USERNAME`, `DATABASE_PASSWORD`, `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD`, `PORT=8081`, and `SPRING_AUTOCONFIGURE_EXCLUDE=org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration`; then run `java -jar target/tomato-live-1.0.0-SNAPSHOT.jar`. Verified routes are `/actuator/health`, `/docs`, and `/v3/api-docs`.

## 2026-12-22 — End-to-end production verification continuation
- Corrected customer registration persistence: customer users now receive their required `customers` row in the same transaction. The live order flow exposed the missing foreign-key row. Added `CustomerEntity`/`CustomerRepository` and a registration regression test.
- Corrected order persistence ordering: `OrderService.create` now uses `saveAndFlush` before JDBC inserts order items; live traces had shown `order_items_order_id_fkey` failure because the JPA insert was still queued. Added safe HTTP 409 handling for remaining database integrity conflicts.
- Added actor-specific order transition enforcement. Customers may cancel only unpaid pending orders; restaurants may accept/ready and may cancel only before payment; assigned riders may mark pickup/delivery. Paid cancellation returns a safe validation error because no refund provider workflow exists.
- Live temporary-fixture workflow completed against the packaged app: customer registration/login, restaurant menu setup, rider location, order creation, timestamped HMAC-SHA256 payment (`PROCESSED`), duplicate event (`DUPLICATE`), restaurant `ACCEPTED -> READY`, asynchronous RabbitMQ offer, rider acceptance, rider `PICKED_UP -> DELIVERED`, customer final read `DELIVERED`, and support response grounded in `DELIVERED`. Temporary DB and Redis fixtures were removed.
- Webhook negative checks: invalid signature -> 401; validly signed `payment.failed` -> 400 `INVALID_REQUEST` (event failure handling not implemented). Existing PostgreSQL integration test proves amount mismatch leaves order pending, duplicate webhook idempotency, and transaction rollback on a constraint failure. Refund behavior is NOT_IMPLEMENTED.
- Added `DispatchConcurrencyPostgresIntegrationTest` using real PostgreSQL row locks in a unique temporary schema. It passed: concurrent duplicate offer requests produced one active offer; two simultaneous accept attempts against rider capacity 1 resulted in one assignment; expiry/retry advanced to the next rider; duplicate offer creation for the assigned order was rejected. Focused test: 1 passed, 0 failed/errors/skips.
- SSE runtime check against a temporary paid order: authenticated stream returned `text/event-stream`, emitted `event:snapshot`, then emitted `event:order-update` after restaurant status changed. Unauthenticated tracking returned 403. Temporary fixtures were removed. Reconnect semantics and cross-customer ownership denial were not fully verified.
- Final `mvn '-Dmaven.repo.local=.m2/repository' clean package`: BUILD SUCCESS, 30 tests, 29 passed, 0 failures, 0 errors, 1 skipped. Both PostgreSQL migration/payment and dispatch concurrency schema tests passed. Testcontainers test remains skipped because Java Docker pipe discovery returns HTTP 400.
- Final packaged app is running on port 8081. `GET /actuator/health` -> 200 `{"status":"UP"}`; `/v3/api-docs` -> 200. PostgreSQL, Redis and RabbitMQ health probes succeeded.
- Outbox success path is evidenced by the READY transition resulting in a RabbitMQ-delivered rider offer. Publisher-failure recovery/restart, repeated Rabbit delivery against an existing assignment, publisher confirm failure, and DLQ recovery are not covered by the current automated integration test. Do not mark outbox recovery VERIFIED.
- Remaining production gaps: payment failure/refund provider support; outbox publisher failure/recovery test; Rabbit retry/DLX automated integration coverage; cross-user SSE ownership and reconnect tests; payment/order concurrent duplicate HTTP delivery test. Testcontainers remains BLOCKED by Docker Java client pipe access.

## Host recovery checkpoint — 2026-12-22T17:41Z
- Read-only elevated Windows diagnostics identified PID 42780 (`java.exe`, Java 21.0.12, owner `AIXIIIVI\visha`, parent PID 42192) listening on both IPv4 and IPv6 port 8081. Its command line references `target/tomato-live-1.0.0-SNAPSHOT.jar`; no process was stopped or modified. The process start time precedes the on-disk default JAR's last-write time, so the bytes currently on disk cannot be assumed to match the image loaded by that process.
- Port 8081 is responding: three `/actuator/health` checks returned HTTP 200; `/v3/api-docs` returned HTTP 200. Runtime contract checks returned HTTP 403 for `/docs`, `/swagger-ui/index.html`, a login request for a deliberately nonexistent account, and unauthenticated `/api/auth/me`. The latter is an expected denial; the docs and login results conflict with the current source's public route matchers and invalid-credential 401 mapping. No successful authenticated login or protected request is claimed. No account was created.
- The current shell has no process-scoped application secrets. Compose containers were visible only from the approved elevated Docker context and remained running: PostgreSQL, Redis and RabbitMQ healthy; backup worker up. No container was restarted or changed.
- The locked-file check failed on exclusive read. Restart Manager returned Win32 error 29 (“The system cannot write to the specified device”); `openfiles /query` reports local handle tracking is disabled and then access denied. No Sysinternals Handle utility was found in the checked standard locations. Thus PID 42780 is the confirmed 8081 app process and references the JAR path, but Windows did not provide definitive handle ownership evidence.
- The preserved unique release artifact `target/tomato-live-release-bbc01bed.jar` is 81,142,720 bytes; SHA-256 `9F4111D3F66A5A15D519B1D7AB12BF49423D71DEB74A31C279B56CC620040A91`. It was not overwritten. The default JAR remains untouched. Latest source-copy package evidence remains 45 passed / 1 skipped, 0 failures/errors.
- Release remains HOLD. The host listener is alive but public login/Swagger runtime checks are not aligned with the current source contract, and the existing process must not be terminated under the current instruction. Replacement on 8081 requires explicit user authorization to stop exactly PID 42780; runtime authentication also needs a controlled account/approved secret-injection path. Do not print or persist runtime secret values.

## Full root-project build and release verification — 2026-12-22 (continued)
- Added an opt-in Maven `safe-output` profile in `pom.xml` that directs `target/` outputs to `target/release-verification/`. Default build output is unchanged. This let Maven run from the actual project root without cleaning or overwriting the default JAR used by the port 8081 process.
- Actual root commands: `mvn '-Dmaven.repo.local=.m2/repository' -Psafe-output clean compile` — BUILD SUCCESS, 58 Java sources; `... test-compile` — BUILD SUCCESS, 18 test sources; `... test` — BUILD SUCCESS, 46 tests, 0 failures, 0 errors, 5 skipped; `... package` — BUILD SUCCESS, 46 tests, 0 failures, 0 errors, 5 skipped. The five skips were three database tests without isolated test variables, the RabbitMQ outbox test without its broker variables, and Testcontainers migration because Java Docker discovery failed.
- Root-project PostgreSQL regression against a fresh no-volume PostgreSQL/PostGIS 16.4 container: BUILD SUCCESS, 46 tests, 44 passed, 0 failures/errors, 2 skipped. Dispatch concurrency and payment webhook tests applied V1–V7 in disposable schemas and passed; PostgreSQL schema migration integration passed. Outbox test was skipped because a disposable RabbitMQ container failed to start; Testcontainers migration was skipped. The exact disposable PostgreSQL container was removed, and existing Compose containers were untouched.
- Host `mvn ... -Psafe-output install` first failed resolving `maven-install-plugin:3.1.4` with `UnknownHostException` for `repo.maven.apache.org`. Maven Central did resolve inside Docker. Ran Maven `install` in a temporary Maven 3.9.12 / Java 21 container mounted to this same project root and `.m2/repository`: BUILD SUCCESS, 46 tests, 0 failures/errors, 5 skipped; artifact installed into the project-local repository. Then verified host Maven offline: `mvn -o '-Dmaven.repo.local=.m2/repository' -Psafe-output install` — BUILD SUCCESS, same 46/0/0/5 result. This resolved the install-plugin cache blocker without changing global Maven configuration.
- Docker image build: `docker build --pull=false -t tomato-live:host-validation-20261222 .` — BUILD SUCCESS. Image ID `sha256:ebd39af58965122a0d9fb4692ad457098150aacbeccc3aa7d88a8cb4db0a0de0`, reported size 189,178,198 bytes, configured runtime user `10001:10001`, and actuator healthcheck. Dockerfile's internal Maven package also succeeded with 46 tests and 5 skips. The newly tagged image was not started; image runtime health is not claimed from this build alone.
- Isolated RabbitMQ test setup was attempted more than once. RabbitMQ logged `Error when reading /var/lib/rabbitmq/.erlang.cookie: eacces` when launched alongside the disposable PostgreSQL container (including with a private tmpfs); those exact temporary containers were removed. A standalone disposable RabbitMQ diagnostic did start and `rabbitmq-diagnostics -q ping` succeeded, but it did not establish the combined outbox test environment. Outbox integration remains not rerun in this root build. Existing RabbitMQ was not changed.
- Testcontainers still cannot discover Docker from host Java (`AccessDeniedException` / `DOCKER_HOST npipe:////./pipe/docker_engine is not listening`); inside the Docker build no Docker socket was available. The test was not deleted or force-passed.
- Existing host app was not changed. PID 42780 still owns 8081 when last checked; health and OpenAPI returned 200, while `/docs`, Swagger UI index, and login returned 403. Source currently permits these public routes. No authenticated login was verified. The user has not authorized stopping this process; do not stop it or replace its listener until explicit authorization arrives.
- Added `SecurityRouteAuthorizationTest` with three focused HTTP security checks: public login reaches the auth service without CSRF, public docs routes are not rejected by the security filter chain, and unauthenticated `/api/auth/me` remains denied. The complete Docker BuildKit record `q9o7wfg0lrzaas4nz14fm4rzi` for `docker build --pull=false -t tomato-live:host-validation-20261222c .` shows Dockerfile `mvn clean package` BUILD SUCCESS: 49 tests, 0 failures, 0 errors, 5 skipped. The new route suite was 3/3 passed. The 5 skips are the four environment-gated PostgreSQL/Rabbit integration classes and Testcontainers migration; these were not represented as passing. Image digest `sha256:716099f4daea492d9bc68f31bcc69ff7f8569dfdb114206796234b65a818b04f`, configured user `10001:10001`. Image was built, not started.
- The prior host Surefire run could not be treated as final after adding the route test: it terminated with Windows native-memory/pagefile error 1455 and left a Surefire report with three test errors from the failed JVM attempt. The route test was then run in the successful Docker Maven package and passed 3/3. The host Surefire report is stale relative to that successful Docker build. Exact generated `hs_err_pid39348.log` and `replay_pid39348.log` files were removed after confirming their names and timestamps matched this failed test attempt.
- The release-verification JAR checksum recorded earlier (`3984A3ACB5C6DDD83B718AF3883AE5F1C09C70720CF379B974457DDE7ECDFFD3`) belongs to the earlier root `install`, before the new route test was added. It is not the artifact from the latest Docker build. The Docker build's packaged artifact is inside the built image and was not extracted to overwrite the host's locked default JAR.
- Release remains HOLD. The active 8081 listener is still PID 42780 and was left untouched; health and OpenAPI return 200, but docs and login requests made against that older process returned 403. No successful authenticated login or protected request is verified against it. The user has not authorized stopping this process, so replacement/restart remains blocked. Testcontainers remains unavailable to Java due named-pipe access. Outbox/Rabbit integration is currently skipped in the latest Docker package due absent broker test variables; Rabbit retry and dead-letter integration is not newly verified here.

## Current business verification checkpoint

RELEASE HOLD. See [requirement traceability](docs/TOMATO_LIVE_REQUIREMENT_TRACEABILITY.md) and [acceptance checkpoint](docs/TOMATO_LIVE_FINAL_ACCEPTANCE_REPORT.md). The root problem statement and original M/G label definitions were unavailable. Support now uses the existing ETA calculation when available, and the load runner checks order replay. Selected Maven tests and package passed with 43 tests; three Python tests passed. Full regression and authenticated load acceptance remain unverified.

## Load measurement follow-up

RELEASE HOLD. The isolated workflow runner now checks historical assignment overlap, including completed orders. Eight Python unit tests passed. The SQL query and the two load scenarios have not been live-verified. The original specification remains unavailable at the repository root. See [acceptance checkpoint](docs/TOMATO_LIVE_FINAL_ACCEPTANCE_REPORT.md).

## Isolated business verification follow-up

RELEASE HOLD. The root `PROBLEM_STATEMENT.md` was still absent in the visible workspace, so the original requirement comparison remains blocked. The isolated business suite passed 10 tests, the capacity query passed with temporary PostgreSQL fixtures, and 43 selected business tests passed in both test and package runs. Ten Python tests passed. Full Maven regression and authenticated load scenarios remain unverified. See [acceptance](docs/TOMATO_LIVE_FINAL_ACCEPTANCE_REPORT.md) and [traceability](docs/TOMATO_LIVE_REQUIREMENT_TRACEABILITY.md).

## Support and deployment verification

RELEASE HOLD. The root `PROBLEM_STATEMENT.md` is still absent. The isolated business suite passed 11 tests, including the new PostgreSQL support lookup and missing-provider test. A local image was assembled successfully with Maven tests omitted from image assembly and business tests run separately. The opt-in Compose application configuration passed validation. Runtime startup and authenticated workflows were not tested. See [acceptance](docs/TOMATO_LIVE_FINAL_ACCEPTANCE_REPORT.md).
