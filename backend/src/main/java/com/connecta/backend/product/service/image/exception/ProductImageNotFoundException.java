package com.connecta.backend.product.service.image.exception;

public class ProductImageNotFoundException extends RuntimeException {
    public ProductImageNotFoundException() {
        super("Product image not found");
    }
}
