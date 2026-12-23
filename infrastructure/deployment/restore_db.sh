#!/usr/bin/env bash
set -euo pipefail
# Restore a custom-format PostgreSQL dump into a target database
if [ $# -lt 2 ]; then
  echo "Usage: $0 <backup_file.dump> <target_database_url>"
  exit 1
fi
BACKUP_FILE="$1"
TARGET_DB="$2"
echo "Validating archive ${BACKUP_FILE}..."
pg_restore --list "$BACKUP_FILE" > /dev/null
echo "Restoring into target database..."
pg_restore --clean --if-exists --no-owner --no-privileges --dbname="$TARGET_DB" "$BACKUP_FILE"
echo "Restore complete."
