package com.connecta.backend.product.service.exception;

public class ProductCategoryNameTakenException extends RuntimeException {
    public ProductCategoryNameTakenException() {
        super("A product category with this name already exists");
    }
}
