## Tracking snapshot verification — 2026-12-26

- `OrderTrackingController.snapshot` now includes fresh persisted rider location and ETA in the initial snapshot as well as subsequent updates. Missing or stale data remains unavailable.
- `mvn -o '-Dmaven.repo.local=.m2/repository' '-Dtest=TrackingSnapshotTest,EtaServiceTest' test` passed 10 tests, 0 failures, 0 errors, 0 skipped.
- `.\scripts\test-isolated-database.ps1 -EtaOnly` exited 0: 2 PostgreSQL tests passed, 0 skipped. Both applied V1–V13 to isolated schemas. The new test checked fresh location/ETA and stale-location omission in the snapshot.
- A fresh source copy under `target/verification-ccccebb0856645ea9d00ecd972e0df2f` passed `mvn -o "-Dmaven.repo.local=<project>/.m2/repository" '-Dtest=TrackingSnapshotTest,EtaServiceTest' package` with 10 passed.
- These checks do not establish live SSE delivery. Authenticated HTTP workflows, both load scenarios, live webhook verification and rate limiting remain blocked or unverified. No authentication or security code was changed. Release remains HOLD.
# Tomato Live acceptance checkpoint

## Final release execution — 2026-12-27

**HOLD.** `scripts/build-offline-image.ps1` produced `tomato-live:offline-verify-79a7e58134fe4227b4e558252de8b7da` from current source. Its selected business suite passed 66 tests with no failures, errors or skips. The isolated production-profile startup applied 14 migrations and returned HTTP 200 for health (UP), docs and OpenAPI. The build log is `target/final-offline-build.log`.

No external deployment target or public endpoint was supplied or verified. Full regression, security testing, authenticated HTTP/SSE acceptance, full HTTP load and sustained capacity remain unverified.

## Fresh source image verification — 2026-12-27

**HOLD.** A cold offline source build passed 66 selected business tests. The resulting local image started on disposable infrastructure with the production profile, applied 14 migrations, and returned HTTP 200 for health, docs and OpenAPI. `scripts/build-offline-image.ps1` also built successfully. See `target/offline-cold-build.log` and `target/offline-build-script.log`.

The complete regression, authenticated HTTP and live SSE acceptance, security verification, full HTTP load scenarios and sustained capacity remain unverified. No external deployment was performed.

## Tracking publication follow-up — 2026-12-27

**HOLD.** The tracking timestamp fix passed a selected 64-test Maven package, 15 tracking tests and 2 isolated PostgreSQL tests. Publication and cleanup are tested with test doubles, not live SSE connections. A local runtime image using the verified JAR started with the production profile, applied 14 migrations and returned HTTP 200 for health, docs and OpenAPI. A fresh Docker Maven build failed resolving plugin dependencies. Full authenticated HTTP acceptance, security verification, full HTTP load and sustained capacity remain unverified. No external deployment occurred.

## Operational hardening — 2026-12-26

The fresh-source package passed 56 selected business tests. The isolated PostgreSQL dispatch policy test passed with V1–V14, and isolated startup returned 200 for health, docs and OpenAPI. A local image built with the CI business-test selection. Retention was tested using a stub and remains disabled by default. No existing data was deleted or services deployed.

Full regression, production-profile rollout and rollback, production-scale tuning and live retention remain unverified. V14 index creation can block writes on large tables. Release remains HOLD.

## Optional dispatch policies — 2026-12-26

Default-off batching and surge ranking are implemented. Nine dispatch unit tests passed and `-DispatchPolicyOnly` passed one isolated PostgreSQL integration test covering batch compatibility, capacity and surge selection. The final fresh-source package passed 27 selected business tests. An earlier package passed 49 selected business tests and returned HTTP 200 for health, docs and OpenAPI in `-StartupOnly`.

Batching uses straight-line destination proximity and a shared restaurant as a route heuristic. Surge scoring uses a bounded distance penalty for demand relative to local supply. Neither policy has been demonstrated under live workload. The authenticated smoke workflow and full regression remain unverified. Release remains HOLD.

## Workflow offer discovery — 2026-12-26

The workflow script now requests capacity 2 and discovers offers using the rider API. Four Python helper tests passed with `python -m unittest discover -s scripts/load -p test_offer_directory.py -v`; Python compilation passed. An offline fresh-source Maven package passed 45 selected business tests with no failures, errors or skips. This is not full regression or live workflow verification. No load tests or deployment were run. Bonus implementation remains deferred and release remains HOLD.

## Current specification and implementation pass

`Get-Content .\PROBLEM_STATEMENT.md -Raw` now returns the populated 4,224-byte specification. The [requirement mapping](TOMATO_LIVE_REQUIREMENT_TRACEABILITY.md) covers M1–M7, G1–G2 and the contracts. Release remains **HOLD**.

- Support now looks up the most recent active order for questions such as “Where is my order?” and “Why is it late?” without an explicit ID. It identifies the selected order and returns an unavailable response when there is no active order.
- Evaluation JSON omits null capacity for restaurant/customer actors. Missing `near` coordinates are rejected instead of becoming zero.
- Dispatch acceptance now rechecks the rider's 60-second freshness under the rider row lock. The PostgreSQL concurrency test verifies an offline rider cannot accept an existing offer.
- `& .\scripts\test-isolated-database.ps1 -BusinessOnly` exited 0 with 11 passed, 0 failed, 0 errors, 0 skipped. This includes PostgreSQL, Redis, RabbitMQ and the support lookup test.
- A selected business package run passed 42 tests, 0 failures/errors/skips. The exact fresh-copy command is recorded below. An earlier package attempt in `target/release-verification` passed 43 tests but failed at JAR rename. The fresh directory avoided overwriting the locked artifact.
- `& .\scripts\test-isolated-database.ps1 -StartupOnly -ApplicationJar 'target/verification-e508ab510fd047b5ae0e4e2befcb8d3e/target/tomato-live-1.0.0-SNAPSHOT.jar'` exited 0. Health, `/docs` and `/v3/api-docs` returned HTTP 200.

The fresh-copy build used a new directory under `target`, copied `pom.xml` and `src`, and ran the following command from that directory with `$repo` set to the absolute project-local Maven repository.

```powershell
mvn -o "-Dmaven.repo.local=$repo" '-Dtest=OrderCancellationTest,EvaluationContractTest,SupportServiceTest,OpenAiDelayClassifierTest,OrderStatusTest,OrderPricingTest,OrderRequestFingerprintTest,OrderServiceIdempotencyTest,DispatchWorkerTest,OutboxPublisherTest,RiderAvailabilityTest,RiderLocationValidationTest,EtaServiceTest' package
```

The full suite, signed HTTP acceptance, live SSE workflow and load scenarios remain unverified. Authentication and security code were unchanged. No deployment or publication occurred.

## Latest startup checkpoint

`& .\scripts\test-isolated-database.ps1 -StartupOnly -ApplicationJar 'target/release-verification/tomato-live-1.0.0-SNAPSHOT.jar'` exited 0. The temporary application returned HTTP 200 and `UP` from `/actuator/health`. This used isolated PostgreSQL, Redis and RabbitMQ; existing services were untouched. It does not verify authenticated workflows or load capacity.

`Test-Path .\PROBLEM_STATEMENT.md` returned False. The original acceptance checklist cannot be established until that file is supplied. The current narrow evidence checklist is in [PROJECT_STATUS.md](../PROJECT_STATUS.md).

## Support and deployment follow-up

**RELEASE HOLD.** `PROBLEM_STATEMENT.md` was absent at the visible project root. The full original specification comparison remains blocked.

- `& .\scripts\test-isolated-database.ps1 -BusinessOnly` exited 0 with 11 passed, 0 failures, 0 errors, 0 skipped. The added `SupportOrderPostgresIntegrationTest` used the real order repository and support reader against PostgreSQL. It verified persisted status and ETA, the `UNKNOWN` classification without a provider, and no ETA after the rider location became stale.
- `docker build --pull=false -f - -t tomato-live:local-verification .` exited 0 using the repository Dockerfile streamed with `clean package` changed to `-DskipTests clean package`. This verifies image assembly, with business tests run separately. The unmodified Dockerfile's full test stage was not executed.
- `docker compose -f docker-compose.yml -f compose.app.yml config --quiet` exited 0 with temporary process-only values. No application container was started or deployed.
- `compose.app.yml` adds an opt-in application service with dependency health checks and process-supplied configuration. The original Compose file and historical migrations were unchanged.
- Existing provider-failure and missing-provider behavior also has unit coverage in `OpenAiDelayClassifierTest`. No real AI provider was contacted.

The image build did not verify runtime startup of the new Compose service. Login, authenticated workflows and load scenarios remain the owner's outstanding verification work.

## Current isolated business verification

**RELEASE HOLD.** The root `PROBLEM_STATEMENT.md` was still absent when read. The original requirement-by-requirement comparison cannot be completed until it is available. The owner is handling login separately. Authentication and security code were unchanged.

| Command | Result |
|---|---|
| `& .\\scripts\\test-isolated-database.ps1 -BusinessOnly` | First attempt denied Docker named-pipe access, exit 1. Approved retry exited 0. PostgreSQL 16.4, Redis and RabbitMQ isolated services; 10 passed, 0 failed, 0 errors, 0 skipped. Flyway V1–V13 applied. |
| PostgreSQL capacity query within `-BusinessOnly` | Passed with 3 temporary fixture intervals and 1 overlapping rider. No existing data touched. |
| `python -m unittest discover -s scripts/tests -v` | Exit 0, 10 passed, 0 failed, 0 errors, 0 skipped. |
| `python -m py_compile scripts/load/verify-workflow.py scripts/tests/check-capacity-sql.py` | Exit 0. PowerShell parser also reported no errors for the isolated runner. |
| Selected business Maven test and package commands below | Both exited 0, 43 passed, 0 failed, 0 errors, 0 skipped each. Package at `target/release-verification/tomato-live-1.0.0-SNAPSHOT.jar`. |

The two commands used the following test selection, first with `test` and then with `package`.

```powershell
$selection = 'RiderAvailabilityTest,OrderStatusTest,OrderPricingTest,OrderRequestFingerprintTest,OrderServiceIdempotencyTest,DispatchWorkerTest,OutboxPublisherTest,RiderLocationValidationTest,RestaurantProfileValidationTest,SupportServiceTest,EtaServiceTest,OpenAiDelayClassifierTest,EvaluationActorServiceTest,OrderTransitionErrorTest'
mvn -o '-Dmaven.repo.local=.m2/repository' -Psafe-output "-Dtest=$selection" test
mvn -o '-Dmaven.repo.local=.m2/repository' -Psafe-output "-Dtest=$selection" package
```

The full Maven suite was not run. The selected runs have no skipped tests. Full-suite skip counts are unknown. No live authenticated workflow or load scenario was run in this pass.

`RiderLocationService.isOnline` now treats exactly 60 seconds as offline, matching dispatch selection. The boundary test covers just before and at the threshold. The load runner can select A or B independently and preserves separate result files. Run the isolated workflows after login is working, as described in README.

The capacity SQL now lives in `scripts/load/capacity-intervals.sql` and was tested with temporary tables. This verifies the query and overlap calculation, not loaded application behavior. Prior notes below describe earlier checkpoints.

## Load measurement follow-up

`scripts/load/verify-workflow.py` now reconstructs assignment intervals from `rider_assignments.assigned_at` and terminal order history, counting riders who exceeded capacity at any point. This detects overlaps that a final-state count can miss. Missing terminal history conservatively leaves an assignment open. Capacities are read at the end of the run and must remain fixed during the scenario.

`python -m unittest discover -s scripts/tests -v` exited 0 with 8 passed, 0 failed, 0 errors and 0 skipped. `python -m py_compile scripts/load/verify-workflow.py` exited 0. The SQL query has not been exercised against a live database in this pass. No load scenario was run.

**RELEASE HOLD.** This checkpoint contains selected business tests and a package build. It does not establish full regression, authenticated HTTP acceptance or load capacity.

| Requirement | Status | Evidence | Remaining blocker |
|---|---|---|---|
| M1 | BLOCKED | Original label definition unavailable | Provide `PROBLEM_STATEMENT.md` |
| M2 | BLOCKED | Original label definition unavailable | Provide `PROBLEM_STATEMENT.md` |
| M3 | BLOCKED | Original label definition unavailable | Provide `PROBLEM_STATEMENT.md` |
| M4 | BLOCKED | Original label definition unavailable | Provide `PROBLEM_STATEMENT.md` |
| M5 | BLOCKED | Original label definition unavailable | Provide `PROBLEM_STATEMENT.md` |
| M6 | BLOCKED | Original label definition unavailable | Provide `PROBLEM_STATEMENT.md` |
| M7 | BLOCKED | Original label definition unavailable | Provide `PROBLEM_STATEMENT.md` |
| G1 | BLOCKED | Original label definition unavailable | Provide `PROBLEM_STATEMENT.md` |
| G2 | BLOCKED | Original label definition unavailable | Provide `PROBLEM_STATEMENT.md` |
| API contract | FAIL | Previous isolated run recorded registration 201, login 503 | Authenticated workflow not established |
| Test hooks | PASS | Prior isolated business suite and dispatch restart test passed | Narrow historical evidence only |
| Full regression | BLOCKED | This pass ran 43 selected Java tests and 3 Python tests | Complete suite not executed in this pass |
| Load scenario A | BLOCKED | No completed run recorded | 100 riders, 300 orders in 120 seconds |
| Load scenario B | BLOCKED | No completed run recorded | 200 orders, 100 moving riders |
| Deployment readiness | BLOCKED | Selected-test package built; prior isolated health 200 | Current full deployment acceptance not established |
| Security review | BLOCKED | No independent review established | Separate qualified review required |

## Changes and execution

- `SupportService.ask` now returns the available stored-data ETA with its basis, and retains an explicit unavailable response when no estimate exists. `SupportServiceTest` covers both cases.
- `scripts/simulate-load.py` and `scripts/load/verify-workflow.py` now check the first order replay in each scenario using the same request body and idempotency key. `scripts/tests/test_load_order_replay.py` covers the check without contacting a service.
- `python -m unittest discover -s scripts/tests -v` exited 0, 3 passed, 0 failed, 0 errors, 0 skipped.
- `python -m py_compile scripts/simulate-load.py scripts/load/verify-workflow.py` exited 0.
- `mvn -o '-Dmaven.repo.local=.m2/repository' '-Dmaven.compiler.useIncrementalCompilation=false' compile` exited 0. Maven reported classes up to date. The subsequent package compiled 55 sources in the alternate output directory.
- `mvn -o '-Dmaven.repo.local=.m2/repository' '-Dtest=SupportServiceTest,EtaServiceTest' test` exited 0, 11 passed, 0 failed, 0 errors, 0 skipped. An earlier run was interrupted after the test process stalled during dynamic agent loading. The test fixture was changed to avoid that dependency.
- `mvn -o '-Dmaven.repo.local=.m2/repository' '-Dtest=OrderStatusTest,OrderPricingTest,OrderRequestFingerprintTest,OrderServiceIdempotencyTest,DispatchWorkerTest,OutboxPublisherTest,RiderAvailabilityTest,RiderLocationValidationTest,RestaurantProfileValidationTest,SupportServiceTest,EtaServiceTest,OpenAiDelayClassifierTest,EvaluationActorServiceTest,OrderTransitionErrorTest' test` exited 0, 43 passed, 0 failed, 0 errors, 0 skipped.
- The same selected-test argument with `-Psafe-output` and `package` exited 0, 43 passed, 0 failed, 0 errors, 0 skipped. This is not full regression.

## Acceptance limits

The existing dispatch implementation locks the order during offer creation and locks the offer, order and rider during acceptance. Database uniqueness constraints protect active assignments. Acceptance checks expiry and capacity before inserting an assignment. Expired offers remain as history and the scheduled recovery process retries eligible orders.

Rider updates persist the latest location and timestamp and update Redis GEO. Dispatch excludes locations older than 60 seconds. Five-second pings imply 20 writes per second for 100 riders before other traffic. Actual sustained resource utilization has not been measured here.

The existing 503 has no established root cause in this checkpoint. No live authenticated workflow, load scenario or sustained 50,000-orders/day claim is supported. See the [traceability matrix](TOMATO_LIVE_REQUIREMENT_TRACEABILITY.md) for scope and evidence boundaries.
