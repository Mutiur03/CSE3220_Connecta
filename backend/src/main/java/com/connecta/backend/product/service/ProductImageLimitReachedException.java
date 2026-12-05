package com.connecta.backend.product.service;

public class ProductImageLimitReachedException extends RuntimeException {
    public ProductImageLimitReachedException() {
        super("Product image limit reached");
    }
}
