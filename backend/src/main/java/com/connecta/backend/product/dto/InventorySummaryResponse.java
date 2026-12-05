package com.connecta.backend.product.dto;

import java.math.BigDecimal;

public record InventorySummaryResponse(
        long productCount,
        long totalUnits,
        BigDecimal stockValue,
        long lowStockCount,
        long outOfStockCount) {
}
