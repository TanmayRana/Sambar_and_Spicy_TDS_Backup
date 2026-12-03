"""Email notification manager using Resend API and transactional outbox."""

from datetime import datetime, timedelta, timezone
import logging
from typing import Optional
from zoneinfo import ZoneInfo
import requests

logger = logging.getLogger(__name__)


def format_ist(dt: Optional[datetime], tz_name: str = "Asia/Kolkata") -> str:
    if dt is None:
        return "N/A"
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return dt.astimezone(ZoneInfo(tz_name)).strftime("%Y-%m-%d %H:%M:%S %Z")


def build_success_email(
    backup_id: str,
    environment: str,
    snapshot_at: datetime,
    file_name: str,
    file_size_bytes: int,
    sha256_checksum: str,
    drive_file_id: str,
    tz_name: str = "Asia/Kolkata",
    is_recovery: bool = False,
    prev_failure_reason: Optional[str] = None,
    prev_failure_at: Optional[datetime] = None,
    prev_failure_attempts: int = 0,
) -> tuple[str, str]:
    size_mb = file_size_bytes / (1024 * 1024)
    if is_recovery:
        subject = "[RECOVERED] Sambar & Spicy - Database Backup Restored to Healthy Status"
        recovery_block = (
            f"\nRecovery Details:\n"
            f"- Previous Failure Reason: {prev_failure_reason or 'Unknown'}\n"
            f"- Previous Failure Date: {format_ist(prev_failure_at, tz_name)}\n"
            f"- Failed Attempts: {prev_failure_attempts}\n"
            f"- Recovery Date: {format_ist(datetime.now(timezone.utc), tz_name)}\n"
        )
    else:
        subject = f"[SUCCESS] Sambar & Spicy - Database Backup Completed ({environment})"
        recovery_block = ""

    body = (
        "Dear Administrator,\n\n"
        "The automatic production database backup completed and passed remote verification.\n\n"
        f"Application: Sambar & Spicy\n"
        f"Environment: {environment}\n"
        f"Backup ID: {backup_id}\n"
        f"Snapshot Time: {format_ist(snapshot_at, tz_name)}\n"
        f"File Name: {file_name}\n"
        f"File Size: {size_mb:.2f} MB ({file_size_bytes} bytes)\n"
        f"SHA-256: {sha256_checksum}\n"
        f"Google Drive File ID: {drive_file_id}\n"
        f"Verification Status: VERIFIED\n"
        f"{recovery_block}\n"
        "Regards,\n"
        "Sambar & Spicy Automatic Backup System\n"
    )
    return subject, body


def build_failure_email(
    environment: str,
    backup_id: Optional[str],
    failure_stage: str,
    error_message: str,
    attempts: int,
    last_success_at: Optional[datetime],
    consecutive_failures: int,
    next_retry_at: Optional[datetime],
    action_required: bool,
    tz_name: str = "Asia/Kolkata",
) -> tuple[str, str]:
    subject = f"[FAILED] Sambar & Spicy - Database Backup Failed ({failure_stage})"
    body = (
        "Dear Administrator,\n\n"
        "The automatic production database backup could not be completed.\n\n"
        f"Application: Sambar & Spicy\n"
        f"Environment: {environment}\n"
        f"Failure Time: {format_ist(datetime.now(timezone.utc), tz_name)}\n"
        f"Backup ID: {backup_id or 'N/A'}\n"
        f"Failure Stage: {failure_stage}\n"
        f"Error: {error_message}\n"
        f"Attempts: {attempts}\n"
        f"Last Successful Backup: {format_ist(last_success_at, tz_name)}\n"
        f"Previous Backup Status: {'Available' if last_success_at else 'Unavailable'}\n"
        f"Consecutive Failures: {consecutive_failures}\n"
        f"Next Expected Retry: {format_ist(next_retry_at, tz_name)}\n"
        f"Administrator Action Required: {'Yes' if action_required else 'No'}\n\n"
        "The system will automatically retry eligible temporary failures.\n"
        "Please investigate any configuration, credential or storage issue requiring administrator action.\n\n"
        "Regards,\n"
        "Sambar & Spicy Automatic Backup System\n"
    )
    return subject, body


class EmailManager:
    """Sends emails via Resend HTTP API and processes the PostgreSQL outbox."""

    RESEND_API_URL = "https://api.resend.com/emails"

    def __init__(self, api_key: str, email_from: str, email_to: str, timeout_seconds: int = 15) -> None:
        self.api_key = api_key
        self.email_from = email_from
        self.email_to = email_to
        self.timeout_seconds = timeout_seconds

    def send_email(self, subject: str, body: str) -> None:
        headers = {
            "Authorization": f"Bearer {self.api_key}",
            "Content-Type": "application/json",
        }
        payload = {
            "from": self.email_from,
            "to": [addr.strip() for addr in self.email_to.split(",") if addr.strip()],
            "subject": subject,
            "text": body,
        }
        resp = requests.post(
            self.RESEND_API_URL,
            json=payload,
            headers=headers,
            timeout=self.timeout_seconds,
        )
        if resp.status_code >= 400:
            raise RuntimeError(f"Resend API error {resp.status_code}: {resp.text[:300]}")

    def flush_outbox(self, db_manager, conn) -> None:
        """Attempt to send all due pending/failed outbox emails without failing the backup."""
        pending = db_manager.get_pending_outbox_emails(conn)
        for item in pending:
            try:
                self.send_email(item["subject"], item["body"])
                db_manager.mark_outbox_sent(conn, str(item["id"]), str(item["backup_id"]) if item["backup_id"] else None)
                logger.info("Sent outbox email %s (%s)", item["id"], item["notification_type"])
            except Exception as exc:
                next_retry = datetime.now(timezone.utc) + timedelta(hours=6)
                db_manager.mark_outbox_failed(conn, str(item["id"]), str(exc), next_retry)
                logger.warning("Failed to send outbox email %s (will retry): %s", item["id"], exc)
