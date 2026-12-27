# Tomato Live current project status

## Executive assessment

**RELEASE HOLD.** The backend has substantial implemented business behavior and passing isolated tests. A complete authenticated order lifecycle and both required load scenarios have not been demonstrated. The latest recorded setup returned registration 201 and login 503. The underlying exception and root cause are unconfirmed.

This is a repository and evidence review. No application, schema or test changes were made and no tests were run for this report. Authentication internals, authorization and signature security were not assessed. Obtain a separate qualified security review.

### How to read the numbers

The existing [implementation audit](TOMATO_LIVE_COMPLETE_IMPLEMENTATION_AUDIT.md) defines 16 equally weighted acceptance items. Its latest result is **7 PASS (43.75%), 1 FAIL, 8 BLOCKED**. PASS covers the narrow behavior in that checklist. It does not certify an entire module or production readiness.

The fraction of all original requirements implemented cannot be established reliably from the available evidence. The 16-item checklist includes operational tests as well as code, and no complete acceptance mapping or independently reviewed security result is available. Treat 43.75% as verified checklist coverage only.

The 26 reporting areas below are grouped by strongest available evidence. Four have scoped runtime evidence, 15 have targeted test evidence, four have implementation evidence only for the broader requirement, and three are blocked by the login workflow. These counts describe evidence categories. None establishes complete end-to-end acceptance for an entire module. No entire required module was identified as absent in this review.

## Module inventory

Paths in this table are relative to `src/main/java/com/tomato/live/` unless otherwise stated. TESTED means targeted evidence exists, not that the full API workflow passed. WORKING refers to the specific recorded runtime check. BUILT means source exists and broader verification is incomplete. BLOCKED means the required check could not complete.

| Area | Status | Source and API | Evidence and limitation |
|---|---|---|---|
| Spring Boot architecture | WORKING | `TomatoLiveApplication.java`, `pom.xml` | Isolated startup health 200. Java 21, Boot 3.5.3 modular monolith. |
| Authentication and authorization | BLOCKED | `security/`, `config/SecurityConfig.java` | Registration 201, login 503 in recorded setup. Security implementation and role behavior require separate review. |
| Registration and login | BLOCKED | `security/authentication/`, `/api/auth/register`, `/api/auth/login` | Registration succeeded in the recorded attempt. Login prevented workflow setup. |
| JWT and refresh | BLOCKED | `security/jwt/`, `security/token/`, `/api/auth/refresh`, `/logout`, `/me` | Source and tests are present. No successful live token workflow established here. |
| Restaurant and menu | TESTED | `restaurant/`, `/api/restaurants/me`, `/api/restaurants/{id}/menu` | Profile PostgreSQL test and validation passed. Menu active handling covered in PostgreSQL test. Live role workflow pending. |
| Order creation and retrieval | TESTED | `order/controller/OrderController.java`, `order/service/OrderService.java`, `POST/GET /api/orders`, `GET /api/orders/{id}`, `/{id}/history` | Pricing and fingerprint unit tests, concurrent PostgreSQL idempotency test passed. Live HTTP lifecycle pending. |
| Order lifecycle | TESTED | `order/state/OrderStatus.java`, `POST /api/orders/{id}/status` | State tests and transaction rollback passed. The 409 mapping has a unit test. Full HTTP workflow pending. |
| Rider management | TESTED | `rider/`, `POST /api/riders/{id}/location` | Location validation and persistence tested. Live workflow pending. |
| Availability and capacity | TESTED | `rider/service/RiderLocationService.java`, `dispatch/service/DispatchService.java` | Offline threshold unit test and PostgreSQL concurrent capacity test passed. |
| Location tracking | TESTED | `rider/controller/RiderLocationController.java`, `rider/service/RiderLocationService.java` | PostgreSQL/Redis test covered stale and duplicate pings. Five-second load not verified. |
| Redis GEO and PostGIS | TESTED | `rider/service/RiderLocationService.java`, `dispatch/service/DispatchService.java` | Isolated GEO write and spatial dispatch tests passed. Sustained utilization unknown. |
| Nearest rider | TESTED | `dispatch/service/DispatchService.java` | PostgreSQL dispatch test checks nearest selection in its fixture. No live load result. |
| Asynchronous dispatch | TESTED | `dispatch/worker/DispatchWorker.java`, `dispatch/config/DispatchConfig.java` | RabbitMQ integration passed. Full HTTP-to-broker workflow pending. |
| Offer acceptance and expiry | TESTED | `dispatch/controller/RiderOfferController.java`, `/api/riders/{id}/offers`, `/{offerId}/accept` | Concurrent acceptance and expired replacement tested on PostgreSQL. |
| Dispatch retry and recovery | TESTED | `dispatch/worker/OfferExpiryScheduler.java`, `dispatch/service/DispatchService.java` | No-rider recovery and expiry tests passed. Isolated SIGTERM/restart recovered one offer. |
| Transactional outbox | TESTED | `dispatch/outbox/OutboxPublisher.java` | Confirmation/failure integration tests passed. Sustained broker delay and retention policy remain unverified. |
| ETA | TESTED | `tracking/service/EtaService.java` | Unit and PostgreSQL tests passed for persisted, missing and stale inputs. Straight-line estimate uses configured speed and buffer, not traffic or road routing. |
| SSE tracking | BUILT | `tracking/controller/OrderTrackingController.java`, `GET /api/orders/{id}/track` | Snapshot, polling and cleanup code exists, with unit tests. Live authenticated stream and reconnect remain unverified in the latest pass. No WebSocket endpoint is required by the current SSE contract. |
| Payment webhook | TESTED | `payment/controller/PaymentWebhookController.java`, `payment/service/PaymentWebhookService.java`, `POST /api/payments/webhook` | PostgreSQL atomic processing and duplicate test passed. Live HTTP contract and signature security review remain open. No external processor is connected. |
| Admin and evaluation | BUILT | `evaluation/`, `POST /api/eval/actors` | Evaluation unit tests passed. Opt-in actor creation is present. Live response and role workflow pending. No separate manual admin retry API is in current scope. |
| Exceptions and validation | TESTED | `common/ApiExceptionHandler.java`, `common/RequestTraceFilter.java` | Transition error and validation unit tests passed. Complete HTTP error contract remains unverified. |
| Schema and Flyway | WORKING | `src/main/resources/db/migration/V1–V13` | Isolated PostgreSQL migrations applied through V13. Production upgrade behavior and lock impact need deployment review. |
| Docker and infrastructure | WORKING | `Dockerfile`, `docker-compose.yml` | Disposable PostgreSQL, Redis, RabbitMQ and packaged app started. Compose needs configured credentials. Full image deployment and operational acceptance remain open. |
| Monitoring and health | WORKING | `application.yml`, `application-prod.yml`, `logback-spring.xml` | Health, docs and OpenAPI returned 200. One idle sample captured container and JVM process metrics. Actuator JVM metric requests failed in that sample. |
| Load scripts | BUILT | `scripts/simulate-load.py`, `scripts/load/verify-workflow.py`, `scripts/test-isolated-database.ps1` | Setup stopped at login 503. Neither required scenario completed. |
| Tests and documentation | BUILT | `src/test/java`, `README.md`, `docs/`, `PROJECT_STATUS.md`, `DEVELOPMENT_LOG.md` | 36 Java test files. Selected business tests passed. The latest complete source has no recorded full regression result. Some historical documents describe removed features. |

## Recorded execution evidence

The latest selected business unit run passed 42 tests with zero failures, errors or skips. The isolated `-BusinessOnly` run passed 10 tests with zero failures, errors or skips. It covered migration, order idempotency, dispatch concurrency, broker and outbox, payment processing, ETA, rider location and restaurant profiles. `-DispatchPlanOnly` passed one separate test.

The dispatch query sample used 50,000 delivered and 300 READY orders. PostgreSQL reported 0.420 ms execution time, 14 shared hits and zero shared reads. This measures one query on a synthetic dataset. It does not measure order completion throughput.

The V13 package built in a fresh copy with `-DskipTests package`. Tests were executed separately. A prior V13 JAR passed the isolated dispatch shutdown test, recovering exactly one offer after SIGTERM and restart. Health, Swagger and OpenAPI returned 200 in isolated startup checks.

The latest recorded workflow setup returned registration 201 and login 503. No authenticated order lifecycle or load result followed. Earlier full Maven evidence reported 89 total, 79 passed, 0 failures, 0 errors and 10 skipped before the latest changes. That result cannot be applied to the current source.

An idle preflight recorded 11 PostgreSQL connections, zero waiting locks, Redis memory 1,088,440 bytes, empty RabbitMQ queues and 65 JVM threads. It did not measure loaded throughput, percentiles or resource pressure. See [load evidence](load-recovery-evidence.json) and [verification report](../TOMATO_LIVE_FINAL_VERIFICATION_REPORT.md).

## Original acceptance checklist

This preserves the 16 items in the existing implementation audit. The labels are the project's documented checklist, not a claim that an independent original specification defines these exact 16 items.

| Original checklist item | Implementation | Verification | Remaining work |
|---|---|---|---|
| Flyway clean schema | Built | PASS | Review upgrade impact before deployment. |
| Server pricing | Built | PASS | Live order response pending with lifecycle. |
| Order idempotency | Built | PASS | Live HTTP replay pending with lifecycle. |
| Order lifecycle | Built | BLOCKED | Complete live transitions and error responses. |
| Rider location and offline | Built | PASS | Sustained pings and live workflow pending. |
| Assignment concurrency and capacity | Built | PASS | Verify under representative workload. |
| Expiry and no-rider recovery | Built | PASS | Verify live offer workflow. |
| Broker and outbox recovery | Built | PASS | Measure sustained pressure and define retention. |
| Payment HTTP | Built | BLOCKED | Verify live contract and independent signature review. |
| SSE and ETA | Built | BLOCKED | Verify live stream, reconnect and updates. |
| Grounded support | Built | BLOCKED | Verify live responses and configured AI behavior if required. |
| Evaluation contract | Built | BLOCKED | Verify live actor response and workflows. |
| Authentication and roles | Source present | FAIL | Resolve recorded 503 and independently verify identity and roles. |
| Trace and error handling | Built | BLOCKED | Verify full HTTP error and trace contract. |
| Deployment and operations | Built | BLOCKED | Verify production image, environment and shutdown procedures. |
| Load and sustained capacity | Scripts present | BLOCKED | Execute both required scenarios and representative sustained workload. |

## Missing work and limitations

No missing core business class or route was established by this review. This does not prove every original requirement is complete. The live API gaps above remain open. A real payment processor integration is absent and requires provider documentation and sandbox access if processor compatibility is required. AI configuration requires an external endpoint and key for model-backed classification. The application returns UNKNOWN without them.

The current scope excludes refund settlement, manual admin outbox retry, destination verification providers and menu deletion. Historical migrations retain earlier tables. These are not counted as missing mandatory features. SSE uses periodic snapshots and updates, so it is not a durable event replay system. ETA depends on fresh location and stored destination data. Outbox retention and sustained load behavior require operational decisions and measurement.

## Roadmap

| Priority | Work | Files or dependencies | Completion evidence |
|---|---|---|---|
| P0 | Resolve login 503 through an authorized application owner and complete independent security review | `security/`, `config/`, runtime logs, isolated database | Successful normal login and reviewed authorization behavior |
| P0 | Run the authenticated lifecycle | `order/`, `rider/`, `dispatch/`, `tracking/`, `payment/`, `support/`, `evaluation/`; isolated services | Recorded HTTP responses and persisted final state |
| P1 | Close remaining contract gaps identified by live workflow | Relevant controllers and services | Reproducible regression tests for each defect |
| P2 | Verify outbox pressure, failure recovery and deployment | `dispatch/outbox/OutboxPublisher.java`, Dockerfile, Compose, broker | Recovery and lock-duration evidence with bounded failures |
| P3 | Run 300 orders in 120 seconds with 100 riders, then 200 orders with 100 moving riders | `scripts/load/verify-workflow.py`, isolated stack | Completion, errors, latency percentiles, dispatch delay and resource samples |
| P3 | Establish sustained capacity | Representative environment and workload | Measured sustained throughput and resource headroom |
| P4 | Run final full regression and reconcile release evidence | Maven, isolated services, release runbook | Exact passed, failed, error and skipped counts, reviewed checklist and deployment sign-off |

## Final answers

- **Fully implemented and verified?** No. Business components exist, but complete acceptance remains open.
- **Implementation percentage?** Not reliably measurable from current evidence. The documented verification checklist is 43.75% PASS.
- **Complete, partial and absent modules?** No end-to-end complete module count is defensible from this evidence. The 26-area inventory has 4 scoped WORKING, 15 TESTED, 4 BUILT and 3 BLOCKED areas. No wholly absent mandatory module was established.
- **Deployable?** The JAR starts in an isolated environment. Production release remains HOLD until the open checks pass.
- **RELEASE GO requires** resolving login, verified authenticated workflows, both required loads, full regression with skips explained, deployment verification and independent security review.
