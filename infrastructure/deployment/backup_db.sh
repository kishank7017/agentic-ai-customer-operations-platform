#!/usr/bin/env bash
set -euo pipefail
# Automated PostgreSQL backup & verification script (Day 61)
DB_URL="${DATABASE_URL:-postgresql://postgres@localhost:5432/postgres}"
BACKUP_DIR="${BACKUP_DIR:-./backups}"
TIMESTAMP="$(date -u +%Y%m%d_%H%M%S)"
BACKUP_FILE="${BACKUP_DIR}/opsagent_${TIMESTAMP}.dump"

mkdir -p "$BACKUP_DIR"
echo "Creating compressed PostgreSQL backup at ${BACKUP_FILE}..."
pg_dump --format=custom --no-owner --no-privileges --dbname="$DB_URL" --file="$BACKUP_FILE"
ls -lh "$BACKUP_FILE"
echo "Backup complete. Verify restore with: pg_restore --list ${BACKUP_FILE}"
