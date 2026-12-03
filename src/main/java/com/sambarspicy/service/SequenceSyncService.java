package com.sambarspicy.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Keeps PostgreSQL BIGSERIAL sequences aligned with table MAX(id) values and
 * recovers insert mutations if manual/seed SQL leaves a sequence behind.
 */
@Service
public class SequenceSyncService {

    private static final Logger log = LoggerFactory.getLogger(SequenceSyncService.class);

    public static final List<String> SERIAL_TABLES = List.of(
            "auth_refresh_tokens",
            "categories",
            "menu_items",
            "bills",
            "bill_items",
            "bill_payments",
            "inventory_items",
            "stock_purchases",
            "stock_purchase_lines",
            "stock_daily_entries",
            "stock_movements",
            "operating_expenses",
            "notifications",
            "audit_logs"
    );

    private static final Set<String> ALLOWED_TABLES = Set.copyOf(SERIAL_TABLES);

    private final JdbcTemplate jdbcTemplate;
    private volatile Boolean postgresDetected;

    public SequenceSyncService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** Synchronizes all known BIGSERIAL sequences on PostgreSQL. */
    public void syncAllSequences() {
        if (!isPostgres()) {
            return;
        }
        for (String table : SERIAL_TABLES) {
            syncTableSequence(table);
        }
    }

    /**
     * Advances the table's {@code id} sequence to at least {@code MAX(id)} on PostgreSQL.
     *
     * @return {@code true} if PostgreSQL sequence sync ran, {@code false} otherwise.
     */
    public boolean syncTableSequence(String table) {
        if (!ALLOWED_TABLES.contains(table)) {
            throw new IllegalArgumentException("Unsupported table for sequence sync: " + table);
        }
        if (!isPostgres()) {
            return false;
        }
        String seqName = table + "_id_seq";
        String sql = "SELECT setval(" +
                "pg_get_serial_sequence(?, 'id'), " +
                "GREATEST(" +
                "COALESCE((SELECT MAX(id) FROM " + table + "), 1), " +
                "COALESCE((SELECT last_value FROM pg_sequences WHERE schemaname = current_schema() AND sequencename = ?), 1)" +
                "), " +
                "EXISTS (SELECT 1 FROM " + table + ")" +
                ")";
        jdbcTemplate.queryForObject(sql, Long.class, table, seqName);
        return true;
    }

    /** Runs an insert mutation outside a failing transaction and retries once on PK sequence drift. */
    public <T> T executeWithSequenceRecovery(String table, Supplier<T> action) {
        return executeWithSequenceRecovery(List.of(table), action);
    }

    /** Runs an insert mutation and retries once if any of the given tables hit a PK sequence conflict. */
    public <T> T executeWithSequenceRecovery(List<String> tables, Supplier<T> action) {
        try {
            return action.get();
        } catch (DataIntegrityViolationException ex) {
            if (!isPrimaryKeyViolation(ex)) {
                throw ex;
            }
            boolean synced = false;
            for (String table : tables) {
                if (syncTableSequence(table)) {
                    synced = true;
                }
            }
            if (!synced) {
                throw ex;
            }
            log.warn("Primary key sequence conflict detected for {}; resynced sequence(s) and retrying.", tables);
            return action.get();
        }
    }

    public static SQLException findSqlException(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof SQLException sqlEx) {
                return sqlEx;
            }
            current = current.getCause();
        }
        return null;
    }

    public static boolean isPrimaryKeyViolation(DataIntegrityViolationException ex) {
        SQLException sqlEx = findSqlException(ex);
        if (sqlEx == null || !"23505".equals(sqlEx.getSQLState())) {
            return false;
        }
        String message = sqlEx.getMessage() != null ? sqlEx.getMessage().toLowerCase(Locale.ROOT) : "";
        return message.contains("_pkey");
    }

    protected boolean isPostgres() {
        Boolean cached = postgresDetected;
        if (cached != null) {
            return cached;
        }
        boolean detected = Boolean.TRUE.equals(jdbcTemplate.execute((ConnectionCallback<Boolean>) connection -> {
            DatabaseMetaData meta = connection.getMetaData();
            String product = meta != null ? meta.getDatabaseProductName() : "";
            return product != null && product.toLowerCase(Locale.ROOT).contains("postgresql");
        }));
        postgresDetected = detected;
        return detected;
    }
}
