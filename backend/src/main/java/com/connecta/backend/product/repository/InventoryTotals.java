package com.connecta.backend.product.repository;

import java.math.BigDecimal;

public record InventoryTotals(Long totalUnits, BigDecimal stockValue) {
}
