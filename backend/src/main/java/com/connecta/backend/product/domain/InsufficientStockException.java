package com.connecta.backend.product.domain;

public class InsufficientStockException extends RuntimeException {
    public InsufficientStockException() {
        super("Not enough stock to issue this quantity");
    }
}
