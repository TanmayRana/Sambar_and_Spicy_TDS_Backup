package com.sambarspicy.service;

import com.sambarspicy.model.AuditLog;
import com.sambarspicy.model.User;
import com.sambarspicy.repository.AuditLogRepository;
import com.sambarspicy.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Persists billing audit log entries asynchronously after the billing transaction commits
 * so audit writes never block or roll back checkout/hold requests.
 */
@Component
public class BillingAuditListener {

    private static final Logger log = LoggerFactory.getLogger(BillingAuditListener.class);

    private final AuditLogRepository audits;
    private final UserRepository users;
    private final TransactionTemplate requiresNewTx;

    public BillingAuditListener(AuditLogRepository audits,
                                UserRepository users,
                                PlatformTransactionManager transactionManager) {
        this.audits = audits;
        this.users = users;
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Async("auditTaskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onBillAudit(BillAuditEvent event) {
        try {
            requiresNewTx.executeWithoutResult(status -> {
                User actor = event.actorUserId() == null ? null : users.getReferenceById(event.actorUserId());
                audits.save(new AuditLog(actor, event.action(), event.entityType(), event.entityId(), null, null, null));
            });
        } catch (Exception ex) {
            log.error("Failed to persist async audit log for action={} entityType={} entityId={}",
                    event.action(), event.entityType(), event.entityId(), ex);
        }
    }
}
