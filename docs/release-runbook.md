# Tomato Live release validation runbook

## Local image and existing VM handoff

`compose.app.yml` accepts `TOMATO_IMAGE` and defaults to `tomato-live:local`. On an approved VM, first transfer the verified image through the approved artifact channel and ensure it is available locally. Supply the existing deployment environment through the approved secret source. Confirm the database, Redis and RabbitMQ services are already healthy and their existing volumes are preserved.

Set `TOMATO_IMAGE` to the loaded image tag, then validate the Compose configuration. For an approved app-only rollout, `docker compose -f docker-compose.yml -f compose.app.yml up -d --no-deps --no-build --pull never app` starts the selected local image without recreating dependencies. Check the configured application health endpoint after rollout. The public URL and hosting target must be supplied by the deployment owner. This procedure has not been executed on an Oracle VM.

## Validation checklist

## Current local phase evidence

On 2026-12-27, `scripts/test-isolated-database.ps1 -CoreBusinessOnly` passed 10 tests with zero failures, errors or skips. The latest cold source image selected build passed 66 business tests, and its isolated production-profile startup applied V1–V14 and returned HTTP 200 for health, `/docs` and `/v3/api-docs`. Logs: `target/local-phase-core-integration.log`, `target/final-10pm-build.log` and `target/final-10pm-integration.log`.

Authenticated HTTP/SSE, full regression, security review, full HTTP load, sustained capacity and external deployment are still open. The selected business results do not close those criteria.

1. Use a disposable application/database/broker environment and synthetic actors. Never point integration or load scripts at persistent user data.
2. Provide service credentials through an approved process-scoped secret source. Do not write credential values to the repository, shell history, logs, or evidence.
3. Confirm PostgreSQL, Redis, RabbitMQ, Flyway state, application health, and `/v3/api-docs`.
4. Run `mvn '-Dmaven.repo.local=.m2/repository' clean test` and `mvn '-Dmaven.repo.local=.m2/repository' clean package`. Record passed, failed, error, and skipped counts separately.
5. Run the isolated PostgreSQL, RabbitMQ, dispatch recovery, ETA, and SSE tests from `scripts/test-isolated-database.ps1`. Preserve only the test outputs and remove only resources created by that test runner.
6. Run `docs/performance-test.md` profiles only against a disposable stack. Existing short synthetic measurements do not establish 50,000 completed orders per day.
7. Verify SIGTERM recovery for dispatch and the transactional outbox. Other in-flight workflows require separate tests and must remain labelled unverified until exercised.
8. Keep release status HOLD while current authenticated API, full regression, security review, provider, or capacity acceptance criteria remain open.

## Migration compatibility

Flyway migrations are append-only. V7–V10 contain refund tables from an earlier scope. Their source-level business APIs and workers have been removed, but migrations remain to preserve checksums and previously applied database history. This cleanup did not delete or modify any database records or volumes. The V12 migration adds optional validated delivery coordinates to orders and does not change existing order rows.

## Build artifact handling

If the default JAR is locked, do not terminate its owner or overwrite it. Use `-Psafe-output` to build under `target/release-verification/` or build from a unique temporary source copy. Record the exact artifact and command used. A successful build alone does not prove runtime health.
