package com.connecta.backend.product.service.image;

import com.connecta.backend.product.service.ProductDeletedEvent;
import com.connecta.backend.product.service.image.exception.ProductImageStorageException;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
class ProductImageCleanupListener {
    private static final Logger log = LoggerFactory.getLogger(ProductImageCleanupListener.class);

    private final ProductImageStorage storage;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onProductDeleted(ProductDeletedEvent event) {
        for (String key : event.objectKeys()) {
            try {
                storage.delete(key);
            } catch (ProductImageStorageException e) {
                log.error("Could not delete product image object {}", key, e);
            }
        }
    }
}
