-- ============================================================================
-- SAMBAR & SPICY — FLYWAY V9 MIGRATION: ALLOW CANCELLING PAID BILLS
-- Relaxes chk_bill_paid_fields so a bill cancelled after payment retains its
-- bill_number and paid_at audit trail.
-- ============================================================================

ALTER TABLE bills
  DROP CONSTRAINT IF EXISTS chk_bill_paid_fields;

ALTER TABLE bills
  ADD CONSTRAINT chk_bill_paid_fields CHECK (
    (status = 'PAID' AND bill_number IS NOT NULL
      AND paid_at IS NOT NULL AND paid_by IS NOT NULL
      AND item_count > 0 AND total_amount > 0
      AND store_name_snapshot IS NOT NULL)
    OR
    (status = 'HELD'
      AND bill_number IS NULL AND paid_at IS NULL)
    OR
    (status = 'CANCELLED')
  );

