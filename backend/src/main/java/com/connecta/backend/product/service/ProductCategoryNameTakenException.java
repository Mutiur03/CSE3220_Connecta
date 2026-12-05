package com.connecta.backend.product.service;

public class ProductCategoryNameTakenException extends RuntimeException {
    public ProductCategoryNameTakenException() {
        super("A product category with this name already exists");
    }
}
