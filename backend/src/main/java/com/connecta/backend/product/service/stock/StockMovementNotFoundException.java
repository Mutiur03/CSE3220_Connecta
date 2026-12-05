package com.connecta.backend.product.service.stock;

public class StockMovementNotFoundException extends RuntimeException {
    public StockMovementNotFoundException() {
        super("Stock movement not found");
    }
}
