package com.connecta.backend.order.dto;

import com.connecta.backend.order.domain.CustomerOrder;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record OrderResponse(UUID id, UUID conversationId, UUID productId, String productName, int quantity,
        BigDecimal unitPrice, String customerName, String phone, String address, String createdByName,
        Instant createdAt) {
    public static OrderResponse from(CustomerOrder order) {
        return new OrderResponse(order.getId(), order.getConversationId(), order.getProductId(),
                order.getProductName(), order.getQuantity(), order.getUnitPrice(), order.getCustomerName(),
                order.getPhone(), order.getAddress(), order.getCreatedByName(), order.getCreatedAt());
    }
}
