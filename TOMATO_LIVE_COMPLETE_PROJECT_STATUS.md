# Tomato Live — Complete Project Status and Engineering Summary

**Inspection date:** 2026-12-24 (repository state observed in this workspace)  
**Release decision:** **RELEASE HOLD**  
**Scope:** Read-only repository and retained-evidence inspection. This report is the only file created by this pass. No source, configuration, database, infrastructure, or other documentation was changed.

## Executive summary

Tomato Live is an existing Java 21 / Spring Boot modular monolith for food ordering and live delivery dispatch. It contains authentication, restaurant menus and profiles, orders and idempotency, signed payment webhooks, refund request and worker abstractions, rider location, RabbitMQ dispatch with a PostgreSQL outbox, SSE tracking, ETA, support, evaluation fixtures, migrations, operational scripts, and tests.

The repository currently contains **64 production Java files**, **33 Java test source files**, **11 Flyway migrations**, and **575 method-matrix signature rows**. Those are inventory counts, not proof that every method or API has been tested. The matrix itself says it is generated from compiled signatures and associates tests at class scope; it is not an individual method coverage audit.

The repository contains meaningful unit and isolated integration evidence. Retained records include PostgreSQL and RabbitMQ business tests, a dispatch shutdown/restart recovery test, an outbox restart recovery test, refund lease recovery with a mock provider, migration and ETA tests, and earlier short HTTP/load exercises. The evidence is spread across multiple dated runs and test profiles. It must not be combined into a claim that one current full regression, one live end-to-end flow, or one production-capacity run passed.

Current read-only runtime check found **no listener on port 8081**. Requests to `/actuator/health` and `/v3/api-docs` timed out. Earlier dated records show successful startup and health checks, but they do not describe the present runtime.

Important open gaps include real payment/refund provider integration, trusted delivery-address verification, current complete authenticated API verification, current all-in-one Maven regression evidence, independently reviewed security readiness, long-duration end-to-end capacity validation for 50,000 completed orders per day, and proof of all in-flight shutdown scenarios. Release remains **HOLD**.

## 1. Product and workflow

The system supports the restaurant food-ordering and local courier workflow. Its target workload is 50,000 completed orders per day, which is about 0.58 completions per second averaged across a full day. A production claim needs representative peak traffic and sustained complete lifecycles, not just a large database fixture or an isolated read benchmark.

The four principal roles are **CUSTOMER**, **RESTAURANT**, **RIDER**, and **ADMIN**. The intended workflow is:

1. A customer registers and authenticates.
2. The customer selects active menu items and creates an order using an `Idempotency-Key`.
3. A payment webhook is validated and persisted; successful payment moves the order into the placed workflow.
4. A restaurant accepts and prepares the order, then marks it ready.
5. A transactional outbox event is published to RabbitMQ; dispatch selects an eligible nearby rider and creates a time-limited offer.
6. A rider accepts the offer, sends location pings, picks up the order, and completes delivery.
7. The customer can query order state/history and subscribe to order tracking over SSE. ETA is only available when required persisted location/destination inputs are present and fresh.
8. Refund requests are recorded and can be handled by a durable worker when a gateway implementation is configured.

The code uses a modular monolith with feature packages rather than separately deployed services. PostgreSQL is the durable business store; PostGIS provides geographic columns/indexes. Redis provides fast rider location/rate-limit support. RabbitMQ carries asynchronous dispatch work. The outbox bridges the PostgreSQL transaction and broker publication. This provides at-least-once delivery; the code and reports do not establish exactly-once broker delivery.

## 2. Technology stack observed

| Technology | Repository evidence and use | Status and limits |
|---|---|---|
| Java 21 | `pom.xml`, Docker build/runtime images, prior `DEVELOPMENT_LOG.md` JDK verification | Configured; prior environment verification records Java/Javac 21.0.12. No fresh toolchain command was run for this report. |
| Spring Boot 3.5.3 | Parent in `pom.xml`; application and Spring modules | Implemented. Past builds/startups are recorded; current app is not listening on 8081. |
| Spring Web / Validation | Controllers and validated request records | Implemented across the listed APIs. Live request verification is incomplete. |
| Spring Security / JWT / BCrypt | `config/SecurityConfig.java`, `security/**` | Present. This report does not provide a fresh source-level security review or security approval. Existing unit/route test records are not equivalent to an independent audit. |
| Spring Data JPA / JDBC | Repositories, entities, and services; several operations use `JdbcTemplate` | Implemented against PostgreSQL. Transaction and concurrency evidence exists for selected paths only. |
| PostgreSQL + PostGIS | Compose, datasource properties, V1 schema and geographic queries | Configured. Isolated schema and disposable PostGIS integration runs are recorded. Current live database state was not queried. |
| Redis 7.4 | Compose and rider/rate-limit components | Configured and prior health/PONG recorded. The rate limiter uses a Lua script in source; retained test records distinguish unit tests from execution against a live Redis server. GEO/rate-limit production behavior is not fully verified in one current run. |
| RabbitMQ 4 | Compose and dispatch configuration/worker | Durable main/retry/dead topology, manual acknowledgement and retry code are present. A disposable broker test passed in a prior run; the latest root report set contains a skipped broker integration case. |
| Transactional outbox | `dispatch/outbox/OutboxPublisher.java`, migrations V1/V4, related tests | Implemented. Confirm/NACK/return/transport and restart recovery evidence exists. At-least-once publication remains the correct expectation. |
| SSE | `tracking/controller/OrderTrackingController.java` | Implemented; there is no WebSocket implementation. Dated evidence includes owner-isolated simultaneous streams and disconnect cleanup in a disposable runtime. Current runtime is unavailable. |
| ETA | `tracking/service/EtaService.java` and V11 destination table | Uses persisted verified destination and rider/location inputs, freshness and a straight-line distance estimate. Not a road-routing/traffic ETA. Actual external destination verification is absent. |
| Flyway | `src/main/resources/db/migration/V1` through `V11` | Configured and migration runs are recorded. Testcontainers migration has been skipped in some runs because Docker discovery was unavailable; separate PostgreSQL schema tests have passed. |
| Maven | `pom.xml`, `.mvn/jvm.config`, project-local `.m2/repository` | Build configuration is present. Historical full and selected runs differ in enabled integration tests. This pass did not execute Maven. |
| JUnit 5 / Mockito / Spring Security Test | `spring-boot-starter-test`, `spring-security-test`, JUnit tests | Present. Testcontainers JUnit/PostgreSQL are also declared. Test counts and skips are detailed below. |
| Testcontainers | Maven test dependencies and `PostgreSqlMigrationIntegrationTest` | Present, but the current retained XML has this test skipped because Docker is unavailable to Testcontainers. |
| Actuator / Micrometer | Actuator dependency; health/info/metrics/prometheus endpoint exposure in `application.yml` | Health/metrics endpoint configuration exists. `pom.xml` has no explicit Prometheus registry dependency, so Prometheus scrape availability is not established by dependency inspection. |
| Springdoc OpenAPI | springdoc MVC UI 2.8.9; Swagger UI configured at `/docs` | Configured. Historical `/v3/api-docs` and docs checks succeeded in some runs; other older-process checks returned 403. Current process does not answer. |
| JSON logging | `logback-spring.xml`, logstash encoder 8.1, trace filter | Structured logging and trace/correlation/request IDs are implemented. Current production log ingestion/retention is not configured in the repository evidence. |
| Docker / Compose | `Dockerfile`, `docker-compose.yml` | Dockerfile is multi-stage and runs as UID 10001 with an actuator health check. Compose defines PostgreSQL, Redis, RabbitMQ, and an opt-in local backup worker, not the application service itself. Prior image build/runtime evidence exists; current app is down. |

## 3. Feature inventory

Paths below are relative to the repository root. “Tested” refers to evidence recorded in the repository, not a test rerun during this report pass.

| Feature | Implementation and principal code | Evidence and current limitation |
|---|---|---|
| Authentication and actor roles | `security/authentication/AuthController.java`, `AuthService.java`, `security/jwt/JwtService.java`, `JwtAuthenticationFilter.java`, user/customer entities and repositories | Registration, login, refresh, logout, `/me`, JWT and route tests exist. Current authenticated full HTTP workflow is unverified. No independent security approval is claimed. |
| Restaurant and menu management | `restaurant/controller/MenuController.java`, `RestaurantProfileController.java`, `restaurant/service/MenuService.java`, `MenuItemEntity.java` | CRUD/profile routes and validation are implemented. The current test inventory does not establish a complete live restaurant/menu HTTP workflow. |
| Order creation/read/status/history | `order/controller/OrderController.java`, `order/service/OrderService.java`, `OrderPricing.java`, `OrderRequestFingerprint.java`, `OrderEntity.java`, `OrderRepository.java` | Server-calculated totals, status logic, history, pricing boundary and same-key fingerprint logic exist. PostgreSQL concurrency/idempotency tests passed in isolated runs. The current report set skips those environment-gated tests. |
| Payment webhooks | `payment/controller/PaymentWebhookController.java`, `payment/service/PaymentWebhookService.java`, `WebhookSignatureVerifier.java` | Signed timestamped webhook handling, replay/event persistence, amount/reference validation, success/failure and duplicate logic exist. Unit and PostgreSQL integration evidence is recorded. There is no real payment processor adapter or sandbox evidence. |
| Refund request and settlement abstraction | `RefundController.java`, `RefundService.java`, `RefundSettlementService.java`, `RefundJobWorker.java`, `RefundGateway.java`; V7/V9/V10 | Request, durable job, lease, retries, reconciliation state and audit records exist. PostgreSQL mock-provider tests cover retry, duplicate key reuse, stale-worker fencing, interruption/lease recovery and one settlement event. No configured real gateway exists; fund movement and provider-side duplicate guarantees are not verified. A process SIGTERM during actual refund submission remains unverified. |
| Rider availability/location | `rider/controller/RiderLocationController.java`, `rider/service/RiderLocationService.java`, rider repository/entity | Location request validation, last-seen/geographic storage and Redis location operations are implemented. Real Redis GEO/update/offline behavior is not established by the current root report set. |
| Dispatch and offers | `dispatch/service/DispatchService.java`, `dispatch/worker/DispatchWorker.java`, `OfferExpiryScheduler.java`, `RiderOfferController.java` | Offer selection/expiry, assignment and capacity protections use database state and locking. PostgreSQL concurrency and Rabbit broker tests exist and passed in prior isolated runs. Current root XML skips these tests for missing integration configuration. |
| Outbox | `dispatch/outbox/OutboxPublisher.java`, `dispatch/admin/OutboxRecoveryService.java`, V1/V4 | Persisted publication state, attempts, retry timing and dead state exist. Historical isolated broker and application-process restart evidence confirms a pending event could recover to PUBLISHED. This is not a guarantee of exactly-once publication. |
| SSE tracking | `tracking/controller/OrderTrackingController.java` | Owner-scoped stream, snapshots, polling updates, heartbeat/reconnect behavior and shutdown cleanup are implemented. Earlier live disposable tests recorded two isolated customers and cleanup. Historical evidence does not establish every current runtime case or a durable replay of every intermediate event. |
| Destination ingestion and ETA | `tracking/service/DestinationIngestionService.java`, `DestinationVerificationSource.java`, `EtaService.java`, V11 | Mock-source and PostgreSQL ETA tests cover accepted/rejected/unavailable/expired cases and persisted verified coordinates. A real trusted destination verification provider is absent. ETA is straight-line/configured-speed based and can be unavailable when verified destination or fresh location data is absent. |
| Support | `support/controller/SupportController.java`, `SupportService.java`, `SupportOrderReaderAdapter.java`, `OpenAiDelayClassifier.java` | Support response uses authorized persisted order facts and can withhold ETA; provider classifier has mock HTTP tests and fallback. Live AI provider connectivity is not verified and is optional/configuration-dependent. |
| Evaluation actors | `evaluation/controller/EvaluationController.java`, `EvaluationActorService.java` | Disabled by default; unit tests cover configuration, fixture creation and generated token subjects. Live endpoint/issued-token end-to-end verification is not current evidence. |
| Trace/error/logging | `common/RequestTraceFilter.java`, `ApiExceptionHandler.java`, `ApiError.java`, `logback-spring.xml` | Unit tests cover trace propagation and cleanup; structured logging configured. Production telemetry backend/alerts are not established. |
| Backup | `scripts/backup-loop.sh`, Compose `postgres-backup` profile and persistent `backupdata` volume | Historical isolated backup/archive/checksum/restore evidence exists. Backups are local; off-host replication, encryption, alerting and operational restore monitoring are open. |

## 4. API inventory

The following routes were found in controller source. Role names are the intended application actors. This inventory is not an independent authorization audit. Request/response detail is summarized from route/controller contracts; use `/v3/api-docs` from a running matching artifact for the authoritative serialized OpenAPI schema.

| HTTP method | Route | Purpose and request/response | Access/validation notes | Evidence status |
|---|---|---|---|---|
| POST | `/api/auth/register` | Create user; registration request; user response | Public registration is documented as customer-only | Unit/route tests; current live HTTP unavailable |
| POST | `/api/auth/login` | Credentials in; access/refresh token response | Public login | Route/auth unit evidence; successful current live login unverified |
| POST | `/api/auth/refresh` | Refresh token in; rotated token response | Refresh token required | Service tests; no current full HTTP chain |
| POST | `/api/auth/logout` | Refresh token in; empty 204 response | Revokes token | Service tests; current HTTP unverified |
| GET | `/api/auth/me` | Current principal profile | Authenticated | Route test records expected unauthenticated denial; current live test unavailable |
| POST | `/api/orders` | Restaurant ID and non-empty item list (menu ID and quantity); returns `id`, `status`, `total` | Customer workflow; `Idempotency-Key`; quantity 1–50; total calculated by server | Unit and PostgreSQL idempotency evidence; no current end-to-end session |
| POST | `/api/orders/{id}/status` | Requested order status; returns order view | Restaurant/order workflow; valid status transitions enforced by service | State/unit and selected integration evidence; complete live role flow unverified |
| GET | `/api/orders/{id}` | Order view | Authenticated owner/participant rules apply in implementation | Selected tests; current live HTTP unverified |
| GET | `/api/orders` | Order list | Authenticated scoped query | History/capacity database benchmark; not full role test |
| GET | `/api/orders/{id}/history` | Status history strings/events | Authenticated scoped access | Database/history code present; current API workflow unverified |
| GET | `/api/restaurants/{restaurantId}/menu` | Menu item list | Public read route in controller | Source implemented; complete live menu workflow not verified |
| POST | `/api/restaurants/{restaurantId}/menu` | Name, price, active field; returns menu item | Restaurant owner; name/price validation | Source implemented; route-specific full HTTP workflow not verified |
| PUT | `/api/restaurants/{restaurantId}/menu/{itemId}` | Update menu item | Restaurant owner; validation | Source implemented; current live test unavailable |
| DELETE | `/api/restaurants/{restaurantId}/menu/{itemId}` | Delete item | Restaurant owner | Source implemented; current live test unavailable |
| POST | `/api/restaurants/{restaurantId}/menu/{itemId}/availability?active=` | Toggle availability; item response | Restaurant owner | Source implemented; current live test unavailable |
| GET | `/api/restaurants/me` | Current restaurant profile | Authenticated restaurant | Source implemented; current live test unavailable |
| PUT | `/api/restaurants/me` | Name, optional latitude/longitude, availability; profile response | Restaurant principal; coordinate/name validation | Source implemented; current live test unavailable |
| POST | `/api/payments/webhook` | Raw JSON webhook plus provider event/signature/time headers; controller result | Provider-signed event, timestamp/event/payment checks in service | Unit and isolated PostgreSQL evidence; real provider sandbox absent |
| POST | `/api/payments/orders/{orderId}/refunds` | Amount/reason/idempotency request; refund record response | Authenticated workflow and amount validation | Mock-provider PostgreSQL tests for worker; no real settlement |
| POST | `/api/riders/{id}/location` | Latitude, longitude, heading, speed, timestamp; success result | Rider identity; geographic/range validation | Unit/source evidence; current real Redis HTTP check unavailable |
| GET | `/api/riders/{id}/offers` | Offer collection including `offer_id`, `order_id` | Rider-specific | PostgreSQL/broker evidence; current authenticated HTTP unverified |
| POST | `/api/riders/{id}/offers/{offerId}/accept` | Accept offer; status response | Rider-specific; expiry/capacity rules | Dispatch integration evidence in prior runs; current live endpoint unverified |
| GET | `/api/orders/{id}/track` | SSE stream of snapshot/order/location/ETA events | Authenticated order scope; reconnect receives a fresh snapshot | Historical disposable live SSE evidence; current process unavailable |
| POST | `/api/support/ask` | Question in; grounded support answer out | Authenticated customer/order data rules | Unit/mock classifier tests; current live workflow unverified |
| POST | `/api/eval/actors` | Counts for riders/restaurants/customers, center coordinate, rider capacity; actor/token response | Disabled unless evaluation flag enabled | Unit test evidence; current live route/token exchange unverified |
| POST | `/api/admin/outbox/{id}/retry` | Retry dead outbox event; ID/status response | Admin operation | Service code present; current live admin workflow unverified |

The listed API surface is implemented in source. “Implemented” does not establish that every status code, response body, role boundary, owner check, or persisted side effect has been verified over live HTTP against the current artifact.

## 5. Database design

### Tables and relationships

Migrations V1–V11 define or extend these **25 tables**:

| Table | Purpose and key relationships |
|---|---|
| `users` | UUID identity, unique email, password hash, role and timestamps. Parent for actor tables and audit/refresh ownership. |
| `customers` | Customer subtype, primary key references `users`. |
| `restaurants` | Restaurant subtype, user FK, name, PostGIS location and availability. |
| `riders` | Rider subtype, user FK, positive capacity, location and last-seen time. GiST location index. |
| `orders` | Customer/restaurant FKs, status, NUMERIC(12,2) total, version and timestamps. Customer/created index. |
| `order_items` | Order FK, item-name snapshot, quantity and unit-price snapshot. Cascade on order deletion. |
| `order_status_history` | Durable status history associated to an order. |
| `idempotency_records` | User/key/order association; unique `(user_id, idem_key)`, later request fingerprint column. |
| `dispatch_offers` | Order/rider offer, expiration and acceptance; unique order/rider plus partial unique accepted assignment per order. |
| `payments` | One payment row per order, amount/status, later currency and gateway reference. |
| `webhook_events` | Provider event identifier primary key for replay/deduplication. |
| `outbox_events` | Aggregate/event JSON payload with pending/published/dead status, attempts, next retry and error/timestamps. Partial ready index. |
| `rider_assignments` | One assignment row per order with rider and assigned time. Unique order FK. |
| `rider_locations` | Time-stamped location records; indexed rider/time. |
| `tracking_events` | Order-scoped event type, JSON payload and creation time. |
| `support_conversations` | Customer-scoped question/response records. |
| `audit_logs` | Actor/action/aggregate audit records. |
| `refresh_tokens` | User FK, unique token hash, expiry, revocation and replacement relationship. |
| `menu_items` | Restaurant FK, unique restaurant/name, price and active state. |
| `payment_events` | Webhook event FK, payment FK, success/failure type, amount/currency/reference/failure details and event time. |
| `refund_requests` | Payment/user references, amount/currency/reason, unique idempotency key, status and gateway/failure timestamps/references. |
| `refund_settlement_events` | Append-only refund settlement audit events. |
| `refund_jobs` | Durable per-refund queue state, attempts, next attempt, lease token/until, last error. |
| `refund_job_events` | Refund worker attempt/outcome history. |
| `verified_delivery_destinations` | One per order, checked latitude/longitude, source and verification timestamp. |

Migrations V1–V11 are in `src/main/resources/db/migration`. V1 creates the core schema; V2 refresh tokens; V3 menu; V4 outbox retry state/index; V5 restaurant availability; V6 refresh-token hash type correction; V7 payment events/refund requests; V8 order request hash; V9 refund settlement audit; V10 refund jobs/events; V11 verified destinations.

### State and consistency

- Orders use `PENDING_PAYMENT`, `PLACED`, `ACCEPTED`, `READY`, `PICKED_UP`, `DELIVERED`, and `CANCELLED`. The application service enforces legal transitions and payment success handling. A transition is represented in `order_status_history`.
- Payment webhook processing records event identity and payment event and changes the payment/order state transactionally. Unique event IDs and order/payment constraints protect duplicate deliveries. Provider callbacks are not backed by an actual gateway integration.
- Refunds use `REQUESTED`, `SUCCEEDED`, and `FAILED`; worker job state uses `PENDING`, `LEASED`, `DONE`, and `DEAD`. V9 records settlement events; V10 stores leases/attempts. Mock-provider tests exercise key reuse and worker recovery. Real provider idempotency is unknown.
- Outbox state uses `PENDING`, `PUBLISHED`, and `DEAD`, with retry scheduling. Order-ready/outbox persistence is intended to occur transactionally. Publication and consumer processing are at-least-once and require idempotency.
- Dispatch uses order/rider offers, unique constraints, order locks and capacity checks. Prior PostgreSQL tests exercised races. This pass did not run them.
- ETA depends on persisted V11 verified destination data and recent rider location. Straight-line distance is an estimate, not route distance.

## 6. Test and verification report

### Current retained report files

Read-only aggregation of `target/surefire-reports/TEST-*.xml` (latest report timestamps observed at 2026-12-24 02:10 local repository time) shows **93 tests: 83 passed, 0 failed, 0 errors, 10 skipped**. The skipped cases are environment-gated integration cases: destination ETA (1), broker (1), dispatch concurrency (1), order idempotency (1), outbox (1), payment webhook (1), migration Testcontainers (1), schema migration (2), and refund settlement (1). The migration Testcontainers skip message says Docker is unavailable; other integration XML entries have no skip message. These are test-report files, not proof that this pass ran `mvn clean test` or `mvn clean package`.

Separate `target/release-verification/surefire-reports` records show **44 tests: 44 passed, 0 failed/errors/skipped** across 17 suite reports. This is a separate retained result set, not a full-suite result and not necessarily the same run as the root report set.

The latest explicitly documented full Maven regression command in `PROJECT_STATUS.md` is from 2026-12-23: `mvn '-Dmaven.repo.local=.m2/repository' -Psafe-output test` and `... clean package` both BUILD SUCCESS, **65 total, 60 passed, 0 failed, 0 errors, 5 skipped**. The skips were four environment-gated PostgreSQL/Rabbit integration tests and Testcontainers migration. That is genuine historical full-suite evidence, but it predates the currently observed 64 production and 33 test Java source files. No Maven command was run for this report.

| Test category | Exists | Execution evidence inspected | Current conclusion |
|---|---|---|---|
| Unit tests | Yes | Latest root XML includes passing unit suites; historical focused suites include destination/ETA, order pricing/state, tracing, support, refund gateway, and dispatch worker | Implemented and exercised; not every method individually covered |
| PostgreSQL | Yes | Isolated schema and disposable PostGIS runs documented; current report XML skips integration suites | Prior selected tests passed; current all-in-one PostgreSQL execution not established |
| Redis | Yes | Unit tests for `RedisRateLimiter` and policy are present; prior PONG/startup evidence exists | Lua behavior against real Redis is not established by current test reports |
| RabbitMQ | Yes | Prior `-BrokerOnly` disposable broker run passed; outbox evidence exists; current root XML skips broker suite | Prior selected live broker evidence only; current full suite skipped it |
| Dispatch concurrency/recovery | Yes | Prior PostgreSQL concurrency and `-DispatchShutdownOnly` twice are documented | Tested in isolated runs; not in the current root report set |
| Refund recovery | Yes | Prior PostgreSQL mock-provider `-SettlementOnly` and lease recovery records | Mock-provider recovery tested; no actual provider and no actual application SIGTERM during provider submission |
| API/security routes | Yes | Historical `SecurityRouteAuthorizationTest` and authenticated SSE checks are recorded | Selected route/security checks only; current live authenticated workflow not established |
| Full regression | Yes, historically | 2026-12-23 Maven record 65/60/0/0/5; latest XML totals 93/83/0/0/10 without matching current command record | Historical full build passed with skips; present source revision does not have a matching documented clean package run |
| Provider end-to-end | No real provider | Mock contracts only | Blocked by provider-specific documentation, credentials and sandbox access |
| Security independent review | No | No independent assessment record | Not performed / not approved |

Other relevant exact retained evidence includes:

- `& .\scripts\test-isolated-database.ps1 -DispatchShutdownOnly` exited 0 in two documented runs. A blocked dispatch transaction was interrupted with SIGTERM, then restart recovered exactly one offer.
- `& .\scripts\test-isolated-database.ps1 -InFlightOnly` exited 0. A pending outbox event survived app SIGTERM/restart and reached `PUBLISHED`.
- `& .\scripts\test-isolated-database.ps1 -SettlementOnly` passed 1/1 in documented mock-provider runs, including interrupted lease, timeout/retry with original key, stale-worker fencing and deduplicated settlement audit.
- `& .\scripts\test-isolated-database.ps1 -EtaOnly` passed 1/1 in documented isolated PostgreSQL runs. Focused ETA/ingestion unit tests also passed.
- `& .\scripts\test-isolated-database.ps1 -StartupOnly` previously returned actuator HTTP 200/UP in the disposable app environment. Current port 8081 check timed out because there is no listener.
- A prior 5-minute synthetic HTTP profile completed 150/150 workflows at about 0.50 orders/s with zero reported workflow errors; a short 50-workflow burst reached about 6.10 orders/s. These were bounded local synthetic runs, not a sustained 50,000/day qualification.

## 7. Incomplete and blocked work

### Critical release blockers

| Blocker | Exact reason | Affected code/area | Closure evidence required |
|---|---|---|---|
| Current application runtime | No listener on 8081 during this inspection; health and OpenAPI HTTP checks timed out | Application process/deployment | Start the matching artifact with isolated credentials and dependencies; verify health, OpenAPI and workflow calls |
| Complete authenticated API workflow | Evidence is fragmented across unit, selected integration, and older live runs | Controllers/services for auth, restaurant, order, payment, rider, tracking, refund, support and evaluation | One reproducible isolated HTTP suite with four roles, response assertions and persisted-state checks |
| Current full Maven regression | Latest documented full command is older (65 tests); current retained root reports show 10 skipped and no same-pass clean/package record | `pom.xml`, test configuration | Run current `clean test` and `clean package` against the current source; account for all skips and enable supported integrations |
| Real payment/refund settlement | `RefundGateway` is a port; no configured provider adapter, provider docs, sandbox or credentials | `payment/gateway/RefundGateway.java`, refund worker/settlement | Provider protocol, sandbox access, test credentials, idempotency semantics, callbacks/reconciliation and verified sandbox flow |
| Trusted delivery verification | `DestinationVerificationSource` is a contract/mock; no external trusted source is configured | `tracking/service/DestinationVerificationSource.java`, ingestion and V11 | Provider/authoritative source, credentials, data policy, real verified address result and persisted provenance |
| Capacity target | Existing read benchmark and short synthetic workflows do not establish 50,000 completed orders/day | `scripts/simulate-load.py`, runtime/infrastructure | Sustained end-to-end representative load with peak profile, percentiles/errors and JVM/DB/Redis/Rabbit resource measurements |
| In-flight shutdown breadth | Outbox and dispatch recovery are verified scenarios; payment request, rider acceptance, refund provider call and Rabbit ack under SIGTERM are not all covered together | Application lifecycle and workers | Separate repeatable SIGTERM/restart integration tests for each transaction/ack/lease boundary |
| Security approval | Existing tests and historical source notes do not constitute a fresh complete review or independent assessment | Security/auth/authorization/webhook/rate-limit code | Current focused regression set plus independent security review and dependency/static analysis evidence |
| Testcontainers | Retained XML says migration test disabled because Docker is unavailable to Java | Testcontainers migration test | Testcontainers discovery fixed in isolated test environment and migrations V1–V11 executed there |
| Backup resilience | Existing local backup/restore evidence uses local persistent storage | Compose backup profile/scripts | Off-host replication, encryption, alerting, retention monitoring and documented recovery objective evidence |

### Refund-specific findings

`RefundGateway` defines an integration contract, while `RefundJobWorker` and `RefundSettlementService` provide durable state, leases, retries, provider-result reconciliation and audit persistence. Tests use mock providers and demonstrate reuse of the same idempotency key after timeout/lease recovery. That makes the application-side retry contract testable, but it cannot guarantee that an unknown real provider deduplicates requests or resolve an ambiguous provider response safely. No actual fund movement or provider settlement is proven. Do not enable a real refund worker until a provider adapter and provider-side idempotency/reconciliation semantics are established.

## 8. Performance and scalability

The target is about **0.579 completed orders/s on average** over 24 hours. Traffic will be burstier than that average. Existing evidence is insufficient to declare the target met:

| Measurement | Recorded result | What it establishes |
|---|---|---|
| PostgreSQL history benchmark | 50,000 synthetic orders, 1,000 reads, 8 workers; 231.05 reads/s; p50 31.59 ms, p95 52.79 ms, p99 71.34 ms; zero errors | Read behavior over a seeded dataset only; not order creation or delivery throughput |
| Later sampled history benchmark | 218.27 reads/s; p50 35.36 ms, p95 50.38 ms, p99 59.13 ms; peak DB connections 7; zero waiting locks | Short database-only sample |
| Five-minute paced workflow | 150/150 completed, roughly 0.50 orders/s, 3,039 requests, 10.17 req/s, no reported workflow errors | Short local profile, slightly below average target rate, not a sustained peak/soak test |
| Short burst | 50/50 completed, roughly 6.10 orders/s, no reported workflow errors | Short burst only; not sustained capacity |
| Idle resource sample | 3 samples; PostgreSQL 11 connections, 0 waiting locks; JVM 60 threads and cumulative GC 0.41 s; Redis memory around 1.06 MB | Idle state only; no loaded CPU/heap/GC percentile or broker-lag profile |

`docs/performance-test.md`, `docs/evidence/load-sustained-2026-12-22.md`, `scripts/simulate-load.py`, and `scripts/load/sample-resources.py` contain the harness/retained details. Missing measurements include a representative end-to-end completed-order/day result, loaded p95/p99 across all routes, sustained error/timeout rate, JVM heap/GC pause distribution, Redis latency under location traffic, Rabbit queue depth/consumer lag/redelivery, and PostgreSQL CPU/query latency under a realistic peak.

Potential constraints to measure rather than assume include the database lock/transaction duration around dispatch, rider-location write frequency and Redis/PostGIS consistency, worker concurrency and queue backlog, synchronous payment processing boundaries, and SSE connection count. The evidence does not currently identify a measured bottleneck or prove a target throughput.

## 9. Security readiness

The repository has JWT/authentication, role-aware controllers, refresh token persistence/rotation code, webhook HMAC/timestamp/event handling, input validation, rate-limit code, trace-aware error handling and secret placeholders/environment configuration. Historical tests include authentication, route authorization, JWT, webhook signature and error-path tests. The latest retained report set does not provide a full live authenticated workflow or current real Redis script verification.

This status pass did not perform an independent security review, vulnerability scan, or comprehensive source-level reassessment. The report therefore records **security readiness as unapproved**. Do not treat tests or source presence as certification. External review should assess current code, deployment configuration, secret lifecycle, authorization/ownership boundaries, webhook protocol assumptions, rate-limit behavior and operational exposure before release.

## 10. Code and engineering inventory

- Production Java files observed: **64** under `src/main/java`.
- Test Java files observed: **33** under `src/test/java`.
- Flyway migration files observed: **11**, V1–V11.
- Current method matrix signature rows: **575** in `docs/engineering-method-matrix.md`.
- Controller families: auth, restaurant menu/profile, orders, payments/refunds, rider location/offers, tracking, support, evaluation, admin outbox.
- Worker/background families: dispatch worker, offer-expiry scheduler, outbox publisher, refund job worker, tracking scheduler, optional backup loop.
- Persistence: user/customer/restaurant/rider/order/payment/refund/dispatch/outbox/tracking/support entities and repositories, with additional JDBC-based operations.
- Existing audit/matrix documentation expressly warns that matrix entries are generated and class-level test references do not prove individual method coverage. A complete method-by-method source review was not established by this report.
- A basic source search found no `TODO` or `FIXME` marker. This does not prove absence of defects, hidden incomplete behavior, or untested code.
- No unused-class analysis or complete static-analysis/dependency-scan output was found in the reviewed evidence.

## 11. Deployment and operations

`docker-compose.yml` defines:

| Service | Image/configuration | Host port in current file | Persistence/health |
|---|---|---:|---|
| PostgreSQL/PostGIS | `postgis/postgis:16-3.4` | 55432 → 5432 | Named `pgdata`; `pg_isready` health check |
| Redis | `redis:7.4-alpine` | 6379 | Named `redisdata`; `redis-cli ping` check |
| RabbitMQ management | `rabbitmq:4-management-alpine` | 55672 → 5672; 15673 → 15672 | Named `rabbitdata`; diagnostics ping |
| PostgreSQL backup worker | Compose `backup` profile | No application port | Named `backupdata`; interval/retention defaults in Compose |

The application container is built separately from the multi-stage `Dockerfile`. It uses a Java 21 build stage, Java 21 JRE runtime, non-root UID/GID 10001, port 8080 by default, actuator health check, and `java -jar`. The application is not a service in the current Compose file. For host runs, configuration is supplied through environment variables. The current `.env.example` is a template only; its placeholder values are not usable credentials. No real secrets are reproduced here.

Configuration uses a JDBC URL/username/password, Redis host/port, Rabbit host/port/username/password, JWT and payment webhook secrets, optional evaluation flag, and optional AI provider settings. For container-to-container connectivity, use Compose service names and internal ports; for host execution, use mapped host ports. `PORT` overrides the app server port. Actuator health/info/metrics/prometheus are listed in exposure settings, with Prometheus registry availability not confirmed from the Maven dependencies.

Historical evidence records graceful idle SIGTERM and selected in-flight outbox/dispatch recovery in disposable containers. Current HTTP health is unavailable. Do not stop or reset existing user infrastructure as part of this report.

## 12. Prioritized remaining roadmap

| Priority | Task | Dependency | Affected areas | Acceptance criteria |
|---|---|---|---|---|
| P0 | Re-establish isolated current app and full authenticated HTTP suite | Isolated DB/Redis/Rabbit and test identities | Controllers/services and integration harness | All four roles, ownership, request/response, idempotency and persisted-state assertions pass against one current artifact |
| P0 | Full current clean regression | Maven/test environment; enable supported PostgreSQL/Redis/Rabbit tests | `pom.xml`, test runner, CI/runtime configuration | `clean test` and `clean package` from current source with explicit pass/fail/error/skip counts; no skipped critical checks left unexplained |
| P0 | Security assurance | Automated scans and independent reviewer | Auth/JWT/roles/ownership/webhooks/rate limit/deployment | Findings remediated or accepted with evidence; external security review signed off |
| P0 | Provider-backed payment/refund integration | Provider docs, sandbox credentials, callbacks and idempotency contract | `payment/gateway`, webhook and refund workers | Sandbox test proves signed payment/refund callback, duplicate handling, retry, reconciliation and final provider state |
| P1 | Trusted destination adapter | Approved address verification source and credentials/policy | `DestinationVerificationSource`, ingestion, ETA | Real provider verification creates persisted provenance; invalid/unavailable/stale cases are handled and tested |
| P1 | In-flight shutdown matrix | Disposable app and broker/database test controls | order/payment/dispatch/Rabbit/refund lifecycle | SIGTERM at each specified boundary; no lost or duplicated operation after restart |
| P1 | End-to-end capacity qualification | Isolated hardware/resources and representative workload | load harness and runtime services | Sustained average/peak profile with completed orders/day, latency percentiles, error rates and all resource/queue metrics meeting agreed thresholds |
| P1 | Testcontainers migration | Java Docker discovery works in isolated environment | migration integration test | V1–V11 pass in Testcontainers with preserved legacy upgrade scenario |
| P2 | Operations/backup hardening | Approved off-host destination, keys, monitoring | backup script/Compose/runbook | encrypted off-host copy, retention checks, alerts, timed restore drill and recovery objectives documented |
| P2 | Method-by-method audit | Current source and test mapping | `docs/engineering-method-matrix.md` | Each production method individually inspected and status/test evidence reconciled, not inferred from class-level test references |
| P3 | Route-based/traffic-aware ETA | Routing provider and agreed precision/SLA | ETA service and destination adapter | Route data integration and measured error against actual delivery times; current straight-line estimate retained as fallback only if clearly labelled |

## 13. Final release assessment

**RELEASE HOLD.** The repository contains a substantial implementation and selected integration evidence, including database migration/business tests, RabbitMQ tests, dispatch recovery, outbox recovery, refund mock-provider recovery, SSE checks, and bounded HTTP/load runs. However, current runtime is not serving on port 8081; complete current authenticated API verification and a current unskipped integration regression are absent; real payment/refund and trusted destination providers are not configured; independent security review is not recorded; and 50,000 completed orders/day has not been demonstrated with representative end-to-end load and resource measurements.

No feature should be described as production-verified solely because it compiles, appears in source, has a mock test, or passed in an older test profile. The real-provider, current-runtime, complete-workflow, security-review, and capacity criteria remain release blockers.

## Inspection notes

- Read `AGENTS.md`, `PROJECT_STATUS.md`, `DEVELOPMENT_LOG.md`, `README.md`, the existing engineering/release/performance documents, `pom.xml`, `Dockerfile`, Compose/configuration templates, migrations, controller route annotations, current method matrix, test source inventory, and retained Surefire XML reports.
- Counted source/test files and matrix rows from the current working tree.
- Performed read-only current port/HTTP checks only. No application/infrastructure process was started, stopped, or modified.
- No Maven command or test command was run for this report. No report evidence is described as a newly executed test.
- No credentials or secret values were included.
