package com.sambarspicy.service;

/**
 * Internal Spring application event representing an audit trail entry to be persisted asynchronously after commit.
 */
public record AuditEvent(
        Integer actorUserId,
        String action,
        String entityType,
        String entityId,
        String oldData,
        String newData,
        String ipAddress
) {
    public AuditEvent(Integer actorUserId, String action, String entityType, String entityId) {
        this(actorUserId, action, entityType, entityId, null, null, null);
    }
}
