package com.sambarspicy;

import com.sambarspicy.dto.ErrorResponse;
import com.sambarspicy.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void primaryKeyViolationReturnsSequenceSyncConflictMessage() {
        SQLException sqlEx = new SQLException(
                "ERROR: duplicate key value violates unique constraint \"menu_items_pkey\"",
                "23505"
        );
        ResponseEntity<ErrorResponse> response = handler.handleDataIntegrityViolation(
                new DataIntegrityViolationException("could not execute statement", sqlEx)
        );
        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(
                "Record ID sequence is out of sync with existing rows. Please run database sequence sync.",
                response.getBody().getMessage()
        );
    }

    @Test
    void foreignKeyViolationKeepsReferencedTransactionsMessage() {
        SQLException sqlEx = new SQLException(
                "ERROR: update or delete on table \"menu_items\" violates foreign key constraint \"fk_billitem_menu\"",
                "23503"
        );
        ResponseEntity<ErrorResponse> response = handler.handleDataIntegrityViolation(
                new DataIntegrityViolationException("could not execute statement", sqlEx)
        );
        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(
                "Operation violates database integrity constraint. Record may be referenced by existing transactions.",
                response.getBody().getMessage()
        );
    }

    @Test
    void stringTruncationReturnsBadRequest() {
        SQLException sqlEx = new SQLException(
                "ERROR: value too long for type character varying(300)",
                "22001"
        );
        ResponseEntity<ErrorResponse> response = handler.handleDataIntegrityViolation(
                new DataIntegrityViolationException("could not execute statement", sqlEx)
        );
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    }

    @Test
    void illegalStateReturnsServiceUnavailableWithMessage() {
        ResponseEntity<ErrorResponse> response = handler.handleIllegalState(
                new IllegalStateException("ImageKit is not configured. Set IMAGEKIT_PRIVATE_KEY in .env or environment variables.")
        );
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(
                "ImageKit is not configured. Set IMAGEKIT_PRIVATE_KEY in .env or environment variables.",
                response.getBody().getMessage()
        );
    }
}
