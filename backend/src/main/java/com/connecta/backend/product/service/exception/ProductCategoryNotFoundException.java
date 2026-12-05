package com.connecta.backend.product.service.exception;

public class ProductCategoryNotFoundException extends RuntimeException {
    public ProductCategoryNotFoundException() {
        super("Category not found");
    }
}
