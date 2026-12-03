-- ============================================================================
-- SAMBAR & SPICY — FLYWAY V7 MIGRATION: SYNC BIGSERIAL SEQUENCES (POSTGRESQL)
-- Advances any sequence behind MAX(id) after manual/seed explicit-ID inserts.
-- ============================================================================

SELECT setval(
  pg_get_serial_sequence('auth_refresh_tokens', 'id'),
  GREATEST(
    COALESCE((SELECT MAX(id) FROM auth_refresh_tokens), 1),
    COALESCE((SELECT last_value FROM pg_sequences WHERE schemaname = current_schema() AND sequencename = 'auth_refresh_tokens_id_seq'), 1)
  ),
  EXISTS (SELECT 1 FROM auth_refresh_tokens)
);

SELECT setval(
  pg_get_serial_sequence('categories', 'id'),
  GREATEST(
    COALESCE((SELECT MAX(id) FROM categories), 1),
    COALESCE((SELECT last_value FROM pg_sequences WHERE schemaname = current_schema() AND sequencename = 'categories_id_seq'), 1)
  ),
  EXISTS (SELECT 1 FROM categories)
);

SELECT setval(
  pg_get_serial_sequence('menu_items', 'id'),
  GREATEST(
    COALESCE((SELECT MAX(id) FROM menu_items), 1),
    COALESCE((SELECT last_value FROM pg_sequences WHERE schemaname = current_schema() AND sequencename = 'menu_items_id_seq'), 1)
  ),
  EXISTS (SELECT 1 FROM menu_items)
);

SELECT setval(
  pg_get_serial_sequence('bills', 'id'),
  GREATEST(
    COALESCE((SELECT MAX(id) FROM bills), 1),
    COALESCE((SELECT last_value FROM pg_sequences WHERE schemaname = current_schema() AND sequencename = 'bills_id_seq'), 1)
  ),
  EXISTS (SELECT 1 FROM bills)
);

SELECT setval(
  pg_get_serial_sequence('bill_items', 'id'),
  GREATEST(
    COALESCE((SELECT MAX(id) FROM bill_items), 1),
    COALESCE((SELECT last_value FROM pg_sequences WHERE schemaname = current_schema() AND sequencename = 'bill_items_id_seq'), 1)
  ),
  EXISTS (SELECT 1 FROM bill_items)
);

SELECT setval(
  pg_get_serial_sequence('bill_payments', 'id'),
  GREATEST(
    COALESCE((SELECT MAX(id) FROM bill_payments), 1),
    COALESCE((SELECT last_value FROM pg_sequences WHERE schemaname = current_schema() AND sequencename = 'bill_payments_id_seq'), 1)
  ),
  EXISTS (SELECT 1 FROM bill_payments)
);

SELECT setval(
  pg_get_serial_sequence('inventory_items', 'id'),
  GREATEST(
    COALESCE((SELECT MAX(id) FROM inventory_items), 1),
    COALESCE((SELECT last_value FROM pg_sequences WHERE schemaname = current_schema() AND sequencename = 'inventory_items_id_seq'), 1)
  ),
  EXISTS (SELECT 1 FROM inventory_items)
);

SELECT setval(
  pg_get_serial_sequence('stock_purchases', 'id'),
  GREATEST(
    COALESCE((SELECT MAX(id) FROM stock_purchases), 1),
    COALESCE((SELECT last_value FROM pg_sequences WHERE schemaname = current_schema() AND sequencename = 'stock_purchases_id_seq'), 1)
  ),
  EXISTS (SELECT 1 FROM stock_purchases)
);

SELECT setval(
  pg_get_serial_sequence('stock_purchase_lines', 'id'),
  GREATEST(
    COALESCE((SELECT MAX(id) FROM stock_purchase_lines), 1),
    COALESCE((SELECT last_value FROM pg_sequences WHERE schemaname = current_schema() AND sequencename = 'stock_purchase_lines_id_seq'), 1)
  ),
  EXISTS (SELECT 1 FROM stock_purchase_lines)
);

SELECT setval(
  pg_get_serial_sequence('stock_daily_entries', 'id'),
  GREATEST(
    COALESCE((SELECT MAX(id) FROM stock_daily_entries), 1),
    COALESCE((SELECT last_value FROM pg_sequences WHERE schemaname = current_schema() AND sequencename = 'stock_daily_entries_id_seq'), 1)
  ),
  EXISTS (SELECT 1 FROM stock_daily_entries)
);

SELECT setval(
  pg_get_serial_sequence('stock_movements', 'id'),
  GREATEST(
    COALESCE((SELECT MAX(id) FROM stock_movements), 1),
    COALESCE((SELECT last_value FROM pg_sequences WHERE schemaname = current_schema() AND sequencename = 'stock_movements_id_seq'), 1)
  ),
  EXISTS (SELECT 1 FROM stock_movements)
);

SELECT setval(
  pg_get_serial_sequence('operating_expenses', 'id'),
  GREATEST(
    COALESCE((SELECT MAX(id) FROM operating_expenses), 1),
    COALESCE((SELECT last_value FROM pg_sequences WHERE schemaname = current_schema() AND sequencename = 'operating_expenses_id_seq'), 1)
  ),
  EXISTS (SELECT 1 FROM operating_expenses)
);

SELECT setval(
  pg_get_serial_sequence('notifications', 'id'),
  GREATEST(
    COALESCE((SELECT MAX(id) FROM notifications), 1),
    COALESCE((SELECT last_value FROM pg_sequences WHERE schemaname = current_schema() AND sequencename = 'notifications_id_seq'), 1)
  ),
  EXISTS (SELECT 1 FROM notifications)
);

SELECT setval(
  pg_get_serial_sequence('audit_logs', 'id'),
  GREATEST(
    COALESCE((SELECT MAX(id) FROM audit_logs), 1),
    COALESCE((SELECT last_value FROM pg_sequences WHERE schemaname = current_schema() AND sequencename = 'audit_logs_id_seq'), 1)
  ),
  EXISTS (SELECT 1 FROM audit_logs)
);
