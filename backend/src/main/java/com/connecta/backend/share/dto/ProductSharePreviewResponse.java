package com.connecta.backend.share.dto;

import java.util.UUID;

public record ProductSharePreviewResponse(UUID productId, String text, String imageUrl) {
    public static ProductSharePreviewResponse of(UUID productId, String text, String imageUrl) {
        return new ProductSharePreviewResponse(productId, text, imageUrl);
    }
}
