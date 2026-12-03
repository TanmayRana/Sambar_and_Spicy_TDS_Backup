package com.sambarspicy.service;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Objects;

@Service
public class ImageCleanupService {
    private final ApplicationEventPublisher events;

    public ImageCleanupService(ApplicationEventPublisher events) {
        this.events = events;
    }

    public void afterChange(String previous, String replacement, boolean replacementIsNewFile) {
        if (Objects.equals(previous, replacement)) return;
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Image changes require an active transaction");
        }
        if (previous != null) {
            events.publishEvent(new ImageCleanupEvent(previous, true));
        }
        if (replacementIsNewFile && replacement != null) {
            events.publishEvent(new ImageCleanupEvent(replacement, false));
        }
    }
}
