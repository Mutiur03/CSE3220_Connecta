package com.connecta.backend.product.domain;

public enum StockStatus {
    OUT_OF_STOCK,
    LOW_STOCK,
    IN_STOCK;

    public static StockStatus of(int stockQuantity, int reorderLevel) {
        if (stockQuantity <= 0) {
            return OUT_OF_STOCK;
        }
        return reorderLevel > 0 && stockQuantity <= reorderLevel ? LOW_STOCK : IN_STOCK;
    }
}
