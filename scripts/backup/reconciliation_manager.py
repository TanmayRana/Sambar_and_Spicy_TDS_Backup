"""Reconciliation manager for interrupted or crashed backup executions."""

import logging
from typing import Any

logger = logging.getLogger(__name__)


def reconcile_incomplete_backups(db_manager: Any, conn: Any, drive_manager: Any) -> int:
    """Inspect incomplete backup_history rows and mark them INTERRUPTED if not recoverable."""
    incomplete = db_manager.get_incomplete_backups(conn)
    reconciled_count = 0
    for row in incomplete:
        backup_id = str(row["backup_id"])
        drive_file_id = row.get("drive_file_id")
        file_size = row.get("file_size_bytes")

        if drive_file_id and file_size:
            if drive_manager.verify_remote_file(drive_file_id, int(file_size), row.get("sha256_checksum")):
                logger.info("Found valid remote file %s for incomplete backup %s; marking INTERRUPTED for review.", drive_file_id, backup_id)
        db_manager.update_backup_history_status(
            conn,
            backup_id,
            "INTERRUPTED",
            error_stage="RECONCILIATION",
            error_message="Previous execution did not complete before worker exit.",
        )
        reconciled_count += 1
    return reconciled_count
