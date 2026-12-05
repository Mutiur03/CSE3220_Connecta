package com.connecta.backend.product.service.image.exception;

public class ProductImageTooLargeException extends RuntimeException {
    public ProductImageTooLargeException() {
        super("Product image is too large");
    }
}
