package com.connecta.backend.product.service;

public class ProductImageNotFoundException extends RuntimeException {
    public ProductImageNotFoundException() {
        super("Product image not found");
    }
}
