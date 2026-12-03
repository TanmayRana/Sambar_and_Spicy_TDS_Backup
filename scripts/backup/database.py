"""PostgreSQL database operations for backup state, locking, history, and outbox."""

from contextlib import contextmanager
from datetime import datetime, timezone
import hashlib
import logging
from typing import Any, Dict, Iterator, List, Optional, Tuple
import uuid

import psycopg
from psycopg.rows import dict_row

from decision_engine import BackupStateSnapshot

logger = logging.getLogger(__name__)

# Stable advisory lock ID for Sambar & Spicy backup worker
BACKUP_ADVISORY_LOCK_ID = 849201735


class DatabaseManager:
    """Manages PostgreSQL connections and backup_admin metadata operations."""

    def __init__(self, dsn: str) -> None:
        self.dsn = dsn

    @contextmanager
    def connect(self) -> Iterator[psycopg.Connection]:
        conn = psycopg.connect(self.dsn, autocommit=False, row_factory=dict_row)
        try:
            yield conn
        finally:
            conn.close()

    def try_acquire_advisory_lock(self, conn: psycopg.Connection) -> bool:
        with conn.cursor() as cur:
            cur.execute("SELECT pg_try_advisory_lock(%s) AS locked", (BACKUP_ADVISORY_LOCK_ID,))
            row = cur.fetchone()
            return bool(row and row["locked"])

    def release_advisory_lock(self, conn: psycopg.Connection) -> None:
        try:
            with conn.cursor() as cur:
                cur.execute("SELECT pg_advisory_unlock(%s)", (BACKUP_ADVISORY_LOCK_ID,))
            conn.commit()
        except Exception as exc:
            logger.warning("Failed to release advisory lock: %s", exc)

    def get_postgres_version(self, conn: psycopg.Connection) -> str:
        with conn.cursor() as cur:
            cur.execute("SHOW server_version")
            row = cur.fetchone()
            return str(row["server_version"]) if row else "unknown"

    def compute_schema_fingerprint(self, conn: psycopg.Connection) -> str:
        """Compute deterministic SHA-256 fingerprint of Flyway migrations and public tables."""
        hasher = hashlib.sha256()
        with conn.cursor() as cur:
            cur.execute(
                """
                SELECT installed_rank, version, checksum
                FROM public.flyway_schema_history
                WHERE success = TRUE
                ORDER BY installed_rank ASC
                """
            )
            for row in cur.fetchall():
                hasher.update(
                    f"flyway:{row['installed_rank']}:{row['version']}:{row['checksum']}\n".encode("utf-8")
                )

            cur.execute(
                """
                SELECT table_name
                FROM information_schema.tables
                WHERE table_schema = 'public' AND table_type = 'BASE TABLE'
                ORDER BY table_name ASC
                """
            )
            for row in cur.fetchall():
                hasher.update(f"table:{row['table_name']}\n".encode("utf-8"))

        return hasher.hexdigest()

    def get_backup_state(self, conn: psycopg.Connection) -> BackupStateSnapshot:
        with conn.cursor() as cur:
            cur.execute("SELECT * FROM backup_admin.backup_state WHERE id = 1")
            row = cur.fetchone()
            if not row:
                raise RuntimeError("backup_admin.backup_state singleton row (id=1) is missing.")
            return BackupStateSnapshot(
                database_instance_id=str(row["database_instance_id"]),
                current_version=int(row["current_version"]),
                last_backup_version=int(row["last_backup_version"]),
                last_success_at=row["last_success_at"],
                last_snapshot_at=row["last_snapshot_at"],
                last_change_at=row["last_change_at"],
                pending_since=row["pending_since"],
                last_backup_id=str(row["last_backup_id"]) if row["last_backup_id"] else None,
                last_schema_fingerprint=row["last_schema_fingerprint"],
                consecutive_failures=int(row["consecutive_failures"]),
                next_retry_at=row["next_retry_at"],
                force_backup=bool(row["force_backup"]),
                last_failure_at=row.get("last_failure_at"),
                last_failure_reason=row.get("last_failure_reason"),
                last_failure_attempts=int(row.get("last_failure_attempts") or 0),
            )

    def update_last_check_at(self, conn: psycopg.Connection) -> None:
        with conn.cursor() as cur:
            cur.execute("UPDATE backup_admin.backup_state SET last_check_at = NOW() WHERE id = 1")
        conn.commit()

    def capture_consistent_snapshot_metadata(
        self, conn: psycopg.Connection
    ) -> Tuple[int, str, datetime]:
        """Read current_version and schema_fingerprint in a REPEATABLE READ READ ONLY transaction."""
        conn.commit()
        with conn.cursor() as cur:
            cur.execute("BEGIN TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY")
            cur.execute("SELECT current_version, NOW() AS snap_at FROM backup_admin.backup_state WHERE id = 1")
            row = cur.fetchone()
            snap_version = int(row["current_version"])
            snap_at = row["snap_at"]
            schema_fp = self.compute_schema_fingerprint(conn)
            cur.execute("COMMIT")
        return snap_version, schema_fp, snap_at

    def insert_backup_history_start(
        self,
        conn: psycopg.Connection,
        backup_id: str,
        database_instance_id: str,
        snapshot_version: int,
        schema_fingerprint: str,
        snapshot_at: datetime,
        workflow_run_id: str,
    ) -> None:
        with conn.cursor() as cur:
            cur.execute(
                """
                INSERT INTO backup_admin.backup_history (
                    backup_id, database_instance_id, status, started_at,
                    snapshot_at, snapshot_version, schema_fingerprint, workflow_run_id
                ) VALUES (%s, %s, 'SNAPSHOT_CREATED', NOW(), %s, %s, %s, %s)
                """,
                (backup_id, database_instance_id, snapshot_at, snapshot_version, schema_fingerprint, workflow_run_id),
            )
        conn.commit()

    def update_backup_history_status(
        self,
        conn: psycopg.Connection,
        backup_id: str,
        status: str,
        **fields: Any,
    ) -> None:
        assignments = ["status = %s"]
        values: List[Any] = [status]
        for key, val in fields.items():
            assignments.append(f"{key} = %s")
            values.append(val)
        values.append(backup_id)
        sql = f"UPDATE backup_admin.backup_history SET {', '.join(assignments)} WHERE backup_id = %s"
        with conn.cursor() as cur:
            cur.execute(sql, values)
        conn.commit()

    def finalize_successful_backup(
        self,
        conn: psycopg.Connection,
        backup_id: str,
        snapshot_version: int,
        snapshot_at: datetime,
        schema_fingerprint: str,
        file_name: str,
        drive_file_id: str,
        drive_manifest_id: str,
        drive_folder_id: str,
        file_size_bytes: int,
        sha256_checksum: str,
        notification_type: str,
        email_subject: str,
        email_body: str,
    ) -> str:
        """Atomically update backup_history, backup_state, and insert outbox email in one transaction."""
        outbox_id = str(uuid.uuid4())
        with conn.cursor() as cur:
            cur.execute(
                """
                UPDATE backup_admin.backup_history
                SET status = 'SUCCESS',
                    completed_at = NOW(),
                    file_name = %s,
                    drive_file_id = %s,
                    drive_manifest_id = %s,
                    drive_folder_id = %s,
                    file_size_bytes = %s,
                    sha256_checksum = %s
                WHERE backup_id = %s
                """,
                (
                    file_name,
                    drive_file_id,
                    drive_manifest_id,
                    drive_folder_id,
                    file_size_bytes,
                    sha256_checksum,
                    backup_id,
                ),
            )
            cur.execute(
                """
                UPDATE backup_admin.backup_state
                SET last_backup_version = GREATEST(last_backup_version, %s),
                    last_success_at = NOW(),
                    last_snapshot_at = %s,
                    last_backup_id = %s,
                    last_schema_fingerprint = %s,
                    pending_since = CASE WHEN current_version > %s THEN pending_since ELSE NULL END,
                    consecutive_failures = 0,
                    next_retry_at = NULL,
                    force_backup = FALSE,
                    last_failure_at = NULL,
                    last_failure_reason = NULL,
                    last_failure_attempts = 0
                WHERE id = 1
                """,
                (snapshot_version, snapshot_at, backup_id, schema_fingerprint, snapshot_version),
            )
            cur.execute(
                """
                INSERT INTO backup_admin.backup_notification_outbox (
                    id, backup_id, notification_type, subject, body, status
                ) VALUES (%s, %s, %s, %s, %s, 'PENDING')
                """,
                (outbox_id, backup_id, notification_type, email_subject, email_body),
            )
        conn.commit()
        return outbox_id

    def record_backup_failure(
        self,
        conn: psycopg.Connection,
        backup_id: Optional[str],
        status: str,
        error_stage: str,
        error_message: str,
        next_retry_at: Optional[datetime],
        email_subject: str,
        email_body: str,
    ) -> str:
        """Record failure in backup_history, increment consecutive_failures, and queue failure email."""
        outbox_id = str(uuid.uuid4())
        with conn.cursor() as cur:
            if backup_id:
                cur.execute(
                    """
                    UPDATE backup_admin.backup_history
                    SET status = %s,
                        error_stage = %s,
                        error_message = %s
                    WHERE backup_id = %s
                    """,
                    (status, error_stage, error_message[:1000], backup_id),
                )
            cur.execute(
                """
                UPDATE backup_admin.backup_state
                SET consecutive_failures = consecutive_failures + 1,
                    next_retry_at = %s,
                    last_failure_at = NOW(),
                    last_failure_reason = %s,
                    last_failure_attempts = last_failure_attempts + 1
                WHERE id = 1
                """,
                (next_retry_at, error_message[:500]),
            )
            cur.execute(
                """
                INSERT INTO backup_admin.backup_notification_outbox (
                    id, backup_id, notification_type, subject, body, status
                ) VALUES (%s, %s, 'FAILURE', %s, %s, 'PENDING')
                """,
                (outbox_id, backup_id, email_subject, email_body),
            )
        conn.commit()
        return outbox_id

    def get_pending_outbox_emails(self, conn: psycopg.Connection, limit: int = 10) -> List[Dict[str, Any]]:
        with conn.cursor() as cur:
            cur.execute(
                """
                SELECT * FROM backup_admin.backup_notification_outbox
                WHERE status IN ('PENDING', 'FAILED')
                  AND (next_retry_at IS NULL OR next_retry_at <= NOW())
                  AND attempt_count < 10
                ORDER BY created_at ASC
                LIMIT %s
                """,
                (limit,),
            )
            return list(cur.fetchall())

    def mark_outbox_sent(self, conn: psycopg.Connection, outbox_id: str, backup_id: Optional[str]) -> None:
        with conn.cursor() as cur:
            cur.execute(
                """
                UPDATE backup_admin.backup_notification_outbox
                SET status = 'SENT', sent_at = NOW(), attempt_count = attempt_count + 1
                WHERE id = %s
                """,
                (outbox_id,),
            )
            if backup_id:
                cur.execute(
                    "UPDATE backup_admin.backup_history SET email_status = 'SENT' WHERE backup_id = %s",
                    (backup_id,),
                )
        conn.commit()

    def mark_outbox_failed(
        self, conn: psycopg.Connection, outbox_id: str, error_message: str, next_retry_at: datetime
    ) -> None:
        with conn.cursor() as cur:
            cur.execute(
                """
                UPDATE backup_admin.backup_notification_outbox
                SET status = 'FAILED',
                    attempt_count = attempt_count + 1,
                    last_error = %s,
                    next_retry_at = %s
                WHERE id = %s
                """,
                (error_message[:500], next_retry_at, outbox_id),
            )
        conn.commit()

    def get_incomplete_backups(self, conn: psycopg.Connection) -> List[Dict[str, Any]]:
        with conn.cursor() as cur:
            cur.execute(
                """
                SELECT * FROM backup_admin.backup_history
                WHERE status IN ('STARTED', 'SNAPSHOT_CREATED', 'DUMP_CREATED', 'DUMP_VALIDATED',
                                 'ENCRYPTED', 'UPLOADING', 'UPLOADED', 'VERIFYING')
                ORDER BY started_at ASC
                """
            )
            return list(cur.fetchall())

    def get_latest_successful_backup(self, conn: psycopg.Connection) -> Optional[Dict[str, Any]]:
        with conn.cursor() as cur:
            cur.execute(
                """
                SELECT * FROM backup_admin.backup_history
                WHERE status = 'SUCCESS'
                ORDER BY completed_at DESC
                LIMIT 1
                """
            )
            return cur.fetchone()
