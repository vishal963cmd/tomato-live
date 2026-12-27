# Tomato Live — Original Assignment Scope Cleanup

**Date:** 2026-12-24  
**Assessment:** **HOLD**  
**Build/test source:** current workspace after the scope changes below

## Summary

The active application was narrowed to the original food order, dispatch, tracking, payment-webhook, and grounded-support assignment. Unrelated refund APIs/workers and manual outbox retry were removed. The unused external destination-verification framework was removed; validated customer-supplied order coordinates now provide the persisted input needed for delivery ETA. Menu deletion and its duplicate availability route were removed while menu read/create/update remain for order fulfilment. The opt-in backup service was removed from Compose.

All previous Flyway files V1–V11 were preserved. V12 adds nullable paired order delivery coordinates with range checks. Historic refund/support schema objects remain from the earlier migration history; no records or databases were deleted. This avoids checksum changes and destructive schema cleanup. No database or Docker resources were modified.

The application compiled and packaged from an isolated temporary source copy. The complete Maven test phase passed with 10 infrastructure-gated skips. No live runtime/API verification ran because Docker named-pipe access was denied and the application had no verified listener.

## Scope map

| Original requirement | Current implementation kept | Main source paths | Evidence/status |
|---|---|---|---|
| Four actor roles and JWT authentication | Registration, login, refresh, logout, `/me`, BCrypt/JWT and role-specific controller behavior | `security/**`, `config/SecurityConfig.java`, `user/**` | Unit and route tests passed in the Maven run. Live role-by-role HTTP verification remains unrun. |
| Idempotent order creation and exact response fields | `Idempotency-Key`, request fingerprint, server pricing; response keeps `id`, `status`, `total` | `order/controller/OrderController.java`, `order/service/OrderService.java`, `OrderPricing.java`, `OrderRequestFingerprint.java` | Unit tests passed. PostgreSQL concurrency test was skipped in this run. |
| Legal status transitions and cancellation | `PLACED → ACCEPTED → READY → PICKED_UP → DELIVERED`; unpaid cancellation only; paid order status cancellation rejected | `order/state/OrderStatus.java`, `order/service/OrderService.java` | State tests passed. Full live role workflow remains unverified. |
| Five-second rider pings and 60-second offline rule | Validated location requests and current rider location/last-seen handling | `rider/controller/RiderLocationController.java`, `rider/service/RiderLocationService.java` | Unit availability test passed; current live Redis/location integration was skipped/unavailable. |
| Nearest-rider asynchronous dispatch, one assignment, capacity | PostgreSQL outbox, RabbitMQ worker, eligible rider selection, locking/constraints, capacity and 30-second offer expiry/next rider logic | `dispatch/**`, V1/V4 and dispatch tables | Worker unit tests passed. Broker and PostgreSQL dispatch tests skipped in this run; previously documented isolated recovery evidence is historical. |
| Offer list and accept | Rider offer routes; JSON keys remain `offer_id` and `order_id`; expiry/ownership/capacity behavior remains in dispatch | `dispatch/controller/RiderOfferController.java`, `dispatch/service/DispatchService.java` | Unit/previous isolated integration evidence exists; no current live HTTP verification. |
| SSE and continuously updated ETA | Owner-scoped snapshot, five-second status/location/ETA polling, stream cleanup and JWT-bounded lifetime; customer coordinates persist on order | `tracking/controller/OrderTrackingController.java`, `tracking/service/EtaService.java`, V12 | SSE/ETA unit tests passed. PostgreSQL ETA test skipped in this run. Road/traffic ETA is not claimed. |
| Signed idempotent payment webhook | HMAC/timestamp request validation, replay event persistence, amount check, success/failure payment processing; successful payment gates order placement | `payment/controller/PaymentWebhookController.java`, `payment/service/PaymentWebhookService.java`, `WebhookSignatureVerifier.java` | Signature unit test passed. PostgreSQL webhook integration skipped in this run. No gateway adapter is included. |
| Grounded order support and delay classification | Customer-owned order lookup through `SupportOrderReader`; status comes from DB; classifier is constrained to allowlisted categories and fallback | `support/**` | Support and classifier unit tests passed. Live model/provider not configured or required for the safe fallback. |
| Evaluation fixture API and `/docs` | Evaluation route remains disabled by default; OpenAPI configuration remains | `evaluation/**`, `application.yml`, `pom.xml` | Evaluation tests passed. Current live endpoint/docs checks were not run. |

## Removed active functionality

| Removed | Why it is outside the assignment | Files/classes/routes |
|---|---|---|
| Refund API and request/settlement pipeline | Refunds are not in the authoritative required API/business scope | `payment/controller/RefundController.java`; `payment/gateway/RefundGateway.java`; `payment/service/RefundService.java`; `RefundSettlementService.java`; `RefundJobWorker.java`; `POST /api/payments/orders/{orderId}/refunds` |
| Refund-only tests | They asserted out-of-scope refund behavior | `payment/RefundGatewayContractTest.java`; `integration/RefundSettlementPostgresIntegrationTest.java`. Refund cases were also removed from `PaymentWebhookPostgresIntegrationTest`; its payment success/failure/idempotency/transaction checks remain. |
| Manual admin outbox retry | Automatic outbox retries and broker recovery are required; an operator-only route is not | `dispatch/admin/OutboxRecoveryController.java`; `OutboxRecoveryService.java`; `POST /api/admin/outbox/{id}/retry` |
| Destination verification integration framework | External address-verification service is not a stated assignment dependency; order input can supply validated coordinates | `tracking/service/DestinationIngestionService.java`; `DestinationVerificationSource.java`; `tracking/service/DestinationIngestionServiceTest.java`; mock-source code in the ETA integration test |
| Extra menu routes | Deletion and a second availability API duplicated the menu update contract | `DELETE /api/restaurants/{restaurantId}/menu/{itemId}`; `POST .../availability`; `MenuService.delete`. List/create/update remain. |
| Scheduled backup service in Compose | Local backup automation is unrelated to the required application workflow | `postgres-backup` Compose service and its `backupdata` volume declaration |
| Unused build dependency | No source/test uses Lombok annotations | Lombok dependency in `pom.xml` |

`src/main/resources/db/migration/V7__payment_refund_lifecycle.sql`, V9, and V10 were not deleted or edited. They may already be applied to user databases and deleting/re-writing versioned migrations would break checksums or historical state. The V1 `support_conversations` table is also unused by current Java code but remains in the original migration for the same reason. These are legacy schema artifacts, not active APIs/workers.

`scripts/backup-loop.sh` remains in the repository but is no longer referenced by Compose. Docker reported permission denied at `npipe:////./pipe/dockerDesktopLinuxEngine`, so I could not determine whether an existing container still bind-mounts the script. It was left untouched to avoid affecting a possibly running container. The existing `backupdata` volume/data was not deleted. No Compose down/recreate command was run.

## Coordinate and ETA changes

Order creation has an optional `delivery` object:

```json
{"lat":37.77,"lng":-122.42}
```

If present, both coordinates are required and must be within geographic bounds. They are included in the request fingerprint so a repeated key with changed coordinates is rejected. V12 adds nullable latitude/longitude fields and database checks; old orders are unchanged. ETA after pickup first uses these coordinates and labels them customer-provided. If absent, it can fall back to an existing V11 destination record. It returns unavailable without a valid destination or fresh rider coordinates. No coordinates are fabricated and no external verification is claimed.

## Files changed

### Added

- `src/main/resources/db/migration/V12__order_delivery_coordinates.sql`
- `TOMATO_LIVE_SCOPE_CLEANUP_REPORT.md`

### Modified implementation, tests, configuration, and docs

- Order API/service/fingerprint, ETA service, and SSE controller.
- Payment webhook controller response mapping.
- Restaurant menu controller/service.
- PostgreSQL migration and ETA tests, ETA and fingerprint unit tests, and payment webhook PostgreSQL test.
- `scripts/test-isolated-database.ps1`, `docker-compose.yml`, `pom.xml`.
- `README.md`, `ARCHITECTURE.md`, `docs/external-integration-requirements.md`, `docs/release-runbook.md`, `docs/engineering-completion-audit.md`, `docs/engineering-method-matrix.md`, `docs/release-acceptance.md`, `PROJECT_STATUS.md`, and `DEVELOPMENT_LOG.md`.

### Removed implementation/tests/docs

- The 9 production Java files and 3 test Java files listed in the removal table above.
- `docs/refund-integration.md`.

## Build and test evidence

| Command/result | Evidence |
|---|---|
| `mvn -o '-Dmaven.repo.local=.m2/repository' -Psafe-output clean compile` | Failed in `clean` because a prior `target/release-verification/tomato-live-1.0.0-SNAPSHOT.jar` was open by another process. It was not overwritten or terminated. |
| `mvn -o '-Dmaven.repo.local=.m2/repository' -Psafe-output compile` | **BUILD SUCCESS**, 55 production Java sources. |
| `mvn -o '-Dmaven.repo.local=.m2/repository' -Psafe-output test` | **BUILD SUCCESS**, 89 total, 79 passed, 0 failed, 0 errors, 10 skipped. |
| Temporary source copy: `mvn -o "-Dmaven.repo.local=C:\Users\visha\OneDrive\Desktop\Tomato\.m2\repository" -Psafe-output clean package` | **BUILD SUCCESS**, 89 total, 79 passed, 0 failed, 0 errors, 10 skipped. The exact `.scope-package-work` path was verified under the project and removed afterward. |
| `python scripts/generate-method-inventory.py` | Regenerated the method matrix with **470 signature rows**. This is a signature inventory, not method-level proof. |
| Compose syntax check | `docker compose config --quiet` exited 0 using disposable placeholder values in the command process only. No services were started. |

Skipped tests were: delivery ETA PostgreSQL; RabbitMQ broker; dispatch concurrency PostgreSQL; order-history capacity PostgreSQL; order idempotency PostgreSQL; outbox PostgreSQL/RabbitMQ; payment webhook PostgreSQL; two isolated PostgreSQL migration-schema cases; and Testcontainers migration. The Testcontainers output reports `AccessDeniedException` for the Docker named pipe. The other integration cases lacked the isolated test DB/broker variables. They were not counted as passed.

During the loop, a compile failure found `PaymentWebhookController` treating an `Outcome` enum as a boolean; the response now uses the enum name. Test compilation found the current SSE test expected the previously documented lifecycle constructor/method; the implementation now restores JWT-bounded stream lifetime, active gauge, owner-scoped periodic updates, and shutdown cleanup. One subsequent test found expired JWT streams used a one-second minimum; this was changed to a one-millisecond timeout. Final test and package runs passed after these fixes.

## Verification not completed

- No PostgreSQL V1–V12 test, RabbitMQ, Redis, or Testcontainers integration ran in the final pass because Docker access was denied and test credentials/URLs were not available.
- No application process was started. No current HTTP/API workflow, role, ownership, `/docs`, webhook, dispatch or SSE runtime check was performed.
- No active infrastructure or volume was stopped, restarted, reset or deleted.
- No 50,000-order/day capacity claim is supported by this cleanup pass.
- Previous dispatch/outbox shutdown tests remain historical evidence and were not repeated because this change did not alter those workers or migrations.

## Remaining work and decision

1. Run V1–V12 migration, order-coordinate persistence/ETA, idempotency, concurrency, dispatch/outbox, and broker tests in an approved disposable PostgreSQL/PostGIS/Redis/RabbitMQ environment.
2. Run all mandatory authenticated HTTP workflows against the clean package and verify persisted state.
3. Start the application safely, verify `/actuator/health`, `/docs`, and `/v3/api-docs`.
4. Check for and safely retire any existing backup container before deleting the now-unreferenced `scripts/backup-loop.sh`; Docker access currently blocks that check.
5. Run realistic sustained capacity and resource measurements for 50,000 completed orders/day.
6. Keep any provider and independent security-review requirements separate from mock/unit evidence.

**Final assessment: HOLD.** The active source scope is narrower and the offline full unit/test phase and clean package passed, but integration verification, current runtime, and capacity acceptance remain outstanding.
