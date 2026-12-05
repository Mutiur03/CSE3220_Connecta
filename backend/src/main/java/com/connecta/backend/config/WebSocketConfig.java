package com.connecta.backend.config;

import com.connecta.backend.realtime.controller.InboxWebSocketHandler;
import com.connecta.backend.realtime.controller.TicketHandshakeInterceptor;
import jakarta.websocket.server.ServerContainer;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.ServletContextAware;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.support.OriginHandshakeInterceptor;

@Configuration
@EnableWebSocket
@RequiredArgsConstructor
class WebSocketConfig implements WebSocketConfigurer {
    public static final String INBOX_PATH = "/ws/inbox";

    private final InboxWebSocketHandler handler;
    private final TicketHandshakeInterceptor ticketInterceptor;
    private final FrontendProperties frontend;
    private final RealtimeProperties properties;

    @Bean
    ServletContextAware textFrameCap() {
        return servletContext -> {
            Object container = servletContext.getAttribute(ServerContainer.class.getName());
            if (container instanceof ServerContainer serverContainer) {
                serverContainer.setDefaultMaxTextMessageBufferSize(properties.maxFrameBytes());
            }
        };
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, INBOX_PATH)
                .addInterceptors(new OriginHandshakeInterceptor(List.of(frontend.baseUrl())), ticketInterceptor)
                .setAllowedOrigins(frontend.baseUrl());
    }
}
