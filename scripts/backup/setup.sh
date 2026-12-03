#!/usr/bin/env bash
set -euo pipefail

# One-time setup helper for local/CI environment
python3 -m pip install --upgrade pip
pip install -r "$(dirname "$0")/requirements.txt"

echo "Checking required CLI tools..."
command -v pg_dump >/dev/null 2>&1 || { echo "pg_dump not found"; exit 1; }
command -v pg_restore >/dev/null 2>&1 || { echo "pg_restore not found"; exit 1; }
command -v age >/dev/null 2>&1 || { echo "age not found"; exit 1; }
echo "All dependencies ready."
