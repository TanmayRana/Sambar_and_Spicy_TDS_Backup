from datetime import datetime, timezone
from pathlib import Path
import sys

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from email_manager import build_failure_email, build_success_email
from retry_manager import FatalBackupError, retry_with_backoff


def test_retry_succeeds_after_transient_error():
    attempts = {"count": 0}

    def flaky():
        attempts["count"] += 1
        if attempts["count"] < 3:
            raise RuntimeError("transient")
        return "ok"

    res = retry_with_backoff(flaky, max_retries=3, base_delay_seconds=0.01, max_delay_seconds=0.02)
    assert res == "ok"
    assert attempts["count"] == 3


def test_fatal_error_does_not_retry():
    attempts = {"count": 0}

    def fatal():
        attempts["count"] += 1
        raise FatalBackupError("revoked token")

    with pytest.raises(FatalBackupError):
        retry_with_backoff(fatal, max_retries=3, base_delay_seconds=0.01)
    assert attempts["count"] == 1


def test_email_builders():
    now = datetime(2026, 12, 2, 0, 30, tzinfo=timezone.utc)
    subj, body = build_success_email(
        backup_id="b1",
        environment="production",
        snapshot_at=now,
        file_name="backup.dump.age",
        file_size_bytes=2048,
        sha256_checksum="abc",
        drive_file_id="d1",
        is_recovery=True,
        prev_failure_reason="timeout",
        prev_failure_at=now,
        prev_failure_attempts=2,
    )
    assert "[RECOVERED]" in subj
    assert "timeout" in body

    f_subj, f_body = build_failure_email(
        environment="production",
        backup_id="b1",
        failure_stage="UPLOAD",
        error_message="network error",
        attempts=4,
        last_success_at=now,
        consecutive_failures=1,
        next_retry_at=now,
        action_required=False,
    )
    assert "[FAILED]" in f_subj
    assert "UPLOAD" in f_body
