package com.connecta.backend.order.service;

import com.connecta.backend.common.dto.PageResponse;
import com.connecta.backend.inbox.service.conversation.ConversationDetailService;
import com.connecta.backend.order.domain.CustomerOrder;
import com.connecta.backend.order.dto.CreateOrderRequest;
import com.connecta.backend.order.dto.OrderResponse;
import com.connecta.backend.order.repository.CustomerOrderRepository;
import com.connecta.backend.org.service.ActiveCaller;
import com.connecta.backend.org.service.TenantAccessService;
import com.connecta.backend.product.domain.StockMovementType;
import com.connecta.backend.product.dto.ProductResponse;
import com.connecta.backend.product.dto.RecordStockMovementRequest;
import com.connecta.backend.product.dto.StockMovementResponse;
import com.connecta.backend.product.service.ProductService;
import com.connecta.backend.product.service.stock.StockMovementService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OrderService {
    static final String STOCK_REASON = "Order from inbox";
    private static final Sort NEWEST_FIRST = Sort.by("createdAt").descending().and(Sort.by("id"));

    private final CustomerOrderRepository orders;
    private final ConversationDetailService conversations;
    private final StockMovementService stockMovements;
    private final ActiveCaller activeCaller;
    private final ProductService products;
    private final TenantAccessService tenants;

    @Transactional
    public OrderResponse create(String subject, UUID organizationId, UUID conversationId, CreateOrderRequest request) {
        conversations.find(subject, organizationId, conversationId);
        StockMovementResponse movement = stockMovements.record(subject, organizationId, request.productId(),
                new RecordStockMovementRequest(StockMovementType.ISSUE, request.quantity(), STOCK_REASON));
        ProductResponse product = products.get(subject, organizationId, request.productId());
        return OrderResponse.from(orders.save(new CustomerOrder(organizationId, conversationId,
                request.productId(), movement.productName(), request.quantity(), product.unitPrice(),
                request.customerName(), request.phone(), request.address(), movement.createdBy().id(),
                movement.createdBy().fullName())));
    }

    @Transactional(readOnly = true)
    public PageResponse<OrderResponse> listForOrganization(String subject, UUID organizationId, int page, int size) {
        requireMembership(subject, organizationId);
        return PageResponse.from(orders.findByOrganizationId(organizationId,
                PageRequest.of(page, size, NEWEST_FIRST)), OrderResponse::from);
    }

    @Transactional(readOnly = true)
    public OrderResponse get(String subject, UUID organizationId, UUID orderId) {
        requireMembership(subject, organizationId);
        return orders.findByIdAndOrganizationId(orderId, organizationId)
                .map(OrderResponse::from)
                .orElseThrow(OrderNotFoundException::new);
    }

    @Transactional(readOnly = true)
    public PageResponse<OrderResponse> list(String subject, UUID organizationId, UUID conversationId, int page,
            int size) {
        conversations.find(subject, organizationId, conversationId);
        return PageResponse.from(orders.findByOrganizationIdAndConversationId(organizationId, conversationId,
                PageRequest.of(page, size, NEWEST_FIRST)), OrderResponse::from);
    }

    private void requireMembership(String subject, UUID organizationId) {
        tenants.requireMembership(organizationId, activeCaller.load(subject).getId());
    }
}
