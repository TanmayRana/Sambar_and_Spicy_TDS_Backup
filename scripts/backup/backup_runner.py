"""Main entrypoint for the Sambar & Spicy automatic Neon database backup worker."""

from datetime import datetime, timedelta, timezone
import logging
from pathlib import Path
import sys
import tempfile
import uuid

from config import BackupConfig, ConfigurationError
from database import DatabaseManager
from decision_engine import DecisionAction, evaluate_backup_decision
from dump_manager import compute_sha256, create_pg_dump, validate_pg_dump
from email_manager import EmailManager, build_failure_email, build_success_email
from encryption_manager import encrypt_file_with_age
from google_drive_manager import GoogleDriveManager
from manifest_manager import build_manifest, serialize_manifest
from monitoring import MonitoringClient
from reconciliation_manager import reconcile_incomplete_backups
from retry_manager import FatalBackupError, retry_with_backoff


def setup_logging(level_name: str) -> None:
    logging.basicConfig(
        level=getattr(logging, level_name, logging.INFO),
        format="%(asctime)s [%(levelname)s] %(name)s - %(message)s",
    )


def main() -> int:
    try:
        config = BackupConfig.from_env(require_all=True)
    except ConfigurationError as exc:
        print(f"CONFIGURATION ERROR: {exc}", file=sys.stderr)
        return 2

    setup_logging(config.log_level)
    logger = logging.getLogger("backup_runner")
    monitor = MonitoringClient(config.healthcheck_ping_url)
    monitor.ping_start()

    db = DatabaseManager(config.neon_direct_url)
    email_mgr = EmailManager(config.resend_api_key, config.backup_email_from, config.backup_email_to)

    backup_id: str | None = None
    current_stage = "INIT"

    try:
        current_stage = "CONNECT_DB"
        with db.connect() as conn:
            if not db.try_acquire_advisory_lock(conn):
                logger.info("Another backup worker holds the advisory lock. Exiting cleanly.")
                monitor.ping_success("Skipped: lock held by another worker")
                return 0

            try:
                current_stage = "CONNECT_DRIVE"
                drive = GoogleDriveManager(
                    client_id=config.google_client_id,
                    client_secret=config.google_client_secret,
                    refresh_token=config.google_refresh_token,
                    root_folder_id=config.google_drive_folder_id,
                    chunk_size_mb=config.upload_chunk_mb,
                )

                current_stage = "RECONCILE"
                reconcile_incomplete_backups(db, conn, drive)
                email_mgr.flush_outbox(db, conn)

                current_stage = "DECISION"
                db.update_last_check_at(conn)
                state = db.get_backup_state(conn)
                schema_fp = db.compute_schema_fingerprint(conn)

                latest_success = db.get_latest_successful_backup(conn)
                remote_valid = False
                if latest_success and latest_success.get("drive_file_id") and latest_success.get("file_size_bytes"):
                    remote_valid = drive.verify_remote_file(
                        latest_success["drive_file_id"],
                        int(latest_success["file_size_bytes"]),
                        latest_success.get("sha256_checksum"),
                    )

                decision = evaluate_backup_decision(
                    state=state,
                    current_schema_fingerprint=schema_fp,
                    remote_backup_valid=remote_valid,
                    interval_hours=config.interval_hours,
                    stale_change_hours=config.stale_change_hours,
                    backup_enabled=config.enabled,
                )

                logger.info("Backup decision: %s (%s)", decision.action.value, decision.reason)
                if decision.action != DecisionAction.RUN_BACKUP:
                    monitor.ping_success(f"Skipped: {decision.action.value}")
                    return 0

                # Check storage quota before starting dump/upload
                usage_pct = drive.get_storage_usage_percent()
                if usage_pct is not None:
                    logger.info("Google Drive storage usage: %.1f%%", usage_pct)
                    if usage_pct >= config.storage_critical_percent:
                        raise FatalBackupError(
                            f"Google Drive storage critical ({usage_pct:.1f}% >= {config.storage_critical_percent}%)."
                        )

                current_stage = "SNAPSHOT"
                backup_id = str(uuid.uuid4())
                snap_version, snap_schema_fp, snap_at = db.capture_consistent_snapshot_metadata(conn)
                pg_version = db.get_postgres_version(conn)
                db.insert_backup_history_start(
                    conn,
                    backup_id=backup_id,
                    database_instance_id=state.database_instance_id,
                    snapshot_version=snap_version,
                    schema_fingerprint=snap_schema_fp,
                    snapshot_at=snap_at,
                    workflow_run_id=config.workflow_run_id,
                )

                timestamp_slug = snap_at.astimezone(timezone.utc).strftime("%Y%m%d_%H%M%S")
                base_name = f"backup_{timestamp_slug}_{backup_id[:8]}"

                with tempfile.TemporaryDirectory(prefix="ss_backup_") as tmp_dir:
                    tmp_path = Path(tmp_dir)
                    dump_path = tmp_path / f"{base_name}.dump"
                    enc_path = tmp_path / f"{base_name}.dump.age"

                    current_stage = "DUMP"
                    create_pg_dump(config.neon_direct_url, dump_path)
                    db.update_backup_history_status(conn, backup_id, "DUMP_CREATED", dump_attempt_count=1)

                    current_stage = "VALIDATE_DUMP"
                    entries = validate_pg_dump(dump_path)
                    logger.info("Validated pg_dump archive (%d entries).", entries)
                    db.update_backup_history_status(conn, backup_id, "DUMP_VALIDATED")

                    current_stage = "ENCRYPT"
                    encrypt_file_with_age(dump_path, enc_path, config.backup_age_recipient)
                    enc_size = enc_path.stat().st_size
                    enc_sha256 = compute_sha256(enc_path)
                    db.update_backup_history_status(
                        conn,
                        backup_id,
                        "ENCRYPTED",
                        file_name=enc_path.name,
                        file_size_bytes=enc_size,
                        sha256_checksum=enc_sha256,
                    )

                    current_stage = "UPLOAD"
                    month_folder_id, manifests_folder_id, _ = drive.ensure_backup_hierarchy(
                        config.environment, snap_at
                    )
                    db.update_backup_history_status(conn, backup_id, "UPLOADING", upload_attempt_count=1)

                    uploaded = retry_with_backoff(
                        lambda: drive.upload_file_resumable(
                            enc_path,
                            month_folder_id,
                            enc_path.name,
                            app_properties={
                                "backupId": backup_id,
                                "environment": config.environment,
                                "kind": "backup",
                            },
                        ),
                        max_retries=config.max_retries,
                        operation_name="Google Drive backup upload",
                    )
                    drive_file_id = uploaded["id"]
                    db.update_backup_history_status(
                        conn,
                        backup_id,
                        "UPLOADED",
                        drive_file_id=drive_file_id,
                        drive_folder_id=month_folder_id,
                    )

                    current_stage = "VERIFY_REMOTE"
                    if not drive.verify_remote_file(drive_file_id, enc_size, enc_sha256):
                        raise RuntimeError("Remote Google Drive file verification failed (size/checksum mismatch).")
                    db.update_backup_history_status(conn, backup_id, "VERIFIED")

                    current_stage = "UPLOAD_MANIFEST"
                    manifest = build_manifest(
                        backup_id=backup_id,
                        environment=config.environment,
                        database_instance_id=state.database_instance_id,
                        postgres_version=pg_version,
                        snapshot_version=snap_version,
                        schema_fingerprint=snap_schema_fp,
                        snapshot_at=snap_at,
                        file_name=enc_path.name,
                        drive_file_id=drive_file_id,
                        file_size_bytes=enc_size,
                        sha256_checksum=enc_sha256,
                    )
                    manifest_resp = retry_with_backoff(
                        lambda: drive.upload_json_bytes(
                            serialize_manifest(manifest),
                            manifests_folder_id,
                            f"{base_name}.manifest.json",
                            app_properties={
                                "backupId": backup_id,
                                "environment": config.environment,
                                "kind": "manifest",
                            },
                        ),
                        max_retries=config.max_retries,
                        operation_name="Google Drive manifest upload",
                    )
                    drive_manifest_id = manifest_resp["id"]

                current_stage = "FINALIZE"
                notif_type = "RECOVERY" if decision.is_recovery_after_failure else "SUCCESS"
                subject, body = build_success_email(
                    backup_id=backup_id,
                    environment=config.environment,
                    snapshot_at=snap_at,
                    file_name=f"{base_name}.dump.age",
                    file_size_bytes=enc_size,
                    sha256_checksum=enc_sha256,
                    drive_file_id=drive_file_id,
                    tz_name=config.timezone,
                    is_recovery=decision.is_recovery_after_failure,
                    prev_failure_reason=state.last_failure_reason,
                    prev_failure_at=state.last_failure_at,
                    prev_failure_attempts=state.last_failure_attempts,
                )
                db.finalize_successful_backup(
                    conn=conn,
                    backup_id=backup_id,
                    snapshot_version=snap_version,
                    snapshot_at=snap_at,
                    schema_fingerprint=snap_schema_fp,
                    file_name=f"{base_name}.dump.age",
                    drive_file_id=drive_file_id,
                    drive_manifest_id=drive_manifest_id,
                    drive_folder_id=month_folder_id,
                    file_size_bytes=enc_size,
                    sha256_checksum=enc_sha256,
                    notification_type=notif_type,
                    email_subject=subject,
                    email_body=body,
                )

                email_mgr.flush_outbox(db, conn)

                current_stage = "RETENTION"
                removed = drive.apply_retention_policy(
                    environment=config.environment,
                    retention_days=config.retention_days,
                    minimum_keep=config.minimum_keep,
                    permanent_delete=config.permanent_delete,
                )
                if removed:
                    logger.info("Retention policy removed %d old backup(s).", removed)

                monitor.ping_success(f"Backup {backup_id} succeeded")
                logger.info("Backup %s completed successfully.", backup_id)
                return 0

            except Exception as exc:
                logger.exception("Backup failed at stage %s: %s", current_stage, exc)
                conn.rollback()
                is_fatal = isinstance(exc, FatalBackupError)
                next_retry = None if is_fatal else datetime.now(timezone.utc) + timedelta(hours=config.check_interval_hours)
                state_after = db.get_backup_state(conn)
                subject, body = build_failure_email(
                    environment=config.environment,
                    backup_id=backup_id,
                    failure_stage=current_stage,
                    error_message=str(exc),
                    attempts=state_after.consecutive_failures + 1,
                    last_success_at=state_after.last_success_at,
                    consecutive_failures=state_after.consecutive_failures + 1,
                    next_retry_at=next_retry,
                    action_required=is_fatal,
                    tz_name=config.timezone,
                )
                stage_to_status = {
                    "CONNECT_DB": "FAILED_CONNECTION",
                    "CONNECT_DRIVE": "FAILED_AUTHENTICATION",
                    "DUMP": "FAILED_DUMP",
                    "VALIDATE_DUMP": "FAILED_VALIDATION",
                    "ENCRYPT": "FAILED_ENCRYPTION",
                    "UPLOAD": "FAILED_UPLOAD",
                    "VERIFY_REMOTE": "FAILED_VERIFICATION",
                    "UPLOAD_MANIFEST": "FAILED_UPLOAD",
                    "FINALIZE": "FAILED_FINALIZATION",
                }
                db.record_backup_failure(
                    conn=conn,
                    backup_id=backup_id,
                    status=stage_to_status.get(current_stage, "FAILED_FINALIZATION"),
                    error_stage=current_stage,
                    error_message=str(exc),
                    next_retry_at=next_retry,
                    email_subject=subject,
                    email_body=body,
                )
                email_mgr.flush_outbox(db, conn)
                monitor.ping_fail(f"Failed at {current_stage}: {exc}")
                return 1
            finally:
                db.release_advisory_lock(conn)

    except Exception as exc:
        logger.exception("Fatal error before/during DB connection: %s", exc)
        monitor.ping_fail(f"Fatal error: {exc}")
        return 1


if __name__ == "__main__":
    sys.exit(main())
