package com.connecta.backend.product.domain;

public enum StockMovementType {
    RECEIVE(1),
    ISSUE(1),
    ADJUST(0);

    private final int minimumQuantity;

    StockMovementType(int minimumQuantity) {
        this.minimumQuantity = minimumQuantity;
    }

    public int minimumQuantity() {
        return minimumQuantity;
    }
}
