package com.connecta.backend.inbox.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.support.TestClock;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.TaskScheduler;

@ExtendWith(MockitoExtension.class)
class OutboundRetrySchedulerTests {

    /** The scheduler's own clock, deliberately far from the injected one: the wait must be a duration, not a date. */
    private static final Instant WALL = Instant.parse("2031-01-01T00:00:00Z");

    @Mock
    TaskScheduler scheduler;

    @Mock
    OutboundMessagePublisher publisher;

    private final UUID messageId = UUID.randomUUID();
    private final UUID conversationId = UUID.randomUUID();
    OutboundRetryScheduler retries;

    @BeforeEach
    void setUp() {
        retries = new OutboundRetryScheduler(scheduler, publisher, TestClock.FIXED);
        when(scheduler.getClock()).thenReturn(Clock.fixed(WALL, ZoneOffset.UTC));
    }

    private Runnable scheduledFor(Instant expected) {
        ArgumentCaptor<Runnable> task = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).schedule(task.capture(), org.mockito.ArgumentMatchers.eq(expected));
        return task.getValue();
    }

    @Test
    void aRetryIsPublishedWhenItFallsDueNotWhenTheSweeperNextLooks() {
        retries.onRetryScheduled(new OutboundRetryScheduled(messageId, conversationId,
                TestClock.NOW.plus(Duration.ofSeconds(4))));

        Runnable task = scheduledFor(WALL.plusSeconds(4));
        verify(publisher, never()).publish(any(), any());
        task.run();
        verify(publisher).publish(messageId, conversationId);
    }

    @Test
    void aRetryThatIsAlreadyDueIsPublishedAtOnce() {
        retries.onRetryScheduled(new OutboundRetryScheduled(messageId, conversationId,
                TestClock.NOW.minusSeconds(30)));

        scheduledFor(WALL).run();

        verify(publisher).publish(messageId, conversationId);
    }

    @Test
    void theWaitIsMeasuredOnTheInjectedClock() {
        Instant due = TestClock.NOW.plus(Duration.ofMillis(1500));

        retries.onRetryScheduled(new OutboundRetryScheduled(messageId, conversationId, due));

        assertEquals(WALL.plusMillis(1500), WALL.plus(Duration.between(TestClock.NOW, due)));
        scheduledFor(WALL.plusMillis(1500));
    }
}
