package com.sambarspicy.service;

/**
 * Internal Spring application event representing an audit log entry emitted by billing operations.
 */
public record BillAuditEvent(
        Integer actorUserId,
        String action,
        String entityType,
        String entityId
) {
}
