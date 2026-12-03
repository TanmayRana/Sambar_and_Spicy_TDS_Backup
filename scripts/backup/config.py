"""Configuration loader and validator for the Sambar & Spicy backup worker."""

from dataclasses import dataclass
import os
from typing import Optional


class ConfigurationError(ValueError):
    """Raised when required configuration is missing or invalid."""


def _get_bool(name: str, default: bool) -> bool:
    raw = os.getenv(name)
    if raw is None or raw.strip() == "":
        return default
    return raw.strip().lower() in ("1", "true", "yes", "on")


def _get_int(name: str, default: int, minimum: int = 0) -> int:
    raw = os.getenv(name)
    if raw is None or raw.strip() == "":
        return default
    try:
        val = int(raw.strip())
    except ValueError as exc:
        raise ConfigurationError(f"Environment variable {name} must be an integer.") from exc
    if val < minimum:
        raise ConfigurationError(f"Environment variable {name} must be >= {minimum}.")
    return val


def _require_non_empty(name: str) -> str:
    val = os.getenv(name, "").strip()
    if not val:
        raise ConfigurationError(f"Required environment variable {name} is missing or empty.")
    return val


@dataclass(frozen=True)
class BackupConfig:
    enabled: bool
    environment: str
    neon_direct_url: str
    google_client_id: str
    google_client_secret: str
    google_refresh_token: str
    google_drive_folder_id: str
    backup_age_recipient: str
    resend_api_key: str
    backup_email_from: str
    backup_email_to: str
    healthcheck_ping_url: Optional[str]

    interval_hours: int
    check_interval_hours: int
    timezone: str
    retention_days: int
    monthly_retention: int
    minimum_keep: int
    max_retries: int
    storage_warning_percent: int
    storage_critical_percent: int
    stale_change_hours: int
    upload_chunk_mb: int
    permanent_delete: bool
    log_level: str
    workflow_run_id: str

    @classmethod
    def from_env(cls, require_all: bool = True) -> "BackupConfig":
        enabled = _get_bool("BACKUP_ENABLED", True)
        if require_all:
            neon_direct_url = _require_non_empty("NEON_DIRECT_URL")
            google_client_id = _require_non_empty("GOOGLE_CLIENT_ID")
            google_client_secret = _require_non_empty("GOOGLE_CLIENT_SECRET")
            google_refresh_token = _require_non_empty("GOOGLE_REFRESH_TOKEN")
            google_drive_folder_id = _require_non_empty("GOOGLE_DRIVE_FOLDER_ID")
            backup_age_recipient = _require_non_empty("BACKUP_AGE_RECIPIENT")
            resend_api_key = _require_non_empty("RESEND_API_KEY")
            backup_email_from = _require_non_empty("BACKUP_EMAIL_FROM")
            backup_email_to = _require_non_empty("BACKUP_EMAIL_TO")
        else:
            neon_direct_url = os.getenv("NEON_DIRECT_URL", "").strip()
            google_client_id = os.getenv("GOOGLE_CLIENT_ID", "").strip()
            google_client_secret = os.getenv("GOOGLE_CLIENT_SECRET", "").strip()
            google_refresh_token = os.getenv("GOOGLE_REFRESH_TOKEN", "").strip()
            google_drive_folder_id = os.getenv("GOOGLE_DRIVE_FOLDER_ID", "").strip()
            backup_age_recipient = os.getenv("BACKUP_AGE_RECIPIENT", "").strip()
            resend_api_key = os.getenv("RESEND_API_KEY", "").strip()
            backup_email_from = os.getenv("BACKUP_EMAIL_FROM", "").strip()
            backup_email_to = os.getenv("BACKUP_EMAIL_TO", "").strip()

        warning_pct = _get_int("BACKUP_STORAGE_WARNING_PERCENT", 80, minimum=1)
        critical_pct = _get_int("BACKUP_STORAGE_CRITICAL_PERCENT", 95, minimum=1)
        if warning_pct >= critical_pct:
            raise ConfigurationError(
                "BACKUP_STORAGE_WARNING_PERCENT must be less than BACKUP_STORAGE_CRITICAL_PERCENT."
            )

        return cls(
            enabled=enabled,
            environment=os.getenv("BACKUP_ENVIRONMENT", "production").strip() or "production",
            neon_direct_url=neon_direct_url,
            google_client_id=google_client_id,
            google_client_secret=google_client_secret,
            google_refresh_token=google_refresh_token,
            google_drive_folder_id=google_drive_folder_id,
            backup_age_recipient=backup_age_recipient,
            resend_api_key=resend_api_key,
            backup_email_from=backup_email_from,
            backup_email_to=backup_email_to,
            healthcheck_ping_url=os.getenv("HEALTHCHECK_PING_URL", "").strip() or None,
            interval_hours=_get_int("BACKUP_INTERVAL_HOURS", 48, minimum=1),
            check_interval_hours=_get_int("BACKUP_CHECK_INTERVAL_HOURS", 6, minimum=1),
            timezone=os.getenv("BACKUP_TIMEZONE", "Asia/Kolkata").strip() or "Asia/Kolkata",
            retention_days=_get_int("BACKUP_RETENTION_DAYS", 30, minimum=1),
            monthly_retention=_get_int("BACKUP_MONTHLY_RETENTION", 6, minimum=0),
            minimum_keep=_get_int("BACKUP_MINIMUM_KEEP", 5, minimum=1),
            max_retries=_get_int("BACKUP_MAX_RETRIES", 4, minimum=0),
            storage_warning_percent=warning_pct,
            storage_critical_percent=critical_pct,
            stale_change_hours=_get_int("BACKUP_STALE_CHANGE_HOURS", 60, minimum=1),
            upload_chunk_mb=_get_int("BACKUP_UPLOAD_CHUNK_MB", 8, minimum=1),
            permanent_delete=_get_bool("BACKUP_PERMANENT_DELETE", False),
            log_level=os.getenv("BACKUP_LOG_LEVEL", "INFO").strip().upper() or "INFO",
            workflow_run_id=os.getenv("GITHUB_RUN_ID", "local").strip() or "local",
        )
