# Tomato Live release validation runbook

## Validation checklist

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
