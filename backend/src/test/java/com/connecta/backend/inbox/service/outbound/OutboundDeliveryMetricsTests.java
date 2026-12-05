package com.connecta.backend.inbox.service.outbound;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.connecta.backend.inbox.service.outbound.OutboundDeliveryMetrics.Outcome;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class OutboundDeliveryMetricsTests {
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final OutboundDeliveryMetrics metrics = new OutboundDeliveryMetrics(meters);

    @Test
    void queueWaitIsRecordedInOneTimer() {
        metrics.queueWaited(Duration.ofSeconds(2));
        metrics.queueWaited(Duration.ofSeconds(4));

        var timer = meters.get(OutboundDeliveryMetrics.QUEUE_WAIT).timer();
        assertEquals(2, timer.count());
        assertEquals(6000, timer.totalTime(TimeUnit.MILLISECONDS));
    }

    @Test
    void deliveryIsRecordedPerOutcome() {
        metrics.delivered(Outcome.SENT, Duration.ofSeconds(1));
        metrics.delivered(Outcome.FAILED, Duration.ofSeconds(60));
        metrics.delivered(Outcome.UNCERTAIN, Duration.ofSeconds(5));

        for (String outcome : new String[] {"sent", "failed", "uncertain"}) {
            assertEquals(1, meters.get(OutboundDeliveryMetrics.DELIVERY)
                    .tag(OutboundDeliveryMetrics.OUTCOME_TAG, outcome).timer().count());
        }
    }

    @Test
    void aNegativeDurationFromAClockStepIsRecordedAsZero() {
        metrics.queueWaited(Duration.ofSeconds(-3));

        assertEquals(0, meters.get(OutboundDeliveryMetrics.QUEUE_WAIT).timer().totalTime(TimeUnit.MILLISECONDS));
    }
}
