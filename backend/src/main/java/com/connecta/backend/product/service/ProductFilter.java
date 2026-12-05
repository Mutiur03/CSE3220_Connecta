package com.connecta.backend.product.service;

import com.connecta.backend.product.domain.StockStatus;
import java.util.UUID;

public record ProductFilter(String text, UUID categoryId, StockStatus stockStatus) {
}
