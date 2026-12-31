package com.connecta.backend.order.controller;

import com.connecta.backend.common.dto.PageResponse;
import com.connecta.backend.order.dto.CreateOrderRequest;
import com.connecta.backend.order.dto.OrderResponse;
import com.connecta.backend.order.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@Tag(name = "Orders", description = "Orders taken in a conversation; each one issues stock")
@RequestMapping("/api/organizations/{organizationId}")
@RequiredArgsConstructor
public class OrderController {
    private final OrderService orders;

    @Operation(summary = "Place an order and issue its stock (any member)",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponse(responseCode = "201", description = "Order placed and stock issued")
    @ApiResponse(responseCode = "400", description = "Validation failed")
    @ApiResponse(responseCode = "401", description = "Missing, invalid or expired access token")
    @ApiResponse(responseCode = "404", description = "Conversation or product not found, or caller not a member")
    @ApiResponse(responseCode = "422", description = "More than the stock on hand")
    @PostMapping("/conversations/{conversationId}/orders")
    ResponseEntity<OrderResponse> create(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
            @PathVariable UUID conversationId, @Valid @RequestBody CreateOrderRequest request) {
        OrderResponse created = orders.create(jwt.getSubject(), organizationId, conversationId, request);
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/organizations/{organizationId}/orders/{id}")
                .buildAndExpand(organizationId, created.id()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @Operation(summary = "List a conversation's orders, newest first (any member)",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponse(responseCode = "200", description = "One page of orders")
    @ApiResponse(responseCode = "400", description = "Page or size out of range")
    @ApiResponse(responseCode = "401", description = "Missing, invalid or expired access token")
    @ApiResponse(responseCode = "404", description = "Conversation not found, or caller not a member")
    @GetMapping("/conversations/{conversationId}/orders")
    PageResponse<OrderResponse> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
            @PathVariable UUID conversationId, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "" + PageResponse.DEFAULT_SIZE) @Min(1) @Max(PageResponse.MAX_SIZE) int size) {
        return orders.list(jwt.getSubject(), organizationId, conversationId, page, size);
    }

    @Operation(summary = "List the organization's orders, newest first (any member)",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponse(responseCode = "200", description = "One page of orders")
    @ApiResponse(responseCode = "400", description = "Page or size out of range")
    @ApiResponse(responseCode = "401", description = "Missing, invalid or expired access token")
    @ApiResponse(responseCode = "404", description = "Caller not a member")
    @GetMapping("/orders")
    PageResponse<OrderResponse> listForOrganization(@AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID organizationId, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "" + PageResponse.DEFAULT_SIZE) @Min(1) @Max(PageResponse.MAX_SIZE) int size) {
        return orders.listForOrganization(jwt.getSubject(), organizationId, page, size);
    }

    @Operation(summary = "Get one order (any member)", security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponse(responseCode = "200", description = "The order")
    @ApiResponse(responseCode = "401", description = "Missing, invalid or expired access token")
    @ApiResponse(responseCode = "404", description = "Order not found, or caller not a member")
    @GetMapping("/orders/{orderId}")
    OrderResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
            @PathVariable UUID orderId) {
        return orders.get(jwt.getSubject(), organizationId, orderId);
    }
}
