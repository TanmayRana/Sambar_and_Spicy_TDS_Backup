package com.sambarspicy.bootstrap;

import com.sambarspicy.service.SequenceSyncService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Ensures PostgreSQL BIGSERIAL sequences match existing rows on every startup.
 */
@Component
public class SequenceSyncRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SequenceSyncRunner.class);

    private final SequenceSyncService sequenceSyncService;

    public SequenceSyncRunner(SequenceSyncService sequenceSyncService) {
        this.sequenceSyncService = sequenceSyncService;
    }

    @Override
    public void run(ApplicationArguments args) {
        sequenceSyncService.syncAllSequences();
        log.debug("Verified BIGSERIAL sequences at startup.");
    }
}
