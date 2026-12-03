-- ============================================================================
-- V10: Production-Ready Automatic Neon Database Backup Tracking Schema
-- ============================================================================

CREATE SCHEMA IF NOT EXISTS backup_admin;

-- 1. Singleton backup state table
CREATE TABLE backup_admin.backup_state (
    id SMALLINT PRIMARY KEY CHECK (id = 1),
    database_instance_id UUID NOT NULL,
    current_version BIGINT NOT NULL DEFAULT 0,
    last_backup_version BIGINT NOT NULL DEFAULT -1,
    last_success_at TIMESTAMPTZ,
    last_snapshot_at TIMESTAMPTZ,
    last_check_at TIMESTAMPTZ,
    last_change_at TIMESTAMPTZ,
    pending_since TIMESTAMPTZ,
    last_backup_id UUID,
    last_schema_fingerprint VARCHAR(64),
    consecutive_failures INTEGER NOT NULL DEFAULT 0,
    next_retry_at TIMESTAMPTZ,
    force_backup BOOLEAN NOT NULL DEFAULT FALSE,
    last_failure_at TIMESTAMPTZ,
    last_failure_reason TEXT,
    last_failure_attempts INTEGER NOT NULL DEFAULT 0
);

INSERT INTO backup_admin.backup_state (id, database_instance_id)
VALUES (1, gen_random_uuid())
ON CONFLICT (id) DO NOTHING;

-- 2. Backup execution history table
CREATE TABLE backup_admin.backup_history (
    backup_id UUID PRIMARY KEY,
    database_instance_id UUID NOT NULL,
    status VARCHAR(40) NOT NULL CHECK (status IN (
        'STARTED',
        'SNAPSHOT_CREATED',
        'DUMP_CREATED',
        'DUMP_VALIDATED',
        'ENCRYPTED',
        'UPLOADING',
        'UPLOADED',
        'VERIFYING',
        'VERIFIED',
        'SUCCESS',
        'FAILED_CONNECTION',
        'FAILED_DUMP',
        'FAILED_VALIDATION',
        'FAILED_ENCRYPTION',
        'FAILED_AUTHENTICATION',
        'FAILED_UPLOAD',
        'FAILED_VERIFICATION',
        'FAILED_FINALIZATION',
        'PENDING_RETRY',
        'INTERRUPTED',
        'DELETED_BY_RETENTION'
    )),
    started_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    snapshot_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    snapshot_version BIGINT,
    schema_fingerprint VARCHAR(64),
    file_name TEXT,
    drive_file_id TEXT,
    drive_manifest_id TEXT,
    drive_folder_id TEXT,
    file_size_bytes BIGINT,
    sha256_checksum VARCHAR(64),
    dump_attempt_count INTEGER NOT NULL DEFAULT 0,
    upload_attempt_count INTEGER NOT NULL DEFAULT 0,
    error_stage VARCHAR(50),
    error_code VARCHAR(100),
    error_message TEXT,
    email_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    workflow_run_id TEXT
);

CREATE INDEX idx_backup_history_status ON backup_admin.backup_history (status);
CREATE INDEX idx_backup_history_started_at ON backup_admin.backup_history (started_at DESC);
CREATE INDEX idx_backup_history_instance_status ON backup_admin.backup_history (database_instance_id, status);

-- 3. Transactional email notification outbox
CREATE TABLE backup_admin.backup_notification_outbox (
    id UUID PRIMARY KEY,
    backup_id UUID REFERENCES backup_admin.backup_history(backup_id) ON DELETE SET NULL,
    notification_type VARCHAR(50) NOT NULL,
    subject TEXT NOT NULL,
    body TEXT NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'SENT', 'FAILED')),
    attempt_count INTEGER NOT NULL DEFAULT 0,
    next_retry_at TIMESTAMPTZ,
    last_error TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    sent_at TIMESTAMPTZ
);

CREATE INDEX idx_backup_outbox_status_retry ON backup_admin.backup_notification_outbox (status, next_retry_at);

-- 4. Transaction-safe change-tracking function
CREATE OR REPLACE FUNCTION backup_admin.mark_database_changed()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, backup_admin
AS $$
BEGIN
    UPDATE backup_admin.backup_state
    SET
        current_version = current_version + 1,
        last_change_at = clock_timestamp(),
        pending_since = COALESCE(pending_since, clock_timestamp())
    WHERE id = 1;

    RETURN NULL;
END;
$$;

REVOKE ALL ON FUNCTION backup_admin.mark_database_changed() FROM PUBLIC;

-- 5. Business table triggers (excludes auth_refresh_tokens)
CREATE TRIGGER trg_store_settings_backup_change
AFTER INSERT OR UPDATE OR DELETE OR TRUNCATE
ON public.store_settings
FOR EACH STATEMENT
EXECUTE FUNCTION backup_admin.mark_database_changed();

CREATE TRIGGER trg_categories_backup_change
AFTER INSERT OR UPDATE OR DELETE OR TRUNCATE
ON public.categories
FOR EACH STATEMENT
EXECUTE FUNCTION backup_admin.mark_database_changed();

CREATE TRIGGER trg_menu_items_backup_change
AFTER INSERT OR UPDATE OR DELETE OR TRUNCATE
ON public.menu_items
FOR EACH STATEMENT
EXECUTE FUNCTION backup_admin.mark_database_changed();

CREATE TRIGGER trg_bill_counters_backup_change
AFTER INSERT OR UPDATE OR DELETE OR TRUNCATE
ON public.bill_counters
FOR EACH STATEMENT
EXECUTE FUNCTION backup_admin.mark_database_changed();

CREATE TRIGGER trg_bills_backup_change
AFTER INSERT OR UPDATE OR DELETE OR TRUNCATE
ON public.bills
FOR EACH STATEMENT
EXECUTE FUNCTION backup_admin.mark_database_changed();

CREATE TRIGGER trg_bill_items_backup_change
AFTER INSERT OR UPDATE OR DELETE OR TRUNCATE
ON public.bill_items
FOR EACH STATEMENT
EXECUTE FUNCTION backup_admin.mark_database_changed();

CREATE TRIGGER trg_bill_payments_backup_change
AFTER INSERT OR UPDATE OR DELETE OR TRUNCATE
ON public.bill_payments
FOR EACH STATEMENT
EXECUTE FUNCTION backup_admin.mark_database_changed();

CREATE TRIGGER trg_inventory_items_backup_change
AFTER INSERT OR UPDATE OR DELETE OR TRUNCATE
ON public.inventory_items
FOR EACH STATEMENT
EXECUTE FUNCTION backup_admin.mark_database_changed();

CREATE TRIGGER trg_stock_purchases_backup_change
AFTER INSERT OR UPDATE OR DELETE OR TRUNCATE
ON public.stock_purchases
FOR EACH STATEMENT
EXECUTE FUNCTION backup_admin.mark_database_changed();

CREATE TRIGGER trg_stock_purchase_lines_backup_change
AFTER INSERT OR UPDATE OR DELETE OR TRUNCATE
ON public.stock_purchase_lines
FOR EACH STATEMENT
EXECUTE FUNCTION backup_admin.mark_database_changed();

CREATE TRIGGER trg_stock_daily_entries_backup_change
AFTER INSERT OR UPDATE OR DELETE OR TRUNCATE
ON public.stock_daily_entries
FOR EACH STATEMENT
EXECUTE FUNCTION backup_admin.mark_database_changed();

CREATE TRIGGER trg_stock_movements_backup_change
AFTER INSERT OR UPDATE OR DELETE OR TRUNCATE
ON public.stock_movements
FOR EACH STATEMENT
EXECUTE FUNCTION backup_admin.mark_database_changed();

CREATE TRIGGER trg_operating_expenses_backup_change
AFTER INSERT OR UPDATE OR DELETE OR TRUNCATE
ON public.operating_expenses
FOR EACH STATEMENT
EXECUTE FUNCTION backup_admin.mark_database_changed();

CREATE TRIGGER trg_notifications_backup_change
AFTER INSERT OR UPDATE OR DELETE OR TRUNCATE
ON public.notifications
FOR EACH STATEMENT
EXECUTE FUNCTION backup_admin.mark_database_changed();

CREATE TRIGGER trg_audit_logs_backup_change
AFTER INSERT OR UPDATE OR DELETE OR TRUNCATE
ON public.audit_logs
FOR EACH STATEMENT
EXECUTE FUNCTION backup_admin.mark_database_changed();

-- Users: track meaningful account/role/password changes, ignoring routine login timestamp updates
CREATE TRIGGER trg_users_backup_change_ins_del
AFTER INSERT OR DELETE OR TRUNCATE
ON public.users
FOR EACH STATEMENT
EXECUTE FUNCTION backup_admin.mark_database_changed();

CREATE TRIGGER trg_users_backup_change_upd
AFTER UPDATE OF username, email, password_hash, full_name, role, is_active, phone
ON public.users
FOR EACH STATEMENT
EXECUTE FUNCTION backup_admin.mark_database_changed();
