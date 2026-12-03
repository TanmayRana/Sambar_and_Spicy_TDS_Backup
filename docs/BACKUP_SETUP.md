# Sambar & Spicy – Automatic Neon Database Backup Setup & Recovery

## Architecture Overview
- **Scheduler**: GitHub Actions (`.github/workflows/neon-database-backup.yml`) runs 4 times daily (`30 0,6,12,18 * * *` UTC / ~06:00, 12:00, 18:00, 00:00 IST).
- **Change Detection**: PostgreSQL `backup_admin` schema (Flyway `V10__add_database_backup_tracking.sql`) tracks transactional changes on all business tables (excluding routine `auth_refresh_tokens` and `users.last_login_at`).
- **Backup & Encryption**: `pg_dump --format=custom` validated with `pg_restore --list`, encrypted client-side with `age`.
- **Storage**: Uploaded via resumable upload to Google Drive (`Sambar_And_Spicy/<env>/backups/YYYY/MM/` and `manifests/`).
- **Notifications & Monitoring**: Resend email API via PostgreSQL transactional outbox (`backup_admin.backup_notification_outbox`) and Healthchecks.io ping.

## One-Time Setup
1. **Generate `age` keypair**:
   ```bash
   age-keygen -o sambar-spicy-backup.key
   ```
   Store the **public key** (`age1...`) in GitHub Secret `BACKUP_AGE_RECIPIENT`. Keep `sambar-spicy-backup.key` offline in a password manager.
2. **Authorize Google Drive**:
   ```bash
   pip install -r scripts/backup/requirements.txt
   python scripts/backup/google_drive_authorize.py
   ```
   Store the output refresh token in `GOOGLE_REFRESH_TOKEN`.
3. **Configure GitHub Secrets**:
   `NEON_DIRECT_URL`, `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `GOOGLE_REFRESH_TOKEN`, `GOOGLE_DRIVE_FOLDER_ID`, `BACKUP_AGE_RECIPIENT`, `RESEND_API_KEY`, `BACKUP_EMAIL_FROM`, `BACKUP_EMAIL_TO`, `HEALTHCHECK_PING_URL`.
4. **Configure GitHub Variables** (optional overrides):
   `BACKUP_INTERVAL_HOURS=48`, `BACKUP_RETENTION_DAYS=30`, `BACKUP_MINIMUM_KEEP=5`, `BACKUP_TIMEZONE=Asia/Kolkata`.

## Disaster Recovery
Download the `.dump.age` file from Google Drive and run:
```bash
bash scripts/backup/restore.sh backup_YYYYMMDD_HHMMSS.dump.age sambar-spicy-backup.key "$TARGET_POSTGRES_URL"
```
