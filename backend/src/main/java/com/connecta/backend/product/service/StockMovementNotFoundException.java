package com.connecta.backend.product.service;

public class StockMovementNotFoundException extends RuntimeException {
    public StockMovementNotFoundException() {
        super("Stock movement not found");
    }
}
