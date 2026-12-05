package com.connecta.backend.product.service;

public class ProductCategoryNotFoundException extends RuntimeException {
    public ProductCategoryNotFoundException() {
        super("Category not found");
    }
}
