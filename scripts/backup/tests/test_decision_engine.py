from datetime import datetime, timedelta, timezone
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from decision_engine import BackupStateSnapshot, DecisionAction, evaluate_backup_decision


def _base_state(**overrides) -> BackupStateSnapshot:
    now = datetime(2026, 12, 2, 12, 0, tzinfo=timezone.utc)
    defaults = dict(
        database_instance_id="11111111-1111-1111-1111-111111111111",
        current_version=10,
        last_backup_version=10,
        last_success_at=now - timedelta(hours=50),
        last_snapshot_at=now - timedelta(hours=50),
        last_change_at=now - timedelta(hours=50),
        pending_since=None,
        last_backup_id="22222222-2222-2222-2222-222222222222",
        last_schema_fingerprint="fp_v1",
        consecutive_failures=0,
        next_retry_at=None,
        force_backup=False,
    )
    defaults.update(overrides)
    return BackupStateSnapshot(**defaults)


def test_initial_backup_runs():
    state = _base_state(last_backup_version=-1, last_success_at=None)
    res = evaluate_backup_decision(state, "fp_v1", False, 48, 60)
    assert res.action == DecisionAction.RUN_BACKUP
    assert res.is_initial_backup is True


def test_cafe_closed_no_changes_skips():
    state = _base_state(current_version=10, last_backup_version=10)
    res = evaluate_backup_decision(state, "fp_v1", True, 48, 60)
    assert res.action == DecisionAction.SKIP_NO_CHANGES


def test_interval_not_reached_skips():
    now = datetime(2026, 12, 2, 12, 0, tzinfo=timezone.utc)
    state = _base_state(
        current_version=15,
        last_backup_version=10,
        last_success_at=now - timedelta(hours=12),
        pending_since=now - timedelta(hours=10),
    )
    res = evaluate_backup_decision(state, "fp_v1", True, 48, 60, now_utc=now)
    assert res.action == DecisionAction.SKIP_INTERVAL_NOT_REACHED


def test_data_changed_and_interval_elapsed_runs():
    now = datetime(2026, 12, 2, 12, 0, tzinfo=timezone.utc)
    state = _base_state(
        current_version=15,
        last_backup_version=10,
        last_success_at=now - timedelta(hours=49),
    )
    res = evaluate_backup_decision(state, "fp_v1", True, 48, 60, now_utc=now)
    assert res.action == DecisionAction.RUN_BACKUP


def test_schema_change_triggers_backup():
    now = datetime(2026, 12, 2, 12, 0, tzinfo=timezone.utc)
    state = _base_state(last_success_at=now - timedelta(hours=1))
    res = evaluate_backup_decision(state, "fp_v2", True, 48, 60, now_utc=now)
    assert res.action == DecisionAction.RUN_BACKUP


def test_force_backup_triggers_backup():
    now = datetime(2026, 12, 2, 12, 0, tzinfo=timezone.utc)
    state = _base_state(force_backup=True, last_success_at=now - timedelta(minutes=5))
    res = evaluate_backup_decision(state, "fp_v1", True, 48, 60, now_utc=now)
    assert res.action == DecisionAction.RUN_BACKUP


def test_missing_remote_backup_triggers_backup():
    state = _base_state()
    res = evaluate_backup_decision(state, "fp_v1", False, 48, 60)
    assert res.action == DecisionAction.RUN_BACKUP


def test_disabled_backup_skips():
    state = _base_state(force_backup=True)
    res = evaluate_backup_decision(state, "fp_v1", True, 48, 60, backup_enabled=False)
    assert res.action == DecisionAction.SKIP_DISABLED
