package com.sambarspicy;

import com.sambarspicy.service.SequenceSyncService;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class SequenceSyncServiceTest {

    @Test
    void retriesOnceAfterSyncingSequenceOnPrimaryKeyViolation() {
        List<String> syncedTables = new ArrayList<>();
        SequenceSyncService service = new SequenceSyncService(new JdbcTemplate()) {
            @Override
            protected boolean isPostgres() {
                return true;
            }

            @Override
            public boolean syncTableSequence(String table) {
                syncedTables.add(table);
                return true;
            }
        };

        AtomicInteger attempts = new AtomicInteger();
        String result = service.executeWithSequenceRecovery("menu_items", () -> {
            if (attempts.incrementAndGet() == 1) {
                throw new DataIntegrityViolationException(
                        "duplicate pk",
                        new SQLException("duplicate key value violates unique constraint \"menu_items_pkey\"", "23505")
                );
            }
            return "created";
        });

        assertEquals("created", result);
        assertEquals(2, attempts.get());
        assertEquals(List.of("menu_items"), syncedTables);
    }

    @Test
    void doesNotRetryNonPrimaryKeyConstraintViolations() {
        List<String> syncedTables = new ArrayList<>();
        SequenceSyncService service = new SequenceSyncService(new JdbcTemplate()) {
            @Override
            protected boolean isPostgres() {
                return true;
            }

            @Override
            public boolean syncTableSequence(String table) {
                syncedTables.add(table);
                return true;
            }
        };

        DataIntegrityViolationException uniqueNameViolation = new DataIntegrityViolationException(
                "duplicate name",
                new SQLException("duplicate key value violates unique constraint \"uq_menu_category_name\"", "23505")
        );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> service.executeWithSequenceRecovery("menu_items", () -> {
                    throw uniqueNameViolation;
                })
        );
        assertTrue(syncedTables.isEmpty());
    }
}
