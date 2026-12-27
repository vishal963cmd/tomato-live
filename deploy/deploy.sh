#!/usr/bin/env bash
set -euo pipefail

# Staging/production rollout and rollback script for Tomato Live using Docker Compose.
# Required env vars must be exported before running (see .env.example).
# Supply TOMATO_IMAGE (e.g. a prebuilt image from Dockerfile.offline or registry) to deploy
# or roll back without running an online Maven build inside Docker. Set TOMATO_BUILD=true
# explicitly to force building from Dockerfile.

COMPOSE_FILES=(-f docker-compose.yml -f compose.app.yml)
APP_PORT="${TOMATO_HTTP_PORT:-8081}"

echo "Validating Docker Compose configuration..."
docker compose "${COMPOSE_FILES[@]}" config --quiet

echo "Starting infrastructure services (PostgreSQL, Redis, RabbitMQ)..."
docker compose "${COMPOSE_FILES[@]}" up -d postgres redis rabbitmq

if [[ "${TOMATO_BUILD:-false}" == "true" ]]; then
  echo "Building and starting Tomato Live application (${TOMATO_IMAGE:-tomato-live:local})..."
  docker compose "${COMPOSE_FILES[@]}" up -d --build app
elif [[ -n "${TOMATO_IMAGE:-}" ]]; then
  echo "Deploying prebuilt Tomato Live image (${TOMATO_IMAGE}) without rebuilding..."
  docker compose "${COMPOSE_FILES[@]}" up -d --no-deps --no-build --pull never app
else
  echo "No prebuilt TOMATO_IMAGE set; building and starting tomato-live:local..."
  docker compose "${COMPOSE_FILES[@]}" up -d --build app
fi

echo "Waiting for /actuator/health..."
for i in $(seq 1 45); do
  if curl -fsS "http://127.0.0.1:${APP_PORT}/actuator/health" | grep -q '"status":"UP"'; then
    echo "Tomato Live is UP on 127.0.0.1:${APP_PORT}."
    exit 0
  fi
  sleep 2
done

echo "Health check did not reach UP within 90s." >&2
docker compose "${COMPOSE_FILES[@]}" logs --tail=100 app >&2
exit 1
