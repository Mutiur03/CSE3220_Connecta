package com.connecta.backend.order.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.connecta.backend.config.JwtProperties;
import com.connecta.backend.order.service.OrderService;
import com.connecta.backend.product.domain.InsufficientStockException;
import com.connecta.backend.support.MockRepositories;
import com.connecta.backend.support.TestTokens;
import com.connecta.backend.support.TestUsers;
import com.connecta.backend.user.domain.Roles;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@MockRepositories
class OrderControllerIntegrationTests {
    private final String path = "/api/organizations/" + UUID.randomUUID() + "/conversations/" + UUID.randomUUID()
            + "/orders";
    private final String body = "{\"productId\":\"" + UUID.randomUUID()
            + "\",\"quantity\":1,\"customerName\":\"Rina\",\"phone\":\"01700\",\"address\":\"Khulna\"}";

    @Autowired
    MockMvc mvc;

    @Autowired
    JwtProperties props;

    @MockitoBean
    OrderService orders;

    private MockHttpServletRequestBuilder order(String json) {
        return post(path).header(HttpHeaders.AUTHORIZATION,
                        TestTokens.bearer(props, TestUsers.user("agent@example.com", Roles.AGENT)))
                .contentType(MediaType.APPLICATION_JSON).content(json);
    }

    @Test
    void blankDetailsAreBadRequestWithFieldErrors() throws Exception {
        mvc.perform(order("{\"quantity\":0,\"customerName\":\" \",\"phone\":\"\",\"address\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.productId").exists())
                .andExpect(jsonPath("$.errors.quantity").exists())
                .andExpect(jsonPath("$.errors.customerName").exists())
                .andExpect(jsonPath("$.errors.phone").exists())
                .andExpect(jsonPath("$.errors.address").exists());
        verifyNoInteractions(orders);
    }

    @Test
    void shortStockIsUnprocessable() throws Exception {
        when(orders.create(any(), any(), any(), any())).thenThrow(new InsufficientStockException());

        mvc.perform(order(body)).andExpect(status().is(422));
    }

    @Test
    void requiresAuthentication() throws Exception {
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
    }
}
