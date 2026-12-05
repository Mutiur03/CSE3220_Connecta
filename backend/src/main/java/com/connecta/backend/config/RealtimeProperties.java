package com.connecta.backend.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "app.realtime")
public record RealtimeProperties(
        @DefaultValue("30s") Duration ticketTtl,
        @DefaultValue("90s") Duration idleTimeout,
        @DefaultValue("30s") Duration sweepInterval,
        @DefaultValue("5") int maxSessionsPerUser,
        @DefaultValue("5s") Duration sendTimeLimit,
        @DefaultValue("65536") int sendBufferSizeLimit,
        @DefaultValue("5") int maxOutstandingTickets,
        @DefaultValue("20") int maxTicketsPerWindow,
        @DefaultValue("1m") Duration ticketRateWindow,
        @DefaultValue("8192") int maxFrameBytes,
        @DefaultValue("60") int sendsPerWindow,
        @DefaultValue("1m") Duration sendRateWindow) {
    @ConstructorBinding
    public RealtimeProperties {
    }

    public RealtimeProperties(Duration ticketTtl, Duration idleTimeout, Duration sweepInterval, int maxSessionsPerUser,
            Duration sendTimeLimit, int sendBufferSizeLimit, int maxOutstandingTickets, int maxTicketsPerWindow,
            Duration ticketRateWindow, int maxFrameBytes) {
        this(ticketTtl, idleTimeout, sweepInterval, maxSessionsPerUser, sendTimeLimit, sendBufferSizeLimit,
                maxOutstandingTickets, maxTicketsPerWindow, ticketRateWindow, maxFrameBytes, 60, Duration.ofMinutes(1));
    }
}
