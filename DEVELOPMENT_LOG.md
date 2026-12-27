## Tracking snapshot verification — 2026-12-26

- `OrderTrackingController.snapshot` now includes fresh persisted rider location and ETA in the initial snapshot as well as subsequent updates. Missing or stale data remains unavailable.
- `mvn -o '-Dmaven.repo.local=.m2/repository' '-Dtest=TrackingSnapshotTest,EtaServiceTest' test` passed 10 tests, 0 failures, 0 errors, 0 skipped.
- `.\scripts\test-isolated-database.ps1 -EtaOnly` exited 0: 2 PostgreSQL tests passed, 0 skipped. Both applied V1–V13 to isolated schemas. The new test checked fresh location/ETA and stale-location omission in the snapshot.
- A fresh source copy under `target/verification-ccccebb0856645ea9d00ecd972e0df2f` passed `mvn -o "-Dmaven.repo.local=<project>/.m2/repository" '-Dtest=TrackingSnapshotTest,EtaServiceTest' package` with 10 passed.
- These checks do not establish live SSE delivery. Authenticated HTTP workflows, both load scenarios, live webhook verification and rate limiting remain blocked or unverified. No authentication or security code was changed. Release remains HOLD.
# Development Log — Tomato Live

## Moving rider dispatch workload — 2026-12-27

- Changed `DispatchWorkloadPostgresIntegrationTest` from alternating two nearly identical coordinates to a deterministic circular movement path. The rider worker publishes 100 rider locations every five seconds through the real Redis/PostgreSQL location service.
- `& .\scripts\test-isolated-database.ps1 -DispatchWorkloadOnly` passed 1 test, 0 failures/errors/skips against disposable PostgreSQL, Redis and RabbitMQ. Scenario A completed 300/300 in 119.68 s, 2.51/s, dispatch p50/p95/p99 34.33/52.99/56.91 ms. Scenario B completed 200/200 in 19.96 s, 10.02/s, p50/p95/p99 38.45/64.95/76.15 ms. Both observed zero duplicate assignments and zero capacity violations.
- Output: `target/dispatch-workload-continuous-movement.log` and `target/dispatch-workload.json`. Orders were inserted directly in READY state and immediately delivered after assignment. This measures dispatch under moving-location load; it is not HTTP lifecycle or sustained daily-capacity evidence.

## Local verification phase — 2026-12-27

- Confirmed `main` at `a43bf6b`; preserved the pre-existing local modifications.
- Reran `& .\scripts\test-isolated-database.ps1 -CoreBusinessOnly`: 10/10 passed with zero failures, errors or skips. Output: `target/local-phase-core-integration.log`.
- The latest fresh source image evidence is `target/final-10pm-build.log` (66 selected business tests passed) and `target/final-10pm-integration.log` (production-profile isolated startup, 14 migrations, health/docs/OpenAPI HTTP 200).
- Full Maven regression, authenticated HTTP/SSE, security checks, full HTTP loads, sustained capacity and external deployment remain unverified or blocked. Release HOLD.

## 10 PM release execution — 2026-12-27

- Git baseline was `a43bf6b` on `main`, with a clean working tree before the Compose and documentation changes.
- `& .\scripts\build-offline-image.ps1` succeeded: 66 selected tests passed, 0 failures/errors/skips. Image `tomato-live:offline-verify-be4ec7e9994c40d0a9c1420d687ca502`; log `target/final-10pm-build.log`.
- `& .\scripts\test-isolated-database.ps1 -CoreBusinessOnly` passed 10 tests, 0 failures/errors/skips. Log `target/final-10pm-integration.log`.
- `-StartupOnly -ApplicationImage` on that image logged startup and 14 migrations, with health UP/200 and docs/OpenAPI 200.
- Added the optional `TOMATO_IMAGE` Compose override and app-only handoff instructions. `docker compose -f docker-compose.yml -f compose.app.yml config --no-interpolate --quiet` exited 0.
- OCI CLI was unavailable on PATH; Docker contexts were `default` and `desktop-linux`. No external VM target or public URL was supplied. No production rollout occurred. Full regression, authenticated HTTP/SSE, security testing, HTTP loads and sustained capacity remain unverified. Release HOLD.

## Final release execution — 2026-12-27

- Rebuilt current source with `& .\scripts\build-offline-image.ps1`. Cold Docker build passed 66 selected business tests with 0 failures/errors/skips. Log: `target/final-offline-build.log`.
- Started `tomato-live:offline-verify-79a7e58134fe4227b4e558252de8b7da` using the isolated production-profile startup runner. Exit 0; 14 migrations applied, health UP/200, docs and OpenAPI 200.
- Reviewed the local deployment runbook and Compose files. No external production target or public URL was provided. No external deployment occurred.
- The full Maven suite, security-focused tests, authenticated HTTP workflows, live SSE and HTTP load/sustained capacity were not executed. Release HOLD.

## Offline source build — 2026-12-27

- Added `Dockerfile.offline` and `scripts/build-offline-image.ps1` to build current source using the local Maven repository, pinned Java 21 base images and selected business tests. The runtime uses the pinned image's existing curl.
- `docker build --no-cache --network=none --pull=false --build-context 'maven-cache=.m2/repository' ... -f Dockerfile.offline` passed after correcting a mistyped base digest. `target/offline-cold-build.log` reports 66 passed and BUILD SUCCESS. The reusable script also built successfully; see `target/offline-build-script.log`.
- `& .\scripts\test-isolated-database.ps1 -StartupOnly -ApplicationImage 'tomato-live:cold-verify-81cb49abd3ab4e2893227ffcfd359cbd'` exited 0. Production-profile startup logged, 14 migrations applied and health/docs/OpenAPI returned 200.
- The standard online build had failed on compiler-plugin dependency resolution. No full Maven suite, security tests, authenticated HTTP workflow, HTTP load or sustained capacity test was executed. No external deployment occurred. Release HOLD.

## Tracking publication follow-up — 2026-12-27

- `OrderTrackingController.snapshot` now reports the order's persisted `updatedAt`. The new timestamp test initially failed, then passed after the fix.
- Added `TrackingPublicationTest` for changed location/ETA, terminal status and cleanup after a failed send. An initial run hung after a Mockito agent warning and was interrupted. Replacing mocks with lightweight test doubles passed 15 selected tracking tests. The cause of the hang was not established.
- Selected offline Maven package passed 64 tests. `-EtaOnly` passed 2 PostgreSQL tests. Logs: `target/tracking-final-package.log`, `target/tracking-events-fixed.log`, `target/tracking-postgres-final.log`.
- Fresh Docker build failed resolving Maven compiler-plugin dependencies; see `target/tracking-image-build.log`. A local runtime image built from the verified JAR and prior runtime image succeeded offline. `-StartupOnly -ApplicationImage 'tomato-live:tracking-runtime-6e5fd4842a3b4fd8b74348a2c716a757'` logged startup, 14 migrations and HTTP 200 health/docs/OpenAPI.
- Full regression and authenticated, security and sustained-capacity acceptance were not run. No external deployment occurred. Release HOLD.

## Queued dispatch workload — 2026-12-27

- Offline Maven `-Dtest=OrderTransitionErrorTest,RequestTraceFilterTest test` passed 4 tests, 0 failures/errors/skips; output is in `target/business-extra-tests.log`.

- Built local image `tomato-live:isolated-verify-59db59a0f5784e15834f59db0b3092a5` using the Dockerfile with a temporary build-stage business-test selection. Build output reports 59 passed and BUILD SUCCESS in `target/business-image-build.log`.
- Added `-ApplicationImage` to the isolated startup runner. `& .\scripts\test-isolated-database.ps1 -StartupOnly -ApplicationImage 'tomato-live:isolated-verify-59db59a0f5784e15834f59db0b3092a5'` exited 0: production-profile container startup logged, 14 migrations applied, health UP, docs and OpenAPI HTTP 200. No external deployment occurred.

- Added an opt-in isolated dispatch workload test and runner switch. It uses actual PostgreSQL, Redis location updates, RabbitMQ, the outbox publisher and dispatch worker. Orders are seeded directly in READY and rider acceptance is followed immediately by delivery in the test fixture.
- `& .\scripts\test-isolated-database.ps1 -DispatchWorkloadOnly` exited 0 twice. The final run checked load under the rider lock and verified 500 assignments across the two scenarios, with zero duplicates or observed capacity violations. One test passed, zero failed/errors/skipped.
- Final workload metrics and logs are in `target/dispatch-workload.json` and `target/dispatch-workload-final.log`. A separate four-sample resource capture from the first run is in `target/dispatch-resource-samples.json`; these samples are not from the final rerun.
- No HTTP workflow, security test, full regression, sustained capacity run or deployment was performed in this pass. Release HOLD.

## Default dispatch reservation — 2026-12-27

- Fixed default dispatch selection to count pending offers against rider capacity and lock the selected rider before rechecking capacity.
- The first `-CoreBusinessOnly` run failed 1 of 10 tests because a previously offered rider was assumed free. Updated the fixture to verify reservations and preserve a separately seeded acceptance race. The rerun passed 10/10; output is in `target/dispatch-reservation-regression.log`.
- Offline selected-business Maven package passed 59/59; output is in `target/business-final-package.log`. `-StartupOnly` against `target/release-check-e021989e059640f18717120bbc145c77/tomato-live-1.0.0-SNAPSHOT.jar` returned health UP and HTTP 200 for health, docs and OpenAPI.
- Full regression, authenticated acceptance, security testing and load scenarios remain unverified. No deployment occurred. Release HOLD.

## Business recovery and isolated verification — 2026-12-27

- Mapped optimistic locking conflicts to HTTP 409 and changed offer-expiry recovery to continue after an individual order fails. Added focused regression tests and a `-CoreBusinessOnly` isolated test runner option.
- Offline Maven selected-business package succeeded: 59 passed, 0 failures, 0 errors, 0 skipped. Reports and JAR are under `target/release-check-3b09d4d8f588458c88b067d118e4e5ef`.
- `.\scripts\test-isolated-database.ps1 -CoreBusinessOnly` exited 0: 10 passed, 0 failures, 0 errors, 0 skipped against disposable services.
- `.\scripts\test-isolated-database.ps1 -StartupOnly -ApplicationJar <packaged JAR>` exited 0. Health, docs and OpenAPI returned HTTP 200; health status UP.
- Compose configuration validation with `docker compose -f docker-compose.yml -f compose.app.yml config --no-interpolate --quiet` exited 0. No services were deployed.
- Full regression, authenticated workflows, security verification and load testing were not executed. No deployment was performed. Release HOLD.

## Operational hardening — 2026-12-26

- Added bounded timeouts and safe retries for ETA reads, Redis GEO writes and the support provider. Separated tracking and job scheduling, bounded SSE admission and dispatch recovery paging, and added outbox counters and publisher limits.
- Added V14 operational indexes and opt-in retention. Retention tests used a stub and no existing data was deleted. Added a business-test CI workflow and documented deployment, rollback and configuration.
- Focused Maven test command passed 32 tests. `-DispatchPolicyOnly` passed 1 PostgreSQL test after applying V1–V14. A fresh-source offline package passed 56 selected business tests with no failures, errors or skips.
- `-StartupOnly` initially failed on a mistyped JAR path. With the actual package path it exited 0 and health, docs and OpenAPI returned 200.
- Compose `config --no-interpolate --quiet` exited 0. A local image built as `tomato-live:ops-verification-f3512651` using the Dockerfile streamed with the CI business-test selection. No image was pushed or deployed.
- Full regression, live retention, production sizing and rollout/rollback remain unverified. Release remains HOLD.

## Optional dispatch policies — 2026-12-26

- Added default-off batching and surge policies, configuration and Compose environment options. Rider reservations are serialized with row locks and batch compatibility is rechecked on acceptance.
- Changed scheduled recovery to process each order in its own transaction. Busy riders can be skipped in favor of the next eligible candidate.
- `mvn -o '-Dmaven.repo.local=.m2/repository' '-Dtest=DispatchPolicyTest,DispatchWorkerTest' test` passed 9 tests. `& .\scripts\test-isolated-database.ps1 -DispatchPolicyOnly` passed 1 PostgreSQL test after the final adjustment.
- Fresh-copy offline Maven package in `target/verification-12969c9e507c4e4cb569389f4a07eef3` passed 27 selected business tests. The previous package passed 49 selected business tests.
- Isolated `-StartupOnly` on the preceding package returned 200 for health, docs and OpenAPI. Authenticated workflow, full regression and live bonus demonstrations remain unverified. README documents the demo and limitations. No load, deployment or authentication changes were made.

## Workflow offer discovery — 2026-12-26

- Changed `scripts/load/verify-workflow.py` to request capacity 2 and retrieve offers via the rider API. Added `scripts/load/offer_directory.py` and its unit tests.
- `python -m unittest discover -s scripts/load -p test_offer_directory.py -v` passed 4 tests. `python -m py_compile scripts/load/offer_directory.py scripts/load/verify-workflow.py` exited 0.
- Offline Maven package in a fresh source copy passed 45 selected business tests, 0 failures, errors or skips. The full suite was not run.
- Reviewed the existing Dockerfile and Compose application configuration and updated README. No load test, deployment or security verification was performed. Release remains HOLD.

## Final business regression follow-up

- Extracted the restaurant profile persistence operation for a PostgreSQL integration test. The test verified coordinate changes, preservation on omitted coordinates, and the availability update.
- Docker Desktop was initially stopped. After starting it, `test-isolated-database.ps1 -BusinessOnly` passed 10 tests with zero failures, errors or skips.
- A fresh source copy built successfully with `mvn -o "-Dmaven.repo.local=<project>/.m2/repository" -DskipTests package`. Tests ran separately.
- The acceptance checklist remains 7 PASS, 1 FAIL and 8 BLOCKED. Login root cause, authenticated workflows, load scenarios and full regression remain unresolved.

## Business fixes and V13 verification

- Added a 409 mapping for invalid transitions, required rider coordinates and serialized timestamp-aware location updates, preserved menu active values, and validated paired restaurant coordinates.
- Added V13 indexes and the opt-in `-DispatchPlanOnly` benchmark. One PostgreSQL query sample measured 0.420 ms with 50,000 delivered and 300 READY orders.
- `-BusinessOnly` passed 9 tests. Selected business unit tests passed 42. The first Redis location assertion failed on GEO quantization and was corrected to use a tolerance. The rerun passed.
- A fresh source copy packaged with tests run separately. `-DispatchShutdownOnly` passed against `target/tomato-live-v13-final.jar` with one recovered offer.
- Login and security verification were not performed. Both load scenarios and full regression remain unverified.

## 2026-12-24 — implementation audit

- Reviewed business source, migration and deployment structure, and recorded prior test evidence in `docs/TOMATO_LIVE_COMPLETE_IMPLEMENTATION_AUDIT.md`.
- Documented source findings for order error mapping, rider location input and timestamp handling, and operational scaling risks. No application code changed and no tests ran during this audit.
- Release remains HOLD. The login 503 cause is unconfirmed and authenticated workflows and load scenarios remain unverified.

## 2026-12-24 — load environment preflight

- Checked Docker engine and existing container health. Compose config exited 1 because required password variables were absent. No existing services or volumes were changed.
- Added isolated dependency readiness checks and resource sampling before workflow setup. The runner now saves failure status and observed HTTP codes.
- `-WorkflowOnly -ApplicationJar target/tomato-live-dispatch-fix.jar` passed dependency readiness and wrote one resource sample, then exited 1 after registration 201 and login 503. Neither load scenario started. Sanitized observations are in `docs/load-recovery-evidence.json`.

## 2026-12-24 — execution follow-up

- `test-isolated-database.ps1 -BusinessOnly` passed 8 tests with zero failures, errors or skips.
- `-DispatchShutdownOnly -ApplicationJar target/tomato-live-dispatch-fix.jar` exited 0 with one recovered offer.
- `-WorkflowOnly -ApplicationJar target/tomato-live-dispatch-fix.jar` exited 1 after registration 201 and login 503. The load scenarios did not start. No authentication fix or security verification was performed.

## 2026-12-24 — dispatch recovery fixes

- Extended the PostgreSQL dispatch regression to accept a replacement after expiry. The test failed with a duplicate-key error on `one_active_assignment_per_order`. Changed expiry handling to keep unaccepted offers as history.
- Extended the regression for a rider returning after no initial match. The test failed with zero offers. The existing scheduler now revisits published READY orders after 30 seconds when no active offer or assignment exists.
- The isolated business suite then passed 8/8 with no skips. Selected business unit tests passed 39/39. A fresh package built successfully with tests run separately.
- The new JAR passed the isolated dispatch shutdown and restart test with one recovered offer. Docs and OpenAPI returned 200. Login 503, live authenticated workflows and load tests remain unresolved.

## 2026-12-24 — isolated integration verification

- Docker engine access succeeded. Existing services were healthy; no existing containers or volumes were changed. Compose inspection lacked its required password environment variable.
- `test-isolated-database.ps1 -BusinessOnly` passed 8 tests, including V1–V12 migration, dispatch concurrency, broker, outbox, payment and ETA. Selected business unit tests passed 39/39.
- The isolated packaged application returned health UP and HTTP 200 for docs and OpenAPI. The dispatch shutdown runner observed SIGTERM/restart and one recovered offer.
- Added `scripts/load/verify-workflow.py` and runner options. Three isolated workflow attempts stopped at login HTTP 503 after registration; the last captured registration 201 explicitly. No load measurements were obtained. See the final verification report for remaining checks.

## 2026-12-24 — original assignment scope cleanup

- Inspected source references and removed refund-only controller, gateway, request/settlement services, worker, and refund-only test classes. Removed refund sections from active README/integration docs. Payment webhook functionality and its PostgreSQL regression test remain; its refund cases were removed.
- Removed the manual `/api/admin/outbox/{id}/retry` controller/service. Automatic outbox retry/recovery remains.
- Removed the unused destination verification interface/service and provider tests. To retain post-pickup ETA using real order inputs, added optional `delivery.lat`/`delivery.lng` to order creation, paired/range validation, destination-aware idempotency fingerprinting, and Flyway V12 columns. ETA now labels customer-provided data and retains V11 table fallback for existing records.
- Removed menu delete and separate availability endpoints; restaurant menu read/create/update remain. Removed the scheduled backup service from Compose. Did not delete backup volume data or `scripts/backup-loop.sh`; Docker engine pipe access was denied, so a possibly running bind-mounted worker could not be ruled out.
- First compile exposed `PaymentWebhookController` treating `PaymentWebhookService.Outcome` as boolean; fixed response mapping. Test compilation exposed stale tracking controller/test API mismatch; restored stream gauge, JWT-bounded lifetime, shutdown close, and owner-scoped periodic location/ETA events. A subsequent test found already-expired JWT timeout was represented as one second; corrected it to a one-millisecond expiry.
- `mvn -o '-Dmaven.repo.local=.m2/repository' -Psafe-output clean compile` could not clean a locked `target/release-verification/tomato-live-1.0.0-SNAPSHOT.jar`. `... compile` passed with 55 production files.
- `mvn -o '-Dmaven.repo.local=.m2/repository' -Psafe-output test` passed: 89 total, 79 passed, 0 failed, 0 errors, 10 skipped. Skips were ETA Postgres, broker, dispatch concurrency, history capacity, idempotency, outbox, payment webhook, two migration-schema tests, and Testcontainers migration. Docker named pipe reported `AccessDeniedException`; test DB/broker variables were absent.
- From an isolated source copy under `.scope-package-work`, `mvn -o '-Dmaven.repo.local=C:\Users\visha\OneDrive\Desktop\Tomato\.m2\repository' -Psafe-output clean package` succeeded with 89 total, 79 passed, 0 failed, 0 errors, 10 skipped. The exact temporary copy was checked within the workspace and removed. The existing locked JAR was untouched.
- Regenerated `docs/engineering-method-matrix.md` from the current compiled classes: 470 signature rows. This remains an inventory and does not mean each method was individually audited.
- Current app/runtime and Docker/Compose verification remain blocked; no services were started/stopped. Release remains HOLD.
- `docker compose config --quiet` passed with process-only placeholder values and no output; this checked Compose syntax only, not engine connectivity or service health.

## Dispatch shutdown recovery

- Added `-DispatchShutdownOnly` to the isolated runner. The latest run observed a blocked dispatch transaction, stopped and restarted the application, and checked that one offer remained after recovery.
- `& .\scripts\test-isolated-database.ps1 -DispatchShutdownOnly` exited 0. Final shutdown logged graceful completion with exit 143.

## Idle resource sampler

- Added `scripts/load/sample-resources.py` and the isolated runner's `-ObserveOnly` mode.
- The first run could not collect actuator JVM metrics. Added `jstat` and process thread sampling. The second run recorded three idle samples with 60 JVM threads, 0.41 seconds cumulative GC time, 11 PostgreSQL connections and zero waiting locks.
- Both runs exited 0. These observations do not establish load capacity or GC pause percentiles.

## PostgreSQL resource sampling

- Extended `OrderHistoryCapacityPostgresTest` to sample active database connections and waiting locks.
- `& .\scripts\test-isolated-database.ps1 -CapacityDbOnly` passed 1 test, 0 failures/errors/skips. The run measured 218.27 reads/sec, p50 35.36 ms, p95 50.38 ms, p99 59.13 ms, peak connections 7 and peak waiting locks 0 over 23 samples.

## Database history capacity sample

- Added opt-in `OrderHistoryCapacityPostgresTest` and `-CapacityDbOnly` to the disposable runner.
- The test passed 1/1 with 50,000 synthetic orders, 1,000 history reads and eight workers. It measured 231.05 reads/second, p50 31.59 ms, p95 52.79 ms, p99 71.34 ms and zero errors.
- This does not establish end-to-end order throughput or resource utilization. No security-focused tests or full regression were performed.

## Overlapping refund lease recovery

- Added a mock-provider test for lease expiry while submission is still in flight. The replacement worker reused the key and only one settlement event was persisted.
- `& .\scripts\test-isolated-database.ps1 -SettlementOnly` passed 1 test, 0 failures, 0 errors and 0 skipped.

## In-flight outbox shutdown

- Added `-InFlightOnly` to the isolated runner. The disposable broker pause caused an outbox row to remain locked during publication.
- `& .\scripts\test-isolated-database.ps1 -InFlightOnly` exited 0. After SIGTERM and restart the event reached PUBLISHED. Final shutdown logged graceful completion and exited 143.
- No authenticated workflows, full regression, security scans or representative load test were run.

## Disposable shutdown verification

- Added `-ShutdownOnly` to the isolated runner. It starts the packaged application on a private Docker network and stops only the resources it created.
- `& .\scripts\test-isolated-database.ps1 -ShutdownOnly` exited 0. The application exited 143 after SIGTERM and logged graceful shutdown completion. In-flight shutdown and production capacity remain unverified.

## Concurrent refund lease test

- Added a two-worker mock-gateway scenario to `RefundSettlementPostgresIntegrationTest`. The second worker did not submit during the first worker's live lease.
- `& .\scripts\test-isolated-database.ps1 -SettlementOnly` passed 1 test, 0 failures, 0 errors and 0 skipped.

## 2026-12-24 — Local infrastructure startup fix
- Fixed the datasource password placeholder in `src/main/resources/application.yml` to use `DATABASE_PASSWORD`.
- Moved Compose host mappings to Windows-safe ports: PostgreSQL `55432`, RabbitMQ `55672`, and management `15673`.
- Updated the application defaults and README for the resolved ports.
- Verified PostgreSQL and RabbitMQ health plus Redis PONG. Rebuilt and packaged with Maven; test-compile/package completed successfully.
- Started the packaged JAR on port 8081 with process-scoped infrastructure credentials. Flyway migrated from v7 to v11, and `/actuator/health` returned HTTP 200 with status `UP`.

## Refund provider failure scenarios

- Extended `RefundSettlementPostgresIntegrationTest` to exercise timeout, retry, unavailable status and terminal provider failure.
- `& .\scripts\test-isolated-database.ps1 -SettlementOnly` succeeded with 1 passed, 0 failures, 0 errors and 0 skipped. No real provider was contacted.

## External acceptance requirements

- Recorded provider inputs, integration contracts and remaining sandbox evidence. No tests were run in this documentation pass.

## V11 database regression

- `& .\scripts\test-isolated-database.ps1` succeeded with 5 passed, 0 failures, 0 errors and 0 skipped. Flyway applied V1–V11 in disposable PostgreSQL schemas. The outbox test used the disposable RabbitMQ broker.
- The complete Maven suite and authenticated API workflow verification were not run. Release remains HOLD.

## Isolated application startup

- Added the `-StartupOnly` mode to the isolated runner. `& .\scripts\test-isolated-database.ps1 -StartupOnly` returned exit code 0. Actuator health returned HTTP 200 with status UP on port 37943.
- The runner terminated its own disposable Java process and stopped its own containers. It did not verify graceful shutdown or authenticated workflows.

## Destination adapter verification

- Extended `DeliveryEtaPostgresIntegrationTest` with a mock `DestinationVerificationSource` for successful, empty, unavailable, expired and duplicate responses.
- `& .\scripts\test-isolated-database.ps1 -EtaOnly` passed 1 test, 0 failures/errors/skips.
- `mvn -o '-Dmaven.repo.local=.m2/repository' -Psafe-output '-Dtest=DestinationIngestionServiceTest,EtaServiceTest,OrderPricingTest,OrderStatusTest,OrderRequestFingerprintTest,DispatchWorkerTest,OutboxPublisherTest,RefundGatewayContractTest,RiderAvailabilityTest,SupportServiceTest,OpenAiDelayClassifierTest' clean package` succeeded with 37 passed, 0 failures/errors/skips.
- Security-focused tests and the full suite were not run.

## Destination ingestion

Added DestinationVerificationSource and DestinationIngestionService.ingest. Both ingestion and ETA enforce a 24-hour freshness window. The selected DestinationIngestionServiceTest and EtaServiceTest run passed 10 tests. The isolated test-isolated-database.ps1 -EtaOnly run passed 1 test. No failures, errors or skips. Full regression and security review were not performed.


## 2026-12-24 — Delivery destination pipeline

- Added V11 and updated `EtaService.estimate` to use persisted verified destination coordinates after pickup. Added coordinate validation and bounded estimate calculation.
- `mvn -o '-Dmaven.repo.local=.m2/repository' -Psafe-output '-Dtest=EtaServiceTest' test` passed 7 tests. `& .\scripts\test-isolated-database.ps1 -EtaOnly` passed 1 test with PostgreSQL V1–V11. Both had zero failures, errors or skips.
- The integration fixture supplies synthetic verified data. No real destination verification source is configured.

## 2026-12-24 — Interrupted refund jobs

- Preserved the interrupt signal and lease in `RefundJobWorker.runOne` when a provider call fails during interruption.
- `& .\scripts\test-isolated-database.ps1 -SettlementOnly` passed 1 test, 0 failures/errors/skips. The fixture verified lease expiry and recovery. Full regression and security-focused tests were not run.

## 2026-12-24 — Refund lease and dead-job recovery

- Added `RefundJobWorker.requeueDead` and expanded the isolated mock-provider test. `& .\scripts\test-isolated-database.ps1 -SettlementOnly` passed 1 test, 0 failures/errors/skips.
- No provider callback or security verification was performed. Full regression remains outstanding.

## 2026-12-24 — Refund processing jobs

- Added `RefundJobWorker` and V10. New refund requests enqueue in the same transaction. The worker leases jobs, uses the stored idempotency key for submission, polls status and records retry or completion events.
- `& .\scripts\test-isolated-database.ps1 -SettlementOnly` passed 1 test, 0 failures/errors/skips. The test applied V1–V10 and used a mock gateway to exercise failure, retry, submission and reconciliation.
- No real provider or callback endpoint was configured. Security-focused review and full regression were not performed.

## 2026-12-24 — Refund settlement persistence

- Added V9 and `RefundSettlementService.recordSubmission`, `reconcile` and `apply`. Provider results and audit events are stored transactionally. Repeated results are idempotent and terminal state changes are rejected.
- `& .\scripts\test-isolated-database.ps1 -SettlementOnly` succeeded with 1 passed, 0 failed, 0 errors and 0 skipped. Flyway applied V1–V9 to an isolated schema. Updated migration count assertions and retained the V7-to-V8 upgrade test target.
- No provider adapter or settlement worker was enabled. The full regression and security-focused review were not performed.

## 2026-12-24 — Business audit follow-up

- `OpenAiDelayClassifier.classify` now rejects model labels inconsistent with the verified order status. Added a regression for a mismatched label.
- `mvn -o '-Dmaven.repo.local=.m2/repository' -Psafe-output '-Dtest=OpenAiDelayClassifierTest,SupportServiceTest' test` succeeded. Five passed, zero failures, errors or skips. Production and test compilation succeeded.
- The full security-focused audit and regression were not performed. The engineering audit records the inspected business gaps.

## 2026-12-24 — Live RabbitMQ delivery

- Added `DispatchBrokerIntegrationTest` and the `-BrokerOnly` option to the isolated runner. The test uses the real worker and broker with a dispatch failure fixture.
- The first run failed because the runner omitted the broker port in broker-only mode. The next run timed out because a cached channel close did not physically close the channel. Corrected the runner and used a native connection for the interruption fixture.
- `& .\scripts\test-isolated-database.ps1 -BrokerOnly` passed 1 test, 0 failures, 0 errors, 0 skipped. It verified unacknowledged redelivery, delayed retry routing, retry exhaustion and malformed-message dead lettering. Only the disposable broker was stopped.
- No existing PostgreSQL integration tests were repeated. Security-focused and authenticated HTTP verification remain unperformed.

## 2026-12-23 — Isolated PostGIS and RabbitMQ

- Docker info returned permission denied in the default context and version 29.6.2 through the approved terminal context. Existing containers and volumes were preserved.
- Added `scripts/test-isolated-database.ps1` with disposable containers, process-scoped temporary credentials and cleanup of only its own containers. Initial readiness attempts timed out. The probe now runs as the RabbitMQ runtime user, with a correctly owned temporary data directory.
- `& .\scripts\test-isolated-database.ps1` succeeded. It executed `mvn -o '-Dmaven.repo.local=.m2/repository' -Psafe-output '-Dtest=PostgreSqlMigrationSchemaIntegrationTest,OrderIdempotencyPostgresIntegrationTest,DispatchConcurrencyPostgresIntegrationTest,OutboxReliabilityPostgresIntegrationTest' test`. Five tests passed, 0 failed, 0 errors, 0 skipped.
- Flyway applied V1–V8 to isolated schemas. Outbox tests used a real broker for successful publication and simulated failure cases. Live retry/dead-letter routing, HTTP, security-focused verification and provider settlement remain outstanding.

## 2026-12-23 — Order pricing precision

- Added `OrderPricing.total` and connected it to order creation. Totals outside the database precision now return a validation error before persistence. Four tests cover calculation, maximum amount, overflow and missing prices.
- The following command succeeded with 36 tests, 31 passed, 0 failures/errors and 5 skipped.

```powershell
mvn -o '-Dmaven.repo.local=.m2/repository' -Psafe-output '-Dtest=OrderPricingTest,EtaServiceTest,OrderStatusTest,OrderRequestFingerprintTest,DispatchConcurrencyPostgresIntegrationTest,DispatchWorkerTest,OutboxPublisherTest,OutboxReliabilityPostgresIntegrationTest,RefundGatewayContractTest,RiderAvailabilityTest,SupportServiceTest,OpenAiDelayClassifierTest,PostgreSqlMigrationSchemaIntegrationTest,OrderIdempotencyPostgresIntegrationTest' clean package
```

- Five database-dependent tests were skipped. Artifact SHA-256 is `699DC5F55C76903B9011E5FEEF4AE1F36964737965D80E8256F8A671BCD35813`. No live infrastructure was changed.

## 2026-12-23 — Dispatch capacity and ETA

- Fixed historical assignments consuming rider capacity indefinitely. Dispatch now counts assignments to nonterminal orders and checks READY state when offering or accepting. Added a PostgreSQL regression for released capacity and cancelled orders. It compiled but was skipped without an isolated database.
- Corrected ETA scope. Restaurant distance estimates pickup time, and no delivery estimate is returned after pickup without a destination. Added five passing ETA unit tests. An initial test run stalled during Mockito initialization and was interrupted. A JDBC fixture replaced that mock and the focused run passed.
- The following selected offline package succeeded with 32 tests, 27 passed, 0 failures/errors and 5 skipped. No full-suite or live HTTP verification is claimed.

```powershell
mvn -o '-Dmaven.repo.local=.m2/repository' -Psafe-output '-Dtest=EtaServiceTest,OrderStatusTest,OrderRequestFingerprintTest,DispatchConcurrencyPostgresIntegrationTest,DispatchWorkerTest,OutboxPublisherTest,OutboxReliabilityPostgresIntegrationTest,RefundGatewayContractTest,RiderAvailabilityTest,SupportServiceTest,OpenAiDelayClassifierTest,PostgreSqlMigrationSchemaIntegrationTest,OrderIdempotencyPostgresIntegrationTest' clean package
```

- The five skips were dispatch concurrency, order idempotency concurrency, outbox reliability and two migration tests. Docker info reported the Linux engine pipe was absent. The 81,152,109 byte JAR has SHA-256 `C7E49CF2987A3EFBE337D2138C39671D4DE49F293514CF493D643B379DEC3FB3`. Release remains HOLD.

## 2026-12-23 — Database and delivery follow-up

- Added `OutboxPublisherTest` for replacement, confirmation and transport failures, attempt exhaustion and interruption. The publisher now preserves interruption and ends the batch after recording the interrupted attempt. Four tests passed with test doubles.
- Repeated the selected clean package with `OutboxPublisherTest` included. It succeeded with 30 tests, 25 passed, 0 failures, 0 errors and 5 skipped. The resulting JAR is 81,150,158 bytes with SHA-256 `CEBE492CB33788551C19908B02A29660F0A3252D75120CD8B2B3C32CB8E2001F`. This replaces the earlier package result below.

```powershell
mvn '-Dmaven.repo.local=.m2/repository' -Psafe-output '-Dtest=PostgreSqlMigrationSchemaIntegrationTest,OrderIdempotencyPostgresIntegrationTest,OrderRequestFingerprintTest,OrderServiceIdempotencyTest,OrderStatusTest,DispatchWorkerTest,OutboxPublisherTest,DispatchConcurrencyPostgresIntegrationTest,OutboxReliabilityPostgresIntegrationTest,EtaServiceTest,SupportServiceTest,OpenAiDelayClassifierTest,RefundGatewayContractTest,RiderAvailabilityTest' clean package
```

- Added `OrderIdempotencyPostgresIntegrationTest` for concurrent same-key requests and changed payloads using JPA and JDBC transactions. Added `upgradeToV8PreservesLegacyIdempotencyRows` to the isolated migration suite. Both compiled and skipped without isolated PostgreSQL settings.
- Updated `DispatchWorker` to await retry publication confirmation before acknowledging the original. Failed publication requeues the original. Acknowledgement errors propagate without an additional retry. Five `DispatchWorkerTest` cases passed. The first test compilation failed on an ambiguous `assertEquals` overload, which was corrected.
- The focused migration and order command `mvn '-Dmaven.repo.local=.m2/repository' -Psafe-output '-Dtest=PostgreSqlMigrationSchemaIntegrationTest,OrderIdempotencyPostgresIntegrationTest,OrderRequestFingerprintTest,OrderServiceIdempotencyTest' test` succeeded with 8 tests, 5 passed and 3 skipped.
- The selected business regression and clean package both succeeded with 26 tests, 21 passed and 5 skipped. The package command was

```powershell
mvn '-Dmaven.repo.local=.m2/repository' -Psafe-output '-Dtest=PostgreSqlMigrationSchemaIntegrationTest,OrderIdempotencyPostgresIntegrationTest,OrderRequestFingerprintTest,OrderServiceIdempotencyTest,OrderStatusTest,DispatchWorkerTest,DispatchConcurrencyPostgresIntegrationTest,OutboxReliabilityPostgresIntegrationTest,EtaServiceTest,SupportServiceTest,OpenAiDelayClassifierTest,RefundGatewayContractTest,RiderAvailabilityTest' clean package
```

- The package produced an 81,149,999 byte JAR with SHA-256 `67093E2D022231020BF9B3EBD553D7B975864A799F2AED1E012B05F520945233`. Security-focused tests and the Redis limiter were outside this pass. A full regression result is unavailable.
- `docker info --format '{{.ServerVersion}}'` failed because the Docker Desktop Linux engine pipe was missing. No existing service was restarted. Port 8081 had no listener. The refund adapter search found no implementation of `RefundGateway`.
- Generated [the method matrix](docs/engineering-method-matrix.md) with `python scripts/generate-method-inventory.py`. Its 514 rows include compiled constructors, nested types and generated record methods. Recorded test evidence applies to classes and does not establish coverage of each method.

## 2026-12-23 — Request trace propagation
- `RequestTraceFilter` now accepts valid incoming trace, correlation and request IDs, generates replacements for invalid/missing values, writes all three response headers, and restores the previous MDC map after completion or failure instead of clearing unrelated context.
- `RequestTraceFilterTest`: 3 passed (header/MDC propagation, invalid header replacement and exceptional cleanup). Live HTTP header verification remains blocked because port 8081 has no listener.
- Final regression after this change: root `safe-output clean compile` BUILD SUCCESS (59 production files), `test` BUILD SUCCESS, and `clean package` BUILD SUCCESS. Both test runs report 64 tests, 0 failures/errors, 5 skipped (59 passed). Four PostgreSQL/Rabbit integration tests require explicit isolated settings; Testcontainers migration is skipped because Docker is unavailable.

## 2026-12-23 — Consistent authorization errors
- Added an explicit safe JSON mapping for controller-side `AccessDeniedException`: HTTP 403, error code `FORBIDDEN`, generic message `Access denied`. The exception text is not returned.
- Focused `AuthControllerAndErrorsTest`: 10 passed. Full `safe-output test` and `safe-output clean package`: both BUILD SUCCESS, 65 tests, 0 failures/errors, 5 skipped (60 passed). Final artifact is 81,149,107 bytes, SHA-256 `C562BD3A9CE0A4F89F14C73ABA508E4CDA6B79042C89E20F4FEAD13EF16847D4`.

## 2026-12-23 — Order idempotency and V8 migration
- Added V8 `request_hash CHAR(64)` to `idempotency_records`. New requests receive a canonical SHA-256 fingerprint over restaurant ID and sorted menu item IDs/quantities. `OrderService.create` now rejects changed-body reuse of a new key and takes a PostgreSQL transaction advisory lock keyed by customer/key before checking for a prior order, serializing simultaneous same-key creation.
- Preserved historic idempotency rows with null fingerprints. Their prior replay behavior is retained because original menu-item IDs and request bodies were not recorded. Changed-body reuse on those legacy keys cannot be established or safely backfilled; this is documented in the audit.
- Added `OrderRequestFingerprintTest` (3 passed) and `OrderServiceIdempotencyTest` (2 passed). Updated both migration tests to expect V1–V8 and assert the new column. The first focused test run passed 5/5. Migration integration did not run in the final environment because no explicit PostgreSQL variables were present and Docker's engine pipe was unavailable.
- Final actual root commands: `mvn '-Dmaven.repo.local=.m2/repository' -Psafe-output clean compile` — BUILD SUCCESS, 59 Java sources; `mvn '-Dmaven.repo.local=.m2/repository' -Psafe-output test` — BUILD SUCCESS; `mvn '-Dmaven.repo.local=.m2/repository' -Psafe-output clean package` — BUILD SUCCESS. Both test runs reported 61 tests, 0 failures/errors, 5 skipped. The five skips were four explicit DB/broker-config integration tests and Testcontainers migration. Final counts are 56 passed, 0 failed, 0 errored, 5 skipped.
- Final safe-output JAR: 81,148,642 bytes, SHA-256 `1CB0BD9B5B9B6008CD7CF4C986BA8193E2B527194B8FC08346D6B0BCF45084F4`. Default output was not targeted. The application remains unstarted; current host port 8081 had no listener on last read-only check.

## 2026-12-23 — Rate-limit atomicity and evaluation actor audit
- Replaced the separate Redis `INCR`/`EXPIRE` operations with a single Lua script that increments, repairs a missing TTL, and returns allow/deny atomically. Added input validation and fail-closed null handling. `RedisRateLimiterTest`: 3 passed; `RateLimitPolicyTest` remains in regression suite.
- Reformatted `EvaluationActorService` into explicit validation and actor creation methods. Clamped generated rider coordinate offsets at geographic boundaries and reject NaN/infinite input. Added `EvaluationActorServiceTest`: 4 passed, covering disabled-by-default behavior, persistence calls, valid JWT subjects, edge coordinates and rejected inputs.
- During full regression, the existing security route test failed because its fixture used a null Redis template; supplied a template while keeping rate limiting stubbed in that test. The first evaluation test run also had a mistaken expected user save count (4 expected, 3 actual for rider/restaurant/customer); corrected the test expectation. The focused suites then passed 7/7.
- Actual root commands: `mvn '-Dmaven.repo.local=.m2/repository' -Psafe-output clean compile` BUILD SUCCESS (58 production files); `... test` BUILD SUCCESS (56 total, 0 failures, 0 errors, 5 skipped); `... clean package` BUILD SUCCESS with the same counts. 51 tests passed; four integration tests need explicit PostgreSQL/Rabbit test configuration and the Testcontainers migration test is skipped because Java cannot discover Docker.
- Final safe-output artifact is 81,144,457 bytes, SHA-256 `B8AD50DD3EC2A2378E2562E6FA0572B5E8FBF878728DB641351F75B47DB53134`. The default artifact was not overwritten.
- Docker verification attempt failed before building because the Docker Desktop Linux engine named pipe was missing (`//./pipe/dockerDesktopLinuxEngine`). No services were changed. The new Redis Lua script was not executed against a live Redis server in this phase.
- Created/updated `docs/engineering-completion-audit.md` with all 58 production types, method inventory, test associations, and explicit blockers. Last read-only check found no listener on port 8081; no application or infrastructure process was changed. Release status remains HOLD.

## 2026-12-22 — Stability, outage recovery and release gates
- Availability investigation: no Java/javaw process or historical PID 42780, no 8081 listener, health request timed out, and no JVM crash log was found. Application event-log access and Windows CPU/memory counters were unavailable; system drive reported 47.4 GB free. `.env` and runtime secrets were absent. No process was killed and the host application was not restarted. Existing Compose services were verified healthy.
- Five-minute paced profile on a fresh no-volume isolated stack: 4 workers, 150 workflows, 2-second start interval, 298.685 s, 3,039 requests, 10.17 req/s, 0.50 delivered orders/s, 150/150 success, zero errors/workflow failures, 150 unique order IDs/keys. Dispatch p50/p95/p99 327.93/595.82/757.09 ms; 93 Docker stats samples; SSE gauge returned to 0; Rabbit queues drained. Raw report `target/load-long-4x150.json`, summary in `docs/evidence/load-sustained-2026-12-22.md`.
- Burst profile: 5 workers, 50 workflows, 8.198 s, 1,107 requests, 135.04 req/s, 6.10 delivered orders/s, zero failures, 50 unique order IDs/keys, SSE gauge 0. Three Docker resource samples; app peak 314.84% CPU. Raw report `target/load-burst-5x50.json`; this was not an overload-recovery test.
- Added `scripts/load/check-database-outage.py`. Actual disposable PostgreSQL stops during order creation, signed payment webhook, state transition, READY/outbox insertion, and rider assignment returned HTTP 503. Recovery verified one order idempotency record, payment state `PLACED` with one payment/event/webhook record, state/outbox atomicity `ACCEPTED|0` followed by retry `READY|1`, and exactly one final rider assignment. Report `target/db-outage-report.json`.
- First outage attempt found that `JwtAuthenticationFilter` swallowed database lookup errors as invalid bearer tokens and returned 401. Changed the filter to return generic `DEPENDENCY_UNAVAILABLE` 503 for data-access and transaction-creation failures, while invalid JWT stays 401. First test compile missed a static import; fixed it. Mockito startup stalled in focused filter tests; replaced filter test mocks with real JWT plus a small dynamic repository stub. Final JWT filter suite 3/3; combined JWT/SSE suite 10/10. Docker image rebuilt with this Java fix; actual outage rerun passed.
- Final regression/package ran from a source copy under OS temp (target/.m2/.git/.env excluded) so the default locked JAR remained untouched. With disposable PostgreSQL/PostGIS and RabbitMQ: `clean package` BUILD SUCCESS, 46 tests, 0 failures/errors, 1 skipped (45 passed); created `target/tomato-live-release-bbc01bed.jar`. Testcontainers alone remains skipped because Docker is unavailable to Java Testcontainers; Docker CLI works in approved context.
- Release remains HOLD: no 8081 host listener, no runtime secrets available to start it, no production-capacity/overload recovery test, no refund settlement provider, no off-host backup destination, and no in-flight HTTP/payment/Rabbit/outbox shutdown proof.

## 2026-12-22 — Sustained load and SSE release blocker follow-up
- Final read-only check after disposable validation: `Invoke-WebRequest http://localhost:8081/actuator/health -TimeoutSec 4` timed out and `Get-NetTCPConnection -LocalPort 8081 -State Listen` found no listener. No host app restart was attempted. Docker check confirmed the original PostgreSQL, Redis, RabbitMQ, and backup containers remain running/healthy; all specifically named disposable test/load containers and networks were removed.
- After the final package, one brief process/network snapshot counted seven Java processes and one listener on 8081. An immediate repeat found no listener; health and OpenAPI both timed out. No owning PID/process was captured, and none was terminated. The listener state is unstable/unverified, not a recovery claim.
- Initial disposable load attempt exposed harness setup issues: first DB container lacked the expected password environment; second readiness loop incorrectly expected a Docker healthcheck absent from the PostGIS image. Exact disposable containers/networks were removed after each failure; no project service/volume was modified. A 12-rider setup then hit the configured login limit (HTTP 429); reduced fixtures to 4 riders for 4 workers.
- A 4-worker, 30-workflow burst completed 30/30 delivery workflows and 604 requests in 6.206 s, but the active SSE gauge was 16 after client disconnect. Inspection found terminal orders with unchanged event IDs stayed in the keepalive branch indefinitely. Added terminal completion to both changed and unchanged paths, and explicit cleanup before `SseEmitter.complete()` so gauge decrement/task cancellation is deterministic. The first regression assertion failed (active gauge remained 1); explicit cleanup fixed it. `mvn '-Dmaven.repo.local=.m2/repository' -Dtest=OrderTrackingControllerTest test`: BUILD SUCCESS, 7 tests, 0 failures/errors/skips.
- Added `--workflow-interval-seconds` to the load simulator for controlled workflow arrival pacing. Rebuilt `tomato-live:release-validation` with current Java sources via `docker build -t tomato-live:release-validation .`: BUILD SUCCESS (Dockerfile package completed; build-context integration tests lacked service environment and are not counted as host integration evidence).
- Repeated on fresh no-volume PostgreSQL/PostGIS, Redis, RabbitMQ and app containers with 4 workers, 30 workflows, 2-second start interval. Captured report `target/load-sustained-4x30-paced.json` (summarized and retained at `docs/evidence/load-sustained-2026-12-22.md`): 58.66 s, 608 HTTP requests, 10.36 req/s, 0.51 delivered orders/s, 30/30 delivered, unique 30 order IDs and idempotency keys, zero request/workflow errors. Per-route p95/p99 and 30 dispatch-latency samples retained in docs. Eight concurrent SSE opens succeeded; after settle, active gauge 0. Docker stats had 19 samples; peak app CPU 59.79%, PostgreSQL 2.83%, Rabbit 1.35%, Redis 0.80%; final Rabbit queues zero ready/unacked with one main consumer; Redis PING PONG. Hikari final active0/idle10/pending0. This profile is limited and does not establish capacity or overload recovery.
- Full host regression with new random process-only credentials and fresh disposable PostgreSQL/PostGIS + RabbitMQ: `mvn '-Dmaven.repo.local=.m2/repository' test` -> BUILD SUCCESS, 43 tests, 0 failures, 0 errors, 1 skipped (42 passed). Dispatch concurrency, payment webhook, outbox and schema migrations ran against isolated PostgreSQL; outbox integration used RabbitMQ. Testcontainers migration skipped with `disabledWithoutDocker is true and Docker is not available`; Docker CLI context is `desktop-linux`, but Java Testcontainers named-pipe access remains blocked.
- Remaining release gates: extended/high-concurrency and overload recovery, PostgreSQL-outage order/payment/state/outbox/dispatch integrity, HTTP/payment/Rabbit/outbox in-flight SIGTERM behavior, real provider-confirmed refund settlement, and off-host backup. No approved provider destination/credentials are available for off-host upload. Status remains HOLD.
- Final host `mvn '-Dmaven.repo.local=.m2/repository' clean package` attempt failed in the clean phase: Windows could not delete `target/tomato-live-1.0.0-SNAPSHOT.jar` because another process was using it. A read-only CIM process listing was denied, so the holder was not identified or terminated. The clean attempt removed ignored `target/` reports; retained load measurements are documented at `docs/evidence/load-sustained-2026-12-22.md`. Docker clean package succeeded for the current Java source.
- Tried safe direct package with `-Dproject.build.finalName=tomato-live-release`; Spring Boot repackage still targeted the default JAR and failed to rename the locked file. Then copied source (excluding target, local Maven repository, Git metadata, and `.env`) to a unique OS temp directory. `mvn '-Dmaven.repo.local=C:\Users\visha\OneDrive\Desktop\Tomato\.m2\repository' clean package` there completed BUILD SUCCESS with temporary no-volume PostgreSQL/PostGIS and RabbitMQ. Result: 43 tests, 0 failures/errors, 1 Testcontainers skip. Copied the resulting executable artifact to `target/tomato-live-release-b2f7260d.jar`; verified it exists (81,142,543 bytes). The lock holder and original JAR were not touched.

## 2026-12-22 — Final release readiness continuation
- Added `scripts/simulate-load.py`, isolated fixture support in `scripts/load/setup-fixtures.ps1`, and `scripts/load/check-graceful-sse.py`. Updated the production server graceful shutdown timeout and added application-context SSE cleanup. Added regression coverage for shutdown cleanup. Also changed data-access/transaction acquisition failures to generic HTTP 503 `DEPENDENCY_UNAVAILABLE`; tests cover both exception families.
- Initial real SIGTERM with two active SSE streams hung until forced exit 137. After the cleanup fix, both authenticated stream clients observed EOF at SIGTERM; `docker stop --time 30 tomato-load-app-fixed` returned in 1.62 seconds with exit 143, logs reported graceful completion and JPA/Hikari shutdown, and restart became healthy with HTTP 200. Only SSE shutdown was held in flight; HTTP/payment/Rabbit/outbox shutdown remains unverified.
- Disposable PostgreSQL outage exposed a webhook response incorrectly mapped to 403. Rebuilt image returned HTTP 503 `DEPENDENCY_UNAVAILABLE` for a signed webhook during DB unavailability; restoring PostgreSQL returned app health to HTTP 200. Existing separate outage drill retained one outbox row. No order creation or payment idempotency transaction was attempted while DB was down.
- First load attempts used a shared RabbitMQ and were invalidated after observing dispatch messages could be consumed by workers connected to different test databases. Repeated on an isolated no-volume PostgreSQL/Redis/RabbitMQ/app stack. `target/load-isolated.json`: 2 workers, 6 workflows, 132 HTTP requests, 3.681 sec, 35.86 req/s, 1.63 delivered orders/s, zero errors or workflow failures, 6/6 delivered and uniquely assigned, dispatch READY-to-offer p50 664.38 ms and p95/p99 842.72 ms (n=6); six concurrent SSE opens succeeded. Resource sample count was only one; not a capacity benchmark. Profile docs now distinguish these limitations and the transient SSE gauge sample.
- Final host regression `mvn '-Dmaven.repo.local=.m2/repository' test`: BUILD SUCCESS, 42 tests, 0 failures, 0 errors, 1 skipped (41 passed). Host `clean package` could not replace the packaged JAR locked by the preserved live app. `docker build -t tomato-live:release-validation .` succeeded with Dockerfile Maven clean package; it skipped 5 integration tests because no host test services/environment were supplied to that build context.
- Testcontainers named-pipe issue remains HTTP 400/empty Docker info and the test remains skipped. Release remains HOLD: no sustained capacity test, provider refund settlement, outage-time order/payment transaction verification, or in-flight HTTP/payment/Rabbit/outbox shutdown evidence. Backup remains local-only without off-host replication/monitoring. Updated PROJECT_STATUS and release/performance docs with actual results and blockers.

## 2026-12-22 — Final release blocker closure
- Re-read `PROJECT_STATUS.md`, `DEVELOPMENT_LOG.md`, and `README.md`. Existing database and Compose volumes were preserved; database recovery checks used disposable containers.
- Live SSE isolation: registered two random customers, created separate fixture orders, logged both in and opened authenticated HTTP event streams concurrently. Both customers received their own READY event; neither observed the other's event during the observation windows. Anonymous stream -> 403; cross-customer order -> 400. Reconnect restored the correct owner snapshot. Removed all fixture rows; no matching users/orders remained. Initial fixture creation attempt failed at restaurant-user FK; corrected run completed.
- Added periodic SSE keepalive comments and `tomato.sse.active` gauge; admin-only Actuator metrics exposure. Live metric read was 1 with a connected stream and returned to zero after disposing the client; a signed short-expiry JWT stream returned to zero after expiry. Added unit coverage for periodic idle polling and gauge registration. Initial unit assertion expected an unattached `SseEmitter` to receive a servlet callback; that assertion failed, was corrected to the supported observable gauge behavior, and focused tests passed 5/5. Actual HTTP/gauge exercise verified cleanup.
- Docker image built from final sources. Runtime container (UID 10001) reached healthy and returned HTTP 200. `unless-stopped` restart test returned to healthy/HTTP 200. A separate normal `docker stop --time 30` sent SIGTERM; logs contained JPA EntityManagerFactory close and Hikari shutdown-completed entries, followed by healthy/HTTP 200 on restart. Exact temporary app containers removed.
- Added opt-in scheduled Postgres backup worker in Compose profile `backup` and `scripts/backup-loop.sh`; defaults are 24-hour interval and 14-day retention. It creates `pg_dump -Fc` files, validates archive listing and SHA-256, writes to persistent `backupdata`, and prunes old dump/checksum pairs. Compose validated; worker runs `unless-stopped`. Archive checksum and `pg_restore --list` passed; aged sentinel removal verified. Restarted worker with one temporary synthetic user present, restored its generated archive to a unique temporary database, verified one matching row and Flyway v7, dropped temporary DB and deleted the source fixture. README documents use and local-volume limitations.
- Isolated DB outage drill used disposable PostGIS and app containers. App health worked before outage. A synthetic outbox row was inserted; stopping the disposable DB caused the app health request to fail. After DB restart, `pg_isready` accepted connections, app health returned 200, and the outbox row count remained 1. App logs showed Hikari closed-connection validation warnings during downtime. No order/payment transaction was attempted while DB was down, so duplicate/transaction behavior during an outage is not claimed. Disposable containers were removed.
- Final `mvn '-Dmaven.repo.local=.m2/repository' clean package`: BUILD SUCCESS; 39 tests, 0 failures, 0 errors, 1 skipped. PostgreSQL dispatch, payment, outbox and migration-schema suites and RabbitMQ outbox integration passed. Testcontainers 1.21.2 still receives HTTP 400 with empty Docker info over Windows named pipe; migration test remains enabled and is the one skip.
- Final host JAR started in tracked session as PID 42780 on 8081. Health and `/v3/api-docs` HTTP 200; anonymous SSE metric access HTTP 403. PostgreSQL 16.4, RabbitMQ and Flyway v7 validated. Production startup did not emit the generated fallback password warning.
- No JMeter/k6/wrk/hey executable available; no representative authenticated load test was run. Request count, throughput, average/p95/p99 latency, errors, CPU/memory and DB connection metrics are not available. Do not infer performance capacity.
- Release recommendation remains HOLD. Unclosed blockers: performance evidence, Testcontainers migration run, real refund gateway settlement/reconciliation, active in-flight HTTP/SSE graceful-shutdown behavior, and order/payment transaction behavior during database outage. Backup volume is local only; off-host replication, encryption, monitoring and alerting remain deployment work.

## 2026-12-22 — Pre-production hardening and release validation
- Read the current project status and development log before this work. Preserved application data and the existing PostgreSQL volume; did not stop unrelated Windows PostgreSQL or Tomcat services.
- Authenticated SSE HTTP checks against the running host application: Customer A requesting Customer B's order stream returned HTTP 400; an unauthenticated stream request returned HTTP 403; Customer B's own order stream returned HTTP 200 and an owner-scoped snapshot containing its order in `PENDING_PAYMENT`; after cancellation, reconnect returned HTTP 200 and the current `CANCELLED` snapshot. Temporary actors/orders were removed. Initial cleanup hit the order-status-history foreign key; corrected by deleting dependent history before orders and users, then verified zero temporary user rows remained. This did not hold Customer A's stream open while generating B's events, did not prove disconnect closes server resources, and did not test a genuinely expired JWT over an authenticated live stream. Those remain gaps.
- Database backup/restore drill: generated a custom-format `pg_dump` from the existing database, restored it to a new uniquely named temporary database, and compared table counts plus the synthetic order row. Matched counts were `2|1|1|1|0|7` (users, restaurants, orders, payments, refunds, Flyway version) in source and restored DB. Removed only the exact temporary restore DB, dump and synthetic source fixtures after verification. No existing volume was deleted or reset. V1–V7 clean migration also passed in the temporary-schema PostgreSQL tests. Did not take the shared database offline, so recovery after temporary DB unavailability is unverified.
- Security review: JWT signature/expiry validation, BCrypt password hashing, role checks and owner-scoped service/controller access are present; SQL uses parameter binding; webhook route requires HMAC and persisted event replay IDs; logs include request route/method/status/timing and trace context without request bodies or Authorization headers. No explicit CORS allowlist is configured (Spring does not grant arbitrary cross-origin access by default); deployments with a reverse proxy should validate trusted forwarded IP handling for remote-address rate limiting. Production profile now requires database, Redis, RabbitMQ and signing-secret environment variables; do not use local fallback secrets in production.
- Deployment hardening: Compose now requires process/environment-provided database and RabbitMQ passwords rather than insecure defaults and declares `unless-stopped` restart policies for PostgreSQL/Redis/RabbitMQ. `docker compose config --quiet` succeeded. Applied the same restart policy to the exact already-running service containers with `docker update`; all three remained healthy. Added production profile configuration, Docker image health check, non-root runtime UID 10001, and removed the Dockerfile's `-DskipTests`. README documents profiles/environment requirements and limitations. `docker build -t tomato-live:preprod-verify .` succeeded; the image build's embedded Maven run reported 37 tests, 0 failures/errors and 5 skipped because integration credentials/services were not provided in that build context and Testcontainers could not access a Docker socket. A subsequent attempted disposable `docker run` was blocked by Docker API permission denial in the command environment; no container runtime success is claimed.
- Full host regression: first attempted `clean package` failed because the pre-existing running Tomato PID 41116 held the JAR open; verified the exact command line and stopped only that Tomato process. A follow-up with incomplete test environment ran 37 tests, 0 failures/errors and 5 skips; this result was not treated as the final regression. Then set the actual `TOMATO_TEST_*` variables process-scoped from existing container configuration and ran `mvn '-Dmaven.repo.local=.m2/repository' clean package`: BUILD SUCCESS, 37 tests, 0 failures, 0 errors, 1 skipped. PostgreSQL integration tests applied V1–V7 to isolated schemas and passed; RabbitMQ outbox test connected to the live broker, tested confirmed publication and transport-failure path; PostgreSQL dispatch/payment/migration-schema integration tests passed. The one skipped test is Testcontainers migration because Java Testcontainers 1.21.2 receives HTTP 400 with an empty Docker info response labeled `npipe://\\.\\pipe\\docker_cli` while Docker CLI/Compose themselves work.
- Restarted the rebuilt JAR using `SPRING_PROFILES_ACTIVE=prod`, port 8081 and process-scoped credentials/secrets. PID 4220 initially started and returned HTTP 200 for health and OpenAPI, but later requests timed out. Verified it was the exact Tomato JAR PID before stopping it. Two intervening foreground launches found 8081 occupied by that process; the later runtime check showed the socket and PID. After restarting, current foreground tracked process PID 14656 started cleanly: PostgreSQL 16.4 connected, V1–V7 validated, schema version 7 current, RabbitMQ connection established, Tomcat started on 8081. From the same elevated Windows context as the process, health returned HTTP 200 `{"status":"UP"}` and `/v3/api-docs` HTTP 200; the process remains attached to a tracked command session. Sandboxed localhost requests timed out, so verification used the elevated context. Docker image itself was not runtime-verified.
- Performance phase: checked for `jmeter`, `k6`, `wrk`, and `hey`; none were installed. No load test was run and throughput, mean/p95/p99 latency, error rate, connection utilization, CPU or memory figures are unavailable. Do not infer or invent performance results.
- Release assessment: HOLD / not production-ready. Remaining blockers include performance measurement, live SSE event-isolation/disconnect resource cleanup test, Testcontainers Docker access, actual refund provider settlement/reconciliation, database outage recovery, and container runtime verification. Backup scheduling/retention and deployment graceful-shutdown behavior also need operational validation. Existing host app is running and verified independently of the Docker runtime limitation.
- Follow-up security finding: production-profile startup emitted Spring Boot's generated fallback in-memory development password even though Tomato's login service authenticates through its database service. Reviewed source and tests: the project does not inject or call Spring's auto-created `UserDetailsService`/global `AuthenticationManager`. Excluded only `UserDetailsServiceAutoConfiguration` in `application-prod.yml`; the custom stateless JWT filter chain, database login and password encoder remain configured. This prevents the fallback password from being generated/logged in the production profile.
- Rebuilt and retested after that fix with the exact `TOMATO_TEST_*` variables process-scoped: `mvn '-Dmaven.repo.local=.m2/repository' clean package` -> BUILD SUCCESS, 37 tests, 0 failures, 0 errors, 1 skipped. All four PostgreSQL isolated-schema integration tests and the live RabbitMQ outbox integration ran; the Testcontainers migration test remains the single skip. Final production-profile JAR PID 19272 is attached to the tracked terminal session on 8081; logs show no generated-password warning, all seven migrations current, and RabbitMQ connected. Elevated-context HTTP verification: health 200 and OpenAPI 200.
- Rebuilt the final container image after the production-profile fix: `docker build -t tomato-live:preprod-verify .` -> success. Its in-image Maven run had no host test service environment and no Docker socket, so four PostgreSQL/Rabbit integration tests plus the Testcontainers test were skipped there (5 skipped total); this is a build result only, not container integration evidence. Disposable image runtime remains unverified due terminal Docker API permission constraints.

## 2026-12-21
- Added `.mvn/jvm.config` preferring IPv4 stack and disabling IPv6 address preference.
- Confirmed project-local Maven repository path `.m2/repository`.
- Exact `curl -4 -I` POM check failed in the default sandbox context, but succeeded under approved network execution with HTTP 200.
- Ran network-enabled `mvn -U -Dmaven.repo.local=.m2/repository clean compile`: BUILD SUCCESS; 15 Java source files compiled.
- Ran an initial test command in default sandbox; it failed while resolving Surefire because default sandbox DNS was unavailable.
- Ran test command with approved network access: BUILD SUCCESS; 2 tests run, 0 failures/errors/skips.
- Ran clean package with approved network access: BUILD SUCCESS; executable `target/tomato-live-1.0.0-SNAPSHOT.jar` created.
- No application startup, DB migration, Docker integration or live API tests executed. Most required business modules remain incomplete.
## 2026-12-21 continued
- Inspected AGENTS.md, status/log, existing Java files, tests and migrations before order work.
- Began order pricing foundation by adding Flyway V3 `menu_items` table with restaurant FK, active flag, nonnegative numeric price and uniqueness per restaurant/name. This migration is not yet applied or verified.
- Order entities, service, controllers and tests remain incomplete; do not treat this partial phase as delivered.
## 2026-12-21 continued
- Began order module from existing V3 menu migration: added MenuItemEntity/Repository and OrderEntity/Repository.
- Added initial transactional order service with server-side price lookup, idempotency records and status history writes; added initial create/status/read controller contracts.
- First compile found an accidental literal backslash-n in OrderService; replaced it with a real line break. `mvn -Dmaven.repo.local=.m2/repository clean compile` then BUILD SUCCESS, 21 sources.
- `mvn -Dmaven.repo.local=.m2/repository test` BUILD SUCCESS: 2 tests, 0 failures/errors/skips.
- Database-backed order flow, migrations and API runtime remain unverified; order list/history and remaining modules still incomplete.
## 2026-12-21 continued
- Added order list and customer-scoped history endpoints/service queries. First compile exposed literal `\\n` characters introduced by PowerShell replacement; normalized to actual newlines and compile succeeded.
- Added `WebhookSignatureVerifier` for timestamped HMAC-SHA256 over raw bytes with constant-time comparison and 300-second caller-configured tolerance; added valid/tampered-body unit test.
- Maven test result: 3 tests, 0 failures, 0 errors, 0 skipped.
- Payment event database processing/webhook API and all remaining logistics modules are still incomplete. No runtime DB/API validation claimed.
## 2026-12-21 continued
- Implemented payment webhook controller accepting raw bytes and X-Signature; service verifies timestamp/HMAC then transactionally checks replay ID, persisted order amount/status, writes payment, activates order and records history.
- First compile found Jackson `readValue(byte[])` declares IOException; caught IOException as invalid JSON. Recompile passed.
- Regression test command passed: 3 total, 0 failures/errors/skips.
- Payment transaction behavior has not been tested against PostgreSQL; no full integration proof claimed. Remaining logistics modules are still pending.
## 2026-12-21 continued
- Implemented rider location service/controller: validates coordinates, timestamp freshness, heading and speed; verifies rider record; updates Redis GEO and PostGIS geography/last_seen_at. Controller enforces rider self-ownership.
- Added unit coverage for the 60-second online predicate.
- Ran clean compile: BUILD SUCCESS (26 Java sources).
- Ran test: BUILD SUCCESS (4 tests, 0 failures/errors/skips).
- Redis/PostGIS behavior and rider endpoint not exercised against live services; dispatch remains next incomplete module.
## 2026-12-21 continued
- Added RabbitMQ durable dispatch queue, READY transition after-commit queue publication, dispatch listener, nearest online rider candidate query with 10km radius and capacity filter, 30-second offers, offer listing and acceptance endpoint.
- Acceptance uses offer row lock, expiry/ownership checks, conditional unique assignment insert and capacity check. This source has no concurrency/integration proof; stronger rider row lock and offer expiry/retry workflow remain required.
- Ran clean compile: BUILD SUCCESS (30 Java sources).
- Ran test: BUILD SUCCESS (4 tests, 0 failures/errors/skips).
- No live infrastructure verification performed.
## 2026-12-22
- Added scheduled persistent offer expiry scan. Expired offers are recorded by setting accepted_at; worker attempts a next offer while prior rider offer rows exclude repeat offers.
- Added rider row `FOR UPDATE` lock to offer acceptance before conditional capacity/assignment insert, in addition to offer row lock and unique order assignment.
- Compile first found a literal `\\n` token in the generated DispatchService update; fixed it and reran compile successfully (31 sources).
- Regression tests passed: 4 tests, 0 failures/errors/skips.
- No PostgreSQL/Rabbit integration evidence. Queue is not outbox-backed; crash gap after committed READY event remains a reliability defect.
## 2026-12-22 continued
- Added V4 outbox reliability migration with status, attempts, next attempt, last error, updated time and ready index.
- Replaced after-commit Rabbit publish with an outbox insert in the READY order transaction.
- Added scheduled OutboxPublisher using row locks/skip locked, persistent queue messages and correlated publisher confirms; ack marks published, failure retries with bounded backoff and DEAD state after 10 tries.
- Fixed generated JSON payload quoting and corrected Rabbit default exchange routing to the durable queue name after compile review.
- clean compile succeeded with 32 sources; test passed 4 tests (0 failures/errors/skips).
- No PostgreSQL/Rabbit integration run. Robust DLX/manual ack and recovery tests still pending.
## 2026-12-22 continued
- Added secure admin outbox DEAD retry endpoint with audit log insertion; SecurityConfig restricts /api/admin/** to ADMIN.
- Added authenticated SSE tracking endpoint with snapshot and periodic order/rider-location records; shared 4-thread scheduler; emitter completion/error/timeout cancels task. Compile first showed unavailable 4-arg scheduler overload; changed to Duration-based supported overload.
- Added EVAL_ENABLED-gated actor creation API, persisting users, customer/restaurant/rider records, rider capacity/coordinates, returning role-specific JWTs.
- Compile succeeded with 38 sources; tests passed 4/4 (0 failures/errors/skips).
- Runtime services, migrations and actor/SSE/outbox APIs remain unverified; no claims of integration success.
## 2026-12-22 continued
- Corrected Docker Compose flow mapping/YAML quoting. Compose configuration validation succeeded; startup failed because Docker Desktop Linux engine named pipe was unavailable.
- Added support ask API that requires an order UUID and reads only customer-owned persisted order status; it explicitly withholds ETA when no verified estimate exists. Added grounding unit tests.
- Latest support source compiled successfully with 40 sources.
- Latest test invocation stalled during Mockito agent initialization and was interrupted; final result unknown. No success claim. Earlier 4-test suite had passed before this addition.
- Next: rerun Maven tests to resolve the stalled test, then address remaining Rabbit reliability and add PostgreSQL/Rabbit integration tests once Docker engine is available.
## 2026-12-22 continued
- Investigated interrupted tests by executing OrderStatusTest individually: 2 passed.
- Executed SupportServiceTest individually; it stalled after Mockito/Byte Buddy agent dynamic attach warnings and was interrupted. Replaced Mockito in this unit test with SupportOrderReader abstraction and a deterministic fake implementation. Mockito dependency remains for other test work.
- Full clean compile succeeded: 42 Java sources.
- Full test suite succeeded: 6 tests, 0 failures/errors/skips.
- clean package succeeded; executable JAR repackaged.
- Docker compose config validates; compose startup is blocked by missing Docker Desktop Linux engine pipe.
- AI provider integration and infrastructure integration remain incomplete; support currently uses actual authorized order facts only.
## 2026-12-22 continued
- Added optional OpenAI-compatible delay classification using Spring RestClient with AI_API_URL, AI_API_KEY and AI_MODEL environment settings. The model receives only verified order status and question; response is restricted to fixed labels, failures return UNKNOWN, and customer status/ETA remain backend-authoritative.
- Compile succeeded with 44 Java sources.
- Regression tests passed: 6 tests, 0 failures/errors/skips.
- Removed Mockito use from support tests after isolated test hang following dynamic Byte Buddy attach; test now uses a simple reader fake. Isolated OrderStatusTest passed.
- Added architecture doc and AI environment examples. Provider call itself is not tested against a live provider.
## 2026-12-22 continued
- Added MockRestServiceServer tests for AI provider allowed label, invalid/hallucinated output, and provider 5xx fallback. Targeted provider tests passed 2/2.
- Added ETA service using PostGIS coordinates, freshness check, Haversine straight-line distance, configurable speed/buffer and explicit estimate basis. SSE now publishes ETA availability/minutes/basis. Unit distance test added.
- Added restaurant-owned menu list/create/update/delete/availability endpoints with RESTAURANT role and owner validation, price/name validation and persistence.
- Compile passed with 47 Java sources. Full unit suite passed 9/9.
- A wrapper command misspelled Maven executable after successful compile; separately reran the intended Maven test command successfully.
- Runtime verification remains blocked by unavailable Docker Desktop engine. No provider/Postgres/Redis/Rabbit runtime checks claimed.
## 2026-12-22 continued
- Implemented Redis-backed request limiting filter: login 10/min/IP, payment webhook 120/min/IP, support 20/min/IP. Requests fail closed with 503 on Redis errors and return 429 plus Retry-After when over limit. Rider five-second pings are not limited.
- Added rate policy unit test. Clean compile succeeded with 49 Java sources; full tests passed 10/10; clean package succeeded.
- Docker engine remains unavailable; infrastructure runtime checks blocked.
- Next priority: add integration/security tests for Spring filter and database/dispatch concurrency when infrastructure permits; finish docs, Rabbit DLX/manual ack and structured JSON logs.
## 2026-12-22 continued
- Added V5 restaurant availability column migration.
- Added authenticated restaurant profile GET/PUT /me with name, optional coordinates and availability; controller enforces restaurant role and self ownership.
- Dispatch candidate selection now excludes unavailable restaurants.
- Added rider per-ID Redis cooldown of 2 seconds to prevent excessive location updates while permitting expected five-second pings.
- Clean compile succeeded with 50 Java sources; full unit suite passed 10 tests, 0 failures/errors/skips.
- No DB/Redis integration executed because Docker Linux engine remains unavailable.
- Next: complete Rabbit manual ack/DLX retry and structured JSON logging, then add database integration tests when infrastructure is available.
## 2026-12-22 continued
- Added RabbitMQ durable direct exchanges, durable dispatch/retry/dead queues, 5s retry TTL routing, manual listener acknowledgement, bounded three retries and DLX on poison/permanent failures.
- Added order row lock and active-offer guard in offerNext to reduce duplicate offers on concurrent redelivery.
- Added logstash-logback-encoder and JSON logback configuration with MDC and service field. Corrected publisher confirm/returns settings to spring.rabbitmq properties after review found they were mistakenly nested under app.
- First compile attempt could not download new encoder in restricted context; approved network compile succeeded, 50 sources.
- Full tests passed: 10/10, 0 failures/errors/skips.
- clean package succeeded with 10 tests passing and executable JAR created.
- No broker/DB runtime proof; infrastructure remains blocked by unavailable Docker engine. Rabbit retry/dead behavior remains unverified.

## 2026-12-22 — Java environment and launch attempt
- Inspected JDK roots: JDK 17.0.12 and JDK 21.0.12 were present; `latest` was not a JDK. Selected `C:\Program Files\Java\jdk-21.0.12`, verified Java/Javac executable files and amd64 runtime.
- Updated only user Java environment settings: corrected `JAVA_HOME`; removed stale Java 17-era invalid bin path and kept a single `%JAVA_HOME%\bin`. Verified `java -version`, `javac -version`, and `mvn -version` all show 21.0.12 (Maven 3.9.12).
- Initial normal `mvn clean install` compiled 50 main and 7 test source files, passed 10/10 tests, then failed installing to the default cache due access denied. Retried with authorized cache access: `mvn clean install` succeeded, including packaging and artifact install.
- Attempted Docker Compose; blocked by missing Docker Desktop Linux engine pipe. Attempted Spring Boot run; app initialization reached Flyway and failed because PostgreSQL at configured localhost rejected password authentication for `tomato`. No API response or listening HTTP server verified. Configured port is 8080.
- Next unblocker: start Docker Desktop Linux engine (or provide valid PostgreSQL credentials and running Redis/RabbitMQ), then rerun Compose/application and verify `/actuator/health` and `/docs`.

## 2026-12-22 — PostgreSQL auth and boot verification
- Found host port 5432 was held by a separate native PostgreSQL process (PID 6024). This explained why TCP auth at localhost:5432 failed while the Compose Postgres itself was healthy.
- Updated `docker-compose.yml` to map host 5433 -> container 5432, changed the app JDBC default and `.env.example` to localhost:5433, and recreated only the Postgres container. Existing `pgdata` volume remained attached. Container became healthy; host-side `psql` verified login and `current_user/current_database` on port 5433.
- Initial app launch with wrong/unresolved config surfaced a circular placeholder; no source was changed for that. After using resolved process credentials, PostgreSQL connected and Flyway ran; Hibernate then found `refresh_tokens.token_hash` was CHAR(64) while entity expects VARCHAR(64). Added forward-only `V6__refresh_token_hash_varchar.sql` ALTER COLUMN TYPE VARCHAR(64), preserving existing token rows.
- Rebuilt with `mvn clean install`: success, 10 tests passed, zero failures/errors/skips. JPA initialized on the next startup. Port 8080 was then found occupied by unrelated Eclipse Tomcat PID 11840, which returned HTTP 404 for `/actuator/health`; that process was left untouched.
- Reviewer rejected persistent storage of the database password in user environment, and subsequent elevated calls were rejected after approval usage limit. Process-scoped launch on port 8081 and HTTP checks remain pending. No role alteration, database reset, volume deletion, or secret output occurred.

## 2026-12-22 — Safe startup and HTTP verification
- Read project instructions/status/config; checked Compose containers and port mappings using read-only Docker inspection. All three infrastructure containers reported healthy. Credential values were read directly into a process environment and not displayed or persisted.
- Ran `mvn org.springframework.boot:spring-boot-maven-plugin:3.5.3:run` with `SERVER_PORT=8081`, host JDBC URL at port 5433, and process-only PostgreSQL/RabbitMQ credentials. Spring Boot completed startup; Flyway validated six migrations at version 6, JPA initialized, RabbitMQ connected, and Tomcat listened on 8081.
- HTTP checks: `/actuator/health` -> 200 UP; `/docs` -> 302 to Swagger; `/swagger-ui/index.html` -> 200; `/v3/api-docs` -> 200; unauthenticated `/api/auth/me` -> 403 expected. `/api/auth/login` returned 403 even with valid JSON and a nonexistent smoke identity; no row was created. This is an unresolved auth/API security issue, not a successful auth verification. `/api/eval/actors` with empty payload returned 403 and did not create actors.
- Infrastructure checks: container PostgreSQL `pg_isready` accepted connections, Redis returned PONG, RabbitMQ diagnostics ping succeeded. Application startup also logged a Rabbit connection. Aggregate actuator health returned UP.
- `mvn test`: 10 tests passed, zero failures/errors/skips. Reviewed tests: only unit tests; no Testcontainers, concurrency or end-to-end order workflow tests exist yet. Those remain the next implementation/verification work.
- Added `.gitignore` for environment files and build/local artifacts; no secrets added. No existing data volumes or unrelated services changed. Tomato command session is still running on 8081.

## 2026-12-22 — Migration integration test attempt and API smoke result
- Added isolated PostgreSQL/PostGIS Flyway migration test. It verifies six migrations and V6 token_hash type/length; no existing Compose DB or volume is used.
- Fixed a test compilation issue after checking Flyway's actual API (`MigrateResult.migrationsExecuted` field). `mvn test` then completed: 11 tests, 10 passed, 0 failures/errors, 1 skipped. Testcontainers skipped the integration test because its Java Docker provider could not access/configure the named pipe. Docker CLI health checks separately succeeded; no claim of Testcontainers execution is made.
- No-write HTTP auth smoke with a valid-shaped nonexistent account returned 403 (unexpected) and created no data. Mark this as a defect, not verified auth success. Existing `/api/auth/me` unauthenticated denial is expected. Health, Swagger and OpenAPI checks remain verified from the running app.
- Next: investigate the public auth matcher/403 in the actual Spring security chain; then resolve Testcontainers Docker client access, execute migration integration, and continue DB/Redis/Rabbit dispatch tests. Current app process remains on 8081.

## 2026-12-22 — final checkpoint after test attempt
- Rechecked the live app: TCP listener on 8081 present; `/actuator/health` -> 200 UP; Swagger UI -> 200; `/v3/api-docs` -> 200.
- Full `mvn test`: 11 discovered, 10 passed, 0 failed/errors, 1 skipped. Testcontainers test is skipped because its Docker Java provider cannot access/configure the Docker named pipe, despite Docker CLI and running services being usable from approved commands.
- Tried a focused MockMvc test for auth login accessibility; the test context stalled before assertions. Removed only the newly authored, incomplete test (no pre-existing test removed). Live `/api/auth/login` still responds 403; this is explicitly left unresolved.
- Current process continues on port 8081. Remaining priorities: fix and test public auth login route; resolve Testcontainers Java Docker provider permissions; add DB/dispatch concurrency, Rabbit retry/DLX, Redis GEO, and complete order workflow tests.

## 2026-12-22 — Login 403 fix, auth verification and integration checkpoint
- Reproduced and traced the login 403 to an uncaught invalid-credentials exception followed by a denied `/error` dispatch. The login route itself was public and CSRF was disabled for this stateless bearer-token API.
- Implemented safe error mapping and explicit public logout matcher. Added unit tests for auth controller/error contract, login/refresh/logout service behavior, and JWT rejection cases.
- Controlled HTTP verification: customer registration/login/me, wrong password, refresh rotation, old-token reuse rejection, logout and revoked-token rejection all returned expected statuses; temporary customer removed. Restaurant and rider authorized routes returned 200; wrong-role requests returned 403; invalid JWT returned 401; non-admin admin request returned 403. Admin route with a missing random resource returned 404 after handler fix.
- Rider runtime smoke: fresh location accepted, stale location rejected, Redis GEO membership confirmed; temporary rider data and GEO test member cleaned up.
- Rabbit runtime smoke: durable topology confirmed; marked malformed event traversed retry and dead-letter routing and was removed after exact-message inspection.
- PostgreSQL isolated-schema migration test applied migrations V1–V6 against the running PostgreSQL service and validated the V6 column; random schema dropped after test.
- Final command `mvn '-Dmaven.repo.local=.m2/repository' package`: BUILD SUCCESS, 25 tests run, 0 failures/errors, 1 skipped; app JAR repackaged. Testcontainers alone remains skipped/blocked because Java's Docker named-pipe API probe returned HTTP 400, even though Docker CLI and the running services were available.
- No secrets were printed or written. Existing databases, data volume, Windows PostgreSQL and Eclipse Tomcat were untouched.
- Next work: test transactional payment/order workflow against isolated records; add real PostgreSQL dispatch concurrency/capacity and outbox recovery tests; exercise SSE/support APIs and complete remaining runtime checks. Do not mark these verified until executed.
- Added PostgreSQL payment integration coverage in a random disposable schema: successful transition, duplicate event, amount mismatch, and constraint-induced rollback. Focused test passed 1/1.
- Final clean package regression after this addition: `mvn '-Dmaven.repo.local=.m2/repository' clean package` -> BUILD SUCCESS, 26 tests, 0 failures/errors, 1 skipped. The PostgreSQL payment and migration schema tests passed against PostgreSQL 16.4; Testcontainers migration case remained skipped because its Java Docker pipe discovery returned HTTP 400.
- After `clean package`, runtime recheck found no listener on 8081 and the health request timed out. Therefore the app is not claimed to be currently running; prior HTTP/infra checks are historical and were successful at the time. Restart still requires process-scoped credentials from the container.

## 2026-12-22 — Production readiness continuation
- Confirmed Compose PostgreSQL/Redis/RabbitMQ are healthy; direct readiness checks succeeded (`pg_isready`, Redis `PONG`, RabbitMQ diagnostics ping).
- Source review found public registration could create restaurant/rider role users without corresponding restaurant/rider records. Restricted it to CUSTOMER and added a test rejecting RESTAURANT, RIDER and ADMIN. This closes the role assignment and broken-profile path without changing evaluation actor creation.
- Ran full `mvn '-Dmaven.repo.local=.m2/repository' clean package`: BUILD SUCCESS, 27 tests (26 passed, 0 failed/errors, 1 skipped). Both PostgreSQL temporary-schema tests ran and passed; Testcontainers migration test skipped on Docker named-pipe Java provider HTTP 400.
- Restarted the confirmed Tomato JAR process on 8081 after package. Live evidence: actuator health 200, OpenAPI 200, unauthenticated `/me` 403, ADMIN public registration rejected 400, unsigned webhook 401 and unauthenticated order list 403. Current listener PID was verified as Java 21 running `tomato-live-1.0.0-SNAPSHOT.jar`.
- Current limitations: no complete order/payment success HTTP journey or refund provider behavior; dispatch capacity/concurrency and outbox failure/restart are not proven; SSE/support endpoints not end-to-end verified. Do not report these features as complete based solely on compilation/unit tests.

## 2026-12-22 — End-to-end production verification continuation
- Full runtime order path passed with temporary actors: customer registered/logged in; restaurant menu and rider location set; order created; signed webhook processed and duplicate returned `DUPLICATE`; restaurant accepted and marked ready; RabbitMQ-driven offer appeared; rider accepted, picked up and delivered; customer read returned `DELIVERED`; support returned persisted status. All temporary records and Redis keys removed.
- Fixed two runtime defects discovered during the workflow: customer registration omitted the required `customers` row; order create issued JDBC child inserts before JPA flushed the parent. Customer profile now persists transactionally; order creation calls `saveAndFlush`. Added generic safe 409 handling for database integrity conflicts.
- Added rider role authorization for `PICKED_UP`/`DELIVERED`, requiring an existing assignment. Customer cancellation is restricted to unpaid pending orders; paid cancel/refund is unsupported without a refund integration.
- Added real PostgreSQL dispatch race test. Focused run passed 1/1: only one active offer under concurrent duplicate dispatch; rider capacity 1 held under concurrent accepts; expired offer advanced to another rider; assigned order was not reoffered.
- Webhook checks: valid signed event succeeded, duplicate was idempotent, invalid signature -> 401, signed `payment.failed` -> 400 (no failure event support). PostgreSQL payment integration covers amount mismatch and transaction rollback. Refund functionality is not implemented.
- SSE check emitted initial snapshot and an `order-update` after a real restaurant transition; unauthenticated subscription -> 403. Support API returned the actual final order status. Reconnect and cross-user owner checks remain unverified.
- Final `mvn '-Dmaven.repo.local=.m2/repository' clean package` succeeded: 30 tests total, 29 passed, zero failed/errors, one Testcontainers test skipped. PostgreSQL migration/payment and dispatch integration tests passed in isolated schemas.
- Final packaged JAR is running on port 8081; actuator health 200 UP, OpenAPI 200; PostgreSQL, Redis and RabbitMQ probes succeeded.
- Outbox happy path is observed indirectly through dispatch offer delivery. Publisher failure recovery/restart, confirm failure and duplicate-message integration remain unverified. Testcontainers stays blocked by Java named-pipe Docker discovery. Do not report full production readiness.

## 2026-12-22 — Payment failure, refund requests, and outbox reliability
- Added forward-only Flyway V7: payment currency/gateway reference, webhook event audit rows, and refund request rows with idempotency and lookup indexes. The latest packaged app applied V7 to the existing schema; no database or volume was recreated.
- Payment webhook now handles signed `payment.failed` events transactionally, validates event/order/payment details and amount/currency/reference, records audit history, deduplicates event IDs, and avoids changing the order to placed on failure. A later valid success can transition the pending order. HTTP smoke evidence: valid signed failure -> 200 `FAILED`; invalid signature -> 401. PostgreSQL integration tests exercise duplicate failure, failure-to-success transition, amount validation and rollback.
- Added authenticated restaurant-owner/admin refund request endpoint. It validates positive two-decimal amount, currency and captured-payment balance; locks payment for concurrent requests; persists status and audit information; and returns the prior request for same idempotency key. Integration tests exercised partial/full request bounds, duplicate idempotency, over-refund rejection, and two concurrent requests against a limited captured amount.
- Refund limitation: there is no payment gateway/refund interface in the existing architecture. The endpoint persists `REQUESTED` records only; it does not issue or settle refunds and does not claim funds were returned. Refund success/failure settlement lifecycle remains unimplemented pending a real existing gateway contract.
- Hardened outbox publish result handling: only ack with no returned/unroutable message marks an event published; mandatory RabbitTemplate publishing is enabled. Integration tests exercised actual RabbitMQ confirmed publication, deterministic broker NACK, returned/unroutable message, actual transport failure, a new publisher instance recovering a pending event, duplicate poll after published state, and bounded retry reaching DEAD at the configured attempt limit. The recovery simulation used a replacement publisher instance in the same test process, not an OS-level application restart.
- Final regression command: `mvn '-Dmaven.repo.local=.m2/repository' clean package` -> BUILD SUCCESS; 31 tests, 0 failures, 0 errors, 1 skipped. PostgreSQL temporary-schema payment/refund and outbox tests, dispatch concurrency and migration schema tests ran. The one skipped Testcontainers test remains blocked because the Java Docker client cannot access the named pipe; it is not counted as a pass.
- After packaging, attempted `GET http://localhost:8081/actuator/health`; request timed out and no listener was found on port 8081. Therefore current app startup/HTTP health is NOT verified after V7. Earlier live payment checks were completed against the app before the final probe failure; exact test outcomes are recorded above.
- SSE security/recovery gap remains: prior owner snapshot/live update and unauthenticated denial were verified, but no new automated proof covers cross-customer isolation, reconnect/missed-event replay, or connection cleanup. Do not claim full SSE recovery or production readiness.
- Temporary HTTP actors and their associated rows from payment/refund smoke were subsequently removed; a final query for both exact temporary user IDs returned zero. The first cleanup attempt hit an audit-log foreign-key constraint; cleanup was corrected with dependent audit rows removed first.

## 2026-12-22 — Final reliability verification and runtime recovery
- Inspected Compose and confirmed PostgreSQL, Redis, and RabbitMQ were all healthy. Docker context is `desktop-linux`, the CLI endpoint is `npipe:////./pipe/dockerDesktopLinuxEngine`, and Docker client/server report 29.6.2. The packaged Tomato process was confirmed as the initial 8081 owner; health and OpenAPI both returned 200.
- Performed a real application-process outbox restart test. The first attempt was invalid because the poller published before shutdown completed; it was not counted. In the controlled retry, the Tomato PID was stopped and port 8081 confirmed clear before inserting a random synthetic `ORDER_READY` event referencing a nonexistent order. PostgreSQL showed `PENDING:0` while the app was stopped. The JAR was restarted as PID 36888; health returned 200 and the event changed to `PUBLISHED:1`. The test row was deleted. A later clean-package restart brought up the latest JAR as PID 2916, still listening on 8081.
- Added a provider-neutral `RefundGateway` port. Its request carries payment reference, amount, currency, reason, and idempotency key; status types represent requested/succeeded/failed and provider failure codes; status lookup and reconciliation-since are included. Added three contract tests. No gateway adapter or credentials were available, so settlement remains incomplete and no fund movement is claimed.
- Updated JWT verification to expose the signed token expiry to the request authentication. SSE stream lifetime is now bounded by that verified expiry; each reconnect emits a fresh authoritative snapshot, event IDs are included, ownership is checked on initial read and every poll, and existing completion/error/timeout callbacks cancel scheduled polling. Added three controller tests for non-owner rejection before stream creation, owner-scoped reconnect setup, and expired-token immediate timeout. These are controller unit tests; live authenticated cross-customer HTTP delivery and client-disconnect cleanup are not yet verified, and status-history replay of every missed intermediate event is not implemented (reconnect recovers current state by snapshot).
- Docker CLI/context can reach the Linux engine, but Testcontainers 1.21.2 still fails both automatic discovery and explicit `DOCKER_HOST`/`docker.host=npipe:////./pipe/dockerDesktopLinuxEngine` probes with HTTP 400. The response is an empty Docker info payload labelled with `npipe://\\.\\pipe\\docker_cli`; the existing migration test was not modified or disabled and remains skipped by `disabledWithoutDocker=true`.
- Full command `mvn '-Dmaven.repo.local=.m2/repository' clean package` ran with credentials held only in the Maven process environment. Result: BUILD SUCCESS, 37 tests, 0 failures, 0 errors, 1 skipped. Dispatch concurrency, outbox reliability against actual RabbitMQ plus PostgreSQL, payment/refund PostgreSQL integration, and isolated-schema migration tests all passed. Testcontainers migration remains the one skip.
- Restarted the just-packaged JAR using process-scoped credentials sourced from Compose; startup log identifies Java 21.0.12, validates seven migrations, reports schema version 7 current, and starts Tomcat on 8081. Latest HTTP health and `/v3/api-docs` both returned 200; port listener PID 2916 was verified. Startup log inspection showed no errors. No database volume or unrelated service was changed.
- Remaining production blockers: provider-backed refund submission/settlement/reconciliation, authenticated HTTP proof of SSE cross-customer isolation and actual disconnect cleanup, persisted replay of missed intermediate SSE events, and the Testcontainers Docker client mismatch. Do not claim production readiness.
- Final SSE follow-up: added stable event IDs and per-connection suppression of unchanged poll results; retained JWT-expiry-bounded streams and fresh owner-scoped reconnect snapshots. Re-ran the same clean package after this change: BUILD SUCCESS, 37 tests, 0 failures/errors, 1 skipped. Restarted the final JAR as PID 41116; Flyway validated V1–V7, startup completed on 8081, `/actuator/health` and `/v3/api-docs` returned 200, and no startup error was found.

## 2026-12-22 — Host recovery and live release probe
- Read the new host-recovery instruction and inspected AGENTS.md, project status/log, README, release runbook, load evidence, and the disposable database-outage report.
- Elevated read-only CIM query identified PID 42780 as Java 21.0.12 owned by the signed-in user, parent PID 42192, with command line referencing the default Tomato JAR. It owns IPv4 and IPv6 listeners on port 8081. No process was terminated, suspended, or modified. The default JAR's recorded last-write time is later than this process's start time; the running process therefore cannot be assumed to have loaded the current on-disk artifact.
- Repeat live HTTP checks: health 200 on three attempts, OpenAPI 200; `/docs`, Swagger UI index, nonexistent-account login, and unauthenticated `/api/auth/me` returned 403. The `/me` denial is expected. The docs and login results conflict with the current source matchers and handler tests. No customer was registered and no successful authentication claim is made.
- Docker CLI required the approved elevated context. Read-only `docker ps` showed PostgreSQL, Redis, and RabbitMQ healthy, and backup worker up. No containers were changed. Current unprivileged process environment has none of the required database/Rabbit/JWT/payment variables.
- The JAR exclusive-read probe confirmed a conflicting file handle. Restart Manager failed at session creation with Win32 error 29; OpenFiles reports local handle tracking disabled and access denied. No `handle.exe` was found in checked standard paths. PID 42780 is the active application process and references the JAR, but exact kernel handle ownership could not be confirmed. The latest unique release JAR was hashed without modification: SHA-256 `9F4111D3F66A5A15D519B1D7AB12BF49423D71DEB74A31C279B56CC620040A91`.
- No build was rerun because the full source-copy clean package already passed 45/46 tests (the one skip is the Testcontainers Docker discovery case), and the locked default artifact was not overwritten. Current release remains HOLD. Replacing the existing 8081 process is blocked by the explicit no-termination instruction; no approved host secret source or controlled login credentials are available in the current shell.

## 2026-12-22 — Full root build, safe output, and install recovery
- Added Maven profile `safe-output`, directing artifacts to `target/release-verification`. The profile is opt-in and leaves normal Maven paths unchanged. This was needed because the current host app process references the default target JAR and the JAR cannot be exclusively opened.
- From the actual repository root, `mvn '-Dmaven.repo.local=.m2/repository' -Psafe-output clean compile` succeeded with 58 Java sources; `test-compile` succeeded with 18 test sources; `test` and `package` each succeeded with 46 tests, 0 failures, 0 errors, 5 skipped. The skips were four environment-gated PostgreSQL/Rabbit tests and one Docker-dependent Testcontainers migration.
- A fresh disposable PostgreSQL/PostGIS-only regression passed 44/46 tests, 0 failures/errors, 2 skipped. Actual dispatch concurrency, payment webhook and isolated migration schema tests ran against PostgreSQL 16.4 and applied all seven migrations; Testcontainers and RabbitMQ outbox remained skipped. The disposable database container was removed. Existing services and volumes were not changed.
- Two attempts to combine fresh PostgreSQL and RabbitMQ for the outbox suite failed before tests: RabbitMQ exited with exact log error `Error when reading /var/lib/rabbitmq/.erlang.cookie: eacces`. A separate no-volume RabbitMQ diagnostic container did start and passed `rabbitmq-diagnostics -q ping`, then was removed. Outbox current-run integration remains blocked; no claim of a pass is made.
- First host install attempt failed before the install phase because Maven Central DNS returned `No such host is known: repo.maven.apache.org` resolving `maven-install-plugin:3.1.4`. Used a temporary Maven 3.9.12/Java 21 container with the actual project root mounted and project-local `.m2/repository`; `-Psafe-output install` succeeded, 46 tests, 0 failures/errors, 5 skipped. Then host `mvn -o '-Dmaven.repo.local=.m2/repository' -Psafe-output install` succeeded with the same test counts. No global Maven setting or cache was changed.
- Built the unique Docker tag `tomato-live:host-validation-20261222`; build succeeded. Inspect reported image ID `sha256:ebd39af58965122a0d9fb4692ad457098150aacbeccc3aa7d88a8cb4db0a0de0`, size 189,178,198 bytes, user `10001:10001`, and an actuator healthcheck. Build-stage tests had 5 skips; the new image itself was not started.
- Runtime HTTP probe and process permissions remain unchanged: PID 42780 was not stopped; 8081 health/OpenAPI returned 200, but docs/login returned 403. User approval to stop exactly that process is still pending. Release status remains HOLD.

- Post-install artifact verification: 	arget/release-verification/tomato-live-1.0.0-SNAPSHOT.jar, 81,142,795 bytes, SHA-256 3984A3ACB5C6DDD83B718AF3883AE5F1C09C70720CF379B974457DDE7ECDFFD3; archive contains 161 BOOT-INF classes and 109 nested libraries. Host 8081 still maps to PID 42780; health and OpenAPI returned 200 while /docs and Swagger UI returned 403. Existing Compose services remain healthy; no temporary test container remained.
- 2026-12-22 continuation: added `SecurityRouteAuthorizationTest` covering public login routing, docs route security pass-through, and authenticated endpoint denial. The test first failed in the host JVM when Windows reported native memory/pagefile error 1455; its stale host Surefire XML reports three test errors from that failed run. Removed only the resulting `hs_err_pid39348.log` and `replay_pid39348.log` files after matching their names/timestamps.
- Rebuilt through Docker BuildKit without touching the running host app or existing Compose volumes: `docker build --pull=false -t tomato-live:host-validation-20261222c .` completed successfully. Retrieved completed build log `q9o7wfg0lrzaas4nz14fm4rzi`: Dockerfile Maven `clean package` BUILD SUCCESS, 49 tests, 0 failures/errors, 5 skipped; `SecurityRouteAuthorizationTest` was 3/3 passed. Four database/broker-gated test classes and Testcontainers migration were skipped, not passed. Image digest `sha256:716099f4daea492d9bc68f31bcc69ff7f8569dfdb114206796234b65a818b04f`; image was not started.
- BuildKit history listing required elevated access, which succeeded. Root host reports are stale for this latest suite and host native memory is constrained. Earlier SHA-256 `3984A3ACB5C6DDD83B718AF3883AE5F1C09C70720CF379B974457DDE7ECDFFD3` is for the pre-route-test root installed JAR only. No claim that PID 42780 uses the newly built code. It remains untouched because the user has not authorized stopping it. Release stays HOLD.

## Business support ETA and load replay checkpoint

- Updated `SupportService` to include the existing ETA estimate and basis when available. Added tests for available, unavailable and missing-order cases.
- Updated the load runner to check the first order replay per scenario. Added three Python unit tests.
- `python -m unittest discover -s scripts/tests -v` passed 3 tests. Python compilation passed.
- Maven selected business test run and selected-test package passed 43 tests each, with 0 failures, errors or skips. The first targeted run stalled during dynamic agent loading and was interrupted; replacing the test mock with a small fixture resolved the stall. Targeted rerun passed 11 tests.
- Exact commands and limitations are recorded in `docs/TOMATO_LIVE_FINAL_ACCEPTANCE_REPORT.md`. No full regression or live authenticated workflow was established. Release remains HOLD.

## Load measurement follow-up

- Replaced the final-state-only capacity check in `scripts/load/verify-workflow.py` with an interval overlap calculation based on assignment and terminal history timestamps. Missing terminal history is treated conservatively as an open assignment.
- Added `scripts/tests/test_capacity_intervals.py`. `python -m unittest discover -s scripts/tests -v` exited 0 with 8 passed, 0 failures/errors/skips. `python -m py_compile scripts/load/verify-workflow.py` exited 0.
- The SQL query was not executed against a live database in this pass. No load metrics or full Maven regression results were collected. Release remains HOLD.

## Isolated business verification follow-up

- `Get-Content PROBLEM_STATEMENT.md` reported the root file absent. The original requirement mapping remains blocked.
- `& .\scripts\test-isolated-database.ps1 -BusinessOnly` initially exited 1 on Docker named-pipe permission. The approved retry exited 0 with 10 passed, 0 failures/errors/skips, plus a PostgreSQL capacity-query fixture check. V1–V13 migrations ran in isolated schemas.
- Changed `RiderLocationService.isOnline` to mark the 60-second boundary offline, matching dispatch eligibility. Updated its boundary test.
- Shared `scripts/load/capacity-intervals.sql` between the workflow and a PostgreSQL fixture check. Added `-CapacitySqlOnly` and independent A/B workflow selection with separate output files.
- Selected Maven test and package runs each passed 43 tests, 0 failures/errors/skips. Python unittest discovery passed 10 tests; Python compilation and PowerShell parsing succeeded. See the acceptance checkpoint for commands.
- Full Maven regression was not run. No authenticated load scenario was run. Authentication and security code were unchanged. Release remains HOLD.

## Support and deployment verification

- `Test-Path .\PROBLEM_STATEMENT.md` returned False.
- Added `SupportOrderPostgresIntegrationTest` and included it in `-BusinessOnly`. The isolated suite exited 0 with 11 passed, 0 failures/errors/skips. It reads a persisted order and ETA and checks missing-provider fallback.
- Built `tomato-live:local-verification` locally from the Dockerfile streamed with `-DskipTests` for image assembly. Docker build exited 0. The unmodified Dockerfile's full test stage was not run.
- Added `compose.app.yml` as an opt-in application service. Merged Compose `config --quiet` exited 0 with process-only placeholder values. No deployment or image push occurred.
- Updated README with setup, environment, API, SSE and design information. Authentication and security code were unchanged.

## Acceptance checklist and startup verification

- `Test-Path .\PROBLEM_STATEMENT.md` returned False. The original specification remains unavailable in the visible workspace.
- `& .\scripts\test-isolated-database.ps1 -StartupOnly -ApplicationJar 'target/release-verification/tomato-live-1.0.0-SNAPSHOT.jar'` exited 0. The isolated application returned HTTP 200 / UP from `/actuator/health`.
- Added a PASS/FAIL/BLOCKED checklist to PROJECT_STATUS.md with commands and narrow evidence boundaries. No authentication or security code was changed. No deployment or push occurred.

## Specification availability check

`Test-Path .\PROBLEM_STATEMENT.md` returned True. `Get-Item -LiteralPath .\PROBLEM_STATEMENT.md` reported Length 0 and `Get-Content -LiteralPath .\PROBLEM_STATEMENT.md -Raw` returned no content. Updated the acceptance checklist and traceability reports to record the empty specification. No application changes or new test runs were made.

## Specification mapping and business fixes

- `Get-Item` reported 4,224 bytes for `PROBLEM_STATEMENT.md`; `Get-Content -Raw` returned the full M1–M7/G1–G2 specification.
- Support now resolves the most recent active order for ID-free order questions. Added unit and PostgreSQL lookup coverage.
- Evaluation responses omit non-rider capacity and validate presence of both near coordinates. Added JSON and validation tests.
- Dispatch acceptance checks rider freshness while holding the rider row lock. The PostgreSQL concurrency test covers an offline rider with an existing offer.
- `& .\scripts\test-isolated-database.ps1 -BusinessOnly` exited 0, 11 passed, 0 failures/errors/skips.
- A selected Maven package run passed 43 tests but failed at the Windows JAR rename in the reused output directory. Fresh-source package builds succeeded without changing the locked artifact. The final fresh build passed 42 selected tests with 0 failures/errors/skips.
- `& .\scripts\test-isolated-database.ps1 -StartupOnly -ApplicationJar 'target/verification-e508ab510fd047b5ae0e4e2befcb8d3e/target/tomato-live-1.0.0-SNAPSHOT.jar'` exited 0. Health, /docs and /v3/api-docs returned 200.
- Updated the requirement matrix and PROJECT_STATUS.md. Full live workflows and loads remain blocked; no deployment or publication occurred.
