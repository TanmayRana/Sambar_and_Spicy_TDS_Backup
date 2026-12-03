"""Backup decision engine evaluating whether a new backup is required."""

from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from enum import Enum
from typing import Optional


class DecisionAction(str, Enum):
    RUN_BACKUP = "RUN_BACKUP"
    SKIP_NO_CHANGES = "SKIP_NO_CHANGES"
    SKIP_INTERVAL_NOT_REACHED = "SKIP_INTERVAL_NOT_REACHED"
    SKIP_DISABLED = "SKIP_DISABLED"


@dataclass(frozen=True)
class BackupStateSnapshot:
    database_instance_id: str
    current_version: int
    last_backup_version: int
    last_success_at: Optional[datetime]
    last_snapshot_at: Optional[datetime]
    last_change_at: Optional[datetime]
    pending_since: Optional[datetime]
    last_backup_id: Optional[str]
    last_schema_fingerprint: Optional[str]
    consecutive_failures: int
    next_retry_at: Optional[datetime]
    force_backup: bool
    last_failure_at: Optional[datetime] = None
    last_failure_reason: Optional[str] = None
    last_failure_attempts: int = 0


@dataclass(frozen=True)
class DecisionResult:
    action: DecisionAction
    reason: str
    is_initial_backup: bool = False
    is_recovery_after_failure: bool = False


def evaluate_backup_decision(
    state: BackupStateSnapshot,
    current_schema_fingerprint: str,
    remote_backup_valid: bool,
    interval_hours: int,
    stale_change_hours: int,
    backup_enabled: bool = True,
    now_utc: Optional[datetime] = None,
) -> DecisionResult:
    """Determine whether a backup should run based on state, schema, and schedule."""
    if not backup_enabled:
        return DecisionResult(DecisionAction.SKIP_DISABLED, "Backup is disabled via configuration.")

    now = now_utc or datetime.now(timezone.utc)
    is_recovery = state.consecutive_failures > 0

    if state.force_backup:
        return DecisionResult(
            DecisionAction.RUN_BACKUP,
            "Forced backup requested via backup_state.force_backup.",
            is_initial_backup=(state.last_backup_version < 0),
            is_recovery_after_failure=is_recovery,
        )

    if state.last_backup_version < 0 or state.last_success_at is None:
        return DecisionResult(
            DecisionAction.RUN_BACKUP,
            "Initial baseline backup has not been completed yet.",
            is_initial_backup=True,
            is_recovery_after_failure=is_recovery,
        )

    if not remote_backup_valid:
        return DecisionResult(
            DecisionAction.RUN_BACKUP,
            "Latest remote backup reference is missing or invalid.",
            is_recovery_after_failure=is_recovery,
        )

    if is_recovery and state.next_retry_at is not None and now >= state.next_retry_at:
        return DecisionResult(
            DecisionAction.RUN_BACKUP,
            f"Retry scheduled at {state.next_retry_at.isoformat()} is now due.",
            is_recovery_after_failure=True,
        )

    if state.last_schema_fingerprint != current_schema_fingerprint:
        return DecisionResult(
            DecisionAction.RUN_BACKUP,
            "Database schema fingerprint changed since last successful backup.",
            is_recovery_after_failure=is_recovery,
        )

    has_data_changes = state.current_version > state.last_backup_version
    if not has_data_changes:
        return DecisionResult(
            DecisionAction.SKIP_NO_CHANGES,
            "No meaningful database changes since last verified backup.",
        )

    elapsed_since_success = now - state.last_success_at
    if elapsed_since_success >= timedelta(hours=interval_hours):
        return DecisionResult(
            DecisionAction.RUN_BACKUP,
            f"Data changed and {interval_hours}h backup interval has elapsed.",
            is_recovery_after_failure=is_recovery,
        )

    if state.pending_since is not None and (now - state.pending_since) >= timedelta(hours=stale_change_hours):
        return DecisionResult(
            DecisionAction.RUN_BACKUP,
            f"Unbacked-up changes exceeded stale threshold of {stale_change_hours}h.",
            is_recovery_after_failure=is_recovery,
        )

    return DecisionResult(
        DecisionAction.SKIP_INTERVAL_NOT_REACHED,
        f"Data changed but {interval_hours}h interval has not elapsed yet.",
    )
