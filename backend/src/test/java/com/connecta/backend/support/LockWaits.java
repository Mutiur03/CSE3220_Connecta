package com.connecta.backend.support;

import java.time.Duration;
import org.springframework.jdbc.core.JdbcTemplate;

public final class LockWaits {
    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final String WAITING = "select count(*) from pg_stat_activity where wait_event_type = 'Lock'";

    private LockWaits() {
    }

    public static void awaitBlockedSession(JdbcTemplate jdbc) {
        long deadline = System.nanoTime() + TIMEOUT.toNanos();
        while (jdbc.queryForObject(WAITING, Integer.class) == 0) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("No session waited for the held lock within " + TIMEOUT);
            }
            Thread.onSpinWait();
        }
    }
}
