package com.connecta.backend.product.service.exception;

public class ProductSkuTakenException extends RuntimeException {
    public ProductSkuTakenException() {
        super("A product with this SKU already exists");
    }
}
