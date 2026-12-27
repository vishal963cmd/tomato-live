# Tomato Live — Operations, Alerts, and Backup/Recovery

## Key Prometheus / Actuator Metrics
- **Outbox**: `tomato_outbox_published_total`, `tomato_outbox_failed_total`
- **Dispatch**: `tomato_dispatch_offered_total`, `tomato_dispatch_retried_total`, `tomato_dispatch_dead_lettered_total`
- **Payments**: `tomato_payments_processed_total`, `tomato_payments_duplicate_total`, `tomato_payments_failed_total`, `tomato_payments_invalid_signature_total`
- **SSE Tracking**: `tomato_sse_active`, `tomato_sse_rejected_total`
- **Database & JVM**: `hikaricp_connections_active`, `hikaricp_connections_pending`, `jvm_memory_used_bytes`, `jvm_gc_pause_seconds`

## Recommended Alert Thresholds
1. **Dispatch dead-lettering**: `increase(tomato_dispatch_dead_lettered_total[5m]) > 0` -> page on-call (inspect `tomato.dispatch.dead` queue and DB/broker health).
2. **Outbox failure spike**: `increase(tomato_outbox_failed_total[5m]) > 5` -> alert (check RabbitMQ connectivity and publisher confirms).
3. **Payment webhook signature failures**: `increase(tomato_payments_invalid_signature_total[5m]) > 10` -> security alert (possible forged requests or secret rotation mismatch).
4. **Payment failures**: `increase(tomato_payments_failed_total[5m]) > 10` -> alert (check gateway status).
5. **HikariCP saturation**: `hikaricp_connections_pending > 0` for > 1 minute -> alert (check slow queries or pool sizing).
6. **SSE capacity rejection**: `increase(tomato_sse_rejected_total[5m]) > 0` -> alert (review `SSE_MAX_STREAMS` and instance scaling).

## Backup and Restore
- **Logical backup** (PostgreSQL + PostGIS):
  ```bash
  docker compose exec -T postgres pg_dump -U tomato -Fc tomato > tomato-$(date +%F-%H%M).dump
  ```
- **Restore** (into a target database):
  ```bash
  docker compose exec -T postgres pg_restore -U tomato -d tomato --clean --if-exists < tomato-YYYY-MM-DD-HHMM.dump
  ```
- **Retention**: Enable `RETENTION_ENABLED=true` in production only after verifying `OUTBOX_RETENTION_DAYS` (`30`) and `LOCATION_RETENTION_DAYS` (`7`) against compliance requirements.
