package com.connecta.backend.order.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.connecta.backend.inbox.service.conversation.ConversationDetailService;
import com.connecta.backend.inbox.service.conversation.ConversationNotFoundException;
import com.connecta.backend.order.domain.CustomerOrder;
import com.connecta.backend.order.dto.CreateOrderRequest;
import com.connecta.backend.order.dto.OrderResponse;
import com.connecta.backend.order.repository.CustomerOrderRepository;
import com.connecta.backend.org.service.ActiveCaller;
import com.connecta.backend.org.service.TenantAccessService;
import com.connecta.backend.product.domain.InsufficientStockException;
import com.connecta.backend.product.domain.StockMovementType;
import com.connecta.backend.product.dto.ProductResponse;
import com.connecta.backend.product.dto.RecordStockMovementRequest;
import com.connecta.backend.product.dto.StockMovementResponse;
import com.connecta.backend.product.service.ProductService;
import com.connecta.backend.product.service.stock.StockMovementService;
import com.connecta.backend.user.domain.User;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OrderServiceTests {
    private final UUID orgId = UUID.randomUUID();
    private final UUID conversationId = UUID.randomUUID();
    private final UUID productId = UUID.randomUUID();
    private final CreateOrderRequest request = new CreateOrderRequest(productId, 2, " Rina ", "01700", "Khulna");
    private final RecordStockMovementRequest issue =
            new RecordStockMovementRequest(StockMovementType.ISSUE, 2, OrderService.STOCK_REASON);

    @Mock
    CustomerOrderRepository orders;

    @Mock
    ConversationDetailService conversations;

    @Mock
    StockMovementService stockMovements;

    @Mock
    ActiveCaller activeCaller;

    @Mock
    ProductService products;

    @Mock
    TenantAccessService tenants;

    @InjectMocks
    OrderService service;

    @Nested
    class Create {
        @Test
        void issuesTheStockAndSavesTheOrder() {
            when(stockMovements.record("me", orgId, productId, issue)).thenReturn(new StockMovementResponse(
                    UUID.randomUUID(), productId, "Hats", StockMovementType.ISSUE, -2, 3,
                    OrderService.STOCK_REASON, new StockMovementResponse.Actor(UUID.randomUUID(), "Agent"), null));
            ProductResponse product = mock(ProductResponse.class);
            when(product.unitPrice()).thenReturn(new BigDecimal("25.00"));
            when(products.get("me", orgId, productId)).thenReturn(product);
            when(orders.save(any(CustomerOrder.class))).thenAnswer(call -> call.getArgument(0));

            OrderResponse created = service.create("me", orgId, conversationId, request);

            assertEquals("Hats", created.productName());
            assertEquals(2, created.quantity());
            assertEquals("Rina", created.customerName());
            assertEquals(new BigDecimal("25.00"), created.unitPrice());
            assertEquals("Agent", created.createdByName());
        }

        @Test
        void anUnknownConversationTouchesNoStock() {
            when(conversations.find("me", orgId, conversationId)).thenThrow(new ConversationNotFoundException());

            assertThrows(ConversationNotFoundException.class,
                    () -> service.create("me", orgId, conversationId, request));
            verifyNoInteractions(stockMovements, orders);
        }

        @Test
        void shortStockSavesNoOrder() {
            when(stockMovements.record("me", orgId, productId, issue)).thenThrow(new InsufficientStockException());

            assertThrows(InsufficientStockException.class,
                    () -> service.create("me", orgId, conversationId, request));
            verifyNoInteractions(orders);
        }
    }

    @Nested
    class Get {
        @Test
        void anotherOrganizationsOrderIsNotFound() {
            UUID orderId = UUID.randomUUID();
            when(activeCaller.load("me")).thenReturn(new User("a@example.com", "hash", "Agent"));
            when(orders.findByIdAndOrganizationId(orderId, orgId)).thenReturn(Optional.empty());

            assertThrows(OrderNotFoundException.class, () -> service.get("me", orgId, orderId));
        }
    }

    @Nested
    class Listing {
        @Test
        void anUnknownConversationIsRefused() {
            when(conversations.find("me", orgId, conversationId)).thenThrow(new ConversationNotFoundException());

            assertThrows(ConversationNotFoundException.class,
                    () -> service.list("me", orgId, conversationId, 0, 20));
            verifyNoInteractions(orders);
        }
    }
}
