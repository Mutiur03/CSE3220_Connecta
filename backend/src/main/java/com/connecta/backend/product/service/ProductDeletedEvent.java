package com.connecta.backend.product.service;

import java.util.List;
import java.util.UUID;

public record ProductDeletedEvent(UUID organizationId, UUID productId, List<String> objectKeys) {
    public ProductDeletedEvent {
        objectKeys = List.copyOf(objectKeys);
    }
}
