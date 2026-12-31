package com.connecta.backend.order.dto;

import com.connecta.backend.order.domain.CustomerOrder;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record CreateOrderRequest(
        @NotNull UUID productId,
        @NotNull @Min(1) Integer quantity,
        @NotBlank @Size(max = CustomerOrder.CUSTOMER_NAME_MAX_LENGTH) String customerName,
        @NotBlank @Size(max = CustomerOrder.PHONE_MAX_LENGTH) String phone,
        @NotBlank @Size(max = CustomerOrder.ADDRESS_MAX_LENGTH) String address) {
}
