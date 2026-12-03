#!/usr/bin/env bash
set -euo pipefail

# Clean up any leftover temporary backup files
rm -rf /tmp/ss_backup_* /tmp/restore_*.dump
echo "Temporary backup artifacts cleaned."
