package com.connecta.backend.common.service;

import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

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

    public void holdElsewhere(String name) {
        held.add(name);
    }

    public void release(String name) {
        held.remove(name);
    }

    public boolean isHeld(String name) {
        return held.contains(name);
    }
}
