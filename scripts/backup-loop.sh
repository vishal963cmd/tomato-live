#!/bin/sh
set -eu
umask 077
: "${PGHOST:?PGHOST is required}"
: "${PGDATABASE:?PGDATABASE is required}"
: "${PGUSER:?PGUSER is required}"
: "${PGPASSWORD:?PGPASSWORD must be injected as a container environment variable}"
: "${BACKUP_INTERVAL_SECONDS:=86400}"
: "${BACKUP_RETENTION_DAYS:=14}"

mkdir -p /backups

while :; do
  stamp="$(date -u +%Y%m%dT%H%M%SZ)"
  final="/backups/tomato-${stamp}.dump"
  partial="${final}.partial"
  rm -f "$partial"

  pg_dump --format=custom --no-owner --no-acl \
    --host="$PGHOST" --port="${PGPORT:-5432}" \
    --username="$PGUSER" --dbname="$PGDATABASE" --file="$partial"
  pg_restore --list "$partial" >/dev/null
  hash="$(sha256sum "$partial" | cut -d ' ' -f 1)"
  mv "$partial" "$final"
  printf '%s  %s\n' "$hash" "$(basename "$final")" > "${final}.sha256"
  (cd /backups && sha256sum --check "$(basename "${final}.sha256")" >/dev/null)
  printf 'backup_created=%s retention_days=%s\n' "$(basename "$final")" "$BACKUP_RETENTION_DAYS"

  find /backups -maxdepth 1 -type f \
    \( -name 'tomato-*.dump' -o -name 'tomato-*.dump.sha256' \) \
    -mmin "+$((BACKUP_RETENTION_DAYS * 1440))" -delete

  sleep "$BACKUP_INTERVAL_SECONDS"
done
