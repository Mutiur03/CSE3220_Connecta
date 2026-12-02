package com.connecta.backend.common.service;

import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** A lock service for unit tests with no database: same contract, one process. */
public class InMemoryLocks extends AdvisoryLockService {

    private final Set<String> held = ConcurrentHashMap.newKeySet();

    public InMemoryLocks() {
        super((java.util.function.Supplier<javax.sql.DataSource>) null);
    }

    @Override
    public Optional<Lease> tryLock(String name) {
        if (!held.add(name)) {
            return Optional.empty();
        }
        return Optional.of(() -> held.remove(name));
    }

    /** Takes {@code name} as if another instance held it. */
    public void holdElsewhere(String name) {
        held.add(name);
    }

    /** Frees a lock taken with {@link #holdElsewhere}. */
    public void release(String name) {
        held.remove(name);
    }

    public boolean isHeld(String name) {
        return held.contains(name);
    }
}
