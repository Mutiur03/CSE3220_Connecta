package com.connecta.backend.product.service.image;

import com.connecta.backend.product.service.image.exception.UnsupportedProductImageTypeException;
import java.util.Map;
import java.util.UUID;

public final class ProductImageKeys {
    private static final Map<String, String> EXTENSIONS = Map.of(
            "image/jpeg", "jpg",
            "image/png", "png",
            "image/webp", "webp",
            "image/gif", "gif");

    private ProductImageKeys() {
    }

    public static String create(UUID organizationId, UUID productId, String contentType) {
        String extension = extensionFor(contentType);
        return organizationPrefix(organizationId) + "products/" + productId + "/" + UUID.randomUUID() + "." + extension;
    }

    public static String organizationPrefix(UUID organizationId) {
        return "organizations/" + organizationId + "/";
    }

    private static String extensionFor(String contentType) {
        String extension = contentType == null ? null : EXTENSIONS.get(contentType);
        if (extension == null) {
            throw new UnsupportedProductImageTypeException();
        }
        return extension;
    }
}
