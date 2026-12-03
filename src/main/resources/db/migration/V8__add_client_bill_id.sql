-- ============================================================================
-- SAMBAR & SPICY — FLYWAY V8 MIGRATION: CLIENT BILL ID FOR LOCAL-FIRST SYNC
-- Adds nullable client_bill_id with a unique constraint permitting multiple NULLs.
-- ============================================================================

ALTER TABLE bills
  ADD COLUMN client_bill_id VARCHAR(64) NULL;

ALTER TABLE bills
  ADD CONSTRAINT uq_bills_client_bill_id UNIQUE (client_bill_id);
