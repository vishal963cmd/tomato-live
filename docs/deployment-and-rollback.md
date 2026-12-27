# Tomato Live — Staging/Production Deployment & Rollback Guide

## Prerequisites
1. Linux host (or free-tier VM) with Docker + Docker Compose v2 and Nginx (optional TLS termination via [tomato-live.conf](file:///c:/Users/visha/OneDrive/Desktop/Tomato/deploy/nginx/tomato-live.conf)).
2. Export required environment variables from a secret manager or private shell environment (use `.env.example` as a template; never commit secrets):
   - `DATABASE_PASSWORD`, `DATABASE_USERNAME=tomato`, `COMPOSE_DATABASE_URL=jdbc:postgresql://postgres:5432/tomato`
   - `RABBITMQ_USERNAME=tomato`, `RABBITMQ_PASSWORD`
   - `JWT_SECRET` (minimum 32 random bytes)
   - `PAYMENT_WEBHOOK_SECRET`
   - Optional PhonePe (`PHONEPE_ENABLED=true`, `PHONEPE_CLIENT_ID`, `PHONEPE_CLIENT_SECRET`, `PHONEPE_REDIRECT_URL`, `PHONEPE_CALLBACK_USERNAME`, `PHONEPE_CALLBACK_PASSWORD`)
   - Optional AI support (`AI_API_URL`, `AI_API_KEY`, `AI_MODEL`)
   - Keep `EVAL_ENABLED=false` in staging/production.

## Rollout Steps
1. Tag or load the verified image (e.g. `export TOMATO_IMAGE=tomato-live:<git-sha>`).
2. Back up PostgreSQL before applying new Flyway migrations (`docs/operations-and-alerts.md`).
3. Run `./deploy/deploy.sh` (or `docker compose -f docker-compose.yml -f compose.app.yml up -d --build`).
4. Verify:
   - `curl -fsS http://127.0.0.1:8081/actuator/health` -> `{"status":"UP"}`
   - Flyway `flyway_schema_history` shows V1–V14 `success=true`.
   - Nginx TLS endpoint forwards `https://<domain>/actuator/health`.

## Rollback Steps
1. Switch `TOMATO_IMAGE` back to the previous verified image tag:
   ```bash
   export TOMATO_IMAGE=tomato-live:<previous-tag>
   docker compose -f docker-compose.yml -f compose.app.yml up -d --no-deps --no-build --pull never app
   ```
2. Flyway migrations are append-only (`V1`–`V14`). If a schema change ever required data rollback, restore the pre-rollout `pg_dump` backup (`docs/operations-and-alerts.md`) against a clean/maintenance window before restarting the prior image.
