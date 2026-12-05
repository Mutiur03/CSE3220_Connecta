package com.connecta.backend.product.service.image;

import java.util.Optional;
import java.util.UUID;

public interface ProductImageStorage {
    String store(UUID organizationId, UUID productId, String contentType, byte[] content);

    void delete(String key);

    Optional<byte[]> read(UUID organizationId, String key);

    String publicUrl(String key);
}
