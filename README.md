# Tomato Live

Tomato Live is a Java 21 / Spring Boot 3.5.3 backend for one-city food ordering and asynchronous rider dispatch. Its required workflow covers customer orders, restaurant preparation, nearest-rider dispatch, rider location, live tracking, signed payment events, and order-focused support.

## Required behavior

The isolated dispatch workload uses continuously moving synthetic riders with five-second location updates. Its measurements cover queued dispatch only because orders are seeded READY in PostgreSQL. They do not establish end-to-end HTTP or daily capacity.

The latest cold offline source build passed 66 selected business tests and its image started with the production profile on disposable services. This verifies local startup only. See the [implementation audit](docs/TOMATO_LIVE_COMPLETE_IMPLEMENTATION_AUDIT.md) for remaining acceptance gaps and the [release runbook](docs/release-runbook.md) for deployment prerequisites. Release remains HOLD.

### Offline source image build

With the project Maven cache populated and the pinned Java 21 base images available to Docker, run `& .\scripts\build-offline-image.ps1`. It builds current source with BuildKit networking disabled and runs the selected business tests. It prints the local image tag. The cache is copied only to the build stage. Missing Maven artifacts cause the build to fail rather than retry the network.

To verify that image on disposable services, run `& .\scripts\test-isolated-database.ps1 -StartupOnly -ApplicationImage '<printed-image-tag>'`. This starts the production profile in an isolated environment and checks startup, migrations, health, docs and OpenAPI. The selected build is not full regression or an external deployment.

SSE snapshot `updatedAt` is the order's stored change time. Location and ETA can change between snapshots without changing this order timestamp.

### Isolated dispatch workload

Run `& .\scripts\test-isolated-database.ps1 -DispatchWorkloadOnly` with Docker available. The test takes about 2.5 minutes and creates disposable PostgreSQL, Redis and RabbitMQ services. It writes `target/dispatch-workload.json` with completion throughput, dispatch latency percentiles and assignment checks.

The workload seeds READY orders directly and simulates immediate delivery after acceptance. It exercises the outbox, broker, dispatch and location services, but does not exercise the HTTP lifecycle or establish sustained 50,000-orders/day capacity. Use the existing workflow runner for full HTTP acceptance when an authorized test environment is available.

The isolated runner also accepts `-StartupOnly -ApplicationImage <local-image>` to start a locally built image with the production profile against disposable services. It checks migration completion, startup, health and documentation endpoints. The latest verification image used a temporary Dockerfile with selected business tests; it was not published or deployed externally.

Default dispatch reserves rider capacity for unexpired offers as well as active assignments. Selection locks the rider and rechecks capacity before saving the offer. Run `.\scripts\test-isolated-database.ps1 -CoreBusinessOnly` for the isolated business integration suite. This suite does not establish full release acceptance.

- JWT identity with CUSTOMER, RESTAURANT, RIDER, and ADMIN roles.
- Server-priced orders with a required `Idempotency-Key` and legal status transitions.
- Rider pings accepted at five-second intervals; riders without an update for 60 seconds are considered offline.
- RabbitMQ dispatch is asynchronous. PostgreSQL outbox publication and database constraints/locking protect recovery, order assignment, and rider capacity.
- Offers expire after 30 seconds and dispatch can continue to another eligible rider.
- SSE tracking emits order/rider state and a labelled ETA when the necessary coordinates are present. ETA is a straight-line estimate, not a road route or traffic prediction.
- Payment webhook requests are signed, timestamp-checked, replay-protected, and idempotent. No payment gateway adapter is included; the webhook contract is application-side.
- Support reads the authenticated customer's actual order state and returns an allowlisted delay classification. Provider failure or missing evidence uses an unknown/unavailable response.

## APIs

| Method | Route | Purpose |
|---|---|---|
| POST | `/api/auth/register` | Customer registration |
| POST | `/api/auth/login` | Login and token response |
| POST | `/api/auth/refresh` | Refresh-token rotation |
| POST | `/api/auth/logout` | Refresh-token revocation |
| GET | `/api/auth/me` | Current actor |
| POST | `/api/orders` | Create an idempotent order; response contains `id`, `status`, `total` |
| GET | `/api/orders` | Customer order list |
| GET | `/api/orders/{id}` | Read an order |
| GET | `/api/orders/{id}/history` | Read order status history |
| POST | `/api/orders/{id}/status` | Restaurant/rider status transition or permitted cancellation |
| GET/POST/PUT | `/api/restaurants/{restaurantId}/menu[/{itemId}]` | Read, create, or update a menu item needed by ordering |
| GET/PUT | `/api/restaurants/me` | Read or update restaurant profile/location/availability |
| POST | `/api/payments/webhook` | Signed payment event ingestion |
| POST | `/api/riders/{id}/location` | Rider location ping |
| GET | `/api/riders/{id}/offers` | Offer list, preserving `offer_id` and `order_id` keys |
| POST | `/api/riders/{id}/offers/{offerId}/accept` | Accept an unexpired offer |
| GET | `/api/orders/{id}/track` | Owner-scoped SSE tracking |
| POST | `/api/support/ask` | Grounded order support and delay classification |
| POST | `/api/eval/actors` | Optional test actors and tokens; disabled unless `EVAL_ENABLED=true` |

OpenAPI JSON is at `/v3/api-docs`; Swagger UI is configured at `/docs`.

Order creation accepts an optional `delivery` object so existing clients without coordinates remain compatible. When supplied, both values are required and validated:

```json
{
  "restaurantId": "00000000-0000-0000-0000-000000000001",
  "items": [{"menuItemId": "00000000-0000-0000-0000-000000000002", "quantity": 1}],
  "delivery": {"lat": 37.77, "lng": -122.42}
}
```

Coordinates are customer-supplied location inputs; the system does not claim external address verification. They are included in the idempotency fingerprint and stored on the order. After pickup, ETA is unavailable when neither order coordinates nor a retained legacy destination record exists.

## Technology and layout

- Java 21, Maven, Spring Web/Security/Data JPA/Validation/AMQP/Redis/Actuator.
- PostgreSQL with PostGIS, Redis 7.4, RabbitMQ 4, and Flyway migrations V1–V13.
- JJWT, BCrypt, Springdoc, JUnit 5, Mockito/Spring test support, and optional Testcontainers tests.
- `src/main/java/com/tomato/live`: modular monolith packages for auth, order, restaurant, rider, dispatch, payment webhooks, tracking, support, common errors, and evaluation.
- `src/main/resources/db/migration`: append-only schema history. V7–V10 contain historical refund schema objects from earlier revisions. Their migrations are retained for Flyway checksum and existing-data compatibility; there is no refund controller, service, gateway, or worker in the current application.
- `scripts/test-isolated-database.ps1`: starts disposable test resources for supported integration scenarios. Existing databases and volumes are not reset by the script.

## Local infrastructure

Compose starts PostgreSQL/PostGIS at `localhost:55432`, Redis at `localhost:6379`, and RabbitMQ at `localhost:55672` (management UI `localhost:15673`). Database and broker passwords must be supplied from an approved local secret source. Do not use `.env.example` placeholders as real credentials.

```powershell
$env:DATABASE_PASSWORD = '<secret-store value>'
$env:RABBITMQ_PASSWORD = '<secret-store value>'
docker compose up -d
```

For a host-run application, set `DATABASE_URL=jdbc:postgresql://localhost:55432/tomato`, database credentials, Redis host/port, RabbitMQ host/port/credentials, `JWT_SECRET`, and `PAYMENT_WEBHOOK_SECRET` in the process environment. Set `PORT=8081` when port 8080 is occupied. The container build defaults to port 8080, runs as UID 10001, and has an actuator health check.

## Optional application container

`compose.app.yml` adds the application to the existing infrastructure definition. It uses the Compose service names and internal ports, waits for dependency health checks and binds the application to loopback. Set `DATABASE_PASSWORD`, `RABBITMQ_PASSWORD`, `JWT_SECRET` and `PAYMENT_WEBHOOK_SECRET` from your approved secret source in the process environment. `TOMATO_HTTP_PORT` defaults to 8081. Existing data volumes remain attached to the infrastructure services.

```powershell
docker compose -f docker-compose.yml -f compose.app.yml config --quiet
docker compose -f docker-compose.yml -f compose.app.yml build app
```

Starting the services is a separate operation. Once approved for your environment, use `docker compose -f docker-compose.yml -f compose.app.yml up -d`, then check `http://localhost:8081/actuator/health`, `/docs` and `/v3/api-docs`. Adjust the URL if `TOMATO_HTTP_PORT` differs. Do not reset volumes to resolve startup errors.

## Architecture and tracking

### Operational settings

Production uses `SPRING_PROFILES_ACTIVE=prod`. Supply database, Redis, RabbitMQ and application configuration through the process environment. For the Compose app, also set `COMPOSE_DATABASE_URL` to the internal JDBC URL and provide `DATABASE_USERNAME` and `RABBITMQ_USERNAME` matching the infrastructure services. The Compose app defaults to the production profile.

| Setting | Default | Purpose |
|---|---:|---|
| `DB_POOL_MAX` / `DB_POOL_MIN` | 16 / 2 | Hikari connection limits |
| `DB_CONNECTION_TIMEOUT_MS` / `DB_SOCKET_TIMEOUT_SECONDS` | 3000 / 15 | Connection acquisition and JDBC socket limits |
| `REDIS_CONNECT_TIMEOUT_MS` / `REDIS_TIMEOUT_MS` | 2000 / 2000 | Redis connection and command limits |
| `RABBIT_CONNECT_TIMEOUT_MS` / `RABBIT_HEARTBEAT_SECONDS` | 5000 / 30 | Broker connection and heartbeat limits |
| `DISPATCH_CONSUMER_THREADS` / `DISPATCH_CONSUMER_MAX_THREADS` | 2 / 4 | Dispatch consumer bounds |
| `SSE_MAX_STREAMS` / `SSE_THREADS` | 1000 / 4 | Per-process stream admission and polling threads |
| `JOB_THREADS` / `DISPATCH_RECOVERY_PAGE_SIZE` | 4 / 100 | Scheduled jobs and recovery page size |
| `OUTBOX_BATCH_SIZE` / `OUTBOX_CONFIRM_TIMEOUT_SECONDS` | 5 / 5 | Bounded publisher work and confirmation wait |
| `AI_CONNECT_TIMEOUT_MS` / `AI_READ_TIMEOUT_MS` | 2000 / 5000 | Support provider timeouts |
| `RETENTION_ENABLED` | false | Opt-in bounded retention job |
| `OUTBOX_RETENTION_DAYS` / `LOCATION_RETENTION_DAYS` / `RETENTION_BATCH_SIZE` | 30 / 7 / 500 | Retention windows and maximum rows per batch |
| `SHUTDOWN_TIMEOUT` | 30s | Graceful shutdown phase timeout |

The support provider retries a transient connection failure or 502/503/504 once. Database retries are restricted to safe ETA reads outside transactions. Redis GEO writes can be repeated with the same coordinates; transactional writes are never automatically replayed. The outbox uses bounded retries and preserves dead events. Stream admission returns 503 when the process is full. Actuator exposes health and basic metrics; structured logs include request correlation fields. Outbox and stream counters are available under `/actuator/metrics`.

Retention is **disabled by default**. If enabled after an approved retention and backup policy, it deletes bounded batches of old location history and published `ORDER_READY` events for terminal orders only. Pending and dead events are retained. The job does not run during the tests unless explicitly invoked with a stub. No existing data was deleted for this change.

### Deployment and rollback

1. Build and test the intended revision in CI. The `Business regression` workflow runs selected non-security tests; the isolated PostgreSQL and broker suites require separate infrastructure.
2. Review the Flyway migration and take a verified backup before deployment. V14 adds indexes; standard PostgreSQL index creation may block writes on large tables, so schedule an appropriate maintenance window.
3. Supply the Compose environment from your approved configuration source. Set `COMPOSE_DATABASE_URL` to `jdbc:postgresql://postgres:5432/tomato` when using the bundled database, and set the database and broker usernames to match their services. Validate Compose configuration and build the image before starting it.
4. After an approved rollout, check `/actuator/health`, `/docs`, database migration status, broker queues and outbox metrics. Watch error rate and stream rejections.
5. To roll back, redeploy the previously verified image using the same persistent volumes and configuration. Confirm the previous version is compatible with the current schema first. V14 is additive; do not reset volumes or reverse migrations. If compatibility is uncertain, pause rollout and use the documented database recovery procedure for your environment.

No deployment or rollback was executed in this change.

### Optional dispatch policies

Both policies default to off. With both disabled, dispatch retains the existing nearest-rider behavior and API payloads.

| Environment variable | Default | Behavior |
|---|---|---|
| `DISPATCH_BATCHING_ENABLED` | `false` | Prefer a rider already assigned one READY order from the same restaurant when the two persisted delivery destinations are close enough. Never assign more than two active orders or the rider's capacity. |
| `DISPATCH_BATCH_DESTINATION_RADIUS_METERS` | `1000` | Maximum straight-line separation between destinations for batching. Missing coordinates prevent batching. |
| `DISPATCH_SURGE_ENABLED` | `false` | Adjust distance ranking to preserve scarce riders near a high READY-order backlog. |
| `DISPATCH_SURGE_RADIUS_METERS` | `2000` | Radius for measuring nearby READY demand and online available rider supply. |

For a batching demo, enable `DISPATCH_BATCHING_ENABLED=true` in the application process or Compose environment. Create two orders from the same restaurant with nearby delivery coordinates, advance both to READY, and have a rider accept the first offer before checking the second. The second can be offered to that rider when capacity permits. A third active order cannot join that batch. The policy uses destination proximity as a route heuristic and does not calculate road routes.

For a surge demo, enable `DISPATCH_SURGE_ENABLED=true`. Place a READY backlog near one rider and another available rider farther away but within the dispatch radius. The ranking adds a bounded penalty to distance when local demand exceeds available supply. Observe which rider receives the offer. Both flags may be enabled together, with compatible batches ranked first. Use isolated data for demonstrations.

The isolated PostgreSQL policy check runs with `& .\scripts\test-isolated-database.ps1 -DispatchPolicyOnly`.

The order service calculates totals and stores the idempotency record with the order. READY transitions write an outbox event in the same transaction. A publisher sends it to RabbitMQ with confirms, and dispatch selects eligible riders using persisted PostGIS locations. Assignment uses database locks and uniqueness constraints. Redis GEO stores recent rider positions; the database timestamp determines the 60-second offline cutoff.

`GET /api/orders/{id}/track` returns an SSE stream. Request `text/event-stream` and consume the initial `snapshot` and subsequent `order-update` events. Reconnect to obtain a fresh snapshot. Updates include a labelled estimate when the necessary inputs exist. The estimate uses straight-line distance, configured speed and a buffer. Before pickup it estimates time to pickup, and after pickup it needs a delivery destination. It does not account for road traffic.

## Support provider

`POST /api/support/ask` accepts a question containing an order UUID. For questions such as “Where is my order?” or “Why is it late?” without an ID, it selects the customer's most recent active order and names it in the answer. If none exists it asks for an ID. The support reader loads the order from the database, and the ETA service supplies an estimate when available. `AI_API_URL`, `AI_API_KEY` and `AI_MODEL` configure the optional classification provider. If the URL or key is absent, or the provider fails, classification returns `UNKNOWN`. Order status and ETA come from stored data, not model-generated prose.

## Build and tests

```powershell
mvn '-Dmaven.repo.local=.m2/repository' clean compile
mvn '-Dmaven.repo.local=.m2/repository' test
mvn '-Dmaven.repo.local=.m2/repository' clean package
```

For an isolated database/broker suite, use the documented switches in `scripts/test-isolated-database.ps1`, such as `-EtaOnly`, `-BrokerOnly`, `-InFlightOnly`, or `-DispatchShutdownOnly`. Test results and skipped integration cases must be reported separately. Do not use the ordinary application database for load tests.

## Current release status

The isolated business suite passed 11 tests and the capacity query passed against PostgreSQL temporary fixtures. The latest selected business package passed 45 tests. The full Maven suite and authenticated load scenarios remain unverified. See the [acceptance checkpoint](docs/TOMATO_LIVE_FINAL_ACCEPTANCE_REPORT.md).

The workflow runner requests rider capacity 2 and discovers offers through the rider offers API. A short-lived shared directory avoids scanning every rider separately for each order. Run its unit tests with `python -m unittest discover -s scripts/load -p test_offer_directory.py -v`. These tests do not establish workload performance.

After login is available, run the two isolated scenarios separately with the packaged JAR. These commands create disposable test services and leave existing Compose services alone.

```powershell
& .\scripts\test-isolated-database.ps1 -WorkflowOnly -WorkflowScenario A
& .\scripts\test-isolated-database.ps1 -WorkflowOnly -WorkflowScenario B
```

Scenario A submits 300 orders over 120 seconds with 100 riders. Scenario B submits 200 orders with 100 moving riders. Results are written to `target/workflow-verification-A.json` and `target/workflow-verification-B.json` when execution reaches reporting. Set `-ApplicationJar` to use a different packaged JAR. Ensure `TOMATO_WORKFLOW_SMOKE` is unset for the full scenarios.

The latest [acceptance checkpoint](docs/TOMATO_LIVE_FINAL_ACCEPTANCE_REPORT.md) remains **HOLD**. The isolated load runner checks historical assignment overlap. Its SQL passed against PostgreSQL temporary fixtures. Full load scenarios still require a live isolated run. See the [requirement traceability matrix](docs/TOMATO_LIVE_REQUIREMENT_TRACEABILITY.md) for the mapping to `PROBLEM_STATEMENT.md` and verification boundaries.

Release remains **HOLD**. The full HTTP workflow and target capacity are not established. No real payment provider adapter has been verified. The local image build and isolated business integration evidence are recorded in the acceptance checkpoint.
