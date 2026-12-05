package com.connecta.backend.product.service.image.exception;

public class UnsupportedProductImageTypeException extends RuntimeException {
    public UnsupportedProductImageTypeException() {
        super("Unsupported product image type");
    }
}
