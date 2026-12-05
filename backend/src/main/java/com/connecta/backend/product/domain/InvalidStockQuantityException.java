package com.connecta.backend.product.domain;

public class InvalidStockQuantityException extends RuntimeException {
    public InvalidStockQuantityException(String detail) {
        super(detail);
    }
}
