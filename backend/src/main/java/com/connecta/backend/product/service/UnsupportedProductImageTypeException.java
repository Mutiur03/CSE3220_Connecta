package com.connecta.backend.product.service;

public class UnsupportedProductImageTypeException extends RuntimeException {
    public UnsupportedProductImageTypeException() {
        super("Unsupported product image type");
    }
}
