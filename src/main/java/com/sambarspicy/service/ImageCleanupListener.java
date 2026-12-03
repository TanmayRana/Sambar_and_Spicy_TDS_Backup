package com.sambarspicy.service;

import com.sambarspicy.repository.CategoryRepository;
import com.sambarspicy.repository.MenuItemRepository;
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
 * Executes external ImageKit cleanup asynchronously after transaction completion so remote HTTP
 * delete calls never block or fail menu/category requests.
 */
@Component
public class ImageCleanupListener {

    private static final Logger log = LoggerFactory.getLogger(ImageCleanupListener.class);

    private final FileStorageService storage;
    private final CategoryRepository categories;
    private final MenuItemRepository menuItems;
    private final TransactionTemplate readTransaction;

    public ImageCleanupListener(FileStorageService storage,
                                CategoryRepository categories,
                                MenuItemRepository menuItems,
                                PlatformTransactionManager transactionManager) {
        this.storage = storage;
        this.categories = categories;
        this.menuItems = menuItems;
        this.readTransaction = new TransactionTemplate(transactionManager);
        this.readTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.readTransaction.setReadOnly(true);
    }

    @Async("backgroundIoExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCommittedChange(ImageCleanupEvent event) {
        if (!event.checkReferences() || event.imagePath() == null) {
            return;
        }
        try {
            Boolean inUse = readTransaction.execute(status ->
                    categories.existsByImagePath(event.imagePath()) || menuItems.existsByImagePath(event.imagePath()));
            if (Boolean.FALSE.equals(inUse)) {
                storage.deleteManagedImage(event.imagePath());
            }
        } catch (Exception ex) {
            // A failed cleanup must not affect an already committed catalog change.
            log.warn("Could not clean up obsolete uploaded image {}", event.imagePath(), ex);
        }
    }

    @Async("backgroundIoExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_ROLLBACK)
    public void onRolledBackUpload(ImageCleanupEvent event) {
        if (event.checkReferences() || event.imagePath() == null) {
            return;
        }
        try {
            storage.deleteManagedImage(event.imagePath());
        } catch (Exception ex) {
            log.warn("Could not clean up rolled-back uploaded image {}", event.imagePath(), ex);
        }
    }
}
