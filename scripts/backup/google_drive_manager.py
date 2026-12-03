"""Google Drive API integration: folder management, resumable upload, verification, quota, retention."""

from datetime import datetime, timedelta, timezone
import io
import json
import logging
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

from google.auth.exceptions import RefreshError
from google.auth.transport.requests import Request
from google.oauth2.credentials import Credentials
from googleapiclient.discovery import build
from googleapiclient.errors import HttpError
from googleapiclient.http import MediaFileUpload, MediaIoBaseUpload

from retry_manager import FatalBackupError

logger = logging.getLogger(__name__)

DRIVE_SCOPES = ["https://www.googleapis.com/auth/drive.file"]


class GoogleDriveManager:
    """Manages encrypted backups and manifests in Google Drive."""

    def __init__(
        self,
        client_id: str,
        client_secret: str,
        refresh_token: str,
        root_folder_id: str,
        chunk_size_mb: int = 8,
    ) -> None:
        self.root_folder_id = root_folder_id
        self.chunk_size_bytes = chunk_size_mb * 1024 * 1024
        self.creds = Credentials(
            token=None,
            refresh_token=refresh_token,
            token_uri="https://oauth2.googleapis.com/token",
            client_id=client_id,
            client_secret=client_secret,
            scopes=DRIVE_SCOPES,
        )
        try:
            self.creds.refresh(Request())
        except RefreshError as exc:
            raise FatalBackupError(
                f"Google OAuth refresh token is invalid or revoked: {exc}"
            ) from exc

        self.service = build("drive", "v3", credentials=self.creds, cache_discovery=False)

    def ensure_folder(self, name: str, parent_id: str) -> str:
        """Find or create a folder by name under parent_id."""
        query = (
            f"name = '{name}' and '{parent_id}' in parents and "
            "mimeType = 'application/vnd.google-apps.folder' and trashed = false"
        )
        res = self.service.files().list(q=query, fields="files(id, name)", spaces="drive").execute()
        files = res.get("files", [])
        if files:
            return files[0]["id"]

        metadata = {
            "name": name,
            "mimeType": "application/vnd.google-apps.folder",
            "parents": [parent_id],
        }
        created = self.service.files().create(body=metadata, fields="id").execute()
        return created["id"]

    def ensure_backup_hierarchy(self, environment: str, snapshot_at: datetime) -> Tuple[str, str, str]:
        """Ensure Sambar_And_Spicy/<env>/backups/YYYY/MM, manifests/, and latest/ folders exist."""
        app_id = self.ensure_folder("Sambar_And_Spicy", self.root_folder_id)
        env_id = self.ensure_folder(environment, app_id)
        backups_root = self.ensure_folder("backups", env_id)
        year_id = self.ensure_folder(snapshot_at.strftime("%Y"), backups_root)
        month_id = self.ensure_folder(snapshot_at.strftime("%m"), year_id)
        manifests_id = self.ensure_folder("manifests", env_id)
        latest_id = self.ensure_folder("latest", env_id)
        return month_id, manifests_id, latest_id

    def upload_file_resumable(
        self,
        local_path: Path,
        folder_id: str,
        remote_name: str,
        mime_type: str = "application/octet-stream",
        app_properties: Optional[Dict[str, str]] = None,
    ) -> Dict[str, Any]:
        """Upload a file using Google Drive resumable upload."""
        metadata: Dict[str, Any] = {"name": remote_name, "parents": [folder_id]}
        if app_properties:
            metadata["appProperties"] = app_properties

        media = MediaFileUpload(
            str(local_path),
            mimetype=mime_type,
            chunksize=self.chunk_size_bytes,
            resumable=True,
        )
        request = self.service.files().create(
            body=metadata,
            media_body=media,
            fields="id, name, size, md5Checksum, sha256Checksum",
        )
        response = None
        while response is None:
            status, response = request.next_chunk()
            if status:
                logger.info("Upload progress for %s: %.1f%%", remote_name, status.progress() * 100)
        return response

    def upload_json_bytes(
        self,
        content_json: str,
        folder_id: str,
        remote_name: str,
        app_properties: Optional[Dict[str, str]] = None,
    ) -> Dict[str, Any]:
        metadata: Dict[str, Any] = {"name": remote_name, "parents": [folder_id]}
        if app_properties:
            metadata["appProperties"] = app_properties
        media = MediaIoBaseUpload(
            io.BytesIO(content_json.encode("utf-8")),
            mimetype="application/json",
            resumable=False,
        )
        return (
            self.service.files()
            .create(body=metadata, media_body=media, fields="id, name, size")
            .execute()
        )

    def get_file_metadata(self, file_id: str) -> Optional[Dict[str, Any]]:
        try:
            return (
                self.service.files()
                .get(fileId=file_id, fields="id, name, size, md5Checksum, sha256Checksum, trashed")
                .execute()
            )
        except HttpError as exc:
            if exc.resp.status == 404:
                return None
            raise

    def verify_remote_file(
        self, file_id: str, expected_size: int, expected_sha256: Optional[str] = None
    ) -> bool:
        meta = self.get_file_metadata(file_id)
        if not meta or meta.get("trashed"):
            return False
        if int(meta.get("size", -1)) != expected_size:
            return False
        remote_sha = meta.get("sha256Checksum")
        if expected_sha256 and remote_sha and remote_sha.lower() != expected_sha256.lower():
            return False
        return True

    def find_file_by_backup_id(self, backup_id: str) -> Optional[Dict[str, Any]]:
        query = f"appProperties has {{ key='backupId' and value='{backup_id}' }} and trashed = false"
        res = (
            self.service.files()
            .list(q=query, fields="files(id, name, size, md5Checksum, sha256Checksum)", spaces="drive")
            .execute()
        )
        files = res.get("files", [])
        return files[0] if files else None

    def get_storage_usage_percent(self) -> Optional[float]:
        about = self.service.about().get(fields="storageQuota").execute()
        quota = about.get("storageQuota", {})
        limit = quota.get("limit")
        usage = quota.get("usage")
        if not limit or not usage:
            return None
        limit_int = int(limit)
        if limit_int <= 0:
            return None
        return (int(usage) / limit_int) * 100.0

    def apply_retention_policy(
        self,
        environment: str,
        retention_days: int,
        minimum_keep: int,
        permanent_delete: bool = False,
    ) -> int:
        """Delete or trash old backup files beyond retention_days while keeping minimum_keep."""
        query = (
            f"appProperties has {{ key='environment' and value='{environment}' }} "
            "and appProperties has { key='kind' and value='backup' } and trashed = false"
        )
        res = (
            self.service.files()
            .list(
                q=query,
                orderBy="createdTime desc",
                fields="files(id, name, createdTime)",
                pageSize=200,
            )
            .execute()
        )
        files = res.get("files", [])
        if len(files) <= minimum_keep:
            return 0

        cutoff = datetime.now(timezone.utc) - timedelta(days=retention_days)
        removed = 0
        for idx, f in enumerate(files):
            if idx < minimum_keep:
                continue
            created_str = f.get("createdTime", "")
            if not created_str:
                continue
            created_dt = datetime.fromisoformat(created_str.replace("Z", "+00:00"))
            if created_dt < cutoff:
                if permanent_delete:
                    self.service.files().delete(fileId=f["id"]).execute()
                else:
                    self.service.files().update(fileId=f["id"], body={"trashed": True}).execute()
                removed += 1
        return removed
