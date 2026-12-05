package com.connecta.backend.product.service.image.exception;

public class ProductImageLimitReachedException extends RuntimeException {
    public ProductImageLimitReachedException() {
        super("Product image limit reached");
    }
}
