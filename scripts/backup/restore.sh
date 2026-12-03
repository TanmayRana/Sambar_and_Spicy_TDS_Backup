#!/usr/bin/env bash
set -euo pipefail

# Usage: ./restore.sh <encrypted_file.dump.age> <age_identity_key_file> <target_postgres_url>
if [ "$#" -ne 3 ]; then
  echo "Usage: $0 <encrypted_file.dump.age> <age_identity_key_file> <target_postgres_url>"
  exit 1
fi

ENC_FILE="$1"
AGE_KEY="$2"
TARGET_DB="$3"

TMP_DUMP="$(mktemp /tmp/restore_XXXXXX.dump)"
trap 'rm -f "$TMP_DUMP"' EXIT

echo "Decrypting $ENC_FILE..."
age -d -i "$AGE_KEY" -o "$TMP_DUMP" "$ENC_FILE"

echo "Validating dump archive..."
pg_restore --list "$TMP_DUMP" >/dev/null

echo "Restoring into target PostgreSQL database..."
pg_restore --clean --if-exists --no-owner --no-acl -d "$TARGET_DB" "$TMP_DUMP"

echo "Restore completed successfully."
