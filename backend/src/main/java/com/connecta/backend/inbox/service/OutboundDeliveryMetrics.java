package com.connecta.backend.inbox.service;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * How long a reply really takes to leave, from the moment it was written ({@code sent_at}) to Meta's answer. It
 * measures what the Meta call alone ({@code messaging.send}) and the backlog gauges cannot:
 * <ul>
 * <li>{@code meta.outbound.queue.wait}: written to first claimed by a consumer. Grows when a conversation is held
 * up (a retry in front, a long burst) even though every single Meta call is fast.</li>
 * <li>{@code meta.outbound.delivery} (tag {@code outcome}: sent, failed, uncertain): written to its final state,
 * retries and waiting included. This is what an agent sees as "Queued" before the check mark.</li>
 * </ul>
 * Tag values come from the enum below, never an id or a text.
 */
@Component
public class OutboundDeliveryMetrics {

    static final String QUEUE_WAIT = "meta.outbound.queue.wait";
    static final String DELIVERY = "meta.outbound.delivery";
    static final String OUTCOME_TAG = "outcome";

    public enum Outcome { SENT, FAILED, UNCERTAIN }

    private final MeterRegistry meters;

    public OutboundDeliveryMetrics(MeterRegistry meters) {
        this.meters = meters;
    }

    /** Written to first claimed. Only the first claim of a reply counts: a retry's wait is part of its delivery. */
    public void queueWaited(Duration waited) {
        Timer.builder(QUEUE_WAIT).description("Time from a reply being written to its first claim by a consumer")
                .register(meters).record(nonNegative(waited));
    }

    /** Written to its final state. */
    public void delivered(Outcome outcome, Duration took) {
        Timer.builder(DELIVERY).tag(OUTCOME_TAG, outcome.name().toLowerCase())
                .description("Time from a reply being written to SENT, FAILED or UNCERTAIN, retries included")
                .register(meters).record(nonNegative(took));
    }

    /** Clock steps between nodes can make a duration negative; a timer must not be given one. */
    private static Duration nonNegative(Duration value) {
        return value.isNegative() ? Duration.ZERO : value;
    }
}
