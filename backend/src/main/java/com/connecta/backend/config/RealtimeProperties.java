package com.connecta.backend.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Live inbox updates (app.realtime.*). A ticket lives only {@code ticketTtl}; a session that sends nothing
 * (the client pings) for {@code idleTimeout} is closed by a sweep every {@code sweepInterval}. A user may hold
 * {@code maxOutstandingTickets} unredeemed tickets and request {@code maxTicketsPerWindow} within
 * {@code ticketRateWindow}; a text frame above {@code maxFrameBytes} closes the session (a ping or a reply send
 * is expected). A user may send {@code sendsPerWindow} replies within {@code sendRateWindow}.
 */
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

    /** The settings from before reply sends existed; the send limit takes its default. */
    public RealtimeProperties(Duration ticketTtl, Duration idleTimeout, Duration sweepInterval, int maxSessionsPerUser,
            Duration sendTimeLimit, int sendBufferSizeLimit, int maxOutstandingTickets, int maxTicketsPerWindow,
            Duration ticketRateWindow, int maxFrameBytes) {
        this(ticketTtl, idleTimeout, sweepInterval, maxSessionsPerUser, sendTimeLimit, sendBufferSizeLimit,
                maxOutstandingTickets, maxTicketsPerWindow, ticketRateWindow, maxFrameBytes, 60, Duration.ofMinutes(1));
    }
}
