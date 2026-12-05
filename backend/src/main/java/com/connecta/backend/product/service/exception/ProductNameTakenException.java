package com.connecta.backend.product.service.exception;

public class ProductNameTakenException extends RuntimeException {
    public ProductNameTakenException() {
        super("A product with this name already exists");
    }
}
