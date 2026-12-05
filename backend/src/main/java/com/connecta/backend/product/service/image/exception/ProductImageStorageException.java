package com.connecta.backend.product.service.image.exception;

public class ProductImageStorageException extends RuntimeException {
    public ProductImageStorageException(Throwable cause) {
        super("Product image storage failed", cause);
    }
}
