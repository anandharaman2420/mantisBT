#!/usr/bin/env bash
# Phase 12 PostgreSQL restore helper. Stop the backend before restoring.
#
# Preferred: restore into a NEW empty database, verify it, then switch the backend's DB_URL.
# The script refuses to overwrite an existing database unless --yes is supplied. Standard
# PostgreSQL connection variables PGHOST/PGPORT/PGUSER/PGPASSWORD (or .pgpass) are honored.
#
# Usage:
#   scripts/restore-postgres.sh <dump-file> <target-database> [--yes]
set -euo pipefail

if [[ $# -lt 2 ]]; then
  echo "Usage: $0 <dump-file> <target-database> [--yes]" >&2
  exit 2
fi

FILE="$1"
DB_NAME="$2"
CONFIRM="${3:-}"
if [[ ! -f "$FILE" ]]; then
  echo "Dump file not found: ${FILE}" >&2
  exit 2
fi
if [[ "$CONFIRM" != "--yes" ]]; then
  echo "Refusing to restore into '${DB_NAME}' without --yes (existing data can be overwritten)." >&2
  echo "Recommended: create a new empty database and pass --yes." >&2
  exit 2
fi
if [[ -f "${FILE}.sha256" ]]; then
  echo "Verifying dump checksum..."
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum -c "${FILE}.sha256"
  elif command -v shasum >/dev/null 2>&1; then
    expected="$(awk '{print $1}' "${FILE}.sha256")"
    actual="$(shasum -a 256 "$FILE" | awk '{print $1}')"
    [[ "$expected" == "$actual" ]] || { echo "Checksum mismatch" >&2; exit 1; }
  else
    echo "Warning: checksum tool not found, skipping verification" >&2
  fi
fi

export PGHOST="${PGHOST:-${DB_HOST:-localhost}}"
export PGPORT="${PGPORT:-${DB_PORT:-5432}}"
export PGUSER="${PGUSER:-${DB_USER:-postgres}}"
if [[ -n "${PGPASSWORD:-}" ]]; then
  export PGPASSWORD
elif [[ -n "${DB_PASSWORD:-}" ]]; then
  export PGPASSWORD="${DB_PASSWORD}"
fi

echo "Restoring ${FILE} into database '${DB_NAME}' on ${PGHOST}:${PGPORT}"
# --single-transaction: a failed restore leaves the target unchanged.
# --clean --if-exists: safe for restoring over an existing database backup.
pg_restore --clean --if-exists --no-owner --no-privileges --single-transaction --exit-on-error \
  --dbname="$DB_NAME" "$FILE"

echo "Restore complete. Start the backend and verify /actuator/health plus key data."
