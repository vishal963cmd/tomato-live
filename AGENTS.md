# AGENTS.md — Tomato Live Autonomous Development Rules

## Mission and scope
Build and verify the complete Tomato Live modular monolith in this repository. Preserve existing useful files. Work in the existing Spring Boot 3.5.x / Java 21 Maven project; do not reinitialize or overwrite unrelated work. Continue through all modules without pausing after one phase.

## Required stack and contracts
Use Maven, Spring Web/Security/Data JPA/Validation/AMQP/Actuator, PostgreSQL with PostGIS, Redis, RabbitMQ, Flyway, JWT, BCrypt, Springdoc (`/docs`), Micrometer/Prometheus and JUnit 5/Mockito/Testcontainers. Keep secrets in environment variables. Exact APIs include auth register/login/refresh/logout/me; order create/status/read/list/history; payment webhook; rider location/offers/accept; SSE order tracking; support ask; evaluation actor creation. Order payloads retain `id`, `status`, `total`; offer payloads retain `offer_id`, `order_id`. Evaluation hooks are disabled by default and create real records/tokens when enabled.

## Business and security requirements
- Use validated DTOs and constructor injection. Never expose persistence entities directly.
- BCrypt passwords; signed expiring JWT access tokens; secure hashed refresh tokens with rotation/revocation; authoritative current user roles and ownership checks.
- Server-calculated order totals, `Idempotency-Key`, audited legal state transitions, and `PLACED` only after verified payment.
- Verify raw payment webhook bytes with timestamped HMAC-SHA256, constant-time comparison, amount match, replay protection and transaction-safe idempotency. Never log secrets, tokens or signatures.
- Rider pings update Redis GEO and last-seen; consider riders offline after 60 seconds.
- Dispatch asynchronously via RabbitMQ and transactional outbox. Use DB transactions/row locks/constraints for one assignment per order and rider capacity. Offers expire after 30 seconds; reject expired/cross-rider/duplicate accepts.
- SSE tracking authenticates ownership, sends initial snapshots/heartbeat, supports reconnect and cleans subscribers. ETA uses actual location inputs and documents estimate limits.
- AI support must retrieve actual authorized backend data and provide safe fallback; never invent status/location/ETA.
- Every API uses trace/correlation/request IDs, MDC cleanup, structured logs, consistent errors and safe exception reporting.

## Engineering loop
For every module: inspect current files, implement real functionality, review imports/security/transactions, add meaningful tests, document actual status, then continue. Do not create empty placeholders or fake tests/responses. When dependencies are accessible run `mvn -Dmaven.repo.local=.m2/repository clean compile`, then `test`, then `clean package`; inspect failures, fix root causes and rerun regression tests. If Maven Central is unreachable, do not spin on DNS or claim success: continue source/test/documentation work and mark execution verification BLOCKED. Resume executable checks as soon as dependency access is available.

## Documentation and evidence
Maintain PROJECT_STATUS.md and DEVELOPMENT_LOG.md after meaningful phases. Record commands and actual outcomes. Create README, architecture/API/database/security/logging/deployment/testing/load docs, Docker configuration and `scripts/simulate-load.py`. Never fabricate build, test, load, deployment or GitHub results. Do not publish to GitHub before challenge unlock. Never expose credentials. Avoid destructive operations outside this repository.
