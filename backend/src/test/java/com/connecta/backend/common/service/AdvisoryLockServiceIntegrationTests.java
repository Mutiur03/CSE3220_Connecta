package com.connecta.backend.common.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** The advisory locks on real PostgreSQL. Two service instances with their own connections model two app instances. */
@Testcontainers(disabledWithoutDocker = true)
class AdvisoryLockServiceIntegrationTests {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    private AdvisoryLockService instance() {
        PGSimpleDataSource ds = new PGSimpleDataSource();
        ds.setUrl(POSTGRES.getJdbcUrl());
        ds.setUser(POSTGRES.getUsername());
        ds.setPassword(POSTGRES.getPassword());
        return new AdvisoryLockService(() -> ds);
    }

    @Test
    void theSecondInstanceCannotTakeAHeldLockAndCanAfterItIsReleased() {
        AdvisoryLockService first = instance();
        AdvisoryLockService second = instance();

        AdvisoryLockService.Lease lease = first.tryLock("job").orElseThrow();
        assertTrue(second.tryLock("job").isEmpty());
        lease.close();

        second.tryLock("job").orElseThrow().close();
    }

    @Test
    void closingALeaseTwiceIsHarmless() {
        AdvisoryLockService.Lease lease = instance().tryLock("job-twice").orElseThrow();
        lease.close();
        lease.close();

        assertTrue(instance().tryLock("job-twice").isPresent());
    }

    @Test
    void differentNamesAreIndependent() {
        AdvisoryLockService first = instance();
        AdvisoryLockService second = instance();

        try (AdvisoryLockService.Lease a = first.tryLock("job-a").orElseThrow();
                AdvisoryLockService.Lease b = second.tryLock("job-b").orElseThrow()) {
            assertTrue(second.tryLock("job-a").isEmpty());
            assertTrue(first.tryLock("job-b").isEmpty());
        }
    }

    @Test
    void runExclusivelySkipsTheBodyWhileAnotherInstanceHoldsTheLock() {
        AdvisoryLockService first = instance();
        AdvisoryLockService second = instance();
        AtomicInteger runs = new AtomicInteger();

        try (AdvisoryLockService.Lease held = first.tryLock("job-run").orElseThrow()) {
            assertFalse(second.runExclusively("job-run", runs::incrementAndGet));
        }
        assertEquals(0, runs.get());
        assertTrue(second.runExclusively("job-run", runs::incrementAndGet));
        assertEquals(1, runs.get());
    }

    @Test
    void theLockIsReleasedWhenTheBodyThrows() {
        assertThrows(IllegalStateException.class, () -> instance().runExclusively("job-boom", () -> {
            throw new IllegalStateException("boom");
        }));

        assertTrue(instance().tryLock("job-boom").isPresent());
    }

    @Test
    void nameKeysAreStableAndDistinct() {
        assertEquals(AdvisoryLockService.keyOf("a"), AdvisoryLockService.keyOf("a"));
        assertNotEquals(AdvisoryLockService.keyOf("a"), AdvisoryLockService.keyOf("b"));
    }
}
