#!/usr/bin/env bash
# Phase 12 PostgreSQL backup helper. Attachments are stored in mantis_bug_file_table.content
# (bytea), so a database dump contains both metadata and attachment bytes.
#
# Standard PostgreSQL environment variables are honored: PGHOST, PGPORT, PGUSER, PGPASSWORD
# (or ~/.pgpass), or DB_HOST/DB_PORT/DB_USER/DB_PASSWORD/DB_NAME. Usage:
#   scripts/backup-postgres.sh [backup-directory]
set -euo pipefail

BACKUP_DIR="${1:-${BACKUP_DIR:-./backups}}"
export PGHOST="${PGHOST:-${DB_HOST:-localhost}}"
export PGPORT="${PGPORT:-${DB_PORT:-5432}}"
export PGUSER="${PGUSER:-${DB_USER:-postgres}}"
if [[ -n "${PGPASSWORD:-}" ]]; then
  export PGPASSWORD
elif [[ -n "${DB_PASSWORD:-}" ]]; then
  export PGPASSWORD="${DB_PASSWORD}"
fi
DB_NAME="${DB_NAME:-${POSTGRES_DB:-mantis}}"

mkdir -p "$BACKUP_DIR"
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
FILE="${BACKUP_DIR}/${DB_NAME}-${STAMP}.dump"

echo "Backing up database '${DB_NAME}' from ${PGHOST}:${PGPORT} to ${FILE}"
pg_dump --format=custom --no-owner --no-privileges --file="$FILE" "$DB_NAME"

if command -v sha256sum >/dev/null 2>&1; then
  sha256sum "$FILE" > "${FILE}.sha256"
elif command -v shasum >/dev/null 2>&1; then
  shasum -a 256 "$FILE" > "${FILE}.sha256"
else
  echo "Warning: neither sha256sum nor shasum found; checksum not written" >&2
fi

echo "Backup complete: ${FILE}"
echo "Restore with: scripts/restore-postgres.sh ${FILE} <target-database> --yes"
