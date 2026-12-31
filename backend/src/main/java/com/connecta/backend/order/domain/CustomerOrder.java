package com.connecta.backend.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "orders")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CustomerOrder {
    public static final int CUSTOMER_NAME_MAX_LENGTH = 100;
    public static final int PHONE_MAX_LENGTH = 30;
    public static final int ADDRESS_MAX_LENGTH = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "conversation_id", nullable = false, updatable = false)
    private UUID conversationId;

    @Column(name = "product_id", updatable = false)
    private UUID productId;

    @Column(name = "product_name", nullable = false, updatable = false)
    private String productName;

    @Column(nullable = false, updatable = false)
    private int quantity;

    @Column(name = "unit_price", nullable = false, precision = 12, scale = 2, updatable = false)
    private BigDecimal unitPrice;

    @Column(name = "customer_name", nullable = false, length = CUSTOMER_NAME_MAX_LENGTH, updatable = false)
    private String customerName;

    @Column(nullable = false, length = PHONE_MAX_LENGTH, updatable = false)
    private String phone;

    @Column(nullable = false, length = ADDRESS_MAX_LENGTH, updatable = false)
    private String address;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "created_by_name", nullable = false, updatable = false)
    private String createdByName;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public CustomerOrder(UUID organizationId, UUID conversationId, UUID productId, String productName, int quantity,
            BigDecimal unitPrice, String customerName, String phone, String address, UUID createdBy,
            String createdByName) {
        this.organizationId = organizationId;
        this.conversationId = conversationId;
        this.productId = productId;
        this.productName = productName;
        this.quantity = quantity;
        this.unitPrice = unitPrice;
        this.customerName = customerName.trim();
        this.phone = phone.trim();
        this.address = address.trim();
        this.createdBy = createdBy;
        this.createdByName = createdByName;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }

    @Override
    public boolean equals(Object o) {
        return this == o || o instanceof CustomerOrder other && getId() != null && getId().equals(other.getId());
    }

    @Override
    public int hashCode() {
        return CustomerOrder.class.hashCode();
    }
}
