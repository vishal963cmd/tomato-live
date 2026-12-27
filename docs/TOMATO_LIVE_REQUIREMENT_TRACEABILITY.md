# Tomato Live requirement traceability

## Current specification mapping

The root [PROBLEM_STATEMENT.md](../PROBLEM_STATEMENT.md) is populated. The following mapping uses its M/G labels. Status refers to the entire requirement, including live or workload evidence where applicable.

| Requirement | Status | Implementation and evidence | Remaining work |
|---|---|---|---|
| M1 | BLOCKED | Owner-managed authentication, roles and error contract | Owner verification remains outstanding |
| M2 | PASS | `OrderStatus`, `OrderService.change` and `create`; `OrderCancellationTest`, `OrderStatusTest`, `OrderIdempotencyPostgresIntegrationTest` passed | Live HTTP lifecycle remains separate |
| M3 | BLOCKED | `RiderLocationService.update/isOnline`; PostgreSQL/Redis and boundary tests passed | Measure high-frequency writes under the required workload |
| M4 | BLOCKED | `DispatchService`, `DispatchWorker`, `OutboxPublisher`; concurrency, expiry, offline acceptance and broker tests passed | Verify dispatch latency and zero violations under required load |
| M5 | BLOCKED | `OrderTrackingController`, `EtaService`; ETA unit and PostgreSQL tests passed | Verify live SSE updates and reconnect during a workflow |
| M6 | BLOCKED | `PaymentWebhookService.process` passed PostgreSQL transaction/idempotency tests; order transitions gate acceptance on PLACED | Owner-managed signed HTTP acceptance and deployment webhook configuration |
| M7 | BLOCKED | `SupportService` now resolves the most recent active order for ID-free questions, calls the persisted reader and classifier; PostgreSQL and unit tests passed | Verify live endpoint and configured provider classification |
| G1 | PASS | `DispatchConcurrencyPostgresIntegrationTest` passed within `-BusinessOnly` | No gap in the exercised race scenarios |
| G2 | BLOCKED | `scripts/load/verify-workflow.py` supports 200 orders and 100 moving riders | Run scenario B with working login and record results |
| API and hooks | BLOCKED | Required routes exist, evaluation JSON and coordinate validation tests passed, `/docs` and `/v3/api-docs` returned 200 | Live authenticated contracts and signed webhook remain unverified |
| 300 orders / 120 seconds | BLOCKED | Scenario A is prepared | Execute isolated workload after login works |
| Bonus | BLOCKED | No batching or surge result established; rate limiting is owner-managed | Optional, outside mandatory acceptance |
| Public repository | BLOCKED | No publication performed | Requires brief unlock and explicit permission |

The current test commands and packaging recovery are recorded in the [acceptance checkpoint](TOMATO_LIVE_FINAL_ACCEPTANCE_REPORT.md). Earlier sections below describe historical evidence.

## Business verification follow-up

The root `PROBLEM_STATEMENT.md` was still absent when read in this workspace. A complete comparison against its original requirements remains blocked. The following narrows the existing matrix to the business behavior inspected in this pass.

| Area | Status | Implementation and evidence | Remaining work |
|---|---|---|---|
| State and cancellation | PARTIAL | `OrderStatus.requireTransitionTo` and `OrderService.change` enforce transitions; state and transition tests passed | Confirm cancellation policy against original specification and live workflow |
| Dispatch and capacity | PARTIAL | `DispatchService.offerNext`, `accept`, `expireAndRetry`, `OutboxPublisher`, `DispatchWorker`; isolated PostgreSQL and broker tests passed | Live workload and both load scenarios pending |
| Rider availability | DONE | `RiderLocationService.isOnline` now marks exactly 60 seconds offline, matching dispatch query; boundary and PostgreSQL/Redis location tests passed | Live workload verification pending |
| Tracking and ETA | PARTIAL | `OrderTrackingController.track` and `EtaService.estimate` use snapshots and persisted location inputs; ETA tests passed | Live stream lifecycle pending |
| Payment processing | PARTIAL | `PaymentWebhookService.process` uses transactional event and order updates; PostgreSQL processing test passed | Live HTTP contract remains unverified |
| Grounded support | DONE | `SupportService.ask` uses `SupportOrderReaderAdapter` and `EtaService` for stored status and available estimates; support tests passed | Live HTTP response pending |
| Load scenarios | PARTIAL | `verify-workflow.py` now selects A, B or both; capacity SQL passed against PostgreSQL temporary fixtures | No completed load run recorded |

DONE describes the narrow implementation in this table. It does not imply end-to-end acceptance. No authentication or security code was changed.

## Scope and evidence

`PROBLEM_STATEMENT.md` was not present at the repository root or in the project documentation inspected. The exact M1–M7 and G1–G2 definitions could not be established. The matrix below uses the repository's AGENTS.md and existing assignment scope and verification reports as a provisional baseline. It does not assign invented meanings to those labels.

DONE means the stated narrow implementation was found. PARTIAL means a gap or missing acceptance evidence remains. MISSING means the required implementation or evidence artifact is absent. These are implementation traceability labels, not release approval.

| Requirement | Expected behavior | Existing implementation | Status | Missing work | Verification |
|---|---|---|---|---|---|
| M1–M7 / G1–G2 definitions | Trace each original label to its stated criterion | Root specification absent; previous final report also records missing mapping | MISSING | Supply the authoritative problem statement | Label-level acceptance cannot be determined |
| Order creation | Server-priced orders and idempotent replay | `OrderService.create`, `OrderPricing`, `OrderRequestFingerprint`, V8 | DONE | Live workflow still needs acceptance evidence | `OrderPricingTest`, `OrderRequestFingerprintTest`, `OrderServiceIdempotencyTest`; prior isolated PostgreSQL evidence in final report |
| Order lifecycle | Legal transitions and history | `OrderStatus.requireTransitionTo`, `OrderService.change` | PARTIAL | Run full HTTP lifecycle | `OrderStatusTest`, `OrderTransitionErrorTest`; prior PostgreSQL transition regression |
| Menu and restaurant profile | Store active menu items and paired coordinates | `MenuService`, `RestaurantProfileController` | DONE | Live workflow evidence pending | `RestaurantProfileValidationTest`; prior isolated PostgreSQL profile test |
| Rider location | Persist latest position and update Redis GEO, exclude stale riders | `RiderLocationService.update`, `DispatchService.offerNext` | PARTIAL | Live workflow and sustained write measurements | `RiderAvailabilityTest`, `RiderLocationValidationTest`; prior isolated location integration |
| Dispatch | Asynchronous offers, expiry, recovery and capacity | `DispatchService`, `DispatchWorker`, `OfferExpiryScheduler`, `OutboxPublisher` | PARTIAL | Live workflow and required load scenarios | `DispatchWorkerTest`, `OutboxPublisherTest`; prior isolated concurrency, broker and restart results |
| Payment | Process payment events transactionally and place paid orders | `PaymentWebhookService.process`, `PaymentWebhookController` | PARTIAL | Live HTTP payment workflow remains unverified | Prior PostgreSQL payment integration; no new live verification in this pass |
| Tracking and ETA | Stream snapshots and updates using stored locations | `OrderTrackingController`, `EtaService.estimate` | PARTIAL | Live stream lifecycle and load evidence | `EtaServiceTest`; prior isolated ETA integration |
| Support | Answer from stored order and available estimate, otherwise state unavailable | `SupportService.ask`, `SupportOrderReaderAdapter`, `EtaService.estimate` | DONE | Live HTTP evidence pending | `SupportServiceTest` now covers available and unavailable ETA; classifier tests passed |
| Evaluation | Opt-in creation of synthetic actors | `EvaluationActorService.create`, `EvaluationController` | PARTIAL | Live response contract remains unverified | `EvaluationActorServiceTest` passed |
| API contracts | Required routes, status codes and JSON contracts | Existing controllers and DTOs | PARTIAL | Complete authenticated HTTP acceptance | Previous registration 201 and login 503; subsequent workflow not reached |
| Authentication and authorization | Required actor authentication and role restrictions | Existing authentication module | PARTIAL | Login 503 root cause and acceptance remain unverified; separate qualified review required | Prior report records failure; no security verification performed in this pass |
| Error handling and tracing | Consistent errors and request IDs | `ApiExceptionHandler`, `RequestTraceFilter` | PARTIAL | Full HTTP evidence pending | `OrderTransitionErrorTest` passed |
| Deployment | Compose, image, health and docs | `Dockerfile`, `docker-compose.yml`, `application.yml`, Flyway V1–V13 | PARTIAL | Full deployment acceptance remains open | Prior isolated health and docs 200, prior migration test |
| Required load scenarios | 300 orders in 120 seconds with 100 riders; 200 orders with 100 moving riders | `scripts/load/verify-workflow.py`, `scripts/simulate-load.py` | PARTIAL | Login setup previously stopped execution; run both scenarios in isolation | No loaded metrics available |
| Test hooks | Isolated database, broker and startup runners | `scripts/test-isolated-database.ps1` | PARTIAL | Full current acceptance run outstanding | Prior business integration and dispatch shutdown results |
| Security review | Independent assessment of security boundaries | No independent review evidence established | MISSING | Obtain qualified review | Not assessed in this pass |

Release remains **HOLD**. Consult the final verification report for dated historical results. A selected test run is not full regression or live acceptance.
