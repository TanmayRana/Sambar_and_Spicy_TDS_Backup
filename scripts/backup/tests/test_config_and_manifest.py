from datetime import datetime, timezone
from pathlib import Path
import sys

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from config import BackupConfig, ConfigurationError
from manifest_manager import build_manifest, serialize_manifest, validate_manifest


def test_missing_required_config_raises(monkeypatch):
    for key in [
        "NEON_DIRECT_URL",
        "GOOGLE_CLIENT_ID",
        "GOOGLE_CLIENT_SECRET",
        "GOOGLE_REFRESH_TOKEN",
        "GOOGLE_DRIVE_FOLDER_ID",
        "BACKUP_AGE_RECIPIENT",
        "RESEND_API_KEY",
        "BACKUP_EMAIL_FROM",
        "BACKUP_EMAIL_TO",
    ]:
        monkeypatch.delenv(key, raising=False)

    with pytest.raises(ConfigurationError):
        BackupConfig.from_env(require_all=True)


def test_manifest_build_and_validate():
    now = datetime(2026, 12, 2, 0, 30, tzinfo=timezone.utc)
    manifest = build_manifest(
        backup_id="abc-123",
        environment="production",
        database_instance_id="inst-456",
        postgres_version="16.4",
        snapshot_version=42,
        schema_fingerprint="deadbeef",
        snapshot_at=now,
        file_name="backup_20261202_003000.dump.age",
        drive_file_id="drive-789",
        file_size_bytes=1024,
        sha256_checksum="cafebabe",
    )
    assert validate_manifest(manifest) is True
    raw = serialize_manifest(manifest)
    assert "NEON_DIRECT_URL" not in raw
    assert "password" not in raw.lower()
