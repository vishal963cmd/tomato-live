# Tomato Live Engineering Completion Audit

## Current assignment-scope cleanup — 2026-12-24

This section supersedes older historical entries below that mention active refund APIs/workers or destination verification adapters. The current original-assignment scope has no refund controller, gateway, settlement service, refund job worker, admin outbox-retry endpoint, destination-verification adapter, menu-delete route, or scheduled Compose backup service. Automatic dispatch/outbox retry remains in scope.

Order creation now accepts optional latitude/longitude and includes them in the idempotency fingerprint. V12 adds nullable, paired, range-checked order coordinate columns. ETA uses these persisted customer-provided coordinates after pickup and labels them as customer-provided; it can also read existing V11 legacy destination records. Existing V1–V11 migrations were preserved unchanged.

The root Maven `test` command after cleanup passed 89 tests with 0 failures and 0 errors; 10 environment-gated integration tests skipped. A clean package from a temporary source copy passed with the same counts. The default safe-output JAR is locked and was not replaced. Docker named-pipe access is denied, so database/broker runtime tests and startup were not executed in this phase.

## Destination ingestion

DestinationIngestionService.ingest validates order identity, coordinates, source identifier and a 24-hour freshness window. It preserves newer stored results. EtaService.estimate rejects stale destinations. Ten unit tests and one isolated PostgreSQL test passed. A real verification adapter remains blocked.


Audit date: 2026-12-23. This inventory covers all 59 production Java source files and 27 test source files found in the repository at the time of this pass. A method labelled `IMPLEMENTED` has a concrete source implementation. The [production method matrix](engineering-method-matrix.md) lists compiled signatures and recorded class test results. Class test results do not establish individual method coverage. The source inventory notes repository-derived Spring Data methods where applicable.

## Current findings and work completed

- `RefundSettlementPostgresIntegrationTest` now covers a lease expiring during a mock provider submission. The replacement reused the original key and the stale worker did not overwrite the result. The test passed.

- `-InFlightOnly` observed an outbox row locked during publication with a paused disposable broker. After application SIGTERM and restart, the event reached PUBLISHED. This verifies that scenario only.

- `-ShutdownOnly` verified idle graceful shutdown of a disposable application container. The container exited 143 and logged graceful shutdown completion. It did not exercise in-flight requests or establish throughput capacity.

- The PostgreSQL refund test now checks that concurrent workers do not submit during the same live lease. It passed with a mock gateway.

- `RefundSettlementPostgresIntegrationTest` now exercises provider timeout, retry with the original key, missing status and terminal failure. Its isolated PostgreSQL run passed 1/1.

- The isolated `-StartupOnly` runner verified packaged application startup and actuator health HTTP 200 with status UP using disposable infrastructure. It did not verify authenticated workflows or graceful shutdown.

- `DeliveryEtaPostgresIntegrationTest.FixtureSource` exercises verified, empty, unavailable, expired and duplicate source responses. The isolated test passed. A selected business clean package passed 37 tests.

- `EtaService.estimate`, `estimateBetween` and `coordinatesValid` now support persisted delivery destinations after pickup. V11 requires coordinates, verification source and time. Seven unit tests and `DeliveryEtaPostgresIntegrationTest` passed. Trusted ingestion remains blocked pending an actual verification source.

- `RefundJobWorker.runOne` retains the lease on interruption. The isolated PostgreSQL test passed interruption and lease-expiry recovery using a mock provider.

- `RefundJobWorker.requeueDead` supports explicit recovery of dead jobs still in REQUESTED state. The PostgreSQL mock-provider test passed expired-lease recovery, retry exhaustion and requeue. See [release acceptance](release-acceptance.md) for remaining evidence gaps.

- `RefundJobWorker.runOne`, `claim`, `owns`, `finish` and `event` implement leased submission and status polling, bounded retries and durable job events. V10 queues existing requested refunds and new requests enqueue transactionally. `RefundSettlementPostgresIntegrationTest` passed using a mock gateway against PostgreSQL. The worker is disabled by default. Provider webhooks and real settlement remain unverified.

- `RefundSettlementService.recordSubmission`, `reconcile` and private `apply` persist provider results under a row lock, reject reference changes and terminal-state reversal, and deduplicate repeated results. V9 adds durable settlement events. `RefundSettlementPostgresIntegrationTest` passed against isolated PostgreSQL. No provider is connected and no automatic submission or reconciliation worker is enabled.

### Business implementation findings — 2026-12-24

| File | Class | Method | Current implementation | Missing behavior | Required fix | Required test | Priority | Status |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| tracking/service/EtaService.java | EtaService | estimate | Calculates time to restaurant pickup | No verified customer destination for delivery ETA | Persist a validated destination and obtain route inputs | Delivery ETA against known route | Medium | PARTIALLY_IMPLEMENTED |
| payment/gateway/RefundGateway.java | RefundGateway | requestRefund | Provider contract only | No selected provider or adapter | Supply provider documentation and sandbox access, then implement adapter | Provider-confirmed submission and replay | High | BLOCKED |
| payment/gateway/RefundGateway.java | RefundGateway | getStatus | Provider contract only | No provider status implementation | Implement provider lookup and persist results | Status reconciliation against sandbox | High | BLOCKED |
| payment/gateway/RefundGateway.java | RefundGateway | reconcileSince | Provider contract only | No provider change feed or durable checkpoint | Implement provider reconciliation and checkpointing | Restart and reconciliation tests | High | BLOCKED |

`OpenAiDelayClassifier.classify` now rejects labels inconsistent with the stored order status. `compatible` implements the status-to-label rule. The added regression and support tests passed 5/5.

This is a partial audit. Security-focused implementation review was not performed. Existing class-level test references do not establish individual method completeness. The matrix must not be interpreted as a complete six-status classification.

- `DispatchBrokerIntegrationTest` passed against a disposable RabbitMQ broker. It covers redelivery after physical channel closure, three retries, dead-letter delivery and malformed messages. Dispatch failures use a test fixture. `DispatchWorker` also has unit tests.

- The isolated PostGIS/RabbitMQ suite now passed five tests with zero skips using `scripts/test-isolated-database.ps1`. This covers V1–V8 migrations, upgrade preservation, order idempotency, dispatch concurrency and outbox publication. Failure confirmations and transport faults were simulated. Consumer retry/dead-letter routing and full process restart remain unverified in this run.

- Added `OrderPricing.total` to reject totals exceeding the database's NUMERIC(12,2) range before persistence. Four pricing boundary tests passed. The selected offline clean package passed 31 of 36 tests with five skipped.

- `DispatchService.offerNext` and `accept` now count only assignments to nonterminal orders and require READY orders. The new PostgreSQL regression compiled and was skipped without test database configuration.
- `EtaService.estimate` now explicitly estimates pickup only, and returns unavailable after pickup. The order model lacks a verified delivery destination. Five ETA unit tests passed.
- The latest selected offline clean package succeeded with 32 tests, 27 passed and 5 skipped. Database and broker integration and live HTTP verification remain unverified in this pass. Docker engine discovery failed because its Linux named pipe was absent. Release remains HOLD.

- Added `OrderIdempotencyPostgresIntegrationTest` for concurrent same-key replay and changed-payload rejection using real JPA and JDBC transactions. Added a V7-to-V8 upgrade test preserving a legacy record. Both require an isolated PostgreSQL/PostGIS database and were skipped in this environment.
- `DispatchWorker.dispatch` now waits for confirmation of retry publication before acknowledging the original delivery. An unconfirmed publication requeues the original, malformed messages go to the dead-letter path, and an acknowledgement failure propagates without publishing an extra retry. `DispatchWorkerTest` covers these branches with channel and publisher test doubles. Live broker delivery remains unverified in this pass. Repeated requeues during an outage may consume broker resources and need live testing.
- `OutboxPublisher` now preserves the thread interruption signal and stops its batch after recording the interrupted attempt. `OutboxPublisherTest` covers replacement publishers, confirmation failure, returned messages, transport failure, exhausted attempts and interruption with test doubles. Database persistence and live broker recovery remain unverified in this pass.

- Fixed an actual rate-limit window defect in `RedisRateLimiter.allow`: counter increment and expiry were separate Redis calls, so a failed expiry could leave a permanent counter. The implementation now runs one Lua script for increment, TTL repair and limit comparison. It also validates keys, limits and windows and fails closed for a null Redis result. `RedisRateLimiterTest` covers allow/deny, arguments/script shape, null results and invalid inputs. `RateLimitPolicyTest` covers route policies.
- Fixed an evaluation fixture edge case in `EvaluationActorService.createRiders`: generated offsets at latitude/longitude limits could exceed valid geographic bounds. Generated coordinates are now clamped and non-finite coordinates are rejected. `EvaluationActorServiceTest` covers disabled-by-default behavior, persisted actor counts, JWT subject validity, edge coordinates and input boundaries.
- Fixed request tracing so validated `X-Trace-Id`, `X-Correlation-Id`, and `X-Request-Id` values are echoed and exposed in MDC. Invalid/missing identifiers are replaced with UUIDs, and prior MDC state is restored after successful and exceptional requests. `RequestTraceFilterTest` covers propagation, replacement and cleanup; live HTTP verification is blocked while the application is down.
- Fixed new order idempotency keys to reject changed request bodies and serialize concurrent requests for the same customer/key with a PostgreSQL transaction-scoped advisory lock. V8 adds a nullable SHA-256 request fingerprint, preserving existing rows. `OrderRequestFingerprintTest` and `OrderServiceIdempotencyTest` cover canonical line ordering, payload changes, exact replay and mismatch rejection. Legacy rows with `request_hash IS NULL` preserve old replay behavior because historical menu IDs/payloads were not stored; changed-body equivalence for those records cannot be proven retrospectively.
- Added route authorization tests earlier in this pass. `SecurityRouteAuthorizationTest` covers public login without CSRF, docs paths passing the security chain, and denial of anonymous `/api/auth/me`.
- Source scan found no TODO/FIXME/placeholder markers in production Java. That scan does not establish that every integration behavior is complete.

## Production class and method inventory

| Production type and source file | Public/API and important private methods | Status and associated tests |
|---|---|---|
| `TomatoLiveApplication` — `TomatoLiveApplication.java` | `main` | IMPLEMENTED; application startup previously verified, current listener not present on last check. |
| `ApiError` — `common/ApiError.java` | record component `Detail` (nested record) | IMPLEMENTED; exercised through error response contract tests in `AuthControllerAndErrorsTest`. |
| `ApiExceptionHandler` — `common/ApiExceptionHandler.java` | `invalidCredentials`, `invalidRefreshToken`, `accessDenied`, `invalidBody`, `invalidRequest`, `integrityConflict`, `databaseUnavailable`, `responseStatus`, private `error` | IMPLEMENTED; `AuthControllerAndErrorsTest` (10 tests); database outage mapping also has disposable integration evidence. |
| `RequestTraceFilter` — `common/RequestTraceFilter.java` | `doFilterInternal`, private `suppliedOrGenerated`, `isValid` | IMPLEMENTED; `RequestTraceFilterTest` (3 tests). Live HTTP trace propagation is unverified. |
| `SecurityConfig` — `config/SecurityConfig.java` | `passwordEncoder`, `security` | IMPLEMENTED; `SecurityRouteAuthorizationTest`, authentication and role tests. |
| `CustomerEntity` — `customer/entity/CustomerEntity.java` | `getId` | IMPLEMENTED; customer registration coverage in `AuthServiceTest`. |
| `CustomerRepository` — `customer/repository/CustomerRepository.java` | inherited Spring Data CRUD methods | IMPLEMENTED; indirectly covered by `AuthServiceTest`; no repository-specific test. |
| `OutboxRecoveryController` — `dispatch/admin/OutboxRecoveryController.java` | `retry` | IMPLEMENTED; endpoint integration test not part of current runnable suite. |
| `OutboxRecoveryService` — `dispatch/admin/OutboxRecoveryService.java` | `retry` | IMPLEMENTED; Rabbit/outbox integration suite exists but was skipped in latest run. |
| `DispatchConfig` — `dispatch/config/DispatchConfig.java` | `dispatchExchange`, `dispatchDeadExchange`, `dispatchQueue`, `retryQueue`, `deadQueue`, `dispatchBinding`, `deadBinding`, `dispatchListenerFactory` | IMPLEMENTED; outbox/dispatch integration coverage exists but was skipped in latest run; broker behavior remains environment-dependent. |
| `RiderOfferController` — `dispatch/controller/RiderOfferController.java` | `offers`, `accept`, private `own` | IMPLEMENTED; PostgreSQL dispatch test exists, skipped in latest run. |
| `OutboxPublisher` — `dispatch/outbox/OutboxPublisher.java` | `publishBatch`, private `fail`, private `Row` | IMPLEMENTED; `OutboxPublisherTest` passed with test doubles. Integration test skipped in latest run. Previous Rabbit-confirm/recovery evidence is documented in `PROJECT_STATUS.md`. |
| `DispatchService` — `dispatch/service/DispatchService.java` | `offerNext`, `accept`, `expireAndRetry`, `offers` | IMPLEMENTED; concurrency integration test exists and has prior PostgreSQL evidence; latest run skipped due missing isolated DB settings. |
| `DispatchWorker` — `dispatch/worker/DispatchWorker.java` | `dispatch`, private `retryOrReject` | IMPLEMENTED; `DispatchWorkerTest` covers branches and `DispatchBrokerIntegrationTest` passed live redelivery, retry and dead-letter checks. |
| `OfferExpiryScheduler` — `dispatch/worker/OfferExpiryScheduler.java` | `expire` | IMPLEMENTED; dispatch integration suite exists, latest run skipped. |
| `EvaluationController` — `evaluation/controller/EvaluationController.java` | record components `Near`, `Request`; `actors` | IMPLEMENTED; service tests cover service contracts; no direct HTTP validation/contract test beyond route/security coverage. |
| `EvaluationActorService` — `evaluation/service/EvaluationActorService.java` | records `Actor`, `Actors`; `create`, private `createRiders`, `createRestaurants`, `createCustomers`, `validate`, `clamp` | IMPLEMENTED; `EvaluationActorServiceTest` (4 tests). Evaluation remains disabled by default. |
| `OrderController` — `order/controller/OrderController.java` | records `CreateRequest`, `Item`, `StatusRequest`, `View`; `create`, `status`, `get`, `list`, `history`; `View.of` | IMPLEMENTED; actual HTTP order workflow was previously verified; current focused suite has state tests but no controller-specific test. |
| `OrderEntity` — `order/entity/OrderEntity.java` | getters `getId`, `getCustomerId`, `getRestaurantId`, `getStatus`, `getTotal`, `getUpdatedAt`; `transition` | IMPLEMENTED; `OrderStatusTest` and payment/dispatch integration evidence. |
| `OrderRepository` — `order/repository/OrderRepository.java` | `findByIdAndCustomerId`, `findAllByCustomerIdOrderByCreatedAtDesc`, inherited CRUD methods | IMPLEMENTED; covered indirectly by order workflow and service behavior; no repository-specific test. |
| `OrderService` — `order/service/OrderService.java` | `create`, `change`, `findOwned`, `listOwned`, `history`; records `Line`, private `Prior` | IMPLEMENTED; `OrderServiceIdempotencyTest` covers keyed replay and mismatch. `OrderIdempotencyPostgresIntegrationTest` is blocked without an isolated database. No isolated unit test for every branch. |
| `OrderRequestFingerprint` — `order/service/OrderRequestFingerprint.java` | package-private `create` | IMPLEMENTED; `OrderRequestFingerprintTest` (3 tests). |
| `OrderPricing` — `order/service/OrderPricing.java` | package-private `total` | IMPLEMENTED; `OrderPricingTest` passed four boundary and calculation tests. |
| `RefundSettlementService` — `payment/service/RefundSettlementService.java` | `recordSubmission`, `reconcile`, private `apply`, private `Current` | IMPLEMENTED; `RefundSettlementPostgresIntegrationTest` passed against PostgreSQL. Provider submission remains blocked. |
| `RefundJobWorker` — `payment/service/RefundJobWorker.java` | `runOne`, private `claim`, `owns`, `finish`, `event`, private `Job` | IMPLEMENTED; `RefundSettlementPostgresIntegrationTest` passed mock-provider retry and polling. Real provider remains blocked. |
| `OrderStatus` — `order/state/OrderStatus.java` | `canTransitionTo`, `requireTransitionTo` | IMPLEMENTED; `OrderStatusTest`. |
| `PaymentWebhookController` — `payment/controller/PaymentWebhookController.java` | `webhook`; record `Result` | IMPLEMENTED; signed payment HTTP workflow was previously verified; latest PostgreSQL test was skipped. |
| `RefundController` — `payment/controller/RefundController.java` | record `Request`; `request` | IMPLEMENTED; refund request path is persisted; no current gateway settlement implementation or HTTP integration test. |
| `RefundGateway` — `payment/gateway/RefundGateway.java` | `requestRefund`, `getStatus`, `reconcileSince`; records `Request`, `Submission`, `Status`; enum `State` | CONTRACT IMPLEMENTED; `RefundGatewayContractTest`. No provider adapter, settlement, or reconciliation implementation exists; BLOCKED on provider choice and credentials. |
| `PaymentWebhookService` — `payment/service/PaymentWebhookService.java` | records `Event`, `Data`; `process`, private `eventExists`, `validate`, `normalizeCurrency`, `normalizeReference`, `boundedFailureCode`; private `PaymentOrder` | IMPLEMENTED; `PaymentWebhookPostgresIntegrationTest` exists and was previously run; skipped in latest suite. `WebhookSignatureVerifierTest` covers signature verification separately. |
| `RefundService` — `payment/service/RefundService.java` | record `Refund`; `request`, private `existingRefund`, `requireSameRequest`, private `Payment` | REQUEST persistence implemented and idempotent; no settlement lifecycle implementation because no payment provider adapter exists. |
| `WebhookSignatureVerifier` — `payment/service/WebhookSignatureVerifier.java` | `verify` | IMPLEMENTED; `WebhookSignatureVerifierTest`. |
| `MenuController` — `restaurant/controller/MenuController.java` | record `ItemRequest`; `list`, `create`, `update`, `delete`, private `active`, `own` | IMPLEMENTED; no direct controller test in current inventory; prior authenticated workflow exercised menu creation/read. |
| `RestaurantProfileController` — `restaurant/controller/RestaurantProfileController.java` | records `Profile`, `Update`; `me`, `update`, `get` | IMPLEMENTED; no direct controller test in current inventory. |
| `MenuItemEntity` — `restaurant/entity/MenuItemEntity.java` | `getId`, `getRestaurantId`, `getName`, `getPrice`, `isActive` | IMPLEMENTED; exercised indirectly by order and menu workflows. |
| `MenuItemRepository` — `restaurant/repository/MenuItemRepository.java` | `findAllByIdInAndRestaurantIdAndActiveTrue`, inherited CRUD methods | IMPLEMENTED; exercised indirectly by order creation. |
| `MenuService` — `restaurant/service/MenuService.java` | record `Item`; `list`, `create`, `update`, `delete`, private `checkPrice`, `existsRestaurant` | IMPLEMENTED; previously exercised by live order workflow; direct boundary test coverage is incomplete. |
| `RiderLocationController` — `rider/controller/RiderLocationController.java` | record `LocationRequest`; `update` | IMPLEMENTED; no recent live runtime verification because application listener is absent. |
| `RiderLocationService` — `rider/service/RiderLocationService.java` | `update`, `isOnline` | IMPLEMENTED; `RiderAvailabilityTest` covers offline boundary; Redis GEO/HTTP tests are not in the current latest runnable suite. |
| `AuthController` — `security/authentication/AuthController.java` | `register`, `login`, `refresh`, `logout`, `me` | IMPLEMENTED; `AuthControllerAndErrorsTest`, `SecurityRouteAuthorizationTest`, prior auth HTTP verification. |
| `AuthDtos` — `security/authentication/AuthDtos.java` | records `RegisterRequest`, `LoginRequest`, `RefreshRequest`, `TokenResponse`, `UserResponse` and component accessors | IMPLEMENTED; auth service/controller tests. |
| `AuthService` — `security/authentication/AuthService.java` | `register`, `login`, `refresh`, `logout`, `me`, private `issue`, `hash`, `view` | IMPLEMENTED; `AuthServiceTest` (7 tests), auth integration evidence documented. |
| `InvalidCredentialsException` — `security/authentication/InvalidCredentialsException.java` | constructor/accessors as declared | IMPLEMENTED; auth/error tests. |
| `InvalidRefreshTokenException` — `security/authentication/InvalidRefreshTokenException.java` | constructor/accessors as declared | IMPLEMENTED; auth/error tests. |
| `JwtAuthenticationFilter` — `security/jwt/JwtAuthenticationFilter.java` | `doFilterInternal` | IMPLEMENTED; `JwtAuthenticationFilterTest`; database dependency outage mapping has disposable integration evidence. |
| `JwtService` — `security/jwt/JwtService.java` | `issueAccessToken`, record `VerifiedToken`, `verify`, `validateAndGetUserId` | IMPLEMENTED; `JwtServiceTest`, `AuthServiceTest`. |
| `RateLimitFilter` — `security/ratelimit/RateLimitFilter.java` | `doFilterInternal` | IMPLEMENTED; filter 429/503 behavior lacks dedicated HTTP test. |
| `RedisRateLimiter` — `security/ratelimit/RedisRateLimiter.java` | `allow`, `policy`, record `Policy`, atomic Lua script | IMPLEMENTED; `RedisRateLimiterTest` (3 tests), `RateLimitPolicyTest`. Redis server execution of the script is not claimed by this unit test. |
| `Role` — `security/Role.java` | enum values | IMPLEMENTED; auth/role tests. |
| `RefreshTokenEntity` — `security/token/RefreshTokenEntity.java` | `getId`, `getUser`, `getExpiresAt`, `getRevokedAt`, `revoke` | IMPLEMENTED; `AuthServiceTest`. |
| `RefreshTokenRepository` — `security/token/RefreshTokenRepository.java` | `findByTokenHash`, inherited CRUD methods | IMPLEMENTED; `AuthServiceTest`. |
| `SupportController` — `support/controller/SupportController.java` | record `Ask`; `ask` | IMPLEMENTED; service tests and prior support endpoint evidence; current direct controller test is absent. |
| `DelayClassifier` — `support/service/DelayClassifier.java` | `classify` | IMPLEMENTED as interface contract; `OpenAiDelayClassifierTest`, `SupportServiceTest`. |
| `OpenAiDelayClassifier` — `support/service/OpenAiDelayClassifier.java` | `classify` | IMPLEMENTED; `OpenAiDelayClassifierTest`. External model behavior depends on configured provider; fallback is tested. |
| `SupportOrderReader` — `support/service/SupportOrderReader.java` | `findOwned` | IMPLEMENTED as interface contract; `SupportServiceTest`. |
| `SupportOrderReaderAdapter` — `support/service/SupportOrderReaderAdapter.java` | `findOwned` | IMPLEMENTED; no direct adapter test, ownership enforced by `OrderService.findOwned`. |
| `SupportService` — `support/service/SupportService.java` | record `Answer`; `ask` | IMPLEMENTED; `SupportServiceTest` (2 tests), classifier tests. ETA is explicitly unavailable absent a verified stored route estimate. |
| `OrderTrackingController` — `tracking/controller/OrderTrackingController.java` | `track`, `closeActiveStreamsOnShutdown`, private `completeStream`, `trackingData`, `eventId`, `isTerminal` | IMPLEMENTED; `OrderTrackingControllerTest` (7 tests), prior authenticated live SSE isolation/reconnect evidence. Latest runtime cannot be rechecked because no listener is present. |
| `EtaService` — `tracking/service/EtaService.java` | record `Estimate`; `estimate`, private `distance` | IMPLEMENTED; `EtaServiceTest`. |
| `TrackingSchedulerConfig` — `tracking/service/TrackingSchedulerConfig.java` | `trackingScheduler` | IMPLEMENTED; scheduler lifecycle covered indirectly by tracking tests. |
| `UserEntity` — `user/entity/UserEntity.java` | `getId`, `getEmail`, `getPasswordHash`, `getRole` | IMPLEMENTED; auth/evaluation service tests. |
| `UserRepository` — `user/repository/UserRepository.java` | `findByEmailIgnoreCase`, `existsByEmailIgnoreCase`, inherited CRUD methods | IMPLEMENTED; `AuthServiceTest` and JWT filter tests. |

## Test class inventory

| Test class | Scope | Latest disposition |
|---|---|---|
| `SecurityRouteAuthorizationTest` | Public login, public docs path pass-through, anonymous current-user denial | 3 passed |
| `RequestTraceFilterTest` | Trace/correlation/request ID propagation, invalid ID replacement and MDC restoration | 3 passed |
| `EvaluationActorServiceTest` | Eval disabled mode, actor records/JWT subjects, coordinate bounds, input limits | 4 passed |
| `DispatchConcurrencyPostgresIntegrationTest` | Concurrent offers/acceptance and capacity using PostgreSQL | Skipped; isolated DB configuration absent in latest run; earlier PostgreSQL evidence is recorded in the status log. |
| `OutboxReliabilityPostgresIntegrationTest` | PostgreSQL outbox persistence and broker confirmation/recovery | Skipped; isolated DB/broker configuration absent in latest run. |
| `PaymentWebhookPostgresIntegrationTest` | Payment transaction/idempotency/refund PostgreSQL workflow | Skipped; isolated DB configuration absent in latest run. |
| `PostgreSqlMigrationIntegrationTest` | Testcontainers PostgreSQL/PostGIS migration and token/request-hash columns | Skipped; Java Testcontainers could not discover Docker. |
| `PostgreSqlMigrationSchemaIntegrationTest` | V1–V8 in a disposable PostgreSQL schema and V8 column assertion | Skipped; isolated DB configuration absent in latest run. |
| `OrderStatusTest` | Legal order state transitions | 2 passed |
| `OrderRequestFingerprintTest` | Canonical fingerprint ordering and payload differences/bounds | 3 passed |
| `OrderServiceIdempotencyTest` | Same-key replay, changed-body rejection and transaction lock invocation | 2 passed |
| `OrderIdempotencyPostgresIntegrationTest` | Concurrent real JPA/JDBC same-key replay and changed-payload rejection | Skipped without isolated PostgreSQL |
| `DispatchWorkerTest` | Retry confirmation, acknowledgement, requeue, rejection and transport failure | 5 passed |
| `OutboxPublisherTest` | Publisher replacement, confirmation failures, retry limits and interruption | 4 passed with test doubles |
| `RefundGatewayContractTest` | Gateway request/status contract validation | 3 passed |
| `WebhookSignatureVerifierTest` | Timestamped HMAC verification | 1 passed |
| `RiderAvailabilityTest` | 60-second online/offline boundary | 1 passed |
| `AuthControllerAndErrorsTest` | Auth endpoint mappings and error response contracts | 10 passed |
| `AuthServiceTest` | Registration, login, refresh rotation, expiry and logout | 7 passed |
| `JwtAuthenticationFilterTest` | JWT authentication and dependency failure mapping | 3 passed |
| `JwtServiceTest` | JWT issue, validation and expiry | 2 passed |
| `RateLimitPolicyTest` | Sensitive endpoint policy selection | 1 passed |
| `RedisRateLimiterTest` | Atomic script contract, limit, null result and invalid parameters | 3 passed |
| `OpenAiDelayClassifierTest` | Delay classification/fallback behavior | 2 passed |
| `SupportServiceTest` | Grounded order response and missing ID behavior | 2 passed |
| `EtaServiceTest` | ETA estimate behavior | 1 passed |
| `OrderTrackingControllerTest` | SSE snapshot, updates, expiry, terminal cleanup and shutdown | 7 passed |

## Release and verification blockers

- Current host HTTP runtime: `BLOCKED`; a read-only port check found no listener on 8081. No application or infrastructure process was started, stopped, or restarted during this audit.
- Exact next verification task: restore Docker Desktop's Linux engine pipe or supply isolated PostgreSQL/Rabbit test variables; run V1–V8 migration and concurrent same-key `OrderService.create` tests; execute the Redis Lua limiter against Redis; then verify current artifact HTTP behavior with process-scoped runtime credentials.
- Same-key order advisory-lock concurrency was tested only for invocation in a unit test, not against PostgreSQL. The DB/broker integration tests remain skipped in the latest run.
- Legacy idempotency rows remain nullable by design and cannot be checked for changed-body reuse because original menu IDs and payloads were not persisted. Their existing replay behavior is preserved.
- Docker engine: `BLOCKED` on this pass. `docker build --pull=false -t tomato-live:engineering-ratelimit-20261223 .` failed before build with `open //./pipe/dockerDesktopLinuxEngine: The system cannot find the file specified`.
- Testcontainers: `BLOCKED`; Java discovery reports no valid Docker environment. Five integration tests are skipped in a normal host run. Four need PostgreSQL/Rabbit test connection settings, and one uses Testcontainers.
- Payment refund settlement: `BLOCKED` on an actual provider adapter and authorized credentials. Existing behavior creates a durable idempotent refund request only.
- Live Redis execution of the new Lua script and live Rabbit retry/DLX verification are not part of this pass.
- Final regression after the 403 JSON handler: 65 tests, 60 passed, 0 failures/errors, 5 skipped. Migration execution and live integrations remain blocked as described above.
- The latest selected clean package ran 30 tests, 25 passed, 0 failures or errors, 5 skipped. The skipped cases were dispatch concurrency, order idempotency concurrency, outbox reliability, and both isolated migration tests. The security-focused suites and Redis limiter were not run in this pass.
- Regenerate the signature matrix after compilation with `python scripts/generate-method-inventory.py`. Its recorded test evidence is associated at class scope. It does not establish coverage of individual methods.
- Release status remains **HOLD**. Manual method-by-method review should use this inventory and source links; methods marked without direct test coverage require separate review and targeted tests.


| `DestinationIngestionService` — `tracking/service/DestinationIngestionService.java` | `ingest` | IMPLEMENTED; `DestinationIngestionServiceTest` and `DeliveryEtaPostgresIntegrationTest` passed. Real verification adapter blocked. |
| `DestinationVerificationSource` — `tracking/service/DestinationVerificationSource.java` | `sourceId`, `findVerified` | BLOCKED; provider implementation unavailable. |
