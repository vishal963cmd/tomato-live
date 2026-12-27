# Tomato Live implementation audit

## Moving rider workload update — 2026-12-27

The isolated dispatch workload now generates a circular path for 100 moving riders with location updates every five seconds. `& .\scripts\test-isolated-database.ps1 -DispatchWorkloadOnly` passed 1 test, 0 failures/errors/skips against disposable PostgreSQL, Redis and RabbitMQ.

| Scenario | Orders completed | Duration | Throughput | Dispatch p50/p95/p99 | Duplicate assignments | Capacity violations |
|---|---:|---:|---:|---:|---:|---:|
| A, 300 orders / 100 riders | 300 | 119.68 s | 2.51/s | 34.33 / 52.99 / 56.91 ms | 0 | 0 |
| B, 200 orders / 100 moving riders | 200 | 19.96 s | 10.02/s | 38.45 / 64.95 / 76.15 ms | 0 | 0 |

Evidence: `target/dispatch-workload-continuous-movement.log` and `target/dispatch-workload.json`. The harness seeds orders as READY in PostgreSQL and completes each immediately after assignment. It does not exercise HTTP order creation, payment, restaurant workflow or live SSE, and does not establish sustained daily capacity.

## Local verification phase — 2026-12-27

Current branch `main`, baseline `a43bf6b`. Existing working tree changes were preserved. The isolated integration suite was rerun against disposable PostgreSQL, Redis and RabbitMQ: **10 passed, 0 failed, 0 errors, 0 skipped** (`target/local-phase-core-integration.log`). The most recent source image build reports 66 selected business tests passed (`target/final-10pm-build.log`); its isolated production-profile startup applied V1–V14 and returned HTTP 200 for health, docs and OpenAPI (`target/final-10pm-integration.log`).

| Acceptance requirement | Status | Evidence boundary |
|---|---|---|
| M1 | BLOCKED | Authenticated workflow and security verification not run. |
| M2 | BLOCKED | Selected business tests passed; complete authenticated HTTP order lifecycle unverified. |
| M3 | BLOCKED | Isolated location tests passed; five-second live HTTP workload unverified. |
| M4 | BLOCKED | PostgreSQL/broker concurrency and prior queued-dispatch scenarios passed; full HTTP workflow/load unverified. |
| M5 | BLOCKED | Live authenticated SSE not exercised. |
| M6 | BLOCKED | Live signed webhook and replay acceptance not exercised. |
| M7 | BLOCKED | Selected support tests passed; authenticated HTTP was not exercised. |
| G1 | PASS | Isolated PostgreSQL race integration passed. |
| G2 | BLOCKED | Full HTTP 200-order moving-rider scenario not run. |
| Full Maven suite | BLOCKED | Not run because it includes security tests. Selected suite is not represented as full regression. |
| Security | BLOCKED | Requires authorized qualified security testing/review. |
| Sustained capacity | BLOCKED | 50,000 completed orders/day not measured. |
| Deployment | BLOCKED | No external target or credentials supplied; no public URL. |

**Release HOLD.**

## 10 PM release execution — 2026-12-27

Baseline `a43bf6b` on `main`. The cold offline source build passed 66 selected business tests, 0 failures/errors/skips, and produced `tomato-live:offline-verify-be4ec7e9994c40d0a9c1420d687ca502`. The isolated `-CoreBusinessOnly` run passed 10 tests. The exact image started with the production profile, applied 14 migrations and returned health UP/200 and docs/OpenAPI 200. Logs are `target/final-10pm-build.log` and `target/final-10pm-integration.log`.

`compose.app.yml` now accepts `TOMATO_IMAGE`; Compose validation exited 0. OCI CLI was not on PATH and only local Docker contexts were observed. No Oracle VM target or public endpoint was supplied or verified. The runbook includes an app-only image handoff for an approved VM. No external rollout occurred.

M1 and M6 security acceptance, full authenticated M2–M7 HTTP workflows, live SSE, both full HTTP load scenarios and sustained capacity remain unverified. G1 has prior PostgreSQL race-test evidence. G2 has a simulator and prior queued-dispatch workload evidence, without full HTTP acceptance. The full Maven suite and security tests were not run. **RELEASE HOLD.**

## Final release execution — 2026-12-27

The cold source build was repeated with `& .\scripts\build-offline-image.ps1`. It passed 66 selected business tests, 0 failures, 0 errors and 0 skips, and produced `tomato-live:offline-verify-79a7e58134fe4227b4e558252de8b7da`. See `target/final-offline-build.log`. This is a selected suite, not full regression.

The isolated `-StartupOnly -ApplicationImage` run exited 0 with the production profile. Flyway applied 14 migrations, startup was logged, health returned UP/200 and docs/OpenAPI returned 200. The image was built from current source using the local Maven cache.

| Requirement | Acceptance boundary |
|---|---|
| M1 | Authentication and role security acceptance remains unverified. |
| M2 | Selected order tests passed; full authenticated HTTP lifecycle remains unverified. |
| M3 | Prior location integration passed; live HTTP ping workload remains unverified. |
| M4 | Prior queued dispatch and concurrency checks passed; full HTTP load remains unverified. |
| M5 | Tracking and ETA tests passed using test doubles; live SSE remains unverified. |
| M6 | Historical payment processing evidence exists; live signed webhook acceptance remains unverified. |
| M7 | Selected support tests passed; authenticated HTTP support remains unverified. |
| G1 | Prior PostgreSQL dispatch race test passed. |
| G2 | Simulator exists; full HTTP scenario remains unverified. |

No external deployment target or public endpoint was provided or verified. The local production-profile startup is not an external rollout. Full regression, security checks, authenticated HTTP/SSE, both HTTP load scenarios and sustained daily capacity remain outstanding. **RELEASE HOLD.**

## Fresh source image verification — 2026-12-27

The standard Docker Maven build failed resolving compiler-plugin dependencies. `Dockerfile.offline` now builds current source with the project-local Maven cache and pinned Java 21 images. Its runtime stage checks for curl in the pinned image instead of installing packages over the network. `scripts/build-offline-image.ps1` runs a cold build with selected business tests and no build networking.

The no-cache source build succeeded with 66 selected tests, 0 failures/errors/skips. `target/offline-cold-build.log` records the result; the reusable script also succeeded in `target/offline-build-script.log`. The resulting `tomato-live:cold-verify-81cb49abd3ab4e2893227ffcfd359cbd` image started with the production profile against disposable services. Flyway applied 14 migrations, health was UP/200, and docs/OpenAPI returned 200.

| Requirement | Evidence boundary |
|---|---|
| M1 | Authentication and authorization acceptance not verified in this pass. |
| M2 | Selected order tests passed; full HTTP lifecycle not verified. |
| M3 | Location unit/integration evidence exists; live HTTP ping workload not verified. |
| M4 | Prior queued dispatch workload passed; full HTTP scenario remains unverified. |
| M5 | Tracking publication and ETA test doubles passed previously; live SSE acceptance remains unverified. |
| M6 | Historical payment processing evidence exists; live signed webhook and security checks remain unverified. |
| M7 | Selected support tests passed; live authenticated support remains unverified. |
| G1 | Prior PostgreSQL dispatch race tests passed. |
| G2 | Simulator exists; full HTTP 200-order scenario remains unverified. |

The selected suite is not full Maven regression. Security testing was not performed. Neither full HTTP load scenario nor sustained 50,000-orders/day capacity was established. No external production deployment or URL was verified. **RELEASE HOLD.**

## Tracking publication follow-up — 2026-12-27

The SSE snapshot's `updatedAt` previously changed on every poll. A failing regression demonstrated the mismatch; the controller now uses the order's stored change timestamp. Additional tracking tests exercise location and ETA changes, terminal completion and failed-send cleanup using test doubles.

The selected offline Maven package passed 64/64. The tracking test selection passed 15/15 and `-EtaOnly` passed 2/2 PostgreSQL tests. An earlier tracking test run hung after a Mockito warning and was interrupted; the cause was not established. The replacement test doubles passed.

A fresh Docker Maven build failed to resolve compiler-plugin dependencies. Building a local runtime image from the verified JAR and existing runtime image succeeded. `-StartupOnly -ApplicationImage 'tomato-live:tracking-runtime-6e5fd4842a3b4fd8b74348a2c716a757'` logged startup and 14 migrations, with health UP/200 and docs/OpenAPI 200. This was isolated startup, not an external deployment.

These tests do not establish live SSE delivery, authenticated acceptance, full HTTP load or sustained capacity. Full regression and security verification remain outstanding. **RELEASE HOLD.**

## Queued dispatch workload — 2026-12-27

### Local container verification

The local image `tomato-live:isolated-verify-59db59a0f5784e15834f59db0b3092a5` built successfully with a temporary Dockerfile selecting 59 business tests. `-StartupOnly -ApplicationImage` ran the image with the production profile against disposable services. Startup was logged, Flyway applied 14 migrations, health returned UP/200, and `/docs` and `/v3/api-docs` returned 200. This is isolated local container verification, not an external production deployment. Build output is in `target/business-image-build.log`.

Additional offline Maven tests `OrderTransitionErrorTest,RequestTraceFilterTest` passed 4/4. Output is in `target/business-extra-tests.log`.

`& .\scripts\test-isolated-database.ps1 -DispatchWorkloadOnly` passed 1 test, 0 failures, 0 errors, 0 skips. The new test uses disposable PostgreSQL/PostGIS, Redis and RabbitMQ, publishes seeded READY orders through the outbox, consumes them through the dispatch worker and checks assignments while holding rider locks.

| Dispatch-layer scenario | Completed | Duration | Throughput | p50 / p95 / p99 |
|---|---:|---:|---:|---|
| 100 riders, 300 orders | 300 | 119.78 s | 2.50/s | 71.61 / 183.91 / 445.11 ms |
| 100 moving riders, 200 orders | 200 | 19.98 s | 10.01/s | 59.25 / 241.13 / 561.26 ms |

Both runs observed zero duplicate assignments and zero capacity violations. Peak observed rider load was 1. This is a dispatch-layer workload: orders are seeded in PostgreSQL and marked delivered immediately after acceptance. Location updates run in batches with a five-second pause. It does not establish HTTP workflow acceptance, live SSE, realistic long-lived rider occupancy or sustained daily capacity.

`target/dispatch-workload.json` and `target/dispatch-workload-final.log` contain the final run. Four container samples from the first run are in `target/dispatch-resource-samples.json`: PostgreSQL had 21 connections, zero waiting locks and zero deadlocks in those samples; RabbitMQ's sampled dispatch queue had zero ready/unacknowledged messages. These are sparse observations, not peak measurements. JVM/GC and end-to-end API latency were not measured.

Full regression, authenticated HTTP acceptance, security verification and production deployment remain unverified. **RELEASE HOLD.**

## Dispatch reservation follow-up — 2026-12-27

Default dispatch now includes unexpired pending offers in capacity calculations. It locks the selected rider and rechecks capacity before inserting an offer. PostgreSQL integration checks cover selecting another rider when capacity is reserved and competing acceptance attempts. The first run exposed a fixture assumption about reserved capacity; the corrected rerun passed 10/10 isolated business tests.

The selected offline business package passed 59/59 tests. The newly packaged JAR returned HTTP 200 for health (UP), `/docs` and `/v3/api-docs` in isolated startup. Logs are in `target/dispatch-reservation-regression.log` and `target/business-final-package.log`.

This evidence covers selected business behavior and startup. Full regression, authenticated HTTP acceptance, security verification and the required load scenarios remain open. No deployment or sustained-capacity verification was performed. **RELEASE HOLD.**

### Assignment acceptance boundaries

| Requirement | Current evidence and remaining acceptance |
|---|---|
| M1 | Authentication and role behavior require separate verification. No security tests were executed in this pass. |
| M2 | Selected order state, cancellation, pricing and idempotency tests passed; isolated PostgreSQL order tests passed. Complete live workflow remains unverified. |
| M3 | Isolated rider location tests and offline boundary tests passed. Five-second pings under workload remain unmeasured. |
| M4 | Isolated dispatch concurrency, broker, outbox and policy tests passed, including pending capacity reservations. The 300-order workload remains unverified. |
| M5 | ETA and snapshot tests passed, including persisted location inputs. Live stream delivery under a full workflow remains unverified. |
| M6 | Payment processing has historical isolated test evidence. Live signed webhook and security acceptance remain unverified in this pass. |
| M7 | Selected support tests and isolated order-data tests passed. Live authenticated support behavior remains unverified. |
| G1 | Isolated PostgreSQL dispatch concurrency test passed, including competing acceptance attempts. |
| G2 | Simulator exists; the 200-order, 100-moving-rider run remains unverified. |

The 50,000-orders/day target is not established by these tests. The webhook, authentication and role endpoints require separate security acceptance. Historical results elsewhere in this report retain their original scope.

## Latest business verification — 2026-12-27

Concurrent updates now return HTTP 409 and scheduled offer recovery continues past individual order failures. Two focused unit regressions were added. The offline selected-business package passed 59 tests; `test-isolated-database.ps1 -CoreBusinessOnly` passed 10 tests against disposable services. The packaged application passed isolated startup checks: health UP and HTTP 200 for health, docs and OpenAPI. These checks do not establish authenticated end-to-end acceptance, security, sustained performance or complete regression. Release remains **HOLD**.

## Current implementation pass

**HOLD.** Business fixes were implemented and tested. Login previously returned 503 during isolated setup. Its underlying cause remains unconfirmed. Authentication and security verification were outside this pass.

- Illegal state transitions now map to HTTP 409 with `INVALID_ORDER_TRANSITION`. A PostgreSQL regression checks that the failed transition leaves the order and history unchanged.
- Rider location requests require both coordinates. The service rejects nonfinite values and coordinates outside Redis GEO's latitude range, locks the rider row, rejects older or conflicting equal-time updates, and treats an identical timestamp and position as a no-op. PostgreSQL and Redis tests cover concurrent stale and duplicate pings.
- Menu creation honors `active=false` and defaults an omitted value to true. Updates preserve the existing value when omitted.
- Restaurant profile coordinates must be supplied together. The update query explicitly types its nullable coordinate parameter.
- V13 adds indexes for READY orders, published dispatch outbox events and unaccepted offers. V1–V12 remain unchanged.

### Current evidence

| Execution | Result |
|---|---|
| Selected business unit suite | 42 passed, 0 failures, 0 errors, 0 skipped |
| `test-isolated-database.ps1 -BusinessOnly` | 10 passed, 0 failures, 0 errors, 0 skipped, including restaurant profile updates with and without coordinates |
| `test-isolated-database.ps1 -DispatchPlanOnly` | 1 passed. PostgreSQL measured 0.420 ms, 14 shared hits and 0 shared reads for the recovery query with 50,000 delivered and 300 READY orders. This is a single query sample. |
| Fresh temporary source copy, Maven `-DskipTests package` | Package succeeded after the profile test. Tests were executed separately as listed. |
| `-DispatchShutdownOnly -ApplicationJar target/tomato-live-v13-final.jar` | Exit 0, docs and OpenAPI 200, one offer recovered after restart |

The first location integration run failed because the test expected exact Redis GEO coordinates. The assertion now accounts for Redis coordinate quantization. The rerun passed.

### Acceptance checklist

The original 16 items below are retained. PASS applies only to the stated narrow behavior. The remaining items require the indicated work or verification.

| Item | Status | Evidence or gap |
|---|---|---|
| Flyway clean schema | PASS | V1–V13 applied in PostgreSQL |
| Server pricing | PASS | Pricing unit tests |
| Order idempotency | PASS | PostgreSQL concurrent test |
| Order lifecycle | BLOCKED | State and rollback tests passed, live lifecycle pending |
| Rider location and offline | PASS | Validation, offline and PostgreSQL/Redis location tests |
| Assignment concurrency and capacity | PASS | PostgreSQL concurrent test |
| Expiry and no-rider recovery | PASS | PostgreSQL regression |
| Broker and outbox recovery | PASS | Broker, outbox and restart tests |
| Payment HTTP | BLOCKED | Database processing passed, live contract unverified |
| SSE and ETA | BLOCKED | ETA tests passed, live authenticated stream unverified |
| Grounded support | BLOCKED | Unit tests passed, live workflow unverified |
| Evaluation contract | BLOCKED | Unit tests passed, live response unverified |
| Authentication and roles | FAIL | Last observed login returned 503, cause unconfirmed |
| Trace and error handling | BLOCKED | Selected business error test passed, full HTTP acceptance pending |
| Deployment and operations | BLOCKED | Isolated startup passed, full deployment acceptance pending |
| Load and sustained capacity | BLOCKED | Setup stopped before orders were submitted |

**7/16 PASS (43.75%), 1 FAIL, 8 BLOCKED, 0 INCOMPLETE.** This measures the defined checklist, not code completion. No complete security or full Maven regression claim is made.

### Remaining priorities

1. Resolve the login 503 with an authorized application review and verify authenticated workflows.
2. Run both requested load scenarios and collect loaded resource metrics. The query sample does not establish daily capacity.
3. Measure outbox lock duration and growth under broker delay. Establish a retention policy before deleting any historical events.
4. Complete live SSE, support, evaluation and payment acceptance. Restaurant profile updates passed the isolated PostgreSQL test.
5. Complete independent security review and the full regression suite before release.

The following earlier audit is retained as historical context. Its status counts precede this implementation pass.

## Decision

**HOLD.** The application has substantial business functionality and isolated integration evidence. The complete assignment has not been verified end to end. Login returned 503 during the latest isolated workflow setup, so authenticated acceptance and load scenarios remain open.

This review made no application changes and ran no new tests. It uses the latest recorded executions in the [final verification report](../TOMATO_LIVE_FINAL_VERIFICATION_REPORT.md) and [load preflight evidence](load-recovery-evidence.json). Security implementation, authentication internals, webhook signature verification and authorization require a separate qualified review. Those areas were not assessed here. The 503 root cause is unconfirmed.

## Assessment method

The checklist below has 16 equally weighted, explicitly scoped acceptance items. **6/16 = 37.5%** have passing evidence for the specific item described. The counts are A 6, B 6, C 2, D 0 and E 2. This strict implementation acceptance measure counts only A items. It is not a percentage of code written, and it does not establish production readiness. Broader HTTP and operational acceptance is represented separately.

* A means the stated item has implementation and executed evidence.
* B means implementation was observed but the stated acceptance is not fully verified.
* C means a specific gap was found.
* D means required functionality is absent.
* E means the item is blocked or outside this review's available evidence.

| Item | Status | Evidence and boundary |
|---|---|---|
| Flyway V1–V12 clean schema application | A | PostgreSQL migration schema tests passed. |
| Server order pricing | A | OrderPricingTest passed for covered calculations. |
| Same-key order idempotency | A | PostgreSQL concurrent same-key and changed-payload test passed. |
| Order lifecycle and API errors | C | State unit tests passed. HTTP lifecycle is unverified and illegal transitions have an error mapping gap. |
| Rider location and offline behavior | C | Location persistence and a 60-second unit check exist. Missing coordinate fields can become zero and timestamps can move backwards. |
| Assignment concurrency and capacity | A | PostgreSQL concurrent acceptance and unique assignment tests passed. This covers the tested scenarios. |
| Expired offer and no-rider recovery | A | PostgreSQL regression passed after both defects were fixed. |
| Broker and outbox recovery | A | Broker retry/dead-letter and outbox confirmation tests passed. A separate process restart recovered one offer. |
| Payment HTTP processing | B | PostgreSQL atomic processing and duplicate test passed. Live webhook contract and signature verification remain unverified here. |
| SSE and ETA | B | ETA unit and PostgreSQL tests passed. Live authenticated stream, delivery updates and cleanup remain unverified. |
| Grounded support | B | Support and classifier unit tests passed. Live endpoint and external AI behavior remain unverified. |
| Evaluation actor contract | B | Evaluation unit tests passed. Live creation and resulting workflow remain unverified. |
| Authentication and roles | E | Registration 201 and login 503 were observed. Security implementation and role enforcement were not reviewed in this audit. |
| Trace and error handling | B | Structured logging and MDC code exist. End-to-end error coverage is incomplete. |
| Deployment and operations | B | Isolated application health and docs returned 200. Compose requires environment values and the application image deployment has not been fully verified. |
| Required load and sustained capacity | E | Setup stopped at login 503. Neither requested load scenario ran. |

No required item is classified D based on this limited inspection. That does not establish that no missing implementation exists.

## Implemented business components

No entire business module is certified complete end to end. The A items cover the narrower, tested behaviors listed in the checklist.

- `order` contains request validation, pricing, request fingerprints, a database advisory lock for idempotency, state transitions and history. READY writes an outbox event within the transaction.
- `dispatch` contains PostGIS nearest-rider selection, order and rider row locks, capacity checks, offer expiration and recovery, a RabbitMQ listener and an outbox publisher with confirms and retry handling.
- `rider` stores the latest location and timestamp in PostgreSQL and updates Redis GEO. Offline selection uses the 60-second timestamp threshold.
- `payment` contains transactional payment result processing, event persistence and order placement on success.
- `tracking` provides SSE snapshots, periodic location and ETA updates, cleanup and a stream gauge. ETA uses persisted inputs and straight-line distance with a configured buffer.
- `support` obtains order data through a backend reader and constrains classification to allowed labels. Without an AI endpoint and key, classification returns UNKNOWN.
- `evaluation` provides opt-in synthetic actor creation. Its live API contract remains unverified.
- `common` provides request identifiers, MDC cleanup, structured request logging and exception responses.

The existing Dockerfile builds a Java 21 image with a non-root runtime user and health check. Compose defines PostgreSQL/PostGIS, Redis and RabbitMQ with named volumes and health checks. The isolated runner starts a separate application and dependencies.

## Source findings and technical debt

| Priority | Location | Finding | Recommended work |
|---|---|---|---|
| P1 | `OrderStatus.requireTransitionTo`, `ApiExceptionHandler` | Illegal transitions throw IllegalStateException. The application handler has no matching mapping, so an invalid transition can become a server error. | Map the domain conflict to a documented client response and add a transition API regression. |
| P1 | `RiderLocationController.LocationRequest`, `RiderLocationService.update` | Primitive coordinates can default to zero when omitted. An older timestamp within the accepted window can overwrite a newer location. | Require coordinate presence and guard persisted last-seen time against regression. Add boundary tests. |
| P1 | `DispatchService.expireAndRetry` | Recovery scans READY orders and correlated offer/outbox queries every second. The schema has no dedicated READY-order or outbox aggregate index. | Measure the query plan at representative volume, then add a forward migration for justified indexes or bound the scan. |
| P1 | `OutboxPublisher.publishBatch` | The transaction retains row locks while waiting up to five seconds per confirmation for a batch of 20. Broker delays may increase lock and pool pressure. | Measure under broker delay and verify bounded transaction duration. |
| P2 | `MenuController.create`, `MenuService.create` | The request includes active, but creation always persists true. | Honor the requested value or clarify the contract and test it. |
| P2 | `RestaurantProfileController.update` | A single supplied coordinate is silently ignored. Null SQL parameters also need a PostgreSQL integration check. | Validate paired coordinates and test omitted and supplied values. |
| P2 | `OpenAiDelayClassifier.classify` | The client has no explicit request timeout in this class and falls back to UNKNOWN when unconfigured or on failure. | Set bounded timeouts and verify the configured provider response in an isolated environment. |
| P2 | `OrderTrackingController.snapshot` | Initial snapshots omit ETA and rider location until the next periodic update. | Confirm whether the API contract requires these fields immediately and test reconnect behavior against a running app. |
| P3 | `ApiError` | No production references were found in the inspected source. The active handler uses its own response record. | Confirm the intended error contract before consolidating unused types. |

These are source observations. The untested findings above have not been reproduced in this audit. Prior PostgreSQL regressions demonstrated and fixed expired offers being marked accepted and orders stranded after an initial no-rider result. Existing historical rows were preserved and may need reviewed reconciliation if affected.

The business source scan found no TODO or FIXME markers in the inspected order, dispatch, rider, tracking, support, restaurant and common packages. Some broad exception catches deliberately retain retry or fallback behavior. This scan is not proof of absence of defects.

## Evidence and gaps

- Latest isolated business suite passed 8 tests with no failures, errors or skips. It covers migration, idempotency, dispatch concurrency, broker, outbox, payment processing and ETA.
- The selected business unit suite passed 39 tests with no failures, errors or skips. It is not a full regression run.
- The packaged app passed an isolated health check and docs and OpenAPI returned 200. The dispatch shutdown test observed one recovered offer after SIGTERM and restart.
- The latest workflow setup recorded registration 201 and login 503. This status alone does not identify the underlying cause. No authenticated HTTP lifecycle or loaded metrics were obtained.
- An earlier full package reported 89 tests with 79 passed and 10 skipped before the dispatch fixes. It is historical evidence and does not establish the current full regression result.
- Docker Compose configuration requires database and broker password variables. Those were absent in the latest shell. The disposable runner supplied its own values and passed dependency readiness.
- The preflight measured one idle sample. It cannot establish 50,000 completed orders per day. No live provider compatibility or independent security approval is established.

## Remaining work in priority order

1. Have the application owner resolve the login 503 using an appropriate authorized review. Verify successful authenticated business workflows and obtain independent security verification.
2. Correct the order transition response mapping and rider location input and timestamp issues. Add focused regression tests.
3. Run the 300 orders in 120 seconds and 200 orders with 100 moving riders in disposable infrastructure. Record completion, latency, errors, dispatch delay, resource use and queue depth. Run representative sustained traffic before making a daily capacity claim.
4. Inspect query plans and outbox lock duration under load. Apply measured improvements and repeat the workload.
5. Verify SSE live updates and reconnect, support fallback and configured AI behavior, evaluation contracts and deployment startup. Resolve the remaining P2 findings.
6. Run the complete clean package and full regression on the final source, explicitly reporting skipped tests. Review historical dispatch rows before deployment if an older version processed expired offers.

## Review boundary

The repository inventory includes Java production and test files, migrations, scripts, Docker configuration and documentation. Business source and recorded test evidence were examined for this report. Authentication, authorization, signature verification and security configuration were not inspected or tested. The audit therefore cannot certify the entire repository or production readiness.
