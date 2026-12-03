"""Backup manifest builder and validator."""

from datetime import datetime, timezone
import json
from typing import Any, Dict


REQUIRED_MANIFEST_KEYS = {
    "manifestVersion",
    "backupId",
    "application",
    "environment",
    "databaseInstanceId",
    "databaseType",
    "postgresVersion",
    "snapshotVersion",
    "schemaFingerprint",
    "snapshotAt",
    "completedAt",
    "fileName",
    "googleDriveFileId",
    "fileSizeBytes",
    "sha256",
    "compression",
    "encryption",
    "encrypted",
    "verificationStatus",
    "status",
}


def build_manifest(
    backup_id: str,
    environment: str,
    database_instance_id: str,
    postgres_version: str,
    snapshot_version: int,
    schema_fingerprint: str,
    snapshot_at: datetime,
    file_name: str,
    drive_file_id: str,
    file_size_bytes: int,
    sha256_checksum: str,
    completed_at: datetime | None = None,
) -> Dict[str, Any]:
    """Create a sanitized JSON manifest with no secrets or business data."""
    done_at = completed_at or datetime.now(timezone.utc)
    return {
        "manifestVersion": 1,
        "backupId": backup_id,
        "application": "Sambar And Spicy",
        "environment": environment,
        "databaseInstanceId": database_instance_id,
        "databaseType": "PostgreSQL",
        "postgresVersion": postgres_version,
        "snapshotVersion": snapshot_version,
        "schemaFingerprint": schema_fingerprint,
        "snapshotAt": snapshot_at.astimezone(timezone.utc).isoformat().replace("+00:00", "Z"),
        "completedAt": done_at.astimezone(timezone.utc).isoformat().replace("+00:00", "Z"),
        "fileName": file_name,
        "googleDriveFileId": drive_file_id,
        "fileSizeBytes": file_size_bytes,
        "sha256": sha256_checksum,
        "compression": "postgres-custom",
        "encryption": "age",
        "encrypted": True,
        "verificationStatus": "VERIFIED",
        "status": "SUCCESS",
    }


def validate_manifest(data: Dict[str, Any]) -> bool:
    """Validate that a manifest dictionary contains all required fields."""
    if not isinstance(data, dict):
        return False
    return REQUIRED_MANIFEST_KEYS.issubset(data.keys())


def serialize_manifest(manifest: Dict[str, Any]) -> str:
    return json.dumps(manifest, indent=2, sort_keys=False)
